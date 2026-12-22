package de.morgennews

import android.content.Context
import android.graphics.Bitmap
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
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
import java.io.File
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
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
    @get:Rule val compose = createComposeRule()
    private lateinit var db: NewsDatabase
    private val pack = FakeLanguagePack()
    private lateinit var repository: NewsRepository
    private lateinit var testRepository: NewsRepository

    @Before fun setUp() {
        db = Room.inMemoryDatabaseBuilder(ApplicationProvider.getApplicationContext<Context>(), NewsDatabase::class.java).build()
        repository = NewsRepository(db.dao(), FeedClient())
        // Die Testmeldungen heißen nur „Meldung …“, das ließe der echte Filter nicht durch.
        testRepository = NewsRepository(db.dao(), FeedClient(), goodNewsFilter = { GoodNewsFilter { c -> GoodVerdict(if ("Wal" in c.title) GoodTopic.NATUR else GoodTopic.MENSCHEN, 1.0, "") } })
    }

    @After fun tearDown() = db.close()

    private fun show(repository: NewsRepository = testRepository) = compose.setContent { MorgenNewsTheme { MorgenNewsRoot(NewsViewModel(repository, ArticleTranslator(db.dao(), pack, setOf("en")))) } }

    private fun tab(section: Section) = compose.onNode(hasText(section.title) and hasClickAction())

    private fun seed() = runBlocking {
        val sections = Section.entries - Section.HEUTE
        db.dao().store(
            sections.map { Article(it.id, "https://a.de/${it.id}", "Meldung ${it.id}", null, null, null, null, "Quelle", "https://a.de", "de", null, System.currentTimeMillis()) },
            sections.map { ArticleSection(it.id, it.id) },
        )
    }

    private fun waitFor(text: String) = compose.waitUntil(10_000) { compose.onAllNodes(hasText(text)).fetchSemanticsNodes().isNotEmpty() }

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
        compose.onNodeWithText("Original zeigen", substring = true).performClick()
        waitFor("Lakers win")
        compose.onNodeWithText("Übersetzung zeigen").performClick()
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
        compose.onNodeWithText("Quelle").performClick()
        waitFor("Testblatt")
        compose.onAllNodes(hasText("Stummschalten"))[1].performClick()
        compose.onNodeWithText("Fertig").performClick()
        compose.waitUntil(10_000) { compose.onAllNodes(hasText("Wer die Miete zahlt")).fetchSemanticsNodes().isEmpty() }
        assertEquals(listOf("person:Anna Beispiel"), runBlocking { db.dao().voices().first() }.map { it.id })
    }

    @Test fun `Download wartet auf WLAN und lässt sich über Mobilfunk starten`() {
        pack.result = PackState.WaitingForWifi(52_000_000)
        val viewModel = NewsViewModel(repository, ArticleTranslator(db.dao(), pack, setOf("en")))
        compose.setContent { MorgenNewsTheme { MorgenNewsRoot(viewModel) } }
        viewModel.translate()
        waitFor("Sprachpakete fehlen noch")
        shot("sprachpakete")
        compose.onNodeWithText("Jetzt über Mobilfunk laden").performClick()
        compose.waitUntil(10_000) { pack.released }
        assertEquals(listOf(false, true), pack.prepared)
    }

    @Test fun `Fortschritt und Fehler beim Laden der Sprachpakete werden angezeigt`() {
        val viewModel = NewsViewModel(repository, ArticleTranslator(db.dao(), pack, setOf("en")))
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

    @Test fun `Bildschirmfotos mit echten Nachrichten`() {
        assumeTrue(System.getenv("LIVE") == "1")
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
        show(repository)
        waitFor(Section.NBA.title)
        shot("heute")
        for (s in listOf(Section.GOOD_NEWS, Section.TIEFGANG)) {
            tab(s).performScrollTo().performClick()
            shot(s.id)
        }
        compose.onNodeWithText("Einstellungen").performClick()
        shot("quellen")
    }

    private fun shot(name: String) {
        repeat(12) { compose.waitForIdle(); Thread.sleep(250) }
        val file = File("build/screenshots/$name.png").apply { parentFile!!.mkdirs() }
        file.outputStream().use { compose.onRoot().captureToImage().asAndroidBitmap().compress(Bitmap.CompressFormat.PNG, 100, it) }
    }
}
