package de.morgennews

import android.content.Intent
import android.view.accessibility.AccessibilityNodeInfo
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import de.morgennews.core.ArticleText
import de.morgennews.core.FeedParser
import de.morgennews.core.GameState
import de.morgennews.core.NbaBoard
import de.morgennews.core.NbaGame
import de.morgennews.core.NbaRow
import de.morgennews.core.Section
import de.morgennews.data.Article
import de.morgennews.data.ArticleSection
import de.morgennews.data.NewsDatabase
import de.morgennews.data.Snapshot
import de.morgennews.data.StoredText
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith

/** Startet die echte App mit gespeicherten Meldungen und öffnet „Only Good News“ und „Tiefgang“. Legt Testmeldungen in die Datenbank. */
@RunWith(AndroidJUnit4::class)
class StartProbe {
    private val display = Display()
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val screen = instrumentation.uiAutomation
    private fun find(text: String, exact: Boolean = false) = display.find(text, exact)
    private fun click(text: String) = display.click(text)

    @Test fun feedAuswerten() {
        val feed = """<?xml version="1.0"?><rss version="2.0"><channel><title>Test</title><item><title>Wale &amp; Otter</title>
            <link>https://a.de/1</link><pubDate>Tue, 22 Dec 2026 05:00:00 GMT</pubDate></item></channel></rss>"""
        val item = FeedParser.parse(feed.toByteArray()).single()
        assertEquals("Wale & Otter" to 1_797_915_600_000, item.title to item.published?.toEpochMilli())
        // Android liest Suchmuster anders als der PC, deshalb auch hier eine ganze Seite.
        val paragraph = "Die Brücke über den Fluss ist nach langer Bauzeit wieder offen, und viele Menschen aus der Stadt waren am Morgen dabei."
        val page = "<html><head><meta charset=iso-8859-1><title>T</title></head><body><nav><p>Menü</p></nav><article><h1>T</h1>${(1..5).joinToString("") { "<p>$it. $paragraph</p>" }}<p>Lesen Sie auch: Anderes</p></article></body></html>"
        assertEquals((1..5).map { "$it. $paragraph" }, ArticleText.of(page.toByteArray(Charsets.ISO_8859_1), null, "https://a.de", "T")!!.blocks.map { it.text })
        val game = """{"events":[{"date":"2026-12-23T03:30Z","competitions":[{"status":{"type":{"state":"post","completed":true,"detail":"Final"}},"competitors":[
            {"homeAway":"home","score":"112","team":{"name":"Lakers"}},{"homeAway":"away","score":"104","team":{"name":"Trail Blazers"}}]}]}]}"""
        assertEquals("112:104", NbaBoard(NbaBoard.games(game)!!).lastLakersGame?.result?.points)
    }

    private val app get() = instrumentation.targetContext.applicationContext as MorgenNewsApp
    private val settings get() = app.settings

    @Test fun starten() {
        val now = System.currentTimeMillis()
        fun article(id: String, title: String, source: String, kind: String? = null) =
            Article(id, "https://a.de/$id", title, "Ein Anriss.", null, null, null, source, "https://a.de", "de", null, now, kind = kind, minutes = kind?.let { 12 })
        val database = NewsDatabase.open(instrumentation.targetContext)
        runBlocking {
            database.dao().store(
                listOf(
                    article("gut", "Seltene Wale kehren zurück: Bestand hat sich verdoppelt", "Good News Magazin"),
                    article("tief", "Warum die Miete steigt", "Verfassungsblog", "analyse"),
                    article("land", "Bundestag beschließt neues Wahlrecht", "Deutschlandfunk"),
                ),
                listOf(ArticleSection("gut", Section.GOOD_NEWS.id), ArticleSection("tief", Section.TIEFGANG.id), ArticleSection("land", Section.DEUTSCHLAND.id)),
            )
        }
        runBlocking {
            database.dao().put(StoredText("land", (1..12).joinToString("\n") { "tDas ist der Absatz Nummer $it, und er erzählt ausführlich vom neuen Wahlrecht und seinen Folgen." }, "de", false, now))
            database.dao().put(Snapshot("nba", NbaBoard(listOf(NbaGame(now - 40_000_000, "Lakers", "Jazz", 112, 104, GameState.FINAL)), listOf(NbaRow(1, "Lakers", 20, 8, "–", "2 S")), listOf(NbaRow(1, "Celtics", 19, 9, "–", "1 N"))).encode(), now))
        }
        database.close()
        runBlocking { settings.setWelcomed() }
        instrumentation.targetContext.startActivity(Intent(instrumentation.targetContext, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        find("Wetter für heute")
        click("Nein danke")
        // Der Artikel öffnet sich in der App, der Weg zum Original steht erst am Ende.
        click("Bundestag beschließt neues Wahlrecht")
        find("Das ist der Absatz Nummer 1,")
        check(!display.shows("Zum Originalartikel"))
        repeat(6) { display.scrollDown() }
        find("Zum Originalartikel")
        screen.performGlobalAction(android.accessibilityservice.AccessibilityService.GLOBAL_ACTION_BACK)
        click(Section.NBA.title)
        click("Tabelle")
        click("Osten")
        find("Celtics")
        click(Section.GOOD_NEWS.title)
        find("Das ist keine Good News")
        find("Seltene Wale")
        // Die Reiter rechts werden erst durch Blättern sichtbar.
        for (section in listOf(Section.NBA, Section.DEUTSCHLAND, Section.SCHWEIZ, Section.USA, Section.FUSSBALL, Section.ENERGIE, Section.WIRTSCHAFT, Section.KI, Section.TIEFGANG)) click(section.title)
        find("Analyse · 12 Min. Lesezeit")
        // Jede Seite der Einstellungen. Die Zurück-Taste führt wieder zur Übersicht.
        click("Einstellungen")
        for ((page, content) in listOf(
            "Am Morgen" to "Montag bis Freitag", "Sparten" to "Diese Reihenfolge gilt", "Schwerpunkte und Vorlieben" to "Meine Themen", "Schlüsselwörter" to "Nie sehen",
            "Schrift, Bilder, Ergebnisse" to "Schriftgröße", "Quellen" to "eingeschalteten Quellen", "Übersetzung" to "Mozilla",
        )) {
            click(page)
            find(content)
            if (page == "Quellen") {
                click("Eigene Quelle hinzufügen")
                find("Adresse der Website oder des Kanals")
                click("Abbrechen")
                find(content)
            }
            screen.performGlobalAction(android.accessibilityservice.AccessibilityService.GLOBAL_ACTION_BACK)
        }
        // Ein Schlüsselwort und eine ausgeblendete Sparte wirken auch hier.
        runBlocking {
            settings.setKeyword(de.morgennews.core.Keyword("wahlrecht"), false)
            settings.setSections(de.morgennews.data.SectionPlan(hidden = setOf(Section.NBA)))
            val edition = kotlinx.coroutines.withTimeout(120_000) { app.repository.edition().first { it.edition.sections.getValue(Section.DEUTSCHLAND).isEmpty() } }.edition
            check(edition.sections.getValue(Section.TIEFGANG).isNotEmpty())
        }
        click("Nachrichten")
        // Obwohl eine Sparte davor fehlt, ist noch dieselbe geöffnet wie vorher.
        find("Analyse · 12 Min. Lesezeit")
        var tab: AccessibilityNodeInfo? = find(Section.TIEFGANG.title, exact = true)
        while (tab != null && !tab.isSelected) tab = tab.parent
        checkNotNull(tab) { "Tiefgang ist nicht mehr gewählt" }
    }
}
