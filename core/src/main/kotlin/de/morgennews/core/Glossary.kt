package de.morgennews.core

import java.util.Locale
import java.util.zip.GZIPInputStream

/** Eigennamen und Fachbegriffe für die Übersetzung, aus `resources/sprache` und den Ergänzungen des Nutzers. */
class Glossary(extraNames: List<String> = emptyList()) {
    private class Name(val area: String, val text: String, val plural: Boolean) {
        /** „LAKERS“ in Großbuchstaben zählt mit, „magic“ in Kleinbuchstaben nicht. */
        val pattern = Regex("(?<![\\p{L}\\d])(?:" + Regex.escape(text) + "|" + Regex.escape(text.uppercase()) + ")(?![\\p{L}\\d])")
    }

    private class Term(val area: String, val before: Boolean, val pattern: Regex, val replacement: String)

    private val names: List<Name> = (
        rows("namen.tsv").flatMap { (area, kind, list) -> list.split(',').map { Name(area, it.trim(), kind == "mehrzahl") } } +
            extraNames.map { it.trim() }.filter { it.isNotEmpty() }.map { Name("alle", it, false) }
        ).sortedByDescending { it.text.length }

    private val terms: List<Term> = rows("begriffe.tsv").map { (area, time, pattern, replacement) ->
        Term(area, time == "vorher", Regex(pattern, RegexOption.IGNORE_CASE), replacement)
    }

    fun beforeTranslation(text: String, areas: Set<String>) = apply(text, areas, before = true)

    fun afterTranslation(text: String, areas: Set<String>) =
        TRADE_COMPOUND.replace(apply(text, areas, before = false)) { it.value.uppercase().replaceRange(0, 6, "Trade-") }

    private fun apply(text: String, areas: Set<String>, before: Boolean) =
        terms.filter { it.before == before && it.area in areas }.fold(text) { out, term -> term.pattern.replace(out, term.replacement) }

    /** Alle Eigennamen im Text: die aus der Liste und großgeschriebene Wörter, die kein englisches Wort sind. */
    fun namesIn(text: String, language: String, areas: Set<String>): List<NameSpan> {
        val found = mutableListOf<NameSpan>()
        fun add(span: NameSpan) {
            if (found.none { span.start < it.end && it.start < span.end }) found += span
        }
        for (name in names) if (name.area in areas) {
            for (m in name.pattern.findAll(text)) add(NameSpan(m.range.first, m.range.last + 1, m.value, name.plural))
        }
        // Spanisch schreibt mitten im Satz nur Namen groß.
        if (language == "es") for (m in WORD.findAll(text)) {
            val word = m.value
            val start = m.range.first
            if (word.length > 2 && word[0].isUpperCase() && word.any { it.isLowerCase() } && !beginsSentence(text, start) && !EnglishWords.isCapitalised(word)) {
                add(NameSpan(start, m.range.last + 1, word, plural = false))
            }
        }
        if (language == "en") for (m in WORD.findAll(text)) {
            val word = m.value
            val start = m.range.first
            if (word.length > 2 && word[0].isUpperCase() && word.any { it.isLowerCase() } && !EnglishWords.isTranslatable(word) && !CONTRACTION.matches(text.substring(start, minOf(m.range.last + 3, text.length)))) {
                add(NameSpan(start, m.range.last + 1, word, plural = false))
            }
        }
        return found.sortedBy { it.start }
    }

    /**
     * Amerikanische Überschriften Schreiben Fast Jedes Wort Groß. Übersetzer halten das für Namen, deshalb werden gewöhnliche
     * Wörter klein geschrieben. Länge und Positionen bleiben gleich.
     */
    fun toSentenceCase(text: String, names: List<NameSpan>): String {
        val words = WORD.findAll(text).filter { it.value.length > 1 && it.value.drop(1).none(Char::isUpperCase) }.toList()
        val common = words.filter { w -> names.none { w.range.first in it.start until it.end } }
        if (common.size < 3 || common.count { it.value[0].isUpperCase() } < common.size * 0.6) return text
        val out = StringBuilder(text)
        for (m in WORD.findAll(text)) {
            val start = m.range.first
            val word = m.value
            val inName = names.any { start in it.start until it.end }
            // Nach einem einzelnen Vornamen folgt oft der Nachname: „Andy Green“.
            val maybeSurname = word.length > 3 && names.any { it.end + 1 == start && text[it.end] == ' ' && !it.plural && ' ' !in it.text && it.text.any(Char::isLowerCase) }
            if (beginsSentence(text, start) || inName || maybeSurname || word.drop(1).any { it.isUpperCase() }) continue
            if (word.length > 1 && !EnglishWords.isCapitalised(word)) out[start] = word[0].lowercaseChar()
        }
        return out.toString()
    }

    private fun beginsSentence(text: String, position: Int) =
        text.substring(0, position).trimEnd(' ', '"', '“', '‘', '\'', '¡', '¿').let { before -> before.isEmpty() || before.last() in ".:?!–—" }

    /** „SCHALKE FINALLY SCORES AT HOME!“ wird zu „Schalke finally scores at home!“. */
    fun withoutShouting(text: String, language: String, areas: Set<String>): String {
        val names = namesIn(text, "", areas)
        return WORD.replace(text) { m ->
            val word = m.value
            val lower = word.lowercase()
            val capital = lower.replaceFirstChar(Char::uppercase)
            when {
                word.any { it.isLowerCase() } -> word
                // Kürzel wie „MVP“ bleiben, „LAKERS“ wird zu „Lakers“.
                names.any { m.range.first in it.start until it.end } -> if (word.length <= 3) word else capital
                beginsSentence(text, m.range.first) -> capital
                lower in SHORT_WORDS -> lower
                language == "en" && !EnglishWords.isTranslatable(word) -> if (word.length <= 3) word else capital
                EnglishWords.isCapitalised(word) -> capital
                else -> lower
            }
        }
    }

    companion object {
        val default by lazy { Glossary() }

        private val TRADE_COMPOUND = Regex("Trade-\\p{Ll}")

        /** Das Wörterbuch beginnt erst bei drei Buchstaben. */
        private val SHORT_WORDS = "a an as at be by do go he if in is it me my no of on or so to up we".split(' ').toSet()

        // „3D-printed“ beginnt mit einer Ziffer und ist kein Name.
        private val WORD = Regex("(?<![\\p{L}\\d'’])\\p{L}+")

        /** „Didn’t“ und „Couldn’t“ stehen in keinem Wörterbuch und sind trotzdem keine Namen. */
        private val CONTRACTION = Regex("\\p{L}+n['’]t")

        fun areasOf(sections: Set<Section>): Set<String> = buildSet {
            add("alle")
            for (s in sections) when (s) {
                Section.NBA -> add("nba")
                Section.FUSSBALL -> add("fussball")
                Section.ENERGIE, Section.KI, Section.WIRTSCHAFT -> add("technik")
                else -> Unit
            }
        }

        private fun rows(file: String) = resource(file).bufferedReader().readLines()
            .filter { it.isNotBlank() && !it.startsWith("#") }.map { it.split('\t') }

        internal fun resource(file: String) = requireNotNull(Glossary::class.java.getResourceAsStream("/sprache/$file")) { "$file fehlt" }
    }
}

/** Englisches Wörterbuch. Gespeichert werden nur Prüfsummen, das hält den Speicherbedarf bei gut 2 MB. */
private object EnglishWords {
    private val words: LongArray by lazy {
        GZIPInputStream(Glossary.resource("englisch.txt.bin")).bufferedReader().useLines { lines ->
            lines.map(::hash).toList().toLongArray().apply { sort() }
        }
    }

    /** Wörter, die im Deutschen anders heißen dürfen: Länder, Monate, Völker und Ähnliches. */
    private val translatable: Set<String> by lazy {
        val countries = Locale.getISOCountries().flatMap { Locale.Builder().setRegion(it).build().getDisplayCountry(Locale.ENGLISH).split(' ', '-') }
        val listed = Glossary.resource("uebersetzbar.txt").bufferedReader().readLines().filter { !it.startsWith("#") }.flatMap { it.split(' ') }
        (countries + listed).mapTo(HashSet()) { it.lowercase() }
    }

    fun isTranslatable(word: String): Boolean {
        val lower = word.lowercase()
        return lower in translatable || words.binarySearch(hash(lower)) >= 0
    }

    /** Wörter, die auch im englischen Satz groß geschrieben werden, etwa Länder und Monate. */
    fun isCapitalised(word: String): Boolean = word.lowercase() in translatable

    private fun hash(word: String): Long = word.fold(-3750763034362895579L) { h, c -> (h xor c.code.toLong()) * 1099511628211L }
}
