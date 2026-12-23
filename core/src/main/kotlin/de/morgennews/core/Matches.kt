package de.morgennews.core

import java.time.DateTimeException
import java.time.LocalDate
import java.util.Locale

/** Was ein Video von einem Spiel zeigt. */
enum class RecapKind(val label: String) { SHORT("Zusammenfassung"), LONG("lange Zusammenfassung"), OTHER("weiteres Video") }

/**
 * Ein Spiel, wie es der Titel eines offiziellen Videos nennt.
 *
 * @param date bei der NBA das amerikanische Spieldatum aus dem Titel, beim Fußball `null`
 * @param away nur NBA: Das erste Team ist beim zweiten zu Gast.
 */
data class MatchVideo(val first: String, val second: String, val date: LocalDate?, val kind: RecapKind, val away: Boolean = false, val score: String? = null) {
    val teams: Set<String> get() = setOf(first, second)

    /** Verrät nie das Ergebnis. */
    val pairing: String get() = if (away) "$first bei den $second" else "$first – $second"
    val neutralTitle: String get() = "$pairing: ${kind.label}"
    val germanTitle: String get() = if (score == null) neutralTitle else "$pairing $score: ${kind.label}"

    /** Fertige Suche für den Fall, dass das Video in Deutschland gesperrt ist. */
    val search: String get() = "$first $second highlights" + date?.let { " " + it.month.getDisplayName(java.time.format.TextStyle.FULL, Locale.ENGLISH) + " ${it.dayOfMonth} ${it.year}" }.orEmpty()
}

/** Endstand eines NBA-Spiels, wie ihn ein Bericht nennt. */
data class GameResult(val winner: String, val loser: String, val points: String, val source: String)

/** Das jüngste Spiel der Lakers mit seiner Videozusammenfassung. */
data class LakersGame(val match: MatchVideo, val recap: NewsItem, val result: GameResult?)

/** Erkennt Spiele in Videotiteln und ordnet Videos und Berichte einander zu. Im Zweifel bleibt etwas unzugeordnet. */
object Matches {
    private const val HOUR = 3_600_000L
    private const val LAKERS = "Lakers"
    private val LAKERS_SOURCES = setOf("Lakers Nation", "Silver Screen and Roll")

    private val aliases: Map<String, String> = (
        "Hawks,Celtics,Nets,Hornets,Bulls,Cavaliers,Mavericks,Nuggets,Pistons,Warriors,Rockets,Pacers,Clippers,Lakers,Grizzlies,Heat,Bucks,Timberwolves,Pelicans,Knicks,Thunder,Magic,76ers,Suns," +
            "Trail Blazers,Kings,Spurs,Raptors,Jazz,Wizards"
        ).split(',').associateWith { it } + mapOf("Cavs" to "Cavaliers", "Mavs" to "Mavericks", "Sixers" to "76ers", "Wolves" to "Timberwolves", "Blazers" to "Trail Blazers")
    private val byUpper = aliases.mapKeys { it.key.uppercase() }
    private val team = aliases.keys.sortedByDescending { it.length }.joinToString("|") { "$it|${it.uppercase()}" }.let { "(?:$it)" }
    private val teamName = Regex("(?<![\\p{L}\\d])$team(?![\\p{L}\\d])")
    private val pairing = Regex("(?<![\\p{L}\\d])($team)\\s+(at|AT|@|vs\\.?|VS\\.?)\\s+($team)(?![\\p{L}\\d])")

    private val months = "January February March April May June July August September October November December".split(' ')
    private val date = Regex("\\b(${months.joinToString("|")}) (\\d{1,2}), (20\\d\\d)\\b", RegexOption.IGNORE_CASE)
    private val fullGame = Regex("\\bfull[ -]game highlights\\b", RegexOption.IGNORE_CASE)
    private val extended = Regex("\\bextended\\b", RegexOption.IGNORE_CASE)

    private fun canonical(name: String) = byUpper.getValue(name.uppercase())

    fun nbaTeams(text: String): Set<String> = teamName.findAll(text).mapTo(LinkedHashSet()) { canonical(it.value) }

    /** @param title Originaltitel. Ohne genau zwei Teams und ein Datum gibt es keine Zuordnung. */
    fun nba(title: String): MatchVideo? {
        val teams = nbaTeams(title)
        val day = date.findAll(title).toList().singleOrNull()?.let(::day)
        if (teams.size != 2 || day == null) return null
        val named = pairing.find(title)
        val kind = if (named == null || !fullGame.containsMatchIn(title)) RecapKind.OTHER else if (extended.containsMatchIn(title)) RecapKind.LONG else RecapKind.SHORT
        val (first, second) = named?.let { canonical(it.groupValues[1]) to canonical(it.groupValues[3]) } ?: (teams.first() to teams.last())
        return MatchVideo(first, second, day, kind, away = named != null && named.groupValues[2].lowercase().let { it == "at" || it == "@" })
    }

    private fun day(match: MatchResult): LocalDate? = try {
        LocalDate.of(match.groupValues[3].toInt(), 1 + months.indexOfFirst { it.equals(match.groupValues[1], ignoreCase = true) }, match.groupValues[2].toInt())
    } catch (_: DateTimeException) { null }

    private val recapWord = Regex("\\b(highlights|resumen|zusammenfassung)\\b", RegexOption.IGNORE_CASE)
    private val round = Regex("^(matchday|matchweek|md|jornada|runde|spieltag)\\b", RegexOption.IGNORE_CASE)
    private val scored = Regex("^(.{2,40}?) (\\d{1,2}) ?[-–:] ?(\\d{1,2}) (.{2,40})$")
    private val dashed = Regex("^([^–]{2,40}?) (?:-|–|vs\\.?|v) ([^–]{2,40})$")

    /** Titel wie „FC BAYERN - WERDER BREMEN | Highlights | …“ oder „CELTA 0 - 2 ATLÉTICO DE MADRID | RESUMEN …“. */
    fun football(title: String): MatchVideo? {
        val parts = title.split('|').map { it.trim() }
        if (parts.size < 2 || !recapWord.containsMatchIn(title)) return null
        val found = parts.filterNot { recapWord.containsMatchIn(it) || round.containsMatchIn(it) }.mapNotNull { part ->
            scored.find(part)?.destructured?.let { (a, x, y, b) -> MatchVideo(club(a), club(b), null, RecapKind.SHORT, score = "$x:$y") }
                ?: dashed.find(part)?.destructured?.let { (a, b) -> if (listOf(a, b).any { side -> side.count(Char::isLetter) < 2 || side.any { it in "!?:" } }) null else MatchVideo(club(a), club(b), null, RecapKind.SHORT) }
        }
        return found.singleOrNull()
    }

    private val small = setOf("DE", "LA", "EL", "DEL")

    /** „SC FREIBURG“ wird „SC Freiburg“, „ATLÉTICO DE MADRID“ wird „Atlético de Madrid“. */
    private fun club(name: String): String = if (name.any { it.isLowerCase() }) name.trim() else name.trim().split(' ').mapIndexed { i, word ->
        when {
            word == "VFB" -> "VfB"
            word == "VFL" -> "VfL"
            i > 0 && word in small -> word.lowercase()
            word.length <= 3 -> word
            word.startsWith("M'") || word.startsWith("M’") -> "M’gladbach"
            else -> word.lowercase().replaceFirstChar(Char::uppercase)
        }
    }.joinToString(" ")

    /** Ordnet nur Videos aus den Sportsparten ein. */
    fun of(item: NewsItem): MatchVideo? = if (!item.isVideo) null else of(item.originalTitle, item.sections)

    fun of(title: String, sections: Set<Section>): MatchVideo? = when {
        Section.NBA in sections -> nba(title)
        Section.FUSSBALL in sections -> football(title)
        else -> null
    }

    /** Mehrere Videos desselben Kanals zum selben Spiel stehen zusammen, vorn die kurze Zusammenfassung. Alles andere bleibt einzeln. */
    fun group(videos: List<NewsItem>): List<List<NewsItem>> {
        val groups = mutableListOf<MutableList<Pair<NewsItem, MatchVideo?>>>()
        for (video in videos) {
            val match = of(video)
            val same = if (match == null) null else groups.firstOrNull { g ->
                val (other, theirs) = g.first()
                theirs != null && other.publisher == video.publisher && sameGame(match, theirs) && (match.date != null || kotlin.math.abs(other.published - video.published) <= 72 * HOUR)
            }
            if (same != null) same += video to match else groups += mutableListOf(video to match)
        }
        return groups.flatMap { g ->
            // Ohne Zusammenfassung gibt es nichts, dem sich die übrigen Videos unterordnen könnten.
            if (g.size > 1 && g.none { it.second?.kind != RecapKind.OTHER }) g.map { listOf(it.first) }
            else listOf(g.sortedWith(compareBy<Pair<NewsItem, MatchVideo?>> { it.second?.kind }.thenByDescending { it.first.published }).map { it.first })
        }
    }

    private fun sameGame(a: MatchVideo, b: MatchVideo): Boolean =
        if (a.date != null || b.date != null) a.date == b.date && a.teams == b.teams else sameClub(a.first, b.first) && sameClub(a.second, b.second)

    private val filler = setOf("borussia", "real", "club", "deportivo", "sport", "sporting", "städte")

    /** „Borussia M’gladbach“ und „M’gladbach“ sind derselbe Verein, „Real Madrid“ und „Real Betis“ nicht. */
    private fun sameClub(a: String, b: String): Boolean {
        fun core(name: String) = name.lowercase().split(' ').filterTo(HashSet()) { it.length > 3 && it !in filler }
        return a.equals(b, ignoreCase = true) || core(a).let { x -> core(b).let { y -> x.isNotEmpty() && y.isNotEmpty() && (x.containsAll(y) || y.containsAll(x)) } }
    }

    private val outcome = wordRegex("\\b(wins?|won|beats?|defeat(s|ed)?|loss|lose[sd]?|lost|victor(y|ies)|comeback|rall(y|ied)|grades|recap|takeaways|scored|final|rout(s|ed)?|blowout|overtime|sieg\\w*|gewinn\\w*|gewann\\w*|niederlage\\w*|besieg\\w*)\\b")
    private val preview = wordRegex(
        "\\b(preview|how to watch|injury report|to sit|(rule|ruled|rules|ruling|remain|remains|listed) (\\w+ ){0,3}out|questionable|probable|doubtful|will (rest|sit|play|miss|face|host|visit|take on)|ahead of|" +
            "upcoming|tonight|betting|odds|predictions?|vorschau|empfangen heute)\\b",
    )
    private val weekdays = listOf("Monday", "Tuesday", "Wednesday", "Thursday", "Friday", "Saturday", "Sunday")

    /**
     * Welches der Spiele ein Bericht behandelt. Nötig sind genau die beiden Teams, ein Wort zum Ausgang und der passende Zeitraum;
     * genannte Wochentage müssen zum Spieltag passen. Kommen zwei Spiele infrage, bleibt der Bericht ohne Video.
     */
    fun gameOf(article: NewsItem, games: List<Pair<MatchVideo, NewsItem>>): Pair<MatchVideo, NewsItem>? {
        if (article.isVideo || Section.NBA !in article.sections) return null
        val title = article.originalTitle
        val text = "$title. ${article.originalTeaser.orEmpty()}"
        if (!outcome.containsMatchIn(text) || preview.containsMatchIn(text)) return null
        val implied = if (article.source in LAKERS_SOURCES) setOf(LAKERS) else emptySet()
        val teams = (nbaTeams(title) + implied).takeIf { it.size == 2 } ?: (nbaTeams(text) + implied).takeIf { it.size == 2 } ?: return null
        val days = weekdays.withIndex().filter { Regex("\\b${it.value}\\b").containsMatchIn(text) }.map { it.index + 1 }
        return games.filter { (match, video) ->
            match.teams == teams && article.published in video.published - 2 * HOUR..video.published + 40 * HOUR && (days.isEmpty() || match.date?.dayOfWeek?.value in days)
        }.singleOrNull()
    }

    private val winPoints = Regex("\\b(\\d{2,3})[-–](\\d{2,3})\\s+(?:(?:home|road|overtime|comeback|blowout) )?(win|victory|loss|defeat)\\b", RegexOption.IGNORE_CASE)

    /** Der Endstand steht nur fest, wenn ein Bericht Sieger, Verlierer und Punkte eindeutig nennt und kein anderer widerspricht. */
    fun result(match: MatchVideo, reports: List<NewsItem>): GameResult? {
        val found = reports.mapNotNull { report ->
            val sentences = listOf(report.originalTitle) + report.originalTeaser.orEmpty().split(Regex("(?<=[.!?])\\s+"))
            val points = sentences.flatMap { winPoints.findAll(it) }.map { it.groupValues[1].toInt() to it.groupValues[2].toInt() }.distinct().singleOrNull() ?: return@mapNotNull null
            if (points.toList().any { it !in 70..199 } || points.first == points.second) return@mapNotNull null
            val winner = sentences.mapNotNull { winner(it, match.teams) }.distinct().singleOrNull() ?: return@mapNotNull null
            GameResult(winner, match.teams.first { it != winner }, "${maxOf(points.first, points.second)}:${minOf(points.first, points.second)}", report.source)
        }
        return if (found.distinctBy { it.winner to it.points }.size == 1) found.first() else null
    }

    private val won = Regex("\\b(?:win|victory) (?:over|against|vs\\.?)\\s", RegexOption.IGNORE_CASE)
    private val lost = Regex("\\b(?:loss|defeat) (?:to|against|vs\\.?)\\s", RegexOption.IGNORE_CASE)

    private fun winner(sentence: String, teams: Set<String>): String? {
        val win = won.findAll(sentence).toList()
        val loss = lost.findAll(sentence).toList()
        val at = (win + loss).singleOrNull() ?: return null
        val before = nbaTeams(sentence.take(at.range.first))
        val after = nbaTeams(sentence.drop(at.range.last + 1))
        if (before.size != 1 || after.size != 1 || before + after != teams) return null
        return if (win.isNotEmpty()) before.single() else after.single()
    }

    /** Hängt an jeden Bericht die Zusammenfassung seines Spiels und sucht das letzte Spiel der Lakers. */
    class Assignment(items: List<NewsItem>) {
        private val games: List<Pair<MatchVideo, NewsItem>> = items.filter { Section.NBA in it.sections }.mapNotNull { item -> of(item)?.let { it to item } }
            .filter { it.first.kind != RecapKind.OTHER }
            .groupBy { it.first.teams to it.first.date }.values
            .map { videos -> videos.minWith(compareBy<Pair<MatchVideo, NewsItem>> { it.first.kind }.thenBy { it.second.published }) }
        private val reports: Map<NewsItem, List<NewsItem>> = items.mapNotNull { item -> gameOf(item, games)?.let { it.second to item } }.groupBy({ it.first }, { it.second })
        private val videos: Map<String, NewsItem> = reports.entries.flatMap { (video, list) -> list.map { it.id to video } }.toMap()

        fun attach(story: Story): Story = if (story.lead.isVideo) story else videos[story.lead.id]?.let { story.copy(video = it) } ?: story

        fun lakers(now: Long): LakersGame? = games.filter { LAKERS in it.first.teams && now - it.second.published <= 5 * 24 * HOUR }.maxByOrNull { it.first.date!! }
            ?.let { (match, video) -> LakersGame(match, video, result(match, reports[video].orEmpty())) }
    }
}
