package de.morgennews.core

/** Übersetzt ins Deutsche. Die einzige Stelle, die das eigentliche Übersetzungsprogramm kennt; es lässt sich dadurch austauschen. */
fun interface TranslationEngine {
    /** @param from Sprachkürzel des Textes, zum Beispiel `en`. */
    suspend fun translate(text: String, from: String): String
}

/**
 * Übersetzt Überschriften und Anrisse und sorgt dafür, dass Eigennamen und Zahlen erhalten bleiben.
 *
 * Zuerst wird der Text unverändert übersetzt, weil die Grammatik dann am besten ist. Fehlt danach ein Name
 * („Lakers schlagen die Hitze“), wird er durch einen erfundenen Ersatznamen vertreten, neu übersetzt und wieder eingesetzt.
 */
class HeadlineTranslator(private val engine: TranslationEngine, private val glossary: Glossary = Glossary.default) {

    /** Liefert `null`, wenn keine Fassung alle Namen und Zahlen enthält. Lieber keine Übersetzung als eine falsche. */
    suspend fun translate(text: String, from: String, sections: Set<Section>): String? {
        if (from == "de" || text.none { it.isLetter() }) return text
        val areas = Glossary.areasOf(sections)
        // „Pacers at Lakers | Highlights | 21. Dezember“: Die Teile gehören grammatisch nicht zusammen.
        return text.split(SEPARATOR).map { part -> translatePart(part, from, areas) ?: return null }.joinToString(" | ")
    }

    /**
     * Übersetzt einen Absatz eines Artikels Satz für Satz. Anders als bei einer Überschrift darf hier nichts fehlen:
     * Gelingt die strenge Fassung nicht, gilt die einfache. Verliert auch sie eine Zahl, bleibt der Satz im Original stehen.
     */
    suspend fun translateParagraph(text: String, from: String, sections: Set<Section>): String {
        if (from == "de") return text
        return HtmlText.sentences(text).map { sentence ->
            translate(sentence, from, sections) ?: engine.translate(sentence, from).replace(WHITESPACE, " ").trim().takeIf { it.isNotEmpty() && keepsNumbers(sentence.replace(ORDINAL, ""), it) } ?: sentence
        }.joinToString(" ")
    }

    private suspend fun translatePart(original: String, from: String, areas: Set<String>): String? {
        if (original.none { it.isLetter() } || FIXTURE.matches(original)) return original
        val shouting = original.none { it.isLowerCase() } && original.count { it.isWhitespace() } >= 2
        // Im Englischen hilft das Wörterbuch beim Auflösen von Großbuchstaben, sonst gingen dabei unbekannte Namen verloren.
        if (shouting && from == "en") translateText(glossary.withoutShouting(original, from, areas), from, areas)?.let { return it }
        translateText(original, from, areas)?.let { return it }
        return if (shouting && from != "en") translateText(glossary.withoutShouting(original, from, areas), from, areas) else null
    }

    private suspend fun translateText(original: String, from: String, areas: Set<String>): String? {
        val prepared = glossary.beforeTranslation(original, areas)
        val names = glossary.namesIn(prepared, from, areas)
        val source = if (from == "en") glossary.toSentenceCase(prepared, names) else prepared
        if (isOnlyNames(source, names)) return source

        suspend fun attempt(replace: List<NameSpan>, pool: Int): Pair<String, List<NameSpan>> {
            val protected = NameProtector.protect(source, replace, pool)
            val raw = engine.translate(protected.text, from).replace(WHITESPACE, " ").trim()
            val restored = NameProtector.fixCase(protected.restore(raw), names.map { it.text })
            return restored to names.filter { !NameProtector.contains(restored, it.text) }
        }

        var (result, missing) = attempt(emptyList(), 0)
        // Erst nur die verlorenen Namen vertreten, dann alle, zuletzt alle mit anderen Ersatznamen.
        if (missing.isNotEmpty()) attempt(missing, 0).let { result = it.first; missing = it.second }
        if (missing.isNotEmpty()) attempt(names, 1).let { result = it.first; missing = it.second }
        if (missing.isNotEmpty()) attempt(names, 2).let { result = it.first; missing = it.second }
        if (missing.isNotEmpty() || !isPlausible(source, result)) return null
        return glossary.afterTranslation(result, areas)
    }

    private fun isOnlyNames(text: String, names: List<NameSpan>): Boolean {
        var rest = text
        for (name in names.sortedByDescending { it.start }) rest = rest.removeRange(name.start, name.end)
        return rest.replace(ALREADY_GERMAN, "").none { it.isLetter() }
    }

    private fun isPlausible(source: String, result: String): Boolean {
        val words = source.split(WHITESPACE).size
        if (words > 3 && result.equals(source, ignoreCase = true)) return false
        if (result.length < source.length * 0.4) return false
        return keepsNumbers(source, result)
    }

    private fun keepsNumbers(source: String, result: String): Boolean {
        val digits = result.replace(GROUPING, "")
        return NUMBER.findAll(source.replace(GROUPING, "")).all { it.value in digits }
    }

    private companion object {
        /** Spielpaarung mit oder ohne Ergebnis: „FC BAYERN - WERDER BREMEN“, „GETAFE CF 1 - 0 LEVANTE UD“. */
        val FIXTURE = Regex("[\\p{Lu}\\d][\\p{Lu}\\d.'’ ]* (?:\\d+ ?)?[-–:](?: ?\\d+)? [\\p{Lu}\\d][\\p{Lu}\\d.'’ ]*")
        val ALREADY_GERMAN = Regex("\\bHighlights\\b|\\d+\\. Spieltag")
        val SEPARATOR = Regex("\\s+[|]\\s+")
        val WHITESPACE = Regex("\\s+")
        val GROUPING = Regex("(?<=\\d)[.,](?=\\d)")
        val NUMBER = Regex("\\d{2,}")
        /** „10th“ darf auch als „Zehnter“ ankommen. */
        val ORDINAL = Regex("\\d+(st|nd|rd|th)\\b")
    }
}

data class NameSpan(val start: Int, val end: Int, val text: String, val plural: Boolean)

/** Vertritt Eigennamen beim Übersetzen durch erfundene Namen und setzt sie danach wieder ein. */
object NameProtector {
    private val pools = listOf(
        listOf("Zorvik", "Belmaro", "Tarvond", "Quendar", "Morvek", "Haldrin", "Pelkor", "Drovan", "Wenlok", "Jarmund"),
        listOf("Kovanek", "Rudmar", "Selvor", "Brandok", "Tolvik", "Norvan", "Gelmar", "Vostrik", "Landor", "Fenwar"),
        listOf("Petrovik", "Nakamur", "Kowalk", "Lindqvar", "Oranov", "Sandrek", "Marquen", "Dubrov", "Eriksor", "Halvor"),
    )

    class Protected(val text: String, private val names: Map<String, NameSpan>) {
        fun restore(translated: String): String {
            var out = translated
            for ((standIn, name) in names) {
                out = Regex("(?<![\\p{L}\\d])$standIn(['’]?s(?!\\p{L})|['’](?!\\p{L}))?(\\p{L}*)", RegexOption.IGNORE_CASE).replace(out) {
                    val genitive = it.groupValues[1].let { g -> g.isNotEmpty() && !(name.plural && g.equals("s", true)) }
                    // „Zorvikfans“ wird zu „Lakers-Fans“.
                    val compound = it.groupValues[2].let { c -> if (c.isEmpty()) "" else "-" + c.lowercase().replaceFirstChar(Char::uppercase) }
                    name.text + (if (genitive) genitiveOf(name.text) else "") + compound
                }
            }
            return out
        }
    }

    /** Direkt aufeinanderfolgende Namen („Austin Reaves“) bekommen gemeinsam einen Ersatznamen. */
    fun protect(text: String, names: List<NameSpan>, pool: Int): Protected {
        val runs = mutableListOf<NameSpan>()
        for (name in names.sortedBy { it.start }) {
            val last = runs.lastOrNull()
            if (last != null && !last.plural && !name.plural && text.substring(last.end, name.start) == " ") {
                runs[runs.lastIndex] = NameSpan(last.start, name.end, text.substring(last.start, name.end), plural = false)
            } else runs += name
        }
        val used = LinkedHashMap<String, String>()
        val out = StringBuilder()
        var position = 0
        for (run in runs) {
            val known = used[run.text]
            if (known == null && used.size == pools[pool].size) continue
            val standIn = known ?: pools[pool][used.size].also { used[run.text] = it }
            out.append(text, position, run.start).append(standIn).append(if (run.plural) "s" else "")
            position = run.end
        }
        out.append(text, position, text.length)
        return Protected(out.toString(), used.entries.associate { (name, standIn) -> standIn to runs.first { it.text == name } })
    }

    /** Steht der Name als eigenes Wort im Text? Genitiv-s und Bindestrich-Zusammensetzungen sind erlaubt. */
    fun contains(text: String, name: String): Boolean = wordPattern(name).containsMatchIn(text)

    /** Der Übersetzer schreibt „OpenAI“ mitunter als „Openai“. */
    fun fixCase(text: String, names: List<String>): String =
        names.distinct().sortedBy { it.length }.fold(text) { out, name ->
            wordPattern(name).replace(out) { name + it.value.substring(name.length) }
        }

    private fun wordPattern(name: String) =
        Regex("(?<![\\p{L}\\d])" + Regex.escape(name) + "(?:['’]?s)?(?![\\p{L}\\d])", RegexOption.IGNORE_CASE)

    private fun genitiveOf(name: String) = if (name.last().lowercaseChar() in "sxzß") "’" else "s"
}
