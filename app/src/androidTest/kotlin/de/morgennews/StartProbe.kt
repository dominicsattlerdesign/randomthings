package de.morgennews

import android.content.Intent
import android.view.accessibility.AccessibilityNodeInfo
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import de.morgennews.core.FeedParser
import de.morgennews.core.Section
import de.morgennews.data.Article
import de.morgennews.data.ArticleSection
import de.morgennews.data.NewsDatabase
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith

/** Startet die echte App mit gespeicherten Meldungen und öffnet „Only Good News“ und „Tiefgang“. Legt Testmeldungen in die Datenbank. */
@RunWith(AndroidJUnit4::class)
class StartProbe {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val screen = instrumentation.uiAutomation

    @Test fun feedAuswerten() {
        val feed = """<?xml version="1.0"?><rss version="2.0"><channel><title>Test</title><item><title>Wale &amp; Otter</title>
            <link>https://a.de/1</link><pubDate>Tue, 22 Dec 2026 05:00:00 GMT</pubDate></item></channel></rss>"""
        val item = FeedParser.parse(feed.toByteArray()).single()
        assertEquals("Wale & Otter" to 1_797_915_600_000, item.title to item.published?.toEpochMilli())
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
        database.close()
        runBlocking { settings.setWelcomed() }
        instrumentation.targetContext.startActivity(Intent(instrumentation.targetContext, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        find("Bundestag beschließt")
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

    /** Während die Leiste rollt, kann ein eben gefundener Reiter schon veraltet sein. Dann wird er neu gesucht. */
    private fun click(text: String) {
        repeat(20) { attempt ->
            var node: AccessibilityNodeInfo? = find(text, exact = true)
            while (node != null && !node.isClickable && !node.isSelected) node = node.parent
            // Auf langsamen Geräten kommt die Bestätigung eines Tipps manchmal zu spät. Dann ist der Reiter schon gewählt.
            if (node?.isSelected == true) return
            if (node?.performAction(AccessibilityNodeInfo.ACTION_CLICK) == true) return
            android.util.Log.i("StartProbe", "„$text“ Versuch ${attempt + 1}: antippbar=${node != null}")
            Thread.sleep(500)
        }
        throw AssertionError("„$text“ lässt sich nicht antippen. Sichtbar:\n${screen.rootInActiveWindow?.outline()}")
    }

    private fun find(text: String, exact: Boolean = false): AccessibilityNodeInfo {
        val end = System.currentTimeMillis() + 120_000
        while (System.currentTimeMillis() < end) {
            screen.serviceInfo = screen.serviceInfo // verwirft die zwischengespeicherte Oberfläche
            screen.rootInActiveWindow?.search { shown -> if (exact) shown == text else text in shown }?.let { return it }
            Thread.sleep(500)
        }
        throw AssertionError("„$text“ ist nicht zu sehen")
    }

    private fun AccessibilityNodeInfo.outline(depth: Int = 0): String =
        "  ".repeat(depth) + "${text ?: "-"} antippbar=$isClickable gewählt=$isSelected\n" + (0 until childCount).joinToString("") { getChild(it)?.outline(depth + 1).orEmpty() }

    /** Androids eigene Textsuche findet in Compose nichts. */
    private fun AccessibilityNodeInfo.search(matches: (String) -> Boolean): AccessibilityNodeInfo? =
        if (text?.let { matches(it.toString()) } == true) this else (0 until childCount).firstNotNullOfOrNull { getChild(it)?.search(matches) }
}
