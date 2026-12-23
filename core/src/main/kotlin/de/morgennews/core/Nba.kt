package de.morgennews.core

import java.time.DateTimeException
import java.time.Instant
import java.time.LocalDate
import java.time.OffsetDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

internal fun parseJson(text: String): JsonElement? = try { Json.parseToJsonElement(text) } catch (_: SerializationException) { null }
internal operator fun JsonElement?.get(key: String): JsonElement? = (this as? JsonObject)?.get(key)
internal fun JsonElement?.list(): List<JsonElement> = (this as? JsonArray).orEmpty()
internal fun JsonElement?.text(): String? = (this as? JsonPrimitive)?.takeIf { it.content != "null" }?.content
internal fun JsonElement?.number(): Double? = text()?.toDoubleOrNull()

enum class GameState { UPCOMING, LIVE, FINAL }

/** Ein NBA-Spiel aus dem Spielplan. Punkte stehen erst da, wenn es läuft. */
data class NbaGame(val start: Long, val home: String, val away: String, val homePoints: Int?, val awayPoints: Int?, val state: GameState, val overtime: Boolean = false) {
    /** Spieltag in Nordamerika. Ein Spiel um 4 Uhr deutscher Zeit gehört zum Vortag. */
    val day: LocalDate get() = Instant.ofEpochMilli(start).atZone(EASTERN).toLocalDate()
    val winner: String? get() = if (state != GameState.FINAL || homePoints == null || awayPoints == null || homePoints == awayPoints) null else if (homePoints > awayPoints) home else away
    fun has(team: String) = home == team || away == team

    /** „Lakers gewinnen 112:104“ */
    val result: GameResult? get() = winner?.let { GameResult(it, if (it == home) away else home, "${maxOf(homePoints!!, awayPoints!!)}:${minOf(homePoints, awayPoints)}", "ESPN") }

    companion object { internal val EASTERN: ZoneId = ZoneId.of("America/New_York") }
}

data class NbaRow(val rank: Int, val team: String, val wins: Int, val losses: Int, val behind: String, val streak: String)

/** Ergebnisse und Tabelle, wie sie die App zeigt und speichert. */
data class NbaBoard(val games: List<NbaGame> = emptyList(), val west: List<NbaRow> = emptyList(), val east: List<NbaRow> = emptyList()) {
    /** Der jüngste Spieltag, an dem schon gespielt wurde, mit allen seinen Spielen. */
    val latestDay: List<NbaGame> get() {
        val day = games.filter { it.state != GameState.UPCOMING }.maxOfOrNull { it.day } ?: return emptyList()
        return games.filter { it.day == day }.sortedWith(compareByDescending<NbaGame> { it.has(LAKERS) }.thenBy { it.start })
    }

    val lastLakersGame: NbaGame? get() = games.filter { it.state == GameState.FINAL && it.has(LAKERS) }.maxByOrNull { it.start }

    fun resultOf(match: MatchVideo): GameResult? = games.firstOrNull { it.day == match.date && setOf(it.home, it.away) == match.teams }?.result

    fun encode(): String = (
        games.map { listOf("s", it.start, it.home, it.away, it.homePoints ?: "", it.awayPoints ?: "", it.state.name, it.overtime) } +
            west.map { listOf("w", it.rank, it.team, it.wins, it.losses, it.behind, it.streak) } + east.map { listOf("o", it.rank, it.team, it.wins, it.losses, it.behind, it.streak) }
        ).joinToString("\n") { it.joinToString("\t") }

    companion object {
        const val LAKERS = "Lakers"
        const val SERVICE = "https://site.api.espn.com"
        fun tableUrl(service: String = SERVICE) = "$service/apis/v2/sports/basketball/nba/standings"

        /** Heute und die drei Tage davor, nach amerikanischem Datum. Mehrere Tage in einem Abruf lehnt der Dienst ab. */
        fun gamesUrls(now: Instant, service: String = SERVICE): List<String> {
            val today = now.atZone(NbaGame.EASTERN).toLocalDate()
            return (0L..3L).map { "$service/apis/site/v2/sports/basketball/nba/scoreboard?dates=${today.minusDays(it).format(DateTimeFormatter.BASIC_ISO_DATE)}" }
        }

        /** `null`, wenn die Antwort kein Spielplan ist. */
        fun games(json: String): List<NbaGame>? = (parseJson(json)["events"] as? JsonArray)?.mapNotNull { event ->
            val match = event["competitions"].list().firstOrNull()
            val start = (match["date"] ?: event["date"]).text()?.let(::instant) ?: return@mapNotNull null
            val type = (match["status"] ?: event["status"])["type"]
            val state = when (type["state"].text()) {
                "pre" -> GameState.UPCOMING
                "in" -> GameState.LIVE
                // Auch verschobene und abgesagte Spiele stehen auf „post“.
                "post" -> if (type["completed"].text() == "true") GameState.FINAL else return@mapNotNull null
                else -> return@mapNotNull null
            }
            val sides = match["competitors"].list().associateBy { it["homeAway"].text() }
            fun points(side: String) = if (state == GameState.UPCOMING) null else sides[side]["score"].text()?.toIntOrNull()
            NbaGame(
                start, name(sides["home"]["team"]) ?: return@mapNotNull null, name(sides["away"]["team"]) ?: return@mapNotNull null, points("home"), points("away"), state,
                overtime = state == GameState.FINAL && listOf("detail", "shortDetail").any { "OT" in type[it].text().orEmpty() },
            )
        }

        /** Westen und Osten. `null`, wenn die Antwort keine Tabelle ist. */
        fun table(json: String): Pair<List<NbaRow>, List<NbaRow>>? {
            val halves = parseJson(json)["children"].list().associateBy { it["name"].text().orEmpty() }
            fun rows(half: String): List<NbaRow> = halves.entries.firstOrNull { it.key.startsWith(half) }?.value["standings"]["entries"].list().mapNotNull { entry ->
                val stats = entry["stats"].list().associateBy { it["name"].text() ?: it["type"].text().orEmpty() }
                fun stat(name: String) = stats[name]
                NbaRow(
                    stat("playoffSeed")["value"].number()?.toInt() ?: 0, name(entry["team"]) ?: return@mapNotNull null,
                    stat("wins")["value"].number()?.toInt() ?: return@mapNotNull null, stat("losses")["value"].number()?.toInt() ?: return@mapNotNull null,
                    stat("gamesBehind")["displayValue"].text()?.replace('.', ',')?.takeIf { it != "0" && it != "-" } ?: "–", streak(stat("streak")["displayValue"].text()),
                )
            }.sortedWith(compareBy<NbaRow> { if (it.rank > 0) it.rank else 99 }.thenByDescending { it.wins.toDouble() / maxOf(it.wins + it.losses, 1) }).mapIndexed { i, row -> row.copy(rank = i + 1) }
            return (rows("West") to rows("East")).takeIf { it.first.isNotEmpty() && it.second.isNotEmpty() }
        }

        /** „W4“ heißt vier Siege in Folge. */
        private fun streak(text: String?) = text?.let { Regex("([WL])(\\d+)").matchEntire(it) }?.destructured?.let { (kind, count) -> "$count ${if (kind == "W") "S" else "N"}" } ?: "–"

        private fun name(team: JsonElement?): String? = listOf("name", "shortDisplayName", "displayName").firstNotNullOfOrNull { key -> team[key].text()?.let { Matches.nbaTeams(it).singleOrNull() } } ?: team["shortDisplayName"].text()

        private fun instant(text: String): Long? = try { OffsetDateTime.parse(text).toInstant().toEpochMilli() } catch (_: DateTimeException) { null }

        fun decode(text: String): NbaBoard {
            val lines = text.split('\n').map { it.split('\t') }
            fun rows(kind: String) = lines.filter { it.size == 7 && it[0] == kind }.map { NbaRow(it[1].toInt(), it[2], it[3].toInt(), it[4].toInt(), it[5], it[6]) }
            return NbaBoard(
                lines.filter { it.size == 8 && it[0] == "s" }.map { NbaGame(it[1].toLong(), it[2], it[3], it[4].toIntOrNull(), it[5].toIntOrNull(), GameState.valueOf(it[6]), it[7] == "true") }, rows("w"), rows("o"),
            )
        }
    }
}
