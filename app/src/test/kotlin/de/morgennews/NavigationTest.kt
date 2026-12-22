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
import de.morgennews.core.Section
import de.morgennews.data.Article
import de.morgennews.data.ArticleSection
import de.morgennews.data.FeedClient
import de.morgennews.data.NewsDatabase
import de.morgennews.data.NewsRepository
import de.morgennews.ui.MorgenNewsRoot
import de.morgennews.ui.MorgenNewsTheme
import de.morgennews.ui.NewsViewModel
import java.io.File
import kotlinx.coroutines.runBlocking
import org.junit.After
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
    private lateinit var repository: NewsRepository

    @Before fun setUp() {
        db = Room.inMemoryDatabaseBuilder(ApplicationProvider.getApplicationContext<Context>(), NewsDatabase::class.java).build()
        repository = NewsRepository(db.dao(), FeedClient())
    }

    @After fun tearDown() = db.close()

    private fun show() = compose.setContent { MorgenNewsTheme { MorgenNewsRoot(NewsViewModel(repository)) } }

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

    @Test fun `Bildschirmfotos mit echten Nachrichten`() {
        assumeTrue(System.getenv("LIVE") == "1")
        val summary = runBlocking { repository.refresh() }
        println("Abruf: $summary")
        show()
        waitFor(Section.NBA.title)
        shot("heute")
        for (s in listOf(Section.GOOD_NEWS, Section.DEUTSCHLAND, Section.VIDEOS)) {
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
