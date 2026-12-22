package de.morgennews.core

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test

class SectionFilterTest {
    private val now = 1_000 * 3_600_000L
    private var next = 0
    private fun item(title: String, section: Section, source: String = "Quelle", teaser: String? = null, video: Boolean = false, lean: Lean = Lean.KEINE) =
        NewsItem("id${next++}", title, teaser, source, source + next, lean, now - 3_600_000L * next, setOf(section), isVideo = video)
    /** Lauter verschiedene Wörter, damit nichts als dasselbe Ereignis gilt. */
    private fun words(n: Int) = (0 until 4).joinToString(" ") { "Wort" + ('a' + n) + ('a' + it) }
    private fun filters(item: NewsItem) = SectionFilter.of(item.sections.single()).filter { it.matches(item) }

    @Test fun `NBA-Filter`() {
        fun nba(title: String, video: Boolean = false) = filters(item(title, Section.NBA, video = video))
        assertEquals(listOf(SectionFilter.LAKERS, SectionFilter.ERGEBNISSE), nba("Walker Kesslers Dominanz führt die Lakers zum fünften Sieg in Folge"))
        assertEquals(listOf(SectionFilter.LAKERS, SectionFilter.TRADES), nba("Sollten die Lakers Cameron Carr in Trade-Gespräche einbinden?"))
        assertEquals(listOf(SectionFilter.ERGEBNISSE, SectionFilter.NBA_VIDEOS), nba("BUCKS bei SPURS | Highlights | 21. Dezember 2026", video = true))
        assertEquals(listOf(SectionFilter.LAKERS, SectionFilter.ERGEBNISSE, SectionFilter.NBA_VIDEOS), nba("VERLÄNGERT: PACERS bei LAKERS | Highlights", video = true))
        assertEquals(emptyList<SectionFilter>(), nba("NBA-Besitzer genehmigen Expansion nach Las Vegas"))
    }

    @Test fun `Fußball-Filter nach Land`() {
        fun football(title: String, source: String = "kicker", teaser: String? = null) = filters(item(title, Section.FUSSBALL, source, teaser))
        assertEquals(listOf(SectionFilter.FUSSBALL_DEUTSCHLAND), football("Heidenheim klärt Schmidt-Nachfolge erst im neuen Jahr"))
        assertEquals(listOf(SectionFilter.FUSSBALL_ENGLAND), football("Ruiz verlässt Brighton nach nur vier Monaten"))
        assertEquals(listOf(SectionFilter.FUSSBALL_SPANIEN), football("Kuss-Eklat in Spanien: Urteil gegen Rubiales bestätigt"))
        assertEquals(listOf(SectionFilter.FUSSBALL_SCHWEIZ), football("Bescherung in der Super League – Wellness für Lugano"))
        assertEquals(listOf(SectionFilter.FUSSBALL_SPANIEN), football("Tore in weniger als 60 Sekunden", source = "LaLiga"))
        assertEquals(listOf(SectionFilter.FUSSBALL_DEUTSCHLAND), football("Er kehrt zurück", teaser = "Der Stürmer spielt wieder für Bochum."))
        assertEquals(emptyList<SectionFilter>(), football("Inter sorgt erst spät für Spannung: Lazio gewinnt Supercoppa"))
    }

    @Test fun `Filter für Deutschland und Energie`() {
        assertEquals(listOf(SectionFilter.BADEN_WUERTTEMBERG), filters(item("Neue Straßenbahn für Heidelberg", Section.DEUTSCHLAND)))
        assertEquals(listOf(SectionFilter.BUND), filters(item("Bundestag beschließt neues Wahlrecht", Section.DEUTSCHLAND)))
        assertEquals(listOf(SectionFilter.BADEN_WUERTTEMBERG), filters(item("Dank an Einsatzkräfte", Section.DEUTSCHLAND, teaser = "Baden-Württemberg dankt.", lean = Lean.AMTLICH)))
        fun energy(title: String) = filters(item(title, Section.ENERGIE, "heise")).single()
        assertEquals(SectionFilter.ENERGIE, energy("Wasserstoff aus Biomüll als Energiequelle"))
        assertEquals(SectionFilter.WISSENSCHAFT, energy("Megakamera des ELT empfängt erstes Licht"))
        assertEquals(SectionFilter.TECHNIK, energy("SK Hynix demonstriert NAND-Speicherchip mit 176 Lagen"))
        assertEquals(SectionFilter.TECHNIK, energy("Vorratsdatenspeicherung: Datenschützer kritisieren Beschluss"))
    }

    @Test fun `jede Meldung steht auf der Startseite höchstens einmal, auch neben der Lakers-Karte`() {
        val items = (0 until 12).map { item((if (it % 2 == 0) "Lakers " else "") + words(it), Section.NBA) }
        val edition = Ranking().edition(items, now)
        assertTrue(edition.lakers.isNotEmpty() && edition.lakers.all { SectionFilter.LAKERS.matches(it.lead) })
        val shown = (edition.top + edition.lakers + edition.today.values.flatten()).flatMap { it.items }.map { it.id }
        assertEquals(shown.distinct(), shown)
    }

    @Test fun `gefilterte Politikseiten halten die Regeln gegen die Bubble ein`() {
        val items = (0 until 16).map { item("Bundestag ${words(it)}" + if (it < 12) " Klimaschutz" else "", Section.DEUTSCHLAND, lean = if (it < 12) Lean.LINKS else Lean.KONSERVATIV_LIBERAL) }
        val first = Ranking(RankingSettings(FocusStrength.STARK)).edition(items, now).filtered.getValue(SectionFilter.BUND).take(10)
        assertTrue(first.count { it.focus != null } <= 5)
        assertTrue(first.count { it.lead.lean == Lean.KONSERVATIV_LIBERAL } >= 2)
    }

    /** REPORT=1 druckt die Zuordnung echter Meldungen aus dem letzten Lauf mit LIVE=1. */
    @Test fun `Zuordnung echter Meldungen`() {
        assumeTrue(System.getenv("REPORT") == "1")
        val names = SourceCatalog.all.associate { it.url to it }
        for (line in File("../app/build/ausgabe.tsv").readLines()) {
            val f = line.split('\t'); val source = names[f[1]] ?: continue
            for (section in f[4].split(',').mapNotNull(Section::of)) if (SectionFilter.of(section).isNotEmpty()) {
                val i = NewsItem(f[0], f[5], f[6], source.name, source.publisher, source.lean, f[2].toLong(), setOf(section), isVideo = f[3].isNotEmpty())
                println("F ${section.id} ${filters(i).joinToString("+") { it.name.substringAfter("FUSSBALL_") }.ifEmpty { "–" }} | ${f[5].take(100)}")
            }
        }
    }
}
