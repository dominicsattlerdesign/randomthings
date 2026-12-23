package de.morgennews.core

/** „Mehr davon“ oder „Weniger davon“ zu einer Meldung. */
data class Vote(val title: String, val source: String, val section: Section, val more: Boolean)

/**
 * Was die App aus „Mehr davon“ und „Weniger davon“ gelernt hat. Ein Tipp verschiebt wenig, erst mehrere wirken deutlich,
 * und jedes Gewicht hat eine feste Grenze.
 */
class Taste private constructor(val sections: Map<Section, Int>, val sources: Map<String, Int>, private val words: Map<String, Pair<String, Int>>) {
    /** Gelernte Stichwörter in lesbarer Form. */
    val topics: Map<String, Int> get() = words.values.toMap()
    val isEmpty: Boolean get() = sections.isEmpty() && sources.isEmpty() && words.isEmpty()

    fun section(section: Section): Int = sections[section] ?: 0

    /** Punkte für Quelle und Stichwörter, jeweils mit Begründung. */
    fun of(item: NewsItem): List<Points> = buildList {
        sources[item.source]?.let { add(points(it, "von ${item.source}")) }
        val known = keys(item.title).keys.mapNotNull(words::get)
        val sum = known.sumOf { it.second }.coerceIn(-MAX_WORDS, MAX_WORDS)
        if (sum != 0) add(points(sum, "zu „${known.maxBy { if (sum > 0) it.second else -it.second }.first}“"))
    }

    private fun points(value: Int, what: String) = Points("du willst ${if (value > 0) "mehr" else "weniger"} $what", value, Points.Kind.TASTE)

    companion object {
        const val MAX_SECTION = 4
        const val MAX_SOURCE = 6
        const val MAX_WORDS = 6
        val NONE = Taste(emptyMap(), emptyMap(), emptyMap())
        private val word = Regex("[\\p{L}\\d]+(?:-[\\p{L}\\d]+)*")

        /** Großgeschriebene Wörter der Überschrift: Grundform zu Schreibweise. */
        private fun keys(title: String): Map<String, String> =
            word.findAll(title).map { it.value }.filter { it.length > 3 && it[0].isUpperCase() }
                .mapNotNull { w -> Duplicates.words(w).joinToString("-").ifEmpty { null }?.let { it to w } }.toMap()

        fun of(votes: List<Vote>): Taste {
            fun <K> net(pairs: List<Pair<K, Int>>) = pairs.groupBy({ it.first }, { it.second }).mapValues { it.value.sum() }
            fun sign(v: Vote) = if (v.more) 1 else -1
            val shown = HashMap<String, String>()
            val words = net(votes.flatMap { v -> keys(v.title).map { (key, text) -> shown.putIfAbsent(key, text); key to sign(v) } })
            return Taste(
                net(votes.map { it.section to sign(it) }).mapValues { it.value.coerceIn(-MAX_SECTION, MAX_SECTION) }.filterValues { it != 0 },
                net(votes.map { it.source to sign(it) }).mapValues { (it.value * 2).coerceIn(-MAX_SOURCE, MAX_SOURCE) }.filterValues { it != 0 },
                // Ein einzelner Tipp sagt noch nicht, welches Wort gemeint war.
                words.filterValues { it >= 2 || it <= -2 }.mapValues { (key, n) -> shown.getValue(key) to n.coerceIn(-MAX_WORDS, MAX_WORDS) },
            )
        }
    }
}

/** Ein Schlüsselwort des Nutzers. Groß- und Kleinschreibung zählt nicht, übliche Endungen gelten mit. „*“ steht für beliebige weitere Buchstaben. */
data class Keyword(val text: String) {
    private val pattern = text.trim().split('*').joinToString("\\w*") { Regex.escape(it) }
        .let { wordRegex("(?<![\\p{L}\\d])$it(?:e|s|es|n|en|er|ern)?(?![\\p{L}\\d])") }

    fun matches(item: NewsItem) = listOfNotNull(item.title, item.teaser, item.foreignTitle, item.foreignTeaser).any(pattern::containsMatchIn)

    companion object {
        /** @return `null`, wenn zu wenig übrig bleibt. „*“ allein träfe alles. */
        fun of(input: String): Keyword? = input.trim().replace(Regex("\\s+"), " ").takeIf { it.count(Char::isLetterOrDigit) >= 2 }?.let(::Keyword)
    }
}
