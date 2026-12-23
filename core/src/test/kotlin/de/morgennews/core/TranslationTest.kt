package de.morgennews.core

import java.io.File
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TranslationTest {
    private val nba = setOf(Section.NBA)

    /** Übersetzt wie echte Programme Wort für Wort und kennt dabei keine Rücksicht auf Teamnamen. */
    private class WordEngine(vararg pairs: Pair<String, String>) : TranslationEngine {
        val words = pairs.toMap()
        val seen = mutableListOf<String>()
        override suspend fun translate(text: String, from: String): String {
            seen += text
            return Regex("[\\p{L}\\d]+(?:'s)?").replace(text) { words[it.value] ?: it.value }
        }
    }

    private fun translate(engine: TranslationEngine, text: String, sections: Set<Section> = nba, from: String = "en") =
        runBlocking { HeadlineTranslator(engine).translate(text, from, sections) }

    private fun names(text: String, vararg sections: Section, language: String = "en") =
        Glossary.default.namesIn(text, language, Glossary.areasOf(sections.toSet())).map { it.text }

    @Test fun `übersetzte Teamnamen werden erkannt und wiederhergestellt`() {
        val engine = WordEngine("beat" to "schlagen", "the" to "die", "Heat" to "Hitze", "Magic" to "Magie", "and" to "und")
        assertEquals("Lakers schlagen die Heat und Magic", translate(engine, "Lakers beat the Heat and Magic"))
        assertEquals("Lakers beat the Heat and Magic", engine.seen.first())
        assertEquals(2, engine.seen.size)
    }

    @Test fun `ohne verlorene Namen genügt ein Durchlauf`() {
        val engine = WordEngine("win" to "gewinnen")
        assertEquals("Lakers gewinnen", translate(engine, "Lakers win"))
        assertEquals(1, engine.seen.size)
    }

    @Test fun `gewöhnliche Wörter sind nur in der passenden Sparte Namen`() {
        assertEquals(listOf("Heat"), names("Heat wave hits", Section.NBA))
        assertEquals(emptyList<String>(), names("Heat wave hits", Section.USA))
        assertEquals(emptyList<String>(), names("a magic moment and trade heat", Section.NBA))
        assertEquals(listOf("LAKERS", "MAGIC"), names("LAKERS at MAGIC", Section.NBA))
        assertEquals(listOf("Muse", "WhatsApp"), names("Muse on WhatsApp blocked", Section.KI))
    }

    @Test fun `erkennt unbekannte Namen, aber keine Länder und Monate`() {
        assertEquals(listOf("Trabzonspor"), names("Germany and Trabzonspor meet Italian Fans in December", Section.USA))
        assertEquals(listOf("Austin Reaves", "Wemby"), names("Austin Reaves meets Wemby", Section.NBA))
        assertEquals(emptyList<String>(), names("How 3D-printed Parts Help", Section.GOOD_NEWS))
    }

    @Test fun `Ersatznamen vertragen Genitiv, Großschreibung und Zusammensetzungen`() {
        fun restore(name: String, plural: Boolean, translated: String) =
            NameProtector.protect(name, listOf(NameSpan(0, name.length, name, plural)), 0).restore(translated)
        assertEquals("Walker Kesslers Dominanz", restore("Walker Kessler", false, "Zorviks Dominanz"))
        assertEquals("Reaves’ Spiel", restore("Reaves", false, "Zorviks Spiel"))
        assertEquals("die Lakers gewinnen", restore("Lakers", true, "die ZORVIKS gewinnen"))
        assertEquals("Suns-Fans feiern", restore("Suns", true, "Zorvikfans feiern"))
        assertEquals("Heat-Boss", restore("Heat", false, "Zorvik-Boss"))
    }

    @Test fun `Vor- und Nachname werden gemeinsam vertreten`() {
        val text = "Jalen Suggs meets LeBron"
        val p = NameProtector.protect(text, Glossary.default.namesIn(text, "en", setOf("alle")), 0)
        assertEquals("Zorvik meets Belmaro", p.text)
        assertEquals("Jalen Suggs trifft LeBron", p.restore("Zorvik trifft Belmaro"))
    }

    @Test fun `verschwundene Namen, Zahlen oder unübersetzte Sätze ergeben keine Übersetzung`() {
        assertNull(translate({ _, _ -> "Jemand gewinnt hier ganz sicher" }, "Lakers win again tonight"))
        assertNull(translate({ _, _ -> "Eine Strafe von vielen Millionen Dollar" }, "Fine of 15 million dollars"))
        assertNull(translate({ text, _ -> text }, "They promise to block the sale"))
        assertEquals("Verlust von 1.000 Dollar", translate({ _, _ -> "Verlust von 1.000 Dollar" }, "Loss of 1,000 dollars"))
    }

    @Test fun `Videotitel werden abschnittsweise übersetzt, reine Namen bleiben`() {
        val engine = WordEngine("at" to "bei", "December" to "Dezember")
        assertEquals("PACERS bei LAKERS | Highlights | Dezember 21", translate(engine, "PACERS at LAKERS | FULL GAME HIGHLIGHTS | December 21"))
        assertEquals("Luka Dončić", translate({ _, _ -> error("nicht nötig") }, "Luka Dončić"))
    }

    @Test fun `amerikanische Großschreibung wird aufgelöst, Namen bleiben groß`() {
        fun plain(text: String, vararg sections: Section) = Glossary.default.run { toSentenceCase(text, namesIn(text, "en", Glossary.areasOf(sections.toSet()))) }
        assertEquals("Luka Doncic is playing at MVP level for Lakers", plain("Luka Doncic Is Playing At MVP Level For Lakers", Section.NBA))
        assertEquals("How scientists think about Europe", plain("How Scientists Think About Europe"))
        assertEquals("City council didn't violate the rules", plain("City Council Didn't Violate The Rules"))
        assertEquals("Lakers win again in overtime tonight", plain("Lakers win again in overtime tonight", Section.NBA))
    }

    @Test fun `Spielpaarungen und Spieltage bleiben ohne Übersetzer verständlich`() {
        val none = TranslationEngine { text, _ -> error("nicht nötig: $text") }
        val football = setOf(Section.FUSSBALL)
        assertEquals("FC BAYERN - WERDER BREMEN | Highlights | 14. Spieltag – Bundesliga", translate(none, "FC BAYERN - WERDER BREMEN | Highlights | Matchday 14 – Bundesliga", football))
        assertEquals("SCHALKE 04 - BORUSSIA M'GLADBACH", translate(none, "SCHALKE 04 - BORUSSIA M'GLADBACH", football))
        assertEquals("DEPORTIVO ALAVÉS 2 - 0 ELCHE CF | Highlights LALIGA EA SPORTS", translate(none, "DEPORTIVO ALAVÉS 2 - 0 ELCHE CF | RESUMEN LALIGA EA SPORTS", football, from = "es"))
    }

    @Test fun `im Fußball heißen goals Tore`() {
        assertEquals("TORE IN WENIGER ALS 60 SEKUNDEN", translate({ _, _ -> "ZIELE IN WENIGER ALS 60 SEKUNDEN" }, "GOALS IN UNDER 60 SECONDS", setOf(Section.FUSSBALL)))
    }

    @Test fun `durchgehende Großbuchstaben werden aufgelöst`() {
        fun quiet(text: String) = Glossary.default.withoutShouting(text, "en", setOf("alle"))
        assertEquals("Schalke finally scores at home!", quiet("SCHALKE FINALLY SCORES AT HOME!"))
        assertEquals("Last minute-Decision in derby!", quiet("LAST MINUTE-Decision IN DERBY!"))
    }

    @Test fun `spanische Namen werden mitten im Satz erkannt`() {
        assertEquals(listOf("Jauregizar"), names("¡Golazo de Jauregizar en España!", Section.FUSSBALL, language = "es"))
    }

    @Test fun `Basketballbegriffe klingen wie bei deutschen Fans`() {
        fun after(text: String) = Glossary.default.afterTranslation(text, Glossary.areasOf(nba))
        assertEquals("Trade-Deadline: Sieg in Overtime", after("Handelsschluss: Sieg in Überstunden"))
        assertEquals("Neue Trade-Gespräche der KI", after("Neue Handelsgespräche der AI"))
        assertEquals("Handelsgespräche mit China", Glossary.default.afterTranslation("Handelsgespräche mit China", setOf("alle")))
    }

    @Test fun `Deutsches bleibt unverändert und eigene Namen lassen sich ergänzen`() {
        assertEquals("Die Heat gewinnen", translate({ _, _ -> error("nicht nötig") }, "Die Heat gewinnen", from = "de"))
        assertEquals(listOf("Rising Sun"), Glossary(listOf("Rising Sun")).namesIn("the Rising Sun shines", "en", setOf("alle")).map { it.text })
    }

    @Test fun `erkennt die Sprache an kleinen Wörtern`() {
        assertEquals("de", LanguageGuess.of("Bundesrat stimmt dem Gesetz zu"))
        assertEquals("en", LanguageGuess.of("The Senate votes on the bill"))
        assertEquals("es", LanguageGuess.of("El gol de la jornada en el último minuto"))
        assertEquals("fr", LanguageGuess.of("Le gouvernement est contre une hausse des prix"))
        assertNull(LanguageGuess.of("Lakers Pacers 112:98"))
    }

    @Test fun `Übersetzungswege führen direkt oder über Englisch ins Deutsche`() {
        assertEquals(listOf("en-de"), ModelFile.route("en"))
        assertEquals(listOf("es-en", "en-de"), ModelFile.route("es"))
        assertNull(ModelFile.route("fi"))
        val languages = SourceCatalog.all.map { it.language }.toSet() - "de"
        assertTrue(languages.all { ModelFile.route(it) != null })
    }

    /**
     * Prüft die echten Schlagzeilen mit einem echten Übersetzer. ENGINE_CMD ist ein Programm, das Zeilen „Sprache<Tab>Text“ liest
     * und je Zeile die Übersetzung ausgibt.
     */
    @Test fun `echte Schlagzeilen behalten alle Namen`() {
        val command = System.getenv("ENGINE_CMD") ?: return
        val process = ProcessBuilder(command).redirectError(ProcessBuilder.Redirect.INHERIT).start()
        val input = process.inputStream.bufferedReader()
        val output = process.outputStream.bufferedWriter()
        var calls = 0
        val engine = TranslationEngine { text, from ->
            calls++
            output.write("$from\t$text\n"); output.flush()
            checkNotNull(input.readLine())
        }
        val rows = javaClass.getResourceAsStream("/schlagzeilen_fremdsprachig.tsv")!!.bufferedReader().readLines().filter { !it.startsWith("#") }.map { it.split('\t') }
        val sections = SourceCatalog.all.associate { it.name to it.sections }
        val report = StringBuilder()
        var failed = 0
        for ((language, source, title) in rows) {
            val areas = sections[source] ?: emptySet<Section>().also { println("Quelle unbekannt: $source") }
            val german = translate(engine, title, areas, language)
            if (german == null) failed++
            report.append(title).append("\n   → ").append(german ?: "VERWORFEN").append('\n')
        }
        output.close(); process.waitFor(5, TimeUnit.SECONDS); process.destroy()
        File("build/uebersetzungen.txt").writeText(report.toString())
        println("${rows.size} Schlagzeilen, $calls Übersetzungen, $failed verworfen")
        assertTrue(failed <= rows.size / 20)
    }
}
