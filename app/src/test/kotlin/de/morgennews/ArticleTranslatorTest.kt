package de.morgennews

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import de.morgennews.core.Section
import de.morgennews.data.Article
import de.morgennews.data.ArticleSection
import de.morgennews.data.NewsDatabase
import de.morgennews.translation.ArticleTranslator
import de.morgennews.translation.PackState
import de.morgennews.translation.TranslatorUnavailable
import java.io.File
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class ArticleTranslatorTest {
    private lateinit var db: NewsDatabase
    private val pack = FakeLanguagePack { text -> text.replace("win tonight", "gewinnen heute Abend").replace("A close game", "Ein enges Spiel").replace("Heat", "Hitze") }

    @Before fun setUp() {
        db = Room.inMemoryDatabaseBuilder(ApplicationProvider.getApplicationContext<Context>(), NewsDatabase::class.java).build()
    }

    @After fun tearDown() = db.close()

    private suspend fun store(title: String, teaser: String? = null, language: String = "en", section: Section = Section.NBA, id: String = "1") =
        db.dao().store(listOf(Article(id, "https://a.de/$id", title, teaser, null, null, null, "Q", "https://q", language, null, 1000)), listOf(ArticleSection(id, section.id)))

    private suspend fun shown(section: Section = Section.NBA) = db.dao().readable().first().filter { row -> row.sections.any { it.section == section.id } }.map { it.article }.sortedByDescending { it.published }
    private suspend fun run() = ArticleTranslator(db.dao(), pack, setOf("en")).translatePending()

    @Test fun `Fremdsprachiges erscheint erst übersetzt und wird nur einmal übersetzt`() = runBlocking {
        store("Heat win tonight", "A close game")
        assertTrue(shown().isEmpty())
        run()
        val article = shown().single()
        assertEquals("Heat gewinnen heute Abend" to "Ein enges Spiel", article.shownTitle to article.shownTeaser)
        assertEquals("Heat win tonight", article.title)
        assertTrue(article.isTranslated)
        val calls = pack.requested.size
        store("Heat win tonight", "A close game")
        run()
        assertEquals(calls, pack.requested.size)
    }

    @Test fun `Spielvideos bekommen ihren deutschen Titel ohne Übersetzer`() = runBlocking {
        db.dao().store(
            listOf(Article("v", "https://a.de/v", "EXTENDED: BULLS at HEAT | FULL GAME HIGHLIGHTS | December 21, 2026", null, null, null, null, "NBA", "https://q", "en", "abc", 1000)), listOf(ArticleSection("v", "nba")),
        )
        run()
        assertEquals("Bulls bei den Heat: lange Zusammenfassung", shown().single().shownTitle)
        assertEquals(0, pack.requested.size)
    }

    @Test fun `geänderter Text wird neu übersetzt`() = runBlocking {
        store("Heat win tonight"); run()
        store("Lakers win tonight")
        assertTrue(shown().isEmpty())
        run()
        assertEquals("Lakers gewinnen heute Abend", shown().single().shownTitle)
    }

    @Test fun `Deutsches wird sofort gezeigt und nie übersetzt`() = runBlocking {
        store("Heute gewinnt die Schweiz", language = "de")
        assertFalse(shown().single().isTranslated)
        run()
        assertTrue(pack.requested.isEmpty())
    }

    @Test fun `ohne Sprachpaket wartet die Meldung, nach zwei Fehlschlägen nicht mehr`() = runBlocking {
        store("Heat win tonight")
        pack.result = PackState.Failed()
        run()
        assertTrue(pack.requested.isEmpty())
        assertEquals(1, db.dao().untranslated(2, 10).size)
        pack.result = PackState.Ready
        pack.translation = { error("kaputt") }
        run()
        assertTrue(db.dao().untranslated(2, 10).isEmpty())
        assertTrue(shown().isEmpty())
    }

    @Test fun `startet der Übersetzer nicht, bleiben die Meldungen für später stehen`() = runBlocking {
        store("Heat win tonight")
        val working = pack.translation
        pack.translation = { throw TranslatorUnavailable(RuntimeException("kaputt")) }
        repeat(3) { run() }
        assertEquals(0, db.dao().untranslated(2, 10).single().translationTries)
        pack.translation = working
        run()
        assertEquals("Heat gewinnen heute Abend", shown().single().shownTitle)
    }

    @Test fun `misslungener Anriss bleibt weg statt englisch zu erscheinen`() = runBlocking {
        store("Heat win tonight", "This text stays in English here"); run()
        assertNull(shown().single().shownTeaser)
    }

    @Test fun `Datenbank jeder Vorversion bleibt beim Update erhalten`() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        for (version in 1..3) {
        context.deleteDatabase("news.db")
        val schema = JSONObject(File("schemas/de.morgennews.data.NewsDatabase/$version.json").readText()).getJSONObject("database")
        val file = context.getDatabasePath("news.db").apply { parentFile!!.mkdirs() }
        SQLiteDatabase.openOrCreateDatabase(file, null).use { old ->
            val entities = schema.getJSONArray("entities")
            for (i in 0 until entities.length()) entities.getJSONObject(i).let {
                old.execSQL(it.getString("createSql").replace("\${TABLE_NAME}", it.getString("tableName")))
                val indices = it.optJSONArray("indices")
                for (n in 0 until (indices?.length() ?: 0)) old.execSQL(indices!!.getJSONObject(n).getString("createSql").replace("\${TABLE_NAME}", it.getString("tableName")))
            }
            val setup = schema.getJSONArray("setupQueries")
            for (i in 0 until setup.length()) old.execSQL(setup.getString(i))
            old.execSQL("INSERT INTO article (id, link, title, sourceName, sourceUrl, language, published, saved) VALUES ('1', 'l', 'Lakers win', 'Q', 'u', 'en', 5, 1)")
            old.version = version
        }
        val updated = NewsDatabase.open(context)
        val article = updated.dao().saved().first().single()
        assertEquals("Lakers win" to 0, article.title to article.translationTries)
        assertEquals(1, updated.dao().untranslated(2, 10).size)
        updated.close()
        }
    }

    @Test fun `erkennt die Sprache eigener Feeds`() = runBlocking {
        store("The Heat win tonight", language = "auto", id = "en")
        store("Die Heat gewinnen gegen die Lakers", language = "auto", id = "de"); run()
        assertEquals(setOf("en", "de"), shown().map { it.language }.toSet())
        assertEquals(setOf("The Heat gewinnen heute Abend", "Die Heat gewinnen gegen die Lakers"), shown().map { it.shownTitle }.toSet())
    }
}
