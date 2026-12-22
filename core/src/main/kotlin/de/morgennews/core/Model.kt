package de.morgennews.core

import java.time.Instant

/** Die Sparten in der Standardreihenfolge des Menüs. */
enum class Section(val id: String, val title: String) {
    HEUTE("heute", "Heute"),
    GOOD_NEWS("goodnews", "Only Good News"),
    NBA("nba", "NBA"),
    DEUTSCHLAND("deutschland", "Deutschland"),
    SCHWEIZ("schweiz", "Schweiz"),
    USA("usa", "USA"),
    FUSSBALL("fussball", "Fußball"),
    ENERGIE("energie", "Energie & Technik"),
    WIRTSCHAFT("wirtschaft", "Wirtschaft"),
    KI("ki", "KI"),
    TIEFGANG("tiefgang", "Tiefgang"),
    VIDEOS("videos", "Videos");

    /** Wie viele Tage Meldungen dieser Sparte aufbewahrt werden. */
    val keepDays: Long get() = if (this == GOOD_NEWS || this == TIEFGANG) 14 else 7

    companion object {
        fun of(id: String): Section? = entries.find { it.id == id }
    }
}

/** Grobe, vom Nutzer änderbare Einordnung einer Quelle. */
enum class Lean(val id: String, val label: String) {
    LINKS("links", "eher links"),
    MITTE("mitte", "Mitte"),
    KONSERVATIV_LIBERAL("konservativ-liberal", "konservativ oder wirtschaftsliberal"),
    AMTLICH("amtlich", "amtliche Mitteilungen"),
    KEINE("-", "ohne Einordnung");

    companion object {
        fun of(id: String): Lean = entries.find { it.id == id } ?: KEINE
    }
}

data class Source(
    val name: String,
    val url: String,
    val language: String,
    val lean: Lean,
    val sections: Set<Section>,
    val isVideo: Boolean = false,
    /** Falsch, solange der Feed nur vermutet und noch nie erfolgreich abgerufen wurde. */
    val confirmed: Boolean = true,
) {
    /** Das Haus hinter dem Feed, damit zwei Feeds derselben Redaktion nicht als zwei Quellen zählen. */
    val publisher: String get() = when {
        isVideo -> name
        // Fanblogs zum selben Verein greifen dieselben Themen auf, das macht ein Ereignis nicht größer.
        name in setOf("Lakers Nation", "Silver Screen and Roll") -> "Lakers-Blogs"
        else -> url.substringAfter("://").substringBefore('/').removePrefix("www.").removePrefix("feeds.").removePrefix("rss.")
            .split('.').let { if (it.size > 2 && it[it.size - 2].length <= 3) it.takeLast(3) else it.takeLast(2) }.joinToString(".")
    }
}

/** Ein Eintrag, wie ihn der Feed liefert. Nichts davon ist ergänzt oder umgeschrieben. */
data class FeedItem(
    val title: String,
    val link: String,
    val teaser: String?,
    val published: Instant?,
    val imageUrl: String?,
    val imageCredit: String?,
    val author: String?,
    val categories: List<String>,
    val videoId: String?,
    val premiumFlag: Boolean,
    /** Wörter im längsten Text des Eintrags. Daraus ergibt sich die Lesezeit, falls der Feed den ganzen Beitrag enthält. */
    val words: Int = 0,
)
