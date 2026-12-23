package de.morgennews.core

import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import org.junit.Test
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull

class MorningTest {
    private val plan = MorningSettings(weekday = LocalTime.of(6, 30), weekend = LocalTime.of(8, 15))
    private fun next(now: String) = MorningPlan.next(Instant.parse(now), plan).toString()

    @Test fun `werktags und am Wochenende gelten eigene Uhrzeiten`() {
        assertEquals("2026-12-23T05:30:00Z", next("2026-12-23T05:29:59Z"))
        assertEquals("2026-12-24T05:30:00Z", next("2026-12-23T05:30:00Z"))
        assertEquals("2026-12-26T07:15:00Z", next("2026-12-25T12:00:00Z")) // Freitag auf Samstag
        assertEquals("2026-12-28T05:30:00Z", next("2026-12-27T12:00:00Z")) // Sonntag auf Montag
        // In Deutschland ist schon Donnerstag, in UTC noch Mittwoch.
        assertEquals("2026-12-24T05:30:00Z", next("2026-12-23T23:30:00Z"))
    }

    @Test fun `die Zeitumstellung verschiebt die Uhrzeit nicht`() {
        assertEquals("2027-03-27T07:15:00Z", next("2027-03-26T12:00:00Z"))
        assertEquals("2027-03-28T06:15:00Z", next("2027-03-27T12:00:00Z"))
        assertEquals("2027-10-31T07:15:00Z", next("2027-10-30T12:00:00Z"))
        // 2:30 Uhr gibt es in dieser Nacht nicht, dann eben 3:30 Uhr.
        assertEquals("2027-03-28T01:30:00Z", MorningPlan.on(LocalDate.of(2027, 3, 28), plan.copy(weekend = LocalTime.of(2, 30))).toString())
    }

    @Test fun `Verpasstes wird nur am selben Vormittag und nur einmal nachgeholt`() {
        fun missed(now: String, shown: String?) = MorningPlan.missed(Instant.parse(now), plan, shown?.let(Instant::parse))?.toString()
        assertEquals("2026-12-23T05:30:00Z", missed("2026-12-23T07:00:00Z", "2026-12-22T05:30:00Z"))
        assertEquals("2026-12-23T05:30:00Z", missed("2026-12-23T07:00:00Z", null))
        assertNull(missed("2026-12-23T07:00:00Z", "2026-12-23T05:30:01Z"))
        assertNull(missed("2026-12-23T05:00:00Z", null))
        assertNull(missed("2026-12-23T09:00:00Z", null))
    }

    private fun story(id: String, title: String, section: Section) =
        Story(NewsItem(id = id, title = title, teaser = null, source = "Q", publisher = "Q", lean = Lean.KEINE, published = 0, sections = setOf(section), link = "https://a.de/$id"), emptyList(), section, emptyList())

    private val good = listOf(story("g1", "Wale kehren zurück", Section.GOOD_NEWS), story("g2", "Schule eröffnet", Section.GOOD_NEWS))
    private val top = listOf(story("n", "Lakers gewinnen 109:108", Section.NBA)) + (1..6).map { story("$it", "Meldung $it", Section.DEUTSCHLAND) }
    private val edition = Edition(top, mapOf(Section.GOOD_NEWS to good), mapOf(Section.GOOD_NEWS to good))

    @Test fun `fünf Schlagzeilen und eine gute Nachricht`() {
        val b = Briefing.of(edition, onlyGoodNews = false, hideResults = false)
        assertEquals(Briefing("Lakers gewinnen 109:108", listOf("Lakers gewinnen 109:108", "Meldung 1", "Meldung 2", "Meldung 3", "Meldung 4"), "Wale kehren zurück", Section.HEUTE), b)
    }

    @Test fun `verborgene Ergebnisse bleiben auch hier verborgen`() {
        val b = Briefing.of(edition, onlyGoodNews = false, hideResults = true)
        assertEquals("NBA: Meldung mit möglichem Ergebnis", b.title)
        assertEquals(false, b.toString().contains("109"))
    }

    @Test fun `nur Good News erwähnt nichts anderes`() {
        assertEquals(Briefing("Wale kehren zurück", listOf("Wale kehren zurück", "Schule eröffnet"), null, Section.GOOD_NEWS), Briefing.of(edition, onlyGoodNews = true, hideResults = false))
        assertEquals("Guten Morgen!", Briefing.of(Edition(top, emptyMap(), emptyMap()), onlyGoodNews = true, hideResults = false).title)
    }

    // Widget

    @Test fun `das Widget hat drei Schlagzeilen je Ansicht, Good News ohne Hinweis auf anderes`() {
        val w = WidgetContent.of(edition, 5)
        assertEquals(listOf("Lakers gewinnen 109:108", "Meldung 1", "Meldung 2"), w.today.map { it.title(false) })
        assertEquals("NBA · Q", w.today[0].label)
        assertEquals(listOf("Wale kehren zurück" to "Q", "Schule eröffnet" to "Q"), w.good.map { it.title to it.label })
    }

    @Test fun `eine verdeckte Schlagzeile verrät nichts und öffnet nicht den Artikel`() {
        val (game, other) = WidgetContent.of(edition, 5).today
        assertEquals("NBA: Meldung mit möglichem Ergebnis", game.title(true))
        assertEquals(listOf(false, true, true), listOf(game.opensArticle(true), game.opensArticle(false), other.opensArticle(true)))
    }
}
