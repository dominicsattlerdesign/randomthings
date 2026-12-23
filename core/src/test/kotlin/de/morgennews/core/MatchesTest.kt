package de.morgennews.core

import java.time.Instant
import java.time.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class MatchesTest {
    private var next = 0
    private fun at(time: String) = Instant.parse("2026-12-${time}:00Z").toEpochMilli()
    private fun item(title: String, time: String, source: String = "ESPN NBA", teaser: String? = null, video: Boolean = false, section: Section = Section.NBA) =
        NewsItem("id${next++}", title, teaser, source, source, Lean.KEINE, at(time), setOf(section) + if (video) setOf(Section.VIDEOS) else emptySet(), isVideo = video)
    private fun recap(title: String, time: String) = item(title, time, "NBA", video = true)

    private val pacers = recap("PACERS at LAKERS | FULL GAME HIGHLIGHTS | December 21, 2026", "22T05:53")
    private val nuggets = recap("NUGGETS at CLIPPERS | FULL GAME HIGHLIGHTS | December 21, 2026", "22T06:09")
    private val long = recap("EXTENDED: PACERS at LAKERS | FULL GAME HIGHLIGHTS | December 21, 2026", "22T06:56")

    private fun videoFor(article: NewsItem, vararg videos: NewsItem) =
        Matches.Assignment(listOf(article) + videos).attach(Story(article, emptyList(), Section.NBA, emptyList())).video

    @Test fun `NBA-Videotitel nennen Teams, Datum und Art`() {
        assertEquals(MatchVideo("Pacers", "Lakers", LocalDate.of(2026, 12, 21), RecapKind.SHORT, away = true), Matches.nba(pacers.title))
        assertEquals("Pacers bei den Lakers: lange Zusammenfassung", Matches.nba(long.title)?.germanTitle)
        assertEquals(RecapKind.OTHER, Matches.nba("Final 4:26 INSANE ENDING Pacers at Lakers | December 21, 2026")?.kind)
        assertEquals(setOf("Trail Blazers", "76ers"), Matches.nba("TRAIL BLAZERS at 76ERS | FULL GAME HIGHLIGHTS | January 3, 2027")?.teams)
    }

    @Test fun `ohne beide Teams und Datum gibt es keine Zuordnung`() {
        for (title in listOf(
            "Luka Dončić WAS IN HIS BAG With 39 PTS vs Pacers | December 21, 2026", "NBA's Nightly Recap | December 21, 2026", "Lakers EPIC 13-PT 4TH QTR Christmas Day Comeback UNCUT | 25th Anniversary",
            "The Timberwolves & Nuggets EPIC OT Christmas Day Ending", "Best of Lakers, Pacers and Bulls | December 21, 2026", "PACERS at LAKERS | FULL GAME HIGHLIGHTS | February 31, 2026",
        )) assertNull(title, Matches.nba(title))
    }

    @Test fun `Fußballtitel aus vier Kanälen`() {
        fun title(t: String) = Matches.football(t)?.germanTitle
        assertEquals("FC Bayern – Werder Bremen: Zusammenfassung", title("Back To Their Old Selves! | FC BAYERN - WERDER BREMEN | Highlights | Matchday 14 – Bundesliga"))
        assertEquals("SC Freiburg – VfB Stuttgart: Zusammenfassung", title("LAST MINUTE-Decision in Derby! | SC FREIBURG - VFB STUTTGART | Highlights | Matchday 14 – Bundesliga"))
        assertEquals("Celta – Atlético de Madrid 0:2: Zusammenfassung", title("CELTA 0 - 2 ATLÉTICO DE MADRID | RESUMEN LALIGA EA SPORTS"))
        assertEquals("Servette FC – BSC Young Boys: Zusammenfassung", title("Servette FC - BSC Young Boys | Highlights - Super League 2026/27 - Runde 18 | SRF Sport"))
        for (other in listOf("ALL HIGHLIGHTS | BUNDESLIGA | MATCHDAY 14", "Bayern back on track against Bremen! ⚽ FCBSVW REF CAM 📹", "TODOS LOS GOLES de la JORNADA 17 | LALIGA EA SPORTS 2026/27",
            "ALL The Weekend's Goals From Matchweek 16 | 2026/27 Premier League Highlights", "Liverpool Win The Title In Style! | Liverpool v Tottenham Hotspur 2024/25")) assertNull(other, Matches.football(other))
    }

    @Test fun `Berichte bekommen das Video ihres Spiels`() {
        fun check(expected: NewsItem?, article: NewsItem) = assertEquals(article.title, expected, videoFor(article, long, pacers, nuggets))
        check(pacers, item("Jake LaRavia Breaks Down Final Stop To Secure Lakers Win Over Pacers", "22T16:45", "Lakers Nation"))
        check(pacers, item("Luka Dončić credited the energy from the fans as a key reason for comeback vs. Pacers", "22T20:15", "Silver Screen and Roll", "The Lakers trail only the Houston Rockets at home."))
        check(nuggets, item("Aaron Gordon vows to 'kill Denver'", "22T23:02", teaser = "Rui Hachimura scored 23 points as the Nuggets rolled to a 126-88 win over the Clippers."))
        check(null, item("76ers, already without Embiid, rule LeBron out Wednesday vs. Rockets", "22T23:02"))
        check(null, item("Lakers vs. Pacers preview: How to watch, a chance for a win", "22T23:00"))
        check(null, item("Lakers beat Pacers", "20T23:00"))
        check(null, item("Lakers beat Pacers on Friday", "22T12:00"))
        check(null, item("Lakers beat Timberwolves", "22T12:00"))
        check(null, item("NBA roundup: Lakers, Pacers, Nuggets and Clippers win and lose", "22T12:00"))
    }

    @Test fun `bei zwei möglichen Spielen bleibt der Bericht ohne Video`() {
        val rematch = recap("LAKERS at PACERS | FULL GAME HIGHLIGHTS | December 22, 2026", "23T04:00")
        assertNull(videoFor(item("Lakers beat Pacers again", "23T05:00"), pacers, rematch))
        assertEquals(rematch, videoFor(item("Lakers beat Pacers on Tuesday", "23T05:00"), pacers, rematch))
    }

    @Test fun `Videos zum selben Spiel stehen zusammen, die kurze Fassung vorn`() {
        val end = recap("Final 4:26 INSANE ENDING Pacers at Lakers | December 21, 2026", "22T05:59")
        assertEquals(listOf(listOf(pacers, long, end), listOf(nuggets)), Matches.group(listOf(long, nuggets, end, pacers)))
        fun ball(title: String, time: String, source: String = "Bundesliga") = item(title, time, source, video = true, section = Section.FUSSBALL)
        val a = ball("DRAMA! | SCHALKE 04 - M'GLADBACH | Highlights | MD 14", "20T20:32")
        val b = ball("AT HOME! | SCHALKE 04 - BORUSSIA M'GLADBACH | Highlights | MD 14", "20T23:00")
        val c = ball("Wow! | BORUSSIA DORTMUND - SCHALKE 04 | Highlights | MD 14", "20T23:00")
        assertEquals(listOf(listOf(b, a), listOf(c)), Matches.group(listOf(a, b, c)))
    }

    @Test fun `Endstand nur bei eindeutigem Bericht`() {
        val report = item("Lakers defense saves the day again in win over Pacers", "22T05:34", "Silver Screen and Roll", "The Lakers were forced into another tight game against a gritty Pacers team, where they gutted out a 109-108 win on Monday.")
        fun game(vararg reports: NewsItem) = Matches.Assignment(reports.toList() + pacers + long).lakers(at("22T23:00"))
        assertEquals(GameResult("Lakers", "Pacers", "109:108", "Silver Screen and Roll"), game(report)?.result)
        assertEquals(pacers, game(report)?.recap)
        assertNull(game(item("Lakers trail 101-88 before win over Pacers", "22T08:00"))?.result)
        assertNull(game(report, item("Lakers cruise", "22T08:00", teaser = "The Lakers rolled to a 126-88 win over the Pacers."))?.result)
        assertEquals("Pacers", game(item("Lakers slump", "22T08:00", teaser = "The Lakers suffered a 99-120 loss to the Pacers."))?.result?.winner)
        assertNotNull(game()); assertNull(Matches.Assignment(listOf(pacers)).lakers(at("28T23:00")))
    }

    @Test fun `verdeckte Meldungen verraten nichts`() {
        assertEquals(Cover("Pacers bei den Lakers: Zusammenfassung", true), Spoilers.cover(pacers))
        val spain = item("ATHLETIC CLUB 2 - 1 REAL BETIS | RESUMEN LALIGA EA SPORTS", "21T22:13", "LaLiga", video = true, section = Section.FUSSBALL)
        assertEquals(Cover("Athletic Club – Real Betis: Zusammenfassung", true), Spoilers.cover(spain))
        assertEquals(false, Spoilers.cover(recap("Luka Dončić WAS IN HIS BAG With 39 PTS vs Pacers | December 21, 2026", "22T05:57"))?.opensDirectly)
        fun ball(title: String, teaser: String? = null) = Spoilers.cover(item(title, "20T12:00", "kicker", teaser, section = Section.FUSSBALL))
        for (title in listOf("Bayern schlägt Bremen", "Nkunkus Doppelpack versenkt Dortmund", "Schalke jubelt im Heimspiel", "Freiburg – Stuttgart 1:0", "Ausgleich in letzter Minute", "Dortmund verliert die Tabellenführung")) assertNotNull(title, ball(title))
        assertNotNull(ball("Stimmen aus Leipzig", "Nach dem 3:1 sprach der Trainer."))
        assertNull(ball("Neymar bleibt bei Santos")); assertNull(ball("Heidenheim klärt die Nachfolge des Trainers"))
        assertNull(Spoilers.cover(item("Merz gewinnt Abstimmung", "20T12:00", section = Section.DEUTSCHLAND)))
    }

    @Test fun `Suche ist fertig ausgefüllt`() {
        assertEquals("Pacers Lakers highlights December 21 2026", Matches.nba(pacers.title)?.search)
        assertTrue(Matches.football("X | FC BAYERN - WERDER BREMEN | Highlights")!!.search.startsWith("FC Bayern Werder Bremen"))
    }
}
