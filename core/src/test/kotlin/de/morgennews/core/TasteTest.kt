package de.morgennews.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TasteTest {
    private val hour = 3_600_000L
    private val now = 1_000 * hour
    private var next = 0
    private fun word(n: Int) = "Thema" + ('a' + n / 26) + ('a' + n % 26) + " Vorgang" + ('a' + n % 26) + ('a' + n / 26)
    private fun item(title: String, section: Section = Section.DEUTSCHLAND, source: String = "Quelle ${next}", lean: Lean = Lean.MITTE, hours: Double = 1.0, teaser: String? = null) =
        NewsItem("id${next++}", title, teaser, source, source, lean, now - (hours * hour).toLong(), setOf(section))
    private fun page(items: List<NewsItem>, settings: RankingSettings, section: Section = Section.DEUTSCHLAND) = Ranking(settings).edition(items, now).sections.getValue(section)
    private fun votes(n: Int, title: String, source: String, section: Section, more: Boolean = true) = List(n) { Vote(title, source, section, more) }

    // Mehr davon, weniger davon

    @Test fun `ein Tipp verschiebt wenig, viele haben eine Grenze`() {
        val one = Taste.of(votes(1, "Trade perfekt", "ESPN", Section.NBA))
        assertEquals(1, one.section(Section.NBA))
        assertEquals(mapOf("ESPN" to 2), one.sources)
        assertTrue(one.topics.isEmpty())
        val many = Taste.of(votes(50, "Trade perfekt", "ESPN", Section.NBA, more = false))
        assertEquals(-Taste.MAX_SECTION, many.section(Section.NBA))
        assertEquals(mapOf("ESPN" to -Taste.MAX_SOURCE), many.sources)
        assertEquals(mapOf("Trade" to -Taste.MAX_WORDS), many.topics)
    }

    @Test fun `Mehr und Weniger heben sich auf`() =
        assertTrue(Taste.of(votes(2, "Trade", "ESPN", Section.NBA) + votes(2, "Trade", "ESPN", Section.NBA, more = false)).isEmpty)

    @Test fun `die Vorliebe ändert die Reihenfolge und steht in der Begründung`() {
        val a = item("Börsengang verschoben", Section.WIRTSCHAFT, "A", hours = 3.0)
        val b = item("Zinsen bleiben gleich", Section.WIRTSCHAFT, "B", hours = 4.0)
        assertEquals("A", page(listOf(a, b), RankingSettings(), Section.WIRTSCHAFT).first().lead.source)
        val more = page(listOf(a, b), RankingSettings(taste = Taste.of(votes(2, "Zinsen steigen", "B", Section.WIRTSCHAFT))), Section.WIRTSCHAFT)
        assertEquals("B", more.first().lead.source)
        assertTrue(more.first().why(), "du willst mehr von B" in more.first().why() && "du willst mehr zu „Zinsen“" in more.first().why() && "davon willst du mehr" in more.first().why())
        val less = page(listOf(a, b), RankingSettings(taste = Taste.of(votes(2, "Etwas", "A", Section.WIRTSCHAFT, more = false))), Section.WIRTSCHAFT)
        assertEquals(listOf("B", "A"), less.map { it.lead.source })
        assertTrue(less.last().why().endsWith("Abzug: du willst weniger von A."))
    }

    @Test fun `Weniger davon blendet nichts aus, auch nicht auf der Startseite`() {
        val items = (0 until 3).map { item(word(it), Section.KI, "A") }
        val edition = Ranking(RankingSettings(taste = Taste.of(votes(50, "x", "A", Section.KI, more = false)))).edition(items, now)
        assertEquals(3, edition.sections.getValue(Section.KI).size)
        assertEquals(3, (edition.top + edition.today.getValue(Section.KI)).size)
    }

    @Test fun `zwei Quellen zählen mehr als alle Vorlieben zusammen`() {
        val settings = RankingSettings(FocusStrength.STARK, taste = Taste.of(votes(50, "Mindestlohn", "taz", Section.DEUTSCHLAND)), always = listOf(Keyword("Mindestlohn")))
        for (age in 1..22) {
            val wish = item("SPD fordert höheren Mindestlohn in Stuttgart", source = "taz", lean = Lean.LINKS, hours = 0.1)
            val big = listOf(item("Erdbeben erschüttert Kölner Bucht", hours = age.toDouble()), item("Erdbeben erschüttert Kölner Bucht schwer", hours = age.toDouble()))
            val plain = page(listOf(wish) + big, RankingSettings(FocusStrength.AUS))
            if (plain.first().publishers == 2) assertEquals("$age Stunden", 2, page(listOf(wish) + big, settings).first().publishers)
        }
    }

    @Test fun `Weniger davon drückt in der Politik kein Ereignis, über das mehrere berichten`() {
        val big = listOf(item("Erdbeben erschüttert Kölner Bucht", source = "ZDF"), item("Erdbeben erschüttert Kölner Bucht schwer", source = "SWR"))
        val story = page(big, RankingSettings(taste = Taste.of(votes(9, "Erdbeben", "ZDF", Section.USA, more = false) + votes(9, "Erdbeben", "SWR", Section.USA, more = false)))).single()
        assertTrue(story.points.all { it.value >= 0 })
    }

    @Test fun `die Regeln gegen die Bubble haben Vorrang vor gelernten Vorlieben`() {
        val taste = Taste.of(votes(50, "Klimaschutz", "taz", Section.DEUTSCHLAND) + votes(50, "x", "WELT", Section.DEUTSCHLAND, more = false))
        for (section in Ranking.POLITICS) for (strength in FocusStrength.entries) {
            val left = (0 until 15).map { item("Klimaschutz ${word(it)}", section, "taz", Lean.LINKS, hours = 0.5) }
            val conservative = (0 until 3).map { item(word(20 + it), section, "WELT", Lean.KONSERVATIV_LIBERAL, hours = 23.0) }
            val middle = (0 until 8).map { item(word(30 + it), section, "ZDF", hours = 10.0) }
            val first = page(left + conservative + middle, RankingSettings(strength, taste = taste), section).take(10)
            assertTrue("$section $strength", first.count { it.favoured } <= 5)
            assertTrue("$section $strength", first.count { it.lead.lean == Lean.KONSERVATIV_LIBERAL } >= 2)
        }
    }

    // Schlüsselwörter

    private fun hit(keyword: String, title: String) = Keyword.of(keyword)!!.matches(item(title))

    @Test fun `ein Schlüsselwort trifft ganze Wörter mit üblichen Endungen`() {
        assertTrue(hit("trump", "Trumps Anwalt klagt"))
        assertTrue(hit("Übergewinn", "ÜBERGEWINNE besteuern"))
        assertTrue(hit("KI", "Neue KI-Regeln"))
        assertFalse(hit("KI", "Kind gerettet"))
        assertFalse(hit("Krypto", "Kryptowährung fällt"))
        assertTrue(hit("Krypto*", "Kryptowährung fällt"))
        assertTrue(hit("*währung", "Kryptowährungen fallen"))
        assertTrue(hit("FC  Bayern", "Der FC Bayern gewinnt"))
        for (bad in listOf("", " ", "*", "a", "**", "C++")) assertNull(bad, Keyword.of(bad))
    }

    @Test fun `nie blendet überall aus, auch über den Anriss und in Only Good News`() {
        val items = listOf(item("Königshaus feiert"), item("Große Feier", teaser = "Das Königshaus lädt ein."), item("Zinsen steigen", Section.WIRTSCHAFT), item("Königshaus pflanzt Wald", Section.GOOD_NEWS).copy(goodTopic = GoodTopic.NATUR))
        val edition = Ranking(RankingSettings(never = listOf(Keyword("Königshaus")))).edition(items, now)
        assertEquals(listOf("Zinsen steigen"), (edition.top + edition.today.values.flatten() + edition.sections.values.flatten()).map { it.lead.title }.distinct())
    }

    @Test fun `immer holt auch Älteres und hinten Stehendes auf die Seite und die Startseite`() {
        val fresh = (0 until 40).map { item(word(it), Section.KI, hours = 0.2) }
        val wanted = item("Roboter lernt laufen", Section.KI, hours = 40.0)
        assertFalse(page(fresh + wanted, RankingSettings(), Section.KI).any { it.lead.id == wanted.id })
        val edition = Ranking(RankingSettings(always = listOf(Keyword("roboter")))).edition(fresh + wanted, now)
        val page = edition.sections.getValue(Section.KI)
        assertEquals(21, page.size)
        assertEquals("roboter", page.single { it.lead.id == wanted.id }.keyword)
        assertTrue(edition.today.getValue(Section.KI).any { it.lead.id == wanted.id })
    }

    // Sparten und Schwerpunkte

    @Test fun `ausgeblendete Sparten liefern nichts, gemeinsame Meldungen bleiben in der anderen`() {
        val both = item("Telekom baut Rechenzentrum", Section.KI).copy(sections = setOf(Section.KI, Section.WIRTSCHAFT))
        val edition = Ranking(RankingSettings(hidden = setOf(Section.KI))).edition(listOf(both, item("Sprachmodell erschienen", Section.KI)), now)
        assertTrue(edition.sections.getValue(Section.KI).isEmpty())
        assertEquals(listOf(both.id), edition.sections.getValue(Section.WIRTSCHAFT).map { it.lead.id })
        assertEquals(listOf(Section.WIRTSCHAFT), edition.top.map { it.section })
    }

    @Test fun `eigene Schwerpunktthemen wirken, gelöschte nicht mehr`() {
        val items = listOf(item("Bienen kehren zurück"), item("Neues Museum öffnet"), item("Streik legt Bahn lahm"), item("Zoo wird umgebaut"))
        val page = page(items, RankingSettings(topics = listOf(FocusTopic("Bienen", emptySet(), listOf("Biene*")))))
        assertEquals(listOf("Bienen"), page.mapNotNull { it.focus })
        assertEquals("Bienen kehren zurück", page.first().lead.title)
    }
}
