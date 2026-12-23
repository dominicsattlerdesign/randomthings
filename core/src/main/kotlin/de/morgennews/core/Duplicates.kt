package de.morgennews.core

import kotlin.math.abs
import kotlin.math.ln
import kotlin.math.sqrt

/** Eine Meldung, wie sie angezeigt wird: fremdsprachige erst nach der Übersetzung. */
data class NewsItem(
    val id: String,
    val title: String,
    val teaser: String?,
    val source: String,
    /** Meldungen aus verschiedenen Feeds desselben Hauses zählen als eine Quelle. */
    val publisher: String,
    val lean: Lean,
    val published: Long,
    val sections: Set<Section>,
    val link: String = "",
    val isVideo: Boolean = false,
    val hasImage: Boolean = false,
    val isOpinion: Boolean = false,
    /** Nur gesetzt, wenn der Filter die Meldung für „Only Good News“ freigegeben hat. */
    val goodTopic: GoodTopic? = null,
    /** Art und Lesezeit eines Beitrags in „Tiefgang“, soweit bekannt. */
    val kind: DepthKind? = null,
    val minutes: Int? = null,
    val author: String? = null,
    /** Schon vor dem letzten Abruf angezeigt worden. */
    val seen: Boolean = false,
    /** Der Nutzer folgt der Quelle oder der Person. */
    val followed: Boolean = false,
    /** Fassung aus dem Feed, wenn die Meldung übersetzt ist. Spiele lassen sich daran sicherer erkennen. */
    val foreignTitle: String? = null,
    val foreignTeaser: String? = null,
) {
    val originalTitle: String get() = foreignTitle ?: title
    val originalTeaser: String? get() = if (foreignTitle == null) teaser else foreignTeaser
}

/** Fasst Meldungen über dasselbe Ereignis zusammen. */
object Duplicates {
    private const val MAX_APART = 36 * 3_600_000L
    private const val THRESHOLD = 0.30
    /** Zwei Texte derselben Redaktion sind meist zwei Beiträge zu einem Thema, keine Doppelmeldung. */
    private const val SAME_PUBLISHER = 0.45
    private const val TITLE_THRESHOLD = 0.22

    private val stopWords = ("der die das den dem des ein eine einer eines einem einen und oder aber doch nicht kein keine im in am an auf aus bei bis für gegen mit nach " +
        "ohne seit über um unter vom von vor während wegen wie wo wer was wann warum zu zum zur zwischen ist sind war waren wird werden wurde wurden hat haben hatte hatten " +
        "kann können soll sollen will wollen muss müssen darf dürfen sich sie er es ihr ihre ihren ihrem ihrer sein seine seinen seinem seiner wir ich man so auch noch nur schon " +
        "mehr als dass wenn weil damit denn also hier dort jetzt heute gestern morgen nun neue neuer neues neuen neu erste ersten erster nach laut sagt sagte sagen gibt geben macht machen " +
        "uhr jahr jahre jahren tag tage tagen woche wochen monat monate prozent euro dollar millionen milliarden viele alle alles andere diese dieser dieses diesem diesen " +
        "zwei drei vier fünf gegenüber rund etwa etwas sehr wieder weiter weitere weiteren januar februar märz april mai juni juli august september oktober november dezember geschichte gute nachrichten highlights video fotos bericht berichtet").split(' ').toSet()
    private val word = Regex("[\\p{L}\\d]+")

    private class Vector(val weights: Map<String, Double>, val title: Set<String>, val norm: Double)

    /** Liefert Gruppen; die erste Meldung jeder Gruppe ist die, die angezeigt wird. Videos stehen nur zusammen, wenn sie dasselbe Spiel zeigen. */
    fun group(items: List<NewsItem>): List<List<NewsItem>> {
        val texts = items.filterNot { it.isVideo }
        val titles = texts.map { words(it.title) }
        val bodies = texts.map { words(it.teaser.orEmpty().take(300)) }
        val frequency = HashMap<String, Int>()
        for (i in texts.indices) for (w in titles[i].toSet() + bodies[i]) frequency.merge(w, 1, Int::plus)
        val vectors = texts.indices.map { i ->
            val weights = HashMap<String, Double>()
            fun add(w: String, factor: Double) = weights.merge(w, factor * ln(1.0 + texts.size.coerceAtLeast(50).toDouble() / frequency.getValue(w)), ::maxOf)
            titles[i].forEach { add(it, 1.0) }
            bodies[i].forEach { add(it, 0.5) }
            Vector(weights, titles[i].toSet(), sqrt(weights.values.sumOf { it * it }))
        }
        // Verglichen wird nur, was überhaupt ein seltenes Wort gemeinsam hat.
        val holders = HashMap<String, MutableList<Int>>()
        val groups = mutableListOf<MutableList<Int>>()
        val order = texts.indices.sortedBy { texts[it].published }
        for (i in order) {
            val near = vectors[i].weights.keys.flatMapTo(HashSet()) { holders[it].orEmpty() }
            val best = near.mapNotNull { g ->
                // Jedes Mitglied muss passen, sonst verketten sich verschiedene Ereignisse.
                val scores = groups[g].map { j -> if (abs(texts[i].published - texts[j].published) > MAX_APART) 0.0 else {
                    val s = similarity(vectors[i], vectors[j])
                    if (texts[i].publisher == texts[j].publisher && s < SAME_PUBLISHER) s * THRESHOLD / SAME_PUBLISHER * 0.99 else s
                } }
                if (scores.min() >= 0.6 * THRESHOLD && scores.max() >= THRESHOLD) g to scores.max() else null
            }.maxByOrNull { it.second }?.first
            val g = best ?: groups.size.also { groups += mutableListOf<Int>() }
            groups[g] += i
            for (w in vectors[i].title) if (frequency.getValue(w) < 60) holders.getOrPut(w) { mutableListOf() }.let { if (g !in it) it += g }
        }
        return groups.map { g -> g.map { texts[it] }.sortedWith(leadFirst) } + Matches.group(items.filter { it.isVideo })
    }

    /** Vorn steht möglichst eine ausgewogene Quelle mit Anriss und Bild, danach die neueste. Meinungen stehen nie für das Ereignis. */
    private val leadFirst = compareBy<NewsItem>({ it.isOpinion }, { it.lean == Lean.AMTLICH }, { it.lean != Lean.MITTE && it.lean != Lean.KEINE }, { it.teaser == null }, { !it.hasImage })
        .thenByDescending { it.published }

    private fun similarity(a: Vector, b: Vector): Double {
        if (a.norm == 0.0 || b.norm == 0.0) return 0.0
        val sharedTitle = a.title.count { it in b.title }
        // Ein einzelnes gemeinsames Wort in der Überschrift genügt nur, wenn auch die Anrisse viel gemeinsam haben.
        if (sharedTitle == 0 || sharedTitle == 1 && a.weights.keys.count { it in b.weights } < 5) return 0.0
        val whole = dot(a.weights, b.weights) / (a.norm * b.norm)
        fun titleNorm(v: Vector) = sqrt(v.title.sumOf { v.weights.getValue(it).let { w -> w * w } })
        val title = a.title.sumOf { w -> if (w in b.title) a.weights.getValue(w) * b.weights.getValue(w) else 0.0 } / (titleNorm(a) * titleNorm(b))
        return if (title < TITLE_THRESHOLD) 0.0 else (whole + title) / 2
    }

    private fun dot(a: Map<String, Double>, b: Map<String, Double>): Double {
        val (small, large) = if (a.size < b.size) a to b else b to a
        return small.entries.sumOf { (w, x) -> x * (large[w] ?: 0.0) }
    }

    internal fun words(text: String): List<String> =
        word.findAll(text.lowercase()).map { it.value }.filter { it.length > 2 && it !in stopWords || it.length > 1 && it[0].isDigit() }.map(::stem).toList()

    /** Grobe Grundform, damit „Streiks“ und „Streik“ zusammenfinden. */
    private fun stem(word: String): String {
        for (ending in listOf("ern", "en", "er", "es", "em", "e", "n", "s")) if (word.endsWith(ending) && word.length - ending.length >= 4) return word.dropLast(ending.length)
        return word
    }
}
