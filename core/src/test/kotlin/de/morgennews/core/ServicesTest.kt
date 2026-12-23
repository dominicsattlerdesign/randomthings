package de.morgennews.core

import java.time.Instant
import java.time.LocalDate
import org.junit.Test
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue

/** Ergebnisse, Tabelle und Wetter. Der Aufbau der Antworten folgt den Schnittstellen von ESPN und Open-Meteo. */
class ServicesTest {
    private fun event(date: String, home: String, away: String, points: Pair<Int, Int>, state: String, completed: Boolean = state == "post", detail: String = "Final") =
        """{"date":"$date","competitions":[{"date":"$date","status":{"type":{"state":"$state","completed":$completed,"detail":"$detail"}},"competitors":[
            {"homeAway":"home","score":"${points.first}","team":{"name":"$home","displayName":"X $home"}},{"homeAway":"away","score":"${points.second}","team":{"name":"$away","displayName":"X $away"}}]}]}"""

    private val games = """{"events":[
        ${event("2026-12-22T00:30Z", "Celtics", "Heat", 99 to 101, "post")},
        ${event("2026-12-23T00:30Z", "Knicks", "Bulls", 120 to 118, "post", detail = "Final/OT")},
        ${event("2026-12-23T03:30Z", "Lakers", "Nuggets", 112 to 104, "post")},
        ${event("2026-12-23T03:00Z", "Suns", "Kings", 0 to 0, "post", completed = false, detail = "Postponed")},
        ${event("2026-12-24T00:30Z", "Trail Blazers", "Jazz", 0 to 0, "pre")}]}"""

    @Test fun `zeigt den letzten Spieltag mit den Lakers zuerst`() {
        val board = NbaBoard(NbaBoard.games(games)!!)
        assertEquals("Das verschobene Spiel fehlt", 4, board.games.size)
        assertEquals(listOf("Lakers", "Knicks"), board.latestDay.map { it.home })
        assertEquals(LocalDate.of(2026, 12, 22), board.latestDay.first().day)
        assertEquals("112:104", board.lastLakersGame?.result?.points)
        assertTrue(board.latestDay[1].overtime)
        assertNull(board.games.last().homePoints)
        assertEquals("Heat", board.games.first().winner)
    }

    @Test fun `laufende Spiele zählen zum Tag, haben aber keinen Sieger`() {
        val board = NbaBoard(NbaBoard.games("""{"events":[${event("2026-12-24T00:30Z", "Jazz", "Suns", 50 to 48, "in")}]}""")!!)
        assertEquals(GameState.LIVE, board.latestDay.single().state)
        assertNull(board.latestDay.single().result)
    }

    private fun entry(team: String, seed: Int, wins: Int, losses: Int, behind: String, streak: String) =
        """{"team":{"name":"$team"},"stats":[{"name":"playoffSeed","value":$seed.0},{"name":"wins","value":$wins.0},{"name":"losses","value":$losses.0},{"name":"gamesBehind","displayValue":"$behind"},{"name":"streak","displayValue":"$streak"}]}"""

    private val table = """{"children":[{"name":"Eastern Conference","standings":{"entries":[${entry("Knicks", 1, 20, 8, "-", "W4")}]}},
        {"name":"Western Conference","standings":{"entries":[${entry("Lakers", 2, 19, 9, "1.5", "L1")},${entry("Thunder", 1, 21, 8, "-", "W2")}]}}]}"""

    @Test fun `liest die Tabelle nach Platz`() {
        val (west, east) = NbaBoard.table(table)!!
        assertEquals(listOf(NbaRow(1, "Thunder", 21, 8, "–", "2 S"), NbaRow(2, "Lakers", 19, 9, "1,5", "1 N")), west)
        assertEquals("Knicks", east.single().team)
        val board = NbaBoard(NbaBoard.games(games)!!, west, east)
        assertEquals(board, NbaBoard.decode(board.encode()))
        assertEquals(NbaBoard(), NbaBoard.decode(NbaBoard().encode()))
    }

    @Test fun `Unerwartetes gilt als keine Antwort`() {
        for (text in listOf("", "<html>", "[]", "{}", "null", """{"events":3}""")) {
            assertNull(NbaBoard.games(text)); assertNull(NbaBoard.table(text)); assertNull(DayWeather.parse(text))
        }
        assertEquals(emptyList<NbaGame>(), NbaBoard.games("""{"events":[]}"""))
    }

    /** DIENST=Ordner mit echten Antworten (tag.json, tabelle.json) */
    @Test fun `versteht echte Antworten`() {
        val folder = System.getenv("DIENST")
        org.junit.Assume.assumeTrue(folder != null)
        val board = NbaBoard(NbaBoard.games(java.io.File(folder, "tag.json").readText())!!)
        val (west, east) = NbaBoard.table(java.io.File(folder, "tabelle.json").readText())!!
        (board.latestDay + west + east).forEach(::println)
        assertEquals(listOf(15, 15), listOf(west.size, east.size))
        val day = DayWeather.parse(java.io.File(folder, "wetter.json").readText())!!
        println(day.copy(hours = day.ahead(14)))
        assertEquals(24, day.hours.size)
    }

    @Test fun `der Abruf reicht über drei Tage nach amerikanischem Datum`() {
        assertEquals(listOf("20261222", "20261221", "20261220", "20261219"), NbaBoard.gamesUrls(Instant.parse("2026-12-23T04:00:00Z")).map { it.substringAfter("dates=") })
    }

    private val forecast = """{"current":{"temperature_2m":-0.4,"weather_code":3},"daily":{"time":["2026-12-23"],"weather_code":[61],"temperature_2m_max":[4.6],"temperature_2m_min":[-2.2],"precipitation_probability_max":[70]},
        "hourly":{"time":[${(0..23).joinToString { "\"2026-12-23T%02d:00\"".format(it) }}],"temperature_2m":[${(0..23).joinToString()}],"precipitation_probability":[${(0..23).joinToString { "10" }}],"weather_code":[${(0..23).joinToString { "61" }}]}}"""

    @Test fun `liest das Wetter und zeigt nur den Rest des Tages`() {
        val day = DayWeather.parse(forecast)!!
        assertEquals(listOf(0, -2, 5, 70), listOf(day.now, day.min, day.max, day.rain))
        assertEquals(listOf(15, 18, 21), day.ahead(13).map { it.hour })
        assertTrue(day.ahead(22).isEmpty())
        assertEquals(10, day.rainFrom(0))
        assertEquals(70, day.copy(hours = emptyList()).rainFrom(0))
        assertEquals(day, DayWeather.decode(day.encode()))
        assertNull(DayWeather.decode("Unsinn"))
        assertEquals("Bedeckt", DayWeather.describe(day.code))
    }

    @Test fun `der Wetterdienst erfährt nur den gerundeten Ort`() {
        val url = DayWeather.url(47.376887, -8.541694)
        assertTrue("latitude=47.4&longitude=-8.5&" in url && "forecast_days=1" in url)
        assertFalse("47.37" in url)
    }
}
