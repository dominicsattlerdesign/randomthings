package de.morgennews

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import de.morgennews.core.Lean
import de.morgennews.core.Section
import de.morgennews.core.Source
import de.morgennews.data.FeedClient
import de.morgennews.data.NewsDatabase
import de.morgennews.data.NewsRepository
import java.time.Clock
import java.time.Duration
import java.time.Instant
import java.time.ZoneOffset
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class NewsRepositoryTest {
    private val server = MockWebServer()
    private val start = Instant.parse("2026-12-22T06:00:00Z")
    private lateinit var db: NewsDatabase

    @Before fun setUp() {
        server.start()
        db = Room.inMemoryDatabaseBuilder(ApplicationProvider.getApplicationContext<Context>(), NewsDatabase::class.java).build()
    }

    @After fun tearDown() {
        db.close()
        server.close()
    }

    private fun source(path: String, vararg sections: Section) =
        Source(path, server.url("/$path").toString(), "de", Lean.MITTE, sections.toSet())

    private fun repository(vararg sources: Source, at: Instant = start) =
        NewsRepository(db.dao(), FeedClient(), sources.toList(), Clock.fixed(at, ZoneOffset.UTC))

    private fun item(title: String, link: String, date: String) = "<item><title>$title</title><link>$link</link><pubDate>$date</pubDate></item>"
    private fun rss(vararg items: String) = "<rss><channel>${items.joinToString("")}</channel></rss>"
    private fun ok(body: String, vararg headers: Pair<String, String>) =
        MockResponse.Builder().code(200).body(body).apply { headers.forEach { (k, v) -> addHeader(k, v) } }.build()

    private suspend fun NewsRepository.shown(section: Section) =
        edition().first().let { e -> e.edition.sections.getValue(section).map { e.articles.getValue(it.lead.id) } }

    private val today = "Tue, 22 Dec 2026 05:00:00 GMT"

    @Test fun `speichert Meldungen, sortiert nach Zeit und lässt Bezahlartikel weg`() = runBlocking {
        server.enqueue(ok(rss(item("Alt", "https://a.de/1", "Mon, 21 Dec 2026 05:00:00 GMT"), item("Neu", "https://a.de/2", today), item("F+ Geheim", "https://a.de/3", today))))
        val repo = repository(source("a", Section.SCHWEIZ))
        assertEquals(1, repo.refresh().succeeded)
        assertEquals(listOf("Neu", "Alt"), repo.shown(Section.SCHWEIZ).map { it.title })
        assertTrue(repo.shown(Section.NBA).isEmpty())
    }

    @Test fun `fällt eine Quelle aus, läuft der Rest weiter`() = runBlocking {
        val good = source("gut", Section.KI)
        val bad = source("kaputt", Section.KI)
        server.dispatcher = object : mockwebserver3.Dispatcher() {
            override fun dispatch(request: mockwebserver3.RecordedRequest) =
                if (request.url.encodedPath == "/gut") ok(rss(item("Da", "https://a.de/1", today))) else MockResponse(code = 503)
        }
        val repo = repository(good, bad)
        val summary = repo.refresh()
        assertEquals(1 to 1, summary.succeeded to summary.failed)
        assertEquals(1, repo.shown(Section.KI).size)
        val states = repo.feedStates.first().associateBy { it.url }
        assertNull(states[good.url]!!.error)
        assertEquals("Server antwortet mit Fehler 503", states[bad.url]!!.error)
        assertNull(states[bad.url]!!.lastSuccess)
    }

    @Test fun `fragt nur nach Änderungen und verrät dabei nichts`() = runBlocking {
        server.enqueue(ok(rss(item("Da", "https://a.de/1", today)), "ETag" to "\"v1\"", "Last-Modified" to today))
        server.enqueue(MockResponse(code = 304))
        val repo = repository(source("a", Section.KI))
        repo.refresh()
        assertEquals(1, repo.refresh().succeeded)
        val first = server.takeRequest()
        assertNull(first.headers["If-None-Match"])
        assertEquals(setOf("user-agent", "accept", "accept-encoding", "host", "connection"), first.headers.names().map { it.lowercase() }.toSet())
        assertEquals("\"v1\"", server.takeRequest().headers["If-None-Match"])
        assertEquals(1, repo.shown(Section.KI).size)
    }

    @Test fun `gleiche Adresse mit Zählparameter ist dieselbe Meldung in beiden Sparten`() = runBlocking {
        server.dispatcher = object : mockwebserver3.Dispatcher() {
            override fun dispatch(request: mockwebserver3.RecordedRequest) =
                ok(rss(item("Eins", "https://a.de/1" + if (request.url.encodedPath == "/b") "?utm_source=rss#kopf" else "", today)))
        }
        val repo = repository(source("a", Section.KI), source("b", Section.WIRTSCHAFT))
        repo.refresh()
        assertEquals(repo.shown(Section.KI).single().id, repo.shown(Section.WIRTSCHAFT).single().id)
    }

    @Test fun `löscht nach 7 Tagen, behält Good News 14 Tage und Gemerktes immer`() = runBlocking {
        val body = rss(item("Normal", "https://a.de/1", today), item("Gemerkt", "https://a.de/2", today))
        server.dispatcher = object : mockwebserver3.Dispatcher() {
            override fun dispatch(request: mockwebserver3.RecordedRequest) =
                ok(if (request.url.encodedPath == "/gut") rss(item("Schön", "https://a.de/3", today)) else body)
        }
        val sources = arrayOf(source("a", Section.KI), source("gut", Section.GOOD_NEWS))
        repository(*sources).run { refresh(); setSaved("https://a.de/2", true) }
        val later = repository(*sources, at = start + Duration.ofDays(8))
        later.refresh()
        assertTrue(later.shown(Section.KI).isEmpty())
        assertEquals(listOf("Schön"), later.shown(Section.GOOD_NEWS).map { it.title })
        assertEquals(listOf("Gemerkt"), later.saved.first().map { it.title })
    }

    @Test fun `erneuter Abruf behält das Lesezeichen und den Zeitpunkt undatierter Meldungen`() = runBlocking {
        server.dispatcher = object : mockwebserver3.Dispatcher() {
            override fun dispatch(request: mockwebserver3.RecordedRequest) =
                ok("<rss><channel><item><title>Ohne Datum</title><link>https://a.de/1</link></item></channel></rss>")
        }
        val s = source("a", Section.KI)
        repository(s).run { refresh(); setSaved("https://a.de/1", true) }
        val later = repository(s, at = start + Duration.ofHours(5))
        later.refresh()
        val article = later.shown(Section.KI).single()
        assertTrue(article.saved)
        assertEquals(start.toEpochMilli(), article.published)
    }

    @Test fun `gleiche Nachricht aus zwei Quellen erscheint einmal, die Kennzeichnung als Meinung bleibt gespeichert`() = runBlocking {
        val a = source("a", Section.WIRTSCHAFT)
        val b = source("b", Section.WIRTSCHAFT).copy(url = server.url("/b").toString().replace("localhost", "127.0.0.1"))
        server.dispatcher = object : mockwebserver3.Dispatcher() {
            override fun dispatch(request: mockwebserver3.RecordedRequest) = ok(
                if (request.url.encodedPath == "/a") rss(item("EZB rät Banken zu Bargeldvorrat", "https://a.de/1", today), item("Kommentar: Zu viel Bargeld", "https://a.de/2", today))
                else rss(item("EZB rät wegen Angriffen auf Banken zu Bargeldvorrat", "https://b.de/1", today)),
            )
        }
        val repo = repository(a, b)
        repo.refresh()
        val stories = repo.edition().first().edition.sections.getValue(Section.WIRTSCHAFT)
        assertEquals(2, stories.size)
        assertEquals(1, stories.first().others.size)
        assertEquals(listOf(false, true), repo.shown(Section.WIRTSCHAFT).map { it.isOpinion })
    }
}
