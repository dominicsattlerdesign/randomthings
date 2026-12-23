package de.morgennews

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import de.morgennews.core.GoodCandidate
import de.morgennews.core.GoodNewsFilter
import de.morgennews.core.GoodTopic
import de.morgennews.core.GoodVerdict
import de.morgennews.core.Lean
import de.morgennews.core.Section
import de.morgennews.core.Source
import de.morgennews.core.Voice
import de.morgennews.data.FoundFeed
import de.morgennews.data.FeedClient
import de.morgennews.data.NewsDatabase
import de.morgennews.data.NewsRepository
import de.morgennews.data.RefreshSummary
import java.time.Clock
import java.time.Duration
import java.time.Instant
import java.time.ZoneOffset
import de.morgennews.data.Selection
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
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
        NewsRepository(db.dao(), FeedClient(retries = listOf(10, 10)), sources.toList(), Clock.fixed(at, ZoneOffset.UTC), ::testFilter)

    /** Lässt alles durch, was nicht „schlecht“ heißt und nicht abgelehnt wurde. Den echten Filter prüft GoodNewsFilterTest. */
    private fun testFilter(rejected: List<GoodCandidate>) = GoodNewsFilter { c ->
        GoodVerdict(GoodTopic.NATUR.takeUnless { "schlecht" in c.title || rejected.any { it.title.substringBefore(' ') == c.title.substringBefore(' ') } }, 1.0, "")
    }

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

    private fun serve(vararg pages: Pair<String, String>) {
        server.dispatcher = object : mockwebserver3.Dispatcher() {
            override fun dispatch(request: mockwebserver3.RecordedRequest) = pages.toMap()[request.url.encodedPath]?.let { ok(it) } ?: MockResponse(code = 404)
        }
    }

    @Test fun `Only Good News zeigt nur Freigegebenes und lernt aus dem Einspruch, auch wenn die Meldung schon gelöscht ist`() = runBlocking {
        serve("/gut" to rss(item("Biber kehren heim", "https://a.de/1", today), item("Wale erholen sich", "https://a.de/2", today), item("Alles schlecht", "https://a.de/3", today)))
        val s = source("gut", Section.GOOD_NEWS)
        val repo = repository(s)
        repo.refresh()
        assertEquals(setOf("Biber kehren heim", "Wale erholen sich"), repo.shown(Section.GOOD_NEWS).map { it.title }.toSet())
        repo.rejectGoodNews(repo.shown(Section.GOOD_NEWS).first { it.title.startsWith("Biber") })
        assertEquals(listOf("Wale erholen sich"), repo.shown(Section.GOOD_NEWS).map { it.title })

        serve("/gut" to rss(item("Biber bauen Dämme", "https://a.de/9", "Mon, 11 Jan 2027 05:00:00 GMT"), item("Otter sind zurück", "https://a.de/8", "Mon, 11 Jan 2027 05:00:00 GMT")))
        val later = repository(s, at = start + Duration.ofDays(20))
        later.refresh()
        assertEquals(listOf("Otter sind zurück"), later.shown(Section.GOOD_NEWS).map { it.title })
        later.takeBackRejection("https://a.de/1")
        assertEquals(2, later.shown(Section.GOOD_NEWS).size)
    }

    @Test fun `Gesehenes bleibt bis zum nächsten Abruf stehen und macht dann Ungesehenem Platz`() = runBlocking {
        val old = "Thu, 17 Dec 2026 05:00:00 GMT"
        serve("/gut" to rss(*"Biber Wale Otter Luchse Störche Lachse".split(' ').mapIndexed { i, w -> item("$w kehren zurück", "https://a.de/$i", old) }.toTypedArray()))
        val s = source("gut", Section.GOOD_NEWS)
        val repo = repository(s)
        repo.refresh()
        repo.markSeen(listOf("https://a.de/0"))
        assertEquals(6, repo.shown(Section.GOOD_NEWS).size)
        val later = repository(s, at = start + Duration.ofHours(8))
        later.refresh()
        assertEquals(5, later.shown(Section.GOOD_NEWS).size)
        assertTrue(later.shown(Section.GOOD_NEWS).none { it.title.startsWith("Biber") })
    }

    @Test fun `Stimmen in Tiefgang lassen sich stummschalten und bevorzugen`() = runBlocking {
        fun by(title: String, link: String, author: String) = "<item><title>$title</title><link>$link</link><author>$author</author><pubDate>$today</pubDate></item>"
        serve("/a" to rss(by("Zinsen und Schulden", "https://a.de/1", "Anna Beispiel"), by("Rente im Umbau", "https://a.de/2", "Ben Muster")), "/b" to rss(by("Kohle vor dem Ende", "https://b.de/1", "Cem Probe")))
        val repo = repository(source("a", Section.TIEFGANG), source("b", Section.TIEFGANG))
        repo.refresh()
        repo.chooseVoice(Voice.ofAuthor("Ben Muster"), muted = false)
        assertEquals("Rente im Umbau", repo.shown(Section.TIEFGANG).first().title)
        repo.chooseVoice(Voice.ofAuthor("Anna Beispiel"), muted = true)
        repo.chooseVoice(Voice.ofSource("b"), muted = true)
        assertEquals(listOf("Rente im Umbau"), repo.shown(Section.TIEFGANG).map { it.title })
        repo.chooseVoice(Voice.ofSource("b"), null)
        assertEquals(2, repo.shown(Section.TIEFGANG).size)
    }

    @Test fun `eigene Quelle wird aus einem Feed vorgeschlagen, abgerufen und samt Meldungen entfernt`() = runBlocking {
        val repo = repository(source("a", Section.TIEFGANG))
        val own = de.morgennews.data.OwnSource(server.url("/blog").toString(), "Mein Blog", "de", Lean.MITTE.id, Section.TIEFGANG.id, false)
        serve("/blog" to rss(item("Eigener Beitrag", "https://blog.de/1", today)), "/a" to rss(item("Anderer Beitrag über Steuern", "https://a.de/1", today)))
        repo.addSource(own)
        repo.refresh()
        assertEquals(setOf("Mein Blog", "a"), repo.shown(Section.TIEFGANG).map { it.sourceName }.toSet())
        repo.removeSource(own.url)
        assertEquals(listOf("a"), repo.shown(Section.TIEFGANG).map { it.sourceName })
        assertEquals(1, repo.sources.first().size)
    }

    private fun repository(selection: Flow<Selection>, vararg sources: Source, at: Instant = start) =
        NewsRepository(db.dao(), FeedClient(retries = listOf(10, 10)), sources.toList(), Clock.fixed(at, ZoneOffset.UTC), ::testFilter, selection)

    @Test fun `ausgeschaltete Quellen werden nicht abgerufen, ihre Meldungen verschwinden, Gemerktes bleibt`() = runBlocking {
        val a = source("a", Section.WIRTSCHAFT)
        val b = source("b", Section.WIRTSCHAFT)
        val asked = java.util.Collections.synchronizedList(mutableListOf<String>())
        server.dispatcher = object : mockwebserver3.Dispatcher() {
            override fun dispatch(request: mockwebserver3.RecordedRequest): MockResponse {
                asked += request.url.encodedPath
                return ok(if (request.url.encodedPath == "/a") rss(item("Zinsen steigen", "https://a.de/1", today), item("Gemeinsame Meldung", "https://a.de/2", today)) else rss(item("Börse fällt", "https://b.de/1", today), item("Gemeinsame Meldung", "https://a.de/2", today)))
            }
        }
        val selection = MutableStateFlow(Selection(disabled = setOf(b.url)))
        val repo = repository(selection, a, b)
        assertEquals(1, repo.refresh().succeeded)
        assertEquals(listOf("/a"), asked.toList())
        repo.setSaved("https://a.de/1", true)
        // Die gemeinsame Meldung gehört bisher a. Nach dem Ausschalten von a übernimmt sie b.
        selection.value = Selection(disabled = setOf(a.url))
        assertTrue(repo.shown(Section.WIRTSCHAFT).isEmpty())
        repo.refresh()
        assertEquals(setOf("Börse fällt", "Gemeinsame Meldung"), repo.shown(Section.WIRTSCHAFT).map { it.title }.toSet())
        assertEquals(listOf("Zinsen steigen"), repo.saved.first().map { it.title })
        selection.value = Selection()
        assertEquals(3, repo.shown(Section.WIRTSCHAFT).size)
    }

    @Test fun `eine geänderte Ausrichtung gilt für die Auswahl`() = runBlocking {
        server.enqueue(ok(rss(item("Zinsen steigen", "https://a.de/1", today))))
        val a = source("a", Section.WIRTSCHAFT)
        val repo = repository(flowOf(Selection(leans = mapOf(a.url to Lean.LINKS))), a)
        repo.refresh()
        assertEquals(Lean.LINKS, repo.edition().first().edition.sections.getValue(Section.WIRTSCHAFT).single().lead.lean)
    }

    @Test fun `Mehr davon wirkt erst nach dem nächsten Abruf und überdauert die Meldung`() = runBlocking {
        serve("/a" to rss(item("Zinsen steigen", "https://a.de/1", today)))
        val a = source("a", Section.WIRTSCHAFT)
        val repo = repository(a)
        repo.refresh()
        val article = repo.shown(Section.WIRTSCHAFT).single()
        repo.vote(article, Section.WIRTSCHAFT, true)
        suspend fun NewsRepository.why() = edition().first().edition.sections.getValue(Section.WIRTSCHAFT).single().why()
        assertTrue("mehr" !in repo.why())
        val later = repository(a, at = start + Duration.ofHours(1))
        later.refresh()
        assertTrue(later.why(), "du willst mehr von a" in later.why())
        later.forgetVotes()
        assertTrue("mehr" !in later.why())
    }

    @Test fun `unbrauchbare Adressen werden verständlich abgelehnt`() = runBlocking {
        val result = repository().findFeed("kein Feed") as FoundFeed.Failed
        assertTrue(result.reason.startsWith("Das ist keine Internetadresse"))
    }

    /** Nur mit LIVE=1: sucht Feeds im echten Internet. */
    @Test fun `findet Feeds echter Seiten`() = runBlocking {
        org.junit.Assume.assumeTrue(System.getenv("LIVE") == "1")
        for (address in listOf("netzpolitik.org", "https://www.volksverpetzer.de", "https://www.youtube.com/@mailab", "https://www.youtube.com/channel/UCv1WDP5EiipMQ__C4Cg6aow", "example.org"))
            println("$address -> " + when (val r = repository().findFeed(address)) { is FoundFeed.Found -> "${r.source} ${r.newest}"; is FoundFeed.Failed -> r.reason })
    }

    @Test fun `ein Logo an jedem Beitrag gilt nicht als Bild`() = runBlocking {
        fun pictured(title: String, link: String, image: String) = "<item><title>$title</title><link>$link</link><enclosure url=\"$image\" type=\"image/jpeg\"/><pubDate>$today</pubDate></item>"
        serve("/a" to rss(
            pictured("Zinsen steigen", "https://a.de/1", "https://a.de/logo.jpg"), pictured("Moore trocknen", "https://a.de/2", "https://a.de/logo.jpg"),
            pictured("Rente bleibt", "https://a.de/3", "https://a.de/logo.jpg"), pictured("Wölfe wandern", "https://a.de/4", "https://a.de/wolf.jpg"),
        ))
        val repo = repository(source("a", Section.TIEFGANG))
        repo.refresh()
        assertEquals(listOf("https://a.de/wolf.jpg"), repo.edition().first().articles.values.mapNotNull { it.imageUrl })
    }

    @Test fun `das Alter der Ausgabe steht in Worten da`() {
        fun age(d: Duration) = de.morgennews.ui.Formats.age(start.toEpochMilli(), start + d)
        assertEquals(listOf("1 Minute", "59 Minuten", "1 Stunde", "47 Stunden", "3 Tage"), listOf(Duration.ZERO, Duration.ofMinutes(59), Duration.ofMinutes(61), Duration.ofHours(47), Duration.ofHours(80)).map(::age))
    }

    @Test fun `ein kurz überlasteter Server wird noch einmal gefragt`() = runBlocking {
        var calls = 0
        server.dispatcher = object : mockwebserver3.Dispatcher() {
            override fun dispatch(request: mockwebserver3.RecordedRequest) = if (++calls < 3) MockResponse(code = 503) else ok(rss(item("Da", "https://a.de/1", today)))
        }
        assertEquals(RefreshSummary(1, 0), repository(source("a", Section.NBA)).refresh())
        assertEquals(3, calls)
    }
}
