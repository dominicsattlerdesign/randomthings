package de.morgennews

import android.content.Context
import android.graphics.Bitmap
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeLeft
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import de.morgennews.core.GoodNewsFilter
import de.morgennews.core.GoodTopic
import de.morgennews.core.GoodVerdict
import de.morgennews.core.Section
import de.morgennews.core.Spoilers
import de.morgennews.data.Article
import de.morgennews.data.ArticleSection
import de.morgennews.data.FeedClient
import de.morgennews.data.NewsDatabase
import de.morgennews.data.NewsRepository
import de.morgennews.translation.ArticleTranslator
import de.morgennews.translation.PackState
import de.morgennews.ui.MorgenNewsRoot
import de.morgennews.ui.MorgenNewsTheme
import de.morgennews.ui.NewsViewModel
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.hasScrollToNodeAction
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Density
import android.content.res.Configuration
import androidx.room.RoomDatabase
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import de.morgennews.data.Settings
import de.morgennews.data.FontSize
import de.morgennews.data.Look
import de.morgennews.data.PictureMode
import de.morgennews.core.FocusStrength
import de.morgennews.core.FocusTopic
import de.morgennews.core.Keyword
import de.morgennews.core.Lean
import de.morgennews.core.SourceCatalog
import androidx.compose.ui.test.performTextInput
import java.io.File
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "de-w400dp-h850dp-xhdpi")
class NavigationTest {
    @get:Rule val compose = createAndroidComposeRule<androidx.activity.ComponentActivity>()
    private lateinit var db: NewsDatabase
    private val settings = Settings(PreferenceDataStoreFactory.create { File.createTempFile("einstellungen", ".preferences_pb").apply { delete() } })
    private val pack = FakeLanguagePack()
    private lateinit var repository: NewsRepository
    private lateinit var testRepository: NewsRepository

    @Before fun setUp() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        // LIVE=1 hebt die geladene Ausgabe auf, damit SHOTS=1 daraus ohne neuen Abruf Bildschirmfotos machen kann.
        db = if (live || shots) Room.databaseBuilder(context, NewsDatabase::class.java, (if (live) liveFile.apply { delete() } else liveFile.copyTo(File.createTempFile("ausgabe", ".db"), overwrite = true)).absolutePath).setJournalMode(RoomDatabase.JournalMode.TRUNCATE).build()
            else Room.inMemoryDatabaseBuilder(context, NewsDatabase::class.java).build()
        runBlocking { settings.setWelcomed() }
        repository = NewsRepository(db.dao(), FeedClient(), selection = settings.selection)
        // Die Testmeldungen heißen nur „Meldung …“, das ließe der echte Filter nicht durch.
        testRepository = NewsRepository(db.dao(), FeedClient(), selection = settings.selection, goodNewsFilter = { GoodNewsFilter { c -> GoodVerdict(if ("Wal" in c.title) GoodTopic.NATUR else GoodTopic.MENSCHEN, 1.0, "") } })
    }

    private val live = System.getenv("LIVE") == "1"
    private val shots = System.getenv("SHOTS") == "1"
    private val liveFile = File("build/ausgabe.db")

    @After fun tearDown() = db.close()

    private fun show(repository: NewsRepository = testRepository) = compose.setContent { MorgenNewsTheme { MorgenNewsRoot(NewsViewModel(repository, ArticleTranslator(db.dao(), pack, setOf("en")), settings)) } }

    private val isTab = SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Tab)
    /** Die senkrechte Liste der gerade sichtbaren Seite. */
    private val page = hasScrollToNodeAction() and SemanticsMatcher.keyIsDefined(SemanticsProperties.VerticalScrollAxisRange)
    private fun tab(section: Section) = compose.onNode(hasText(section.title) and isTab)

    private fun seed() = runBlocking {
        val sections = Section.entries - Section.HEUTE
        db.dao().store(
            sections.map { Article(it.id, "https://a.de/${it.id}", "Meldung ${it.id}", null, null, null, null, "Quelle", "https://a.de", "de", null, System.currentTimeMillis()) },
            sections.map { ArticleSection(it.id, it.id) },
        )
    }

    /** Öffnet bei der ersten Meldung „Weitere Aktionen“ und wählt einen Eintrag. */
    private fun menu(entry: String) {
        compose.onAllNodes(hasContentDescription("Weitere Aktionen"))[0].performScrollTo().performClick()
        waitFor(entry)
        compose.onNodeWithText(entry).performClick()
    }

    /** Öffnet eine Seite der Einstellungen. */
    private fun settings(page: String) {
        compose.onNode(hasText("Einstellungen") and hasClickAction()).performClick()
        waitFor(page)
        compose.onNodeWithText(page).performScrollTo().performClick()
        waitForDescription("Zurück")
    }

    private fun waitForDescription(text: String) = compose.waitUntil(10_000) { compose.onAllNodes(hasContentDescription(text)).fetchSemanticsNodes().isNotEmpty() }
    private fun <T> stored(flow: kotlinx.coroutines.flow.Flow<T>, condition: (T) -> Boolean) = compose.waitUntil(10_000) { compose.waitForIdle(); condition(runBlocking { flow.first() }) }
    private fun news() = compose.onNodeWithText("Nachrichten").performClick()

    private fun waitFor(text: String) = compose.waitUntil(10_000) { compose.onAllNodes(hasText(text)).fetchSemanticsNodes().isNotEmpty() }

    @Test fun `Begrüßung erklärt die Erlaubnisse, die Einstellungen zeigen den Morgen`() {
        val fresh = Settings(PreferenceDataStoreFactory.create { File.createTempFile("neu", ".preferences_pb").apply { delete() } })
        seed()
        compose.setContent { MorgenNewsTheme { MorgenNewsRoot(NewsViewModel(testRepository, ArticleTranslator(db.dao(), pack, setOf("en")), fresh)) } }
        waitFor("2. Nachts arbeiten")
        shot("begruessung")
        compose.onNodeWithText("Weiter zu den Nachrichten").performScrollTo().performClick()
        waitFor("Einstellungen")
        runBlocking { fresh.addDelivery(1_798_003_800_000, 1_798_003_802_000) }
        settings("Am Morgen")
        waitFor("Montag bis Freitag")
        shot("morgen")
        compose.onNodeWithText("Nur Good News am Morgen").performClick()
        compose.onNodeWithText("Samstag und Sonntag").performClick()
        waitFor("Übernehmen")
        shot("uhrzeit")
        compose.onNodeWithText("Übernehmen").performClick()
        compose.waitUntil(5_000) { compose.waitForIdle(); runBlocking { fresh.morning.first() }.onlyGoodNews }
    }

    @Test fun `die Benachrichtigung öffnet ihre Sparte auch aus den Einstellungen heraus`() {
        seed()
        val model = NewsViewModel(testRepository, ArticleTranslator(db.dao(), pack, setOf("en")), settings)
        compose.setContent { MorgenNewsTheme { MorgenNewsRoot(model) } }
        waitFor("Einstellungen")
        settings("Am Morgen")
        waitFor("Benachrichtigung")
        model.open(Section.GOOD_NEWS)
        waitFor("Meldung ${Section.GOOD_NEWS.id}")
        tab(Section.GOOD_NEWS).assertIsSelected()
    }

    private val body = (1..14).map { "Paragraph number $it tells the readers what the people in the city have done with the old bridge over the river this year." }
    private val context get() = ApplicationProvider.getApplicationContext<Context>()

    private fun lesen(work: (NewsViewModel) -> Unit) = mockwebserver3.MockWebServer().use { server ->
        server.start()
        server.dispatcher = object : mockwebserver3.Dispatcher() {
            override fun dispatch(request: mockwebserver3.RecordedRequest) =
                if ("/gut" in request.target) mockwebserver3.MockResponse(body = "<article>${body.joinToString("") { "<p>$it</p>" }}</article>") else mockwebserver3.MockResponse(code = 403)
        }
        fun article(path: String, title: String, section: Section) = Article(path, server.url("/$path").toString(), title, null, null, null, null, "Quelle", "https://a.de", "en", null, System.currentTimeMillis()) to ArticleSection(path, section.id)
        val rows = listOf(article("gut", "A bridge for the city", Section.KI), article("zu", "A closed page for the city", Section.WIRTSCHAFT))
        runBlocking { db.dao().store(rows.map { it.first }, rows.map { it.second }) }
        val client = FeedClient(retries = emptyList())
        val translator = ArticleTranslator(db.dao(), pack, setOf("en"))
        val model = NewsViewModel(testRepository, translator, settings, null, de.morgennews.data.ArticleReader(db.dao(), client, translator))
        runBlocking { translator.translatePending() }
        compose.setContent { MorgenNewsTheme { MorgenNewsRoot(model) } }
        work(model)
    }

    @Test fun `ein Artikel öffnet sich übersetzt in der App, zum Original geht es erst am Ende`() = lesen {
        tab(Section.KI).performScrollTo().performClick()
        waitFor("[A bridge for the city]")
        compose.onNodeWithText("[A bridge for the city]").performClick()
        waitFor("[${body[0]}]")
        assertEquals(null, started())
        compose.waitUntil(10_000) { compose.waitForIdle(); compose.onAllNodes(page).fetchSemanticsNodes().size == 1 }
        // Beim Öffnen ist der Knopf weder zu sehen noch angedeutet.
        compose.onNodeWithText("Zum Originalartikel").assertDoesNotExist()
        shot("artikel")
        compose.onNode(page).performScrollToNode(hasText("Zum Originalartikel"))
        shot("artikel-ende")
        compose.onNodeWithText("Originaltext zeigen").performClick()
        compose.onNode(page).performScrollToNode(hasText(body[0]))
        compose.onNode(page).performScrollToNode(hasText("Zum Originalartikel"))
        compose.onNodeWithText("Zum Originalartikel").performClick()
        assertTrue(started()!!.endsWith("/gut"))
        compose.onNodeWithContentDescription("Merken").performClick()
        waitForDescription("Nicht mehr merken")
        // Die Zurück-Taste führt zur Liste, nicht zur Startseite.
        compose.runOnUiThread { compose.activity.onBackPressedDispatcher.onBackPressed() }
        waitFor(Section.KI.title)
        tab(Section.KI).assertIsSelected()
    }

    @Test fun `aus dem Widget geht es direkt zum Artikel, eine gesperrte Seite nennt den Grund und den Weg zum Original`() = lesen { model ->
        model.openLink(runBlocking { db.dao().readable().first() }.first { it.article.id == "zu" }.article.link)
        waitFor("Zum Originalartikel")
        compose.onNodeWithText("403", substring = true).assertIsDisplayed()
        compose.onNodeWithText("Noch einmal versuchen").assertIsDisplayed()
        shot("artikel-fehler")
    }

    @Test fun `NBA zeigt Ergebnisse und Tabelle, verdeckt sie aber auf Wunsch`() {
        seed()
        fun row(rank: Int, team: String) = de.morgennews.core.NbaRow(rank, team, 24 - rank, 5 + rank, if (rank == 1) "–" else "$rank,5", "2 S")
        fun game(home: String, away: String, h: Int, a: Int, state: de.morgennews.core.GameState = de.morgennews.core.GameState.FINAL) = de.morgennews.core.NbaGame(System.currentTimeMillis() - 12 * 3_600_000L, home, away, h, a, state)
        val west = listOf("Thunder", "Lakers", "Nuggets", "Rockets", "Spurs", "Timberwolves", "Warriors", "Suns", "Clippers", "Mavericks", "Trail Blazers", "Grizzlies", "Kings", "Jazz", "Pelicans")
        val board = de.morgennews.core.NbaBoard(
            listOf(game("Knicks", "Bulls", 120, 118).copy(overtime = true), game("Lakers", "Trail Blazers", 112, 104), game("Suns", "Jazz", 61, 58, de.morgennews.core.GameState.LIVE)),
            west.mapIndexed { i, team -> row(i + 1, team) }, listOf(row(1, "Celtics")),
        )
        runBlocking { db.dao().put(de.morgennews.data.Snapshot("nba", board.encode(), 1)) }
        show()
        compose.waitUntil(10_000) { compose.waitForIdle(); runCatching { compose.onNode(page).performScrollToNode(hasText("Lakers gewinnen 112:104")) }.isSuccess }
        shot("nba-startseite")
        tab(Section.NBA).performScrollTo().performClick()
        waitForDescription("Lakers gegen Trail Blazers, 112 : 104")
        shot("nba-spiele")
        compose.onNodeWithText("Tabelle").performClick()
        waitFor("Thunder")
        shot("nba-tabelle")
        compose.onNodeWithText("Osten").performClick()
        waitFor("Celtics")
        runBlocking { settings.setHideResults(true) }
        waitFor("Die Tabelle ist verdeckt, weil sie Ergebnisse verrät.")
        compose.onNodeWithText("Celtics").assertDoesNotExist()
        compose.onNodeWithText("Spiele").performClick()
        waitForDescription("Lakers gegen Trail Blazers, – : –")
        compose.onNodeWithText("Ergebnisse zeigen").performClick()
        waitForDescription("Lakers gegen Trail Blazers, 112 : 104")
    }

    @Test fun `die NBA-Tabelle ist auch ohne Meldungen da`() {
        runBlocking { db.dao().put(de.morgennews.data.Snapshot("nba", de.morgennews.core.NbaBoard(west = listOf(de.morgennews.core.NbaRow(1, "Lakers", 20, 8, "–", "2 S"))).encode(), 1)) }
        show()
        tab(Section.NBA).performScrollTo().performClick()
        waitFor("Hier ist noch nichts")
        compose.onNodeWithText("Tabelle").performClick()
        waitFor("Lakers")
    }

    @Test fun `das Wetter fragt erst, zeigt dann nur heute und lässt sich ausblenden`() {
        seed()
        val station = de.morgennews.weather.WeatherStation(context, db.dao(), FeedClient(retries = emptyList())) { null }
        val model = NewsViewModel(testRepository, ArticleTranslator(db.dao(), pack, setOf("en")), settings, null, null, station)
        compose.setContent { MorgenNewsTheme { MorgenNewsRoot(model) } }
        waitFor("Standort erlauben")
        shot("wetter-frage")
        runBlocking { settings.setWeather(true) }
        waitFor("Die App darf deinen Standort nicht abfragen.")
        org.robolectric.Shadows.shadowOf(compose.activity.application).grantPermissions(android.Manifest.permission.ACCESS_COARSE_LOCATION)
        val day = de.morgennews.core.DayWeather(java.time.LocalDate.now(), 3, 61, -1, 5, 70, (0..23).map { de.morgennews.core.WeatherHour(it, it / 4, 40, if (it < 12) 3 else 61) })
        runBlocking { db.dao().put(de.morgennews.data.Snapshot("wetter", day.encode(), System.currentTimeMillis())) }
        model.refreshWeather()
        waitFor("Heute -1° bis 5° · Regen noch 40 %")
        shot("wetter")
        compose.onNode(hasText("Einstellungen") and hasClickAction()).performClick()
        waitFor("Wetter auf der Startseite")
        shot("wetter-einstellung")
        compose.onNodeWithText("Wetter auf der Startseite").performScrollTo().performClick()
        stored(db.dao().snapshot("wetter")) { it == null }
        news()
        compose.waitForIdle()
        compose.onNodeWithText("Heute -1° bis 5° · Regen noch 40 %").assertDoesNotExist()
    }

    @Test fun `jede Sparte ist durch Antippen erreichbar`() {
        seed(); show()
        for (section in Section.entries - Section.HEUTE) {
            tab(section).performScrollTo().performClick()
            compose.waitForIdle()
            tab(section).assertIsSelected()
            waitFor("Meldung ${section.id}")
        }
    }

    @Test fun `jede Sparte ist durch Wischen erreichbar`() {
        seed(); show()
        for (section in Section.entries.drop(1)) {
            compose.onRoot().performTouchInput { swipeLeft(startX = right * 0.9f, endX = right * 0.1f) }
            compose.waitForIdle()
            tab(section).assertIsSelected()
        }
    }

    @Test fun `übersetzte Meldungen sind gekennzeichnet und zeigen auf Wunsch das Original`() {
        runBlocking {
            db.dao().store(
                listOf(Article("1", "https://a.de/1", "Lakers win", null, null, null, null, "ESPN", "https://a.de", "en", null, System.currentTimeMillis())),
                listOf(ArticleSection("1", Section.NBA.id)),
            )
            db.dao().setTranslation("1", "Lakers win", null, "Lakers gewinnen", null)
        }
        show()
        waitFor("Lakers gewinnen")
        menu("Original zeigen")
        waitFor("Lakers win")
        menu("Übersetzung zeigen")
        waitFor("Lakers gewinnen")
    }

    @Test fun `Einspruch entfernt eine Good News sofort und lässt sich zurücknehmen, die Themenfilter wirken`() {
        runBlocking {
            val now = System.currentTimeMillis()
            db.dao().store(
                listOf("Wale kehren zurück", "Schule eröffnet").mapIndexed { i, t -> Article("$i", "https://a.de/$i", t, null, null, null, null, "Quelle", "https://a.de", "de", null, now) },
                listOf("0", "1").map { ArticleSection(it, Section.GOOD_NEWS.id) },
            )
        }
        show()
        tab(Section.GOOD_NEWS).performClick()
        waitFor("Schule eröffnet")
        fun gone(text: String) = compose.waitUntil(10_000) { compose.onAllNodes(hasText(text)).fetchSemanticsNodes().isEmpty() }
        compose.onNodeWithText("Schule eröffnet").performScrollTo()
        val wales = compose.onAllNodes(hasText("Das ist keine Good News"))
        wales[0].performScrollTo().performClick()
        waitFor("Rückgängig")
        compose.waitUntil(10_000) { compose.onAllNodes(hasText("Das ist keine Good News")).fetchSemanticsNodes().size == 1 }
        compose.onNodeWithText("Rückgängig").performClick()
        waitFor("Wale kehren zurück"); waitFor("Schule eröffnet")
        gone("Rückgängig")
    }

    @Test fun `Tiefgang zeigt Art, Lesezeit und Autor, Stummschalten entfernt die Beiträge`() {
        runBlocking {
            db.dao().store(
                listOf(Article("1", "https://a.de/1", "Wer die Miete zahlt", null, null, null, "Anna Beispiel", "Testblatt", "https://a.de", "de", null, System.currentTimeMillis(), kind = "analyse", minutes = 12)),
                listOf(ArticleSection("1", Section.TIEFGANG.id)),
            )
        }
        show()
        tab(Section.TIEFGANG).performScrollTo().performClick()
        waitFor("Analyse · 12 Min. Lesezeit · Anna Beispiel")
        menu("Quelle und Haltung")
        waitFor("Folgen")
        compose.onAllNodes(hasText("Stummschalten"))[1].performClick()
        compose.onNodeWithText("Fertig").performClick()
        compose.waitUntil(10_000) { compose.onAllNodes(hasText("Wer die Miete zahlt")).fetchSemanticsNodes().isEmpty() }
        assertEquals(listOf("person:Anna Beispiel"), runBlocking { db.dao().voices().first() }.map { it.id })
    }

    private fun store(section: Section, vararg titles: String) = runBlocking {
        val start = System.currentTimeMillis()
        db.dao().store(
            titles.mapIndexed { i, t -> Article(t, "https://a.de/$i", t, null, null, null, null, "Quelle", "https://a.de", "de", null, start - i * 60_000) },
            titles.map { ArticleSection(it, section.id) },
        )
    }

    private fun gone(text: String) = compose.waitUntil(10_000) { compose.onAllNodes(hasText(text)).fetchSemanticsNodes().isEmpty() }

    @Test fun `Filter einer Sparte zeigen nur Passendes`() {
        store(Section.DEUTSCHLAND, "Bundestag beschließt Wahlrecht", "Heidelberg baut Straßenbahn")
        show()
        tab(Section.DEUTSCHLAND).performScrollTo().performClick()
        waitFor("Heidelberg baut Straßenbahn")
        compose.onNodeWithText("Bund").performClick()
        gone("Heidelberg baut Straßenbahn")
        waitFor("Bundestag beschließt Wahlrecht")
        compose.onNodeWithText("Alle").performClick()
        waitFor("Heidelberg baut Straßenbahn")
    }

    @Test fun `Alle anzeigen springt in die Sparte, die Zurück-Taste führt zur Startseite`() {
        store(Section.WIRTSCHAFT, "Zinsen steigen", "Börse schließt fester", "Ölpreis fällt", "Dollar gibt nach")
        show()
        waitFor("Das Wichtigste heute")
        compose.onNode(page).performScrollToNode(hasContentDescription("Alle anzeigen: Wirtschaft"))
        compose.onNodeWithContentDescription("Alle anzeigen: Wirtschaft").performClick()
        compose.waitForIdle()
        tab(Section.WIRTSCHAFT).assertIsSelected()
        compose.runOnUiThread { compose.activity.onBackPressedDispatcher.onBackPressed() }
        compose.waitForIdle()
        tab(Section.HEUTE).assertIsSelected()
    }

    @Test fun `ein Punkt zeigt Neues, verschwindet nach dem Besuch und stört nie in Only Good News`() {
        store(Section.KI, "Neues Sprachmodell")
        show()
        val dot = hasText(Section.KI.title) and isTab and hasContentDescription("neue Meldungen")
        fun dots(n: Int) = compose.waitUntil(10_000) { compose.onAllNodes(dot).fetchSemanticsNodes().size == n }
        dots(1)
        tab(Section.GOOD_NEWS).performClick(); dots(0)
        tab(Section.HEUTE).performClick(); dots(1)
        tab(Section.KI).performScrollTo().performClick()
        waitFor("Neues Sprachmodell")
        // Diese Bedingung fragt nicht die Oberfläche ab, deshalb muss sie den Hauptthread selbst weiterlaufen lassen.
        compose.waitUntil(10_000) { compose.waitForIdle(); runBlocking { settings.visited.first().getValue(Section.KI).isNotEmpty() } }
        tab(Section.HEUTE).performScrollTo().performClick(); dots(0)
        store(Section.KI, "Regeln für Chatbots"); dots(1)
    }

    @Test fun `jede Sparte merkt sich ihre Scrollposition`() {
        store(Section.USA, *"Abend Berg Chor Dach Ernte Feder Garten Hafen Insel Jubel Kabel Lampe".split(' ').map { "$it: $it-Bericht aus $it-Stadt" }.toTypedArray())
        show()
        tab(Section.USA).performScrollTo().performClick()
        waitFor("Abend: Abend-Bericht aus Abend-Stadt")
        val last = "Lampe: Lampe-Bericht aus Lampe-Stadt"
        compose.onNode(page).performScrollToNode(hasText(last))
        tab(Section.HEUTE).performScrollTo().performClick()
        compose.waitForIdle()
        tab(Section.USA).performScrollTo().performClick()
        compose.waitForIdle()
        compose.onNodeWithText(last).assertIsDisplayed()
    }

    /** Ein Spiel der letzten Nacht mit Zusammenfassung und Bericht. */
    private fun storeGame() = runBlocking {
        val end = System.currentTimeMillis() - 4 * 3_600_000L
        val day = java.time.Instant.ofEpochMilli(end).atZone(java.time.ZoneId.of("America/New_York")).format(java.time.format.DateTimeFormatter.ofPattern("MMMM d, yyyy", java.util.Locale.ENGLISH))
        fun article(id: String, title: String, titleDe: String, source: String, video: String? = null, teaser: String? = null, published: Long = end) =
            Article(id, "https://a.de/$id", title, teaser, null, null, null, source, "https://a.de", "en", video, published, titleDe = titleDe, teaserDe = teaser?.let { "Es endete 109-108." })
        db.dao().store(
            listOf(
                article("v", "PACERS at LAKERS | FULL GAME HIGHLIGHTS | $day", "Pacers bei den Lakers: Zusammenfassung", "NBA", "abc"),
                article("b", "Lakers defense saves the day in win over Pacers", "Abwehr der Lakers rettet den Sieg", "Silver Screen and Roll", teaser = "The Lakers gutted out a 109-108 win.", published = end + 3_600_000),
            ),
            listOf(ArticleSection("v", "nba"), ArticleSection("v", "videos"), ArticleSection("b", "nba")),
        )
    }

    private fun started() = org.robolectric.Shadows.shadowOf(compose.activity).nextStartedActivity?.dataString

    @Test fun `Bericht und Lakers-Karte führen zur Zusammenfassung und zur Suche`() {
        storeGame(); show()
        waitFor("Lakers gewinnen 109:108")
        compose.onNodeWithText("Pacers bei den Lakers").assertExists()
        compose.onAllNodes(hasText("Zusammenfassung ansehen"))[0].performScrollTo().performClick()
        assertEquals("https://a.de/v", started())
        tab(Section.NBA).performScrollTo().performClick()
        waitFor("Abwehr der Lakers rettet den Sieg")
        compose.onNode(page).performScrollToNode(hasText("Abwehr der Lakers rettet den Sieg"))
        compose.onAllNodes(hasText("Bei YouTube suchen"))[0].performScrollTo().performClick()
        assertTrue(started()!!.startsWith("https://www.youtube.com/results?search_query=Pacers%20Lakers%20highlights"))
    }

    @Test fun `Ergebnisse verbergen verdeckt alles, bis man es antippt`() {
        storeGame(); show()
        waitFor("Lakers gewinnen 109:108")
        settings("Schrift, Bilder, Ergebnisse")
        compose.onNodeWithText("Ergebnisse verbergen").performScrollTo().performClick()
        compose.waitUntil(10_000) { compose.waitForIdle(); runBlocking { settings.hideResults.first() } }
        compose.onNodeWithText("Nachrichten").performClick()
        waitFor("Ergebnis zeigen")
        fun hidden(text: String) = assertEquals(text, 0, compose.onAllNodes(hasText(text, substring = true)).fetchSemanticsNodes().size)
        hidden("109"); hidden("Sieg")
        compose.onNodeWithText("Ergebnis zeigen").performClick()
        waitFor("Lakers gewinnen 109:108")
        tab(Section.NBA).performScrollTo().performClick()
        waitFor("Meldung zu Lakers und Pacers")
        hidden("Abwehr der Lakers"); hidden("109")
        compose.onNode(page).performScrollToNode(hasText("Meldung zu Lakers und Pacers"))
        compose.onNodeWithText("Meldung zu Lakers und Pacers").performClick()
        waitFor("Abwehr der Lakers rettet den Sieg")
        assertEquals(null, started())
        tab(Section.VIDEOS).performScrollTo().performClick()
        waitFor("Bild ist verdeckt. Antippen öffnet das Video.")
        compose.onNodeWithText("Pacers bei den Lakers: Zusammenfassung").performClick()
        assertEquals("https://a.de/v", started())
    }

    @Test fun `Sparten lassen sich ausblenden und umsortieren, im Menü und auf der Startseite`() {
        store(Section.WIRTSCHAFT, "Zinsen steigen", "Börse schließt fester", "Ölpreis fällt")
        store(Section.KI, "Neues Sprachmodell", "Regeln für Chatbots", "Roboter lernt laufen")
        show()
        waitFor("Das Wichtigste heute")
        settings("Sparten")
        compose.onNodeWithContentDescription("NBA nach unten").performScrollTo().performClick()
        stored(settings.sections) { it.order.indexOf(Section.NBA) == 3 }
        compose.onNodeWithContentDescription("KI anzeigen").performScrollTo().performClick()
        stored(settings.sections) { it.hidden == setOf(Section.KI) }
        news()
        waitFor("Das Wichtigste heute")
        gone("Neues Sprachmodell")
        assertEquals(0, compose.onAllNodes(hasText(Section.KI.title) and isTab).fetchSemanticsNodes().size)
        val tabs = compose.onAllNodes(isTab).fetchSemanticsNodes().map { it.config[SemanticsProperties.Text].first().text }
        assertEquals(listOf("Heute", "Only Good News", "Deutschland", "NBA"), tabs.take(4))
        assertEquals(Section.entries.size - 1 + 3, tabs.size) // dazu die drei Knöpfe unten
        // Was eine alte Benachrichtigung zu einer ausgeblendeten Sparte öffnen will, landet auf der Startseite.
        tab(Section.HEUTE).assertIsSelected()
    }

    @Test fun `Mehr davon merkt sich die Wahl, lässt sich zurücknehmen und zurücksetzen`() {
        store(Section.WIRTSCHAFT, "Zinsen steigen")
        show()
        waitFor("Zinsen steigen")
        menu("Mehr davon")
        waitFor("Ab dem nächsten Abruf zeige ich etwas mehr davon.")
        stored(db.dao().votes()) { it.single().more }
        compose.onNodeWithText("Rückgängig").performClick()
        stored(db.dao().votes()) { it.isEmpty() }
        menu("Weniger davon")
        stored(db.dao().votes()) { !it.single().more }
        // Der Hinweis läge sonst über den unteren Knöpfen.
        gone("Rückgängig")
        settings("Schwerpunkte und Vorlieben")
        waitFor("Weniger: Quelle, Wirtschaft")
        compose.onNodeWithText("Zurücksetzen").performScrollTo().performClick()
        compose.onNodeWithText("Vergessen").performClick()
        stored(db.dao().votes()) { it.isEmpty() }
    }

    @Test fun `in Only Good News gibt es weder Mehr noch Weniger davon`() {
        store(Section.GOOD_NEWS, "Wale kehren zurück")
        show()
        tab(Section.GOOD_NEWS).performClick()
        waitFor("Wale kehren zurück")
        compose.onAllNodes(hasContentDescription("Weitere Aktionen"))[0].performScrollTo().performClick()
        waitFor("Teilen")
        assertEquals(0, compose.onAllNodes(hasText("davon", substring = true)).fetchSemanticsNodes().size)
    }

    @Test fun `Gemerktes steht nach dem Zeitpunkt des Merkens und kommt nach einem Versehen zurück`() {
        store(Section.WIRTSCHAFT, "Zinsen steigen", "Börse schließt fester")
        val repo = testRepository
        runBlocking { repo.setSaved("Zinsen steigen", true, 1_000); repo.setSaved("Börse schließt fester", true, 2_000) }
        assertEquals(listOf("Börse schließt fester", "Zinsen steigen"), runBlocking { repo.saved.first() }.map { it.title })
        show()
        waitFor("Gemerkt")
        compose.onNodeWithText("Gemerkt").performClick()
        waitFor("Zinsen steigen")
        compose.onAllNodes(hasContentDescription("Nicht mehr merken"))[0].performClick()
        gone("Börse schließt fester")
        compose.onNodeWithText("Rückgängig").performClick()
        waitFor("Börse schließt fester")
        assertEquals(listOf(2_000L, 1_000L), runBlocking { repo.saved.first() }.map { it.savedAt })
    }

    @Test fun `Schlüsselwörter, Themen und Hervorhebung lassen sich einstellen`() {
        show()
        settings("Schlüsselwörter")
        compose.onNodeWithText("Nie sehen: neues Wort").performTextInput("Royals")
        compose.onNodeWithContentDescription("Hinzufügen zu Nie sehen").performClick()
        stored(settings.selection) { s -> s.ranking.never.map { it.text } == listOf("Royals") }
        waitFor("Royals")
        compose.onNodeWithText("Royals").performClick()
        stored(settings.selection) { it.ranking.never.isEmpty() }
        compose.onNodeWithContentDescription("Zurück").performClick()
        settings("Schwerpunkte und Vorlieben")
        compose.onNodeWithText("stark").performClick()
        compose.onNodeWithText("Mieten").performScrollTo().performClick()
        waitFor("Thema bearbeiten")
        // Zurück schließt erst nur das Thema.
        compose.onNodeWithContentDescription("Zurück").performClick()
        waitFor("Meine Themen")
        compose.onNodeWithText("Mieten").performScrollTo().performClick()
        compose.onNodeWithText("Löschen").performScrollTo().performClick()
        stored(settings.selection) { s -> s.ranking.focusStrength == FocusStrength.STARK && s.ranking.topics.none { it.name == "Mieten" } }
        compose.onNodeWithText("Thema hinzufügen").performScrollTo().performClick()
        compose.onNodeWithText("Name").performTextInput("Bienen")
        compose.onNodeWithText("Suchwörter, mit Komma getrennt").performTextInput("Biene*, Imker*, *")
        compose.onNodeWithText("Speichern").performScrollTo().performClick()
        stored(settings.selection) { it.ranking.topics.last() == FocusTopic("Bienen", emptySet(), listOf("Biene*", "Imker*")) }
        compose.onNodeWithText("Ursprüngliche Themen").performScrollTo().performClick()
        compose.onNodeWithText("Wiederherstellen").performClick()
        stored(settings.selection) { it.ranking.topics == FocusTopic.default }
    }

    @Test fun `Quellen lassen sich ausschalten und anders einordnen`() {
        show()
        settings("Quellen")
        waitForDescription("BBC Business benutzen")
        compose.onNode(hasScrollToNodeAction()).performScrollToNode(hasContentDescription("BBC Business benutzen"))
        compose.onNodeWithContentDescription("BBC Business benutzen").performClick()
        val url = SourceCatalog.all.first { it.name == "BBC Business" }.url
        stored(settings.selection) { it.disabled == setOf(url) }
        val other = SourceCatalog.all.minBy { it.name.lowercase() }
        compose.onNode(hasScrollToNodeAction()).performScrollToNode(hasText(other.name, substring = true))
        compose.onAllNodes(hasText(other.name, substring = true))[0].performClick()
        waitFor("Ausrichtung")
        compose.onNodeWithText(Lean.KONSERVATIV_LIBERAL.label).performClick()
        stored(settings.selection) { it.leans == mapOf(other.url to Lean.KONSERVATIV_LIBERAL) }
        assertEquals(Lean.KONSERVATIV_LIBERAL, runBlocking { repository(settings).sources.first() }.first { it.url == other.url }.lean)
    }

    private fun repository(settings: Settings) = NewsRepository(db.dao(), FeedClient(), selection = settings.selection)

    @Test fun `Schriftgröße und Bilder wirken sofort`() {
        show()
        settings("Schrift, Bilder, Ergebnisse")
        fun height() = compose.onNodeWithText("So sieht eine Überschrift aus").fetchSemanticsNode().size.height
        val before = height()
        compose.onNodeWithText("Sehr groß").performClick()
        stored(settings.look) { it.font == FontSize.HUGE }
        compose.waitForIdle()
        assertTrue("$before zu ${height()}", height() > before * 1.2)
        compose.onNodeWithText("Nie").performScrollTo().performClick()
        stored(settings.look) { it.pictures == PictureMode.NEVER }
    }

    @Test fun `Download wartet auf WLAN und lässt sich über Mobilfunk starten`() {
        pack.result = PackState.WaitingForWifi(52_000_000)
        val viewModel = NewsViewModel(repository, ArticleTranslator(db.dao(), pack, setOf("en")), settings)
        compose.setContent { MorgenNewsTheme { MorgenNewsRoot(viewModel) } }
        viewModel.translate()
        waitFor("Sprachpakete fehlen noch")
        shot("sprachpakete")
        compose.onNodeWithText("Jetzt über Mobilfunk laden").performClick()
        compose.waitUntil(10_000) { pack.released }
        assertEquals(listOf(false, true), pack.prepared)
    }

    @Test fun `Fortschritt und Fehler beim Laden der Sprachpakete werden angezeigt`() {
        val viewModel = NewsViewModel(repository, ArticleTranslator(db.dao(), pack, setOf("en")), settings)
        compose.setContent { MorgenNewsTheme { MorgenNewsRoot(viewModel) } }
        for (done in listOf(0L, 12_000_000L, 53_000_000L)) {
            pack.state.value = PackState.Downloading(done, 52_000_000)
            waitFor("Sprachpakete werden geladen")
            compose.waitForIdle()
        }
        pack.state.value = PackState.Failed("Kein Platz.")
        waitFor("Übersetzung klappt gerade nicht")
        compose.onNodeWithText("Erneut versuchen").performClick()
        compose.waitUntil(10_000) { pack.released }
    }

    @Test fun `echte Nachrichten laden`() {
        assumeTrue(live)
        val summary = runBlocking { repository.refresh() }
        println("Abruf: $summary")
        // ENGINE_CMD ist ein Programm, das Zeilen „Sprache, Tab, Text“ übersetzt. Die Umgebung von Android gibt es hier nicht.
        System.getenv("ENGINE_CMD")?.let { command ->
            val process = ProcessBuilder(command).redirectError(ProcessBuilder.Redirect.INHERIT).start()
            val input = process.inputStream.bufferedReader()
            val output = process.outputStream.bufferedWriter()
            pack.translation = { text -> output.write("${pack.language}\t$text\n"); output.flush(); checkNotNull(input.readLine()) }
            runBlocking {
                val before = db.dao().untranslated(2, 10_000).size
                val start = System.currentTimeMillis()
                ArticleTranslator(db.dao(), pack, setOf("en", "es")).translatePending()
                val failed = db.dao().untranslated(3, 10_000)
                println("$before Meldungen, ${pack.requested.size} Durchläufe, ${(System.currentTimeMillis() - start) / 1000} s, ${failed.size} verworfen")
                failed.forEach { println("  verworfen: ${it.sourceName}: ${it.title}") }
            }
            process.destroy()
        }
        // Die ganze Ausgabe als Tabelle, um Punkte und Dubletten daran abzustimmen (siehe EditionReportTest).
        runBlocking {
            File("build/ausgabe.tsv").printWriter().use { out ->
                for ((a, sections) in db.dao().readable().first()) out.println(
                    listOf(a.id, a.sourceUrl, a.published, a.videoId.orEmpty(), sections.joinToString(",") { it.section }, a.shownTitle, a.shownTeaser.orEmpty(), a.link)
                        .joinToString("\t") { it.toString().replace(Regex("\\s+"), " ") },
                )
            }
        }
        photos()
    }

    @Test fun `Bildschirmfotos der gespeicherten Ausgabe`() {
        assumeTrue(shots && !live)
        // Für nachträglich eingefügte Spielvideos braucht es keinen echten Übersetzer.
        runBlocking { ArticleTranslator(db.dao(), pack, setOf("en", "es")).translatePending() }
        photos()
    }

    /** Schreibt auf, welche Berichte welches Video bekommen haben und was „Ergebnisse verbergen“ offen lässt. */
    private fun report() = runBlocking {
        val edition = repository.edition().first().edition
        val sport = Spoilers.SPORTS.flatMap { edition.sections.getValue(it) } + edition.filtered.filterKeys { it.section in Spoilers.SPORTS }.values.flatten() + edition.sections.getValue(Section.VIDEOS)
        File("build/spiele.txt").printWriter().use { out ->
            out.println("LAKERS ${edition.lakersGame?.let { "${it.match.pairing} ${it.match.date} ${it.result}" }}")
            for (s in sport.distinctBy { it.lead.id }) {
                s.video?.let { out.println("ZUGEORDNET ${s.lead.originalTitle} => ${it.originalTitle}") }
                if (s.lead.isVideo) out.println("VIDEO ${s.lead.title} (+${s.others.size}) <= ${s.lead.originalTitle}")
                if (Spoilers.cover(s.lead) == null) out.println("OFFEN ${s.lead.title} | ${s.lead.teaser}")
            }
        }
    }

    private fun photos() {
        var night by mutableStateOf(false)
        var font by mutableStateOf(1f)
        val viewModel = NewsViewModel(repository, ArticleTranslator(db.dao(), pack, setOf("en")), settings)
        compose.setContent {
            val configuration = Configuration(LocalConfiguration.current).apply { uiMode = if (night) Configuration.UI_MODE_NIGHT_YES else Configuration.UI_MODE_NIGHT_NO }
            CompositionLocalProvider(LocalConfiguration provides configuration, LocalDensity provides Density(LocalDensity.current.density, font)) { MorgenNewsTheme { MorgenNewsRoot(viewModel) } }
        }
        waitFor("Das Wichtigste heute")
        report()
        shot("heute")
        fun scroll(name: String, target: SemanticsMatcher) {
            compose.onNode(page).performScrollToNode(target)
            shot(name)
        }
        for ((name, text) in listOf("heute2" to "Zusammenfassung ansehen", "heute3" to Section.SCHWEIZ.title, "heute4" to "Zum Nachdenken", "heute5" to "Das war’s für heute"))
            if (runCatching { scroll(name, if (name == "heute2") hasText(text) else hasText(text) and hasClickAction().not()) }.isFailure) println("Nicht gefunden: $text")
        for (s in listOf(Section.GOOD_NEWS, Section.NBA, Section.DEUTSCHLAND, Section.FUSSBALL, Section.TIEFGANG, Section.VIDEOS)) {
            tab(s).performScrollTo().performClick()
            shot(s.id)
        }
        night = true
        tab(Section.NBA).performScrollTo().performClick(); shot("dunkel-nba")
        tab(Section.GOOD_NEWS).performScrollTo().performClick(); shot("dunkel-goodnews")
        tab(Section.HEUTE).performScrollTo().performClick(); shot("dunkel-heute")
        night = false
        runBlocking { settings.setHideResults(true) }
        for (x in listOf(Section.VIDEOS, Section.NBA)) { tab(x).performScrollTo().performClick(); shot("verdeckt-${x.id}") }
        runBlocking { settings.setHideResults(false); settings.setKeyword(Keyword("Krypto*"), true); settings.setKeyword(Keyword("Royals"), false) }
        compose.onNodeWithText("Einstellungen").performClick(); shot("einstellungen")
        for ((name, title) in listOf("sparten" to "Sparten", "schwerpunkte" to "Schwerpunkte und Vorlieben", "woerter" to "Schlüsselwörter", "aussehen" to "Schrift, Bilder, Ergebnisse", "quellen" to "Quellen")) {
            settings(title); shot("e-$name")
            compose.onNodeWithContentDescription("Zurück").performClick(); compose.waitForIdle()
        }
        news()
        runBlocking { settings.setLook(Look(PictureMode.NEVER, FontSize.HUGE)) }
        tab(Section.WIRTSCHAFT).performScrollTo().performClick(); shot("sehr-gross-ohne-bilder")
        runBlocking { settings.setLook(Look()) }
        font = 1.6f
        tab(Section.SCHWEIZ).performScrollTo().performClick(); shot("grosse-schrift")
    }

    private fun shot(name: String) {
        repeat(12) { compose.waitForIdle(); Thread.sleep(250) }
        val file = File("build/screenshots/$name.png").apply { parentFile!!.mkdirs() }
        file.outputStream().use { compose.onRoot().captureToImage().asAndroidBitmap().compress(Bitmap.CompressFormat.PNG, 100, it) }
    }
}
