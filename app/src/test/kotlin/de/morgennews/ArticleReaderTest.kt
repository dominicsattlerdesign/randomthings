package de.morgennews

import android.content.Context
import android.location.Location
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import de.morgennews.core.NbaBoard
import de.morgennews.core.Section
import de.morgennews.data.Article
import de.morgennews.data.ArticleReader
import de.morgennews.data.ArticleSection
import de.morgennews.data.FeedClient
import de.morgennews.data.NewsDatabase
import de.morgennews.data.NewsRepository
import de.morgennews.data.ReaderState
import de.morgennews.data.Selection
import de.morgennews.core.RankingSettings
import de.morgennews.translation.ArticleTranslator
import de.morgennews.translation.PackState
import de.morgennews.weather.WeatherProblem
import de.morgennews.weather.WeatherStation
import java.time.Clock
import java.time.Duration
import java.time.Instant
import java.time.ZoneOffset
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import mockwebserver3.Dispatcher
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import mockwebserver3.RecordedRequest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/** Alles, was die App neben den Feeds lädt: ganze Artikel, NBA-Stand und Wetter. */
@RunWith(RobolectricTestRunner::class)
class ArticleReaderTest {
    private val server = MockWebServer()
    private val start = Instant.parse("2026-12-23T12:00:00Z")
    private lateinit var db: NewsDatabase
    private val pack = FakeLanguagePack()
    private val answers = HashMap<String, MockResponse>()

    @Before fun setUp() {
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest) = answers.entries.firstOrNull { it.key in request.target }?.value ?: MockResponse(code = 404)
        }
        server.start()
        db = Room.inMemoryDatabaseBuilder(ApplicationProvider.getApplicationContext<Context>(), NewsDatabase::class.java).build()
    }

    @After fun tearDown() { db.close(); server.close() }

    private fun clock(later: Duration = Duration.ZERO) = Clock.fixed(start + later, ZoneOffset.UTC)
    private val translator by lazy { ArticleTranslator(db.dao(), pack, setOf("en")) }
    private fun reader(later: Duration = Duration.ZERO) = ArticleReader(db.dao(), FeedClient(retries = emptyList()), translator, clock(later))
    private fun article(language: String) = Article("1", server.url("/artikel").toString(), "A title", null, null, null, null, "Quelle", "https://q", language, null, 1000)
    private val english = (1..5).map { "This is paragraph number $it, and it tells the readers what the people in the city have done with the old bridge this year." }
    private val german = (1..5).map { "Das ist der Absatz Nummer $it, und er erzählt den Lesern, was die Leute in der Stadt mit der alten Brücke gemacht haben." }
    private fun page(paragraphs: List<String>) { answers["/artikel"] = MockResponse(body = "<article>${paragraphs.joinToString("") { "<p>$it</p>" }}</article>") }

    @Test fun `ein deutscher Artikel steht sofort ganz da`() = runBlocking {
        page(german)
        val shown = reader().read(article("de")).toList().last() as ReaderState.Shown
        assertEquals(german, shown.text.blocks.map { it.text })
        assertTrue(shown.complete && shown.german == null)
        assertTrue(pack.requested.isEmpty())
    }

    @Test fun `ein englischer Artikel wird Absatz für Absatz übersetzt und gespeichert`() = runBlocking {
        page(english)
        db.dao().store(listOf(article("en")), listOf(ArticleSection("1", Section.KI.id)))
        pack.state.value = PackState.Ready
        val steps = reader().read(article("en")).toList().filterIsInstance<ReaderState.Shown>()
        assertEquals((0..5).toList(), steps.map { it.german!!.size })
        assertEquals("[${english[0]}]", steps.last().german!!.first().text)
        val calls = pack.requested.size
        // Danach auch ohne Netz und ohne neue Übersetzung.
        server.close()
        val again = reader(Duration.ofHours(5)).read(article("en")).toList().last() as ReaderState.Shown
        assertEquals(steps.last().german, again.german)
        assertEquals(calls, pack.requested.size)
    }

    @Test fun `wartet auf das Sprachpaket und macht nach einem Ausfall weiter`() = runBlocking {
        page(english)
        val found = async { reader().read(article("en")).first { it is ReaderState.Shown && it.complete } }
        withTimeout(10_000) { while (server.requestCount == 0) kotlinx.coroutines.delay(20) }
        assertTrue(pack.requested.isEmpty())
        var calls = 0
        pack.translation = { if (++calls == 3) { pack.state.value = PackState.Failed("Test"); throw de.morgennews.translation.TranslatorUnavailable(java.io.IOException("Test")) } else "[$it]" }
        pack.state.value = PackState.Ready
        withTimeout(10_000) { pack.state.first { it is PackState.Failed } }
        pack.state.value = PackState.Ready
        assertEquals(5, (withTimeout(10_000) { found.await() } as ReaderState.Shown).german!!.size)
    }

    @Test fun `verliert die Übersetzung eine Zahl, bleibt der Satz im Original`() = runBlocking {
        page(english.map { it.replace("3,", "1907,") })
        pack.state.value = PackState.Ready
        pack.translation = { it.replace("1907", "später") }
        val shown = reader().read(article("en")).toList().last() as ReaderState.Shown
        assertEquals(english[2].replace("3,", "1907,"), shown.german!![2].text)
    }

    @Test fun `aus 10th darf Zehnter werden`() = runBlocking {
        page(english.map { it.replace("number 3,", "of the 10th,") })
        pack.state.value = PackState.Ready
        pack.translation = { it.replace("10th", "Zehnten") }
        assertTrue("Zehnten" in (reader().read(article("en")).toList().last() as ReaderState.Shown).german!![2].text)
    }

    @Test fun `der Hintergrund lässt dem Lesen den Vortritt`() = runBlocking {
        page(english)
        val gate = CompletableDeferred<Unit>()
        pack.state.value = PackState.Ready
        pack.translation = { if ("number 1," in it) gate.await(); "[$it]" }
        db.dao().store(listOf(article("en").copy(id = "2", link = "https://a.de/2", title = "Another headline for the background")), listOf(ArticleSection("2", Section.KI.id)))
        val reading = async { reader().read(article("en")).toList() }
        withTimeout(10_000) { while (pack.requested.isEmpty()) kotlinx.coroutines.delay(20) }
        val background = async { translator.translatePending() }
        kotlinx.coroutines.delay(300)
        assertTrue(pack.requested.none { "background" in it } && !pack.released)
        gate.complete(Unit)
        reading.await(); background.await()
        assertTrue(pack.requested.indexOfFirst { "background" in it } > pack.requested.indexOfLast { "number 5" in it })
        assertTrue(pack.released)
    }

    @Test fun `eine gesperrte oder leere Seite nennt den Grund`() = runBlocking {
        answers["/artikel"] = MockResponse(code = 403)
        assertTrue((reader().read(article("de")).toList().last() as ReaderState.Failed).reason.contains("403"))
        answers["/artikel"] = MockResponse(body = "<p>Leer</p>")
        assertTrue((reader().read(article("de")).toList().last() as ReaderState.Failed).reason.contains("Quelle"))
    }

    private fun repository(later: Duration = Duration.ZERO, selection: Selection = Selection()) =
        NewsRepository(db.dao(), FeedClient(retries = emptyList()), emptyList(), clock(later), selection = flowOf(selection), nbaService = server.url("/").toString().trimEnd('/'))

    private fun game(date: String, home: Int) = MockResponse(body = """{"events":[{"date":"$date","competitions":[{"status":{"type":{"state":"post","completed":true,"detail":"Final"}},"competitors":[
        {"homeAway":"home","score":"$home","team":{"name":"Lakers"}},{"homeAway":"away","score":"100","team":{"name":"Suns"}}]}]}]}""")

    @Test fun `der Abruf holt den NBA-Stand und behält ihn, wenn der Dienst ausfällt`() = runBlocking {
        assertNull(repository().nba.first())
        answers["scoreboard"] = game("2026-12-22T03:30Z", 110)
        repository().refresh()
        assertEquals("110:100", repository().nba.first()!!.lastLakersGame!!.result!!.points)
        answers["scoreboard"] = MockResponse(code = 500)
        repository(Duration.ofHours(1)).refresh()
        assertNotNull(repository().nba.first()!!.lastLakersGame)
        answers["scoreboard"] = MockResponse(body = """{"events":[]}""")
        repository(Duration.ofDays(9)).refresh()
        assertEquals(1, repository().nba.first()!!.latestDay.size)
    }

    @Test fun `ist die Sparte NBA ausgeblendet, wird nichts abgerufen`() = runBlocking {
        repository(selection = Selection(RankingSettings(hidden = setOf(Section.NBA)))).refresh()
        assertEquals(0, server.requestCount)
        assertEquals("https://site.api.espn.com", NbaBoard.SERVICE)
    }

    private fun station(later: Duration = Duration.ZERO, here: Location? = Location("test").apply { latitude = 47.376887; longitude = 8.541694 }) =
        WeatherStation(ApplicationProvider.getApplicationContext(), db.dao(), FeedClient(retries = emptyList()), clock(later), server.url("/").toString().trimEnd('/')) { here }

    @Test fun `Wetter gilt nur am selben Tag, und der genaue Ort verlässt das Gerät nicht`() = runBlocking {
        answers["forecast"] = MockResponse(body = """{"current":{"temperature_2m":3.2,"weather_code":0},"daily":{"time":["2026-12-23"],"weather_code":[0],"temperature_2m_max":[5],"temperature_2m_min":[1],"precipitation_probability_max":[0]}}""")
        assertNull(station().refresh())
        val request = server.takeRequest().target
        assertTrue(request, "latitude=47.4&longitude=8.5&" in request)
        assertEquals(3, station().report.first()!!.day.now)
        assertNull(station(Duration.ofMinutes(10)).refresh())
        assertEquals("Ein frischer Stand wird nicht neu geholt", 1, server.requestCount)
        assertNull("Morgen gilt er nicht mehr", station(Duration.ofDays(1)).report.first())
        station().forget()
        assertNull(station().report.first())
    }

    @Test fun `ohne Ort oder Netz nennt das Wetter den Grund`() = runBlocking {
        assertEquals(WeatherProblem.NO_LOCATION, station(here = null).refresh())
        assertEquals(WeatherProblem.NO_CONNECTION, station().refresh())
    }
}
