package de.morgennews.core

object HtmlText {
    private val named = mapOf(
        "amp" to "&", "lt" to "<", "gt" to ">", "quot" to "\"", "apos" to "'", "nbsp" to " ",
        "auml" to "ä", "ouml" to "ö", "uuml" to "ü", "Auml" to "Ä", "Ouml" to "Ö", "Uuml" to "Ü", "szlig" to "ß",
        "ndash" to "–", "mdash" to "—", "hellip" to "…", "laquo" to "«", "raquo" to "»", "shy" to "",
        "bdquo" to "„", "ldquo" to "“", "rdquo" to "”", "lsquo" to "‘", "rsquo" to "’", "sbquo" to "‚",
        "euro" to "€", "eacute" to "é", "egrave" to "è", "agrave" to "à", "ccedil" to "ç", "copy" to "©",
        "middot" to "·", "bull" to "•", "deg" to "°", "times" to "×",
    )
    private val entity = Regex("&(#[xX][0-9a-fA-F]{1,6}|#[0-9]{1,7}|[A-Za-z]{2,8});")
    private val invisible = Regex("(?is)<(script|style|figure|figcaption|iframe)\\b.*?</\\1>")
    private val blockEnd = Regex("(?i)</?(p|div|br|li|h[1-6]|ul|ol|blockquote)\\b[^>]*>")
    private val tag = Regex("<[a-zA-Z/!][^>]*>")
    private val space = Regex("[\\s\\u00A0]+")

    /** Schlussfloskeln, die WordPress an den Anriss hängt. */
    private val wordpressTail = Regex(
        "\\s*(The post .+ (appeared|first appeared) (first )?on .+|Der Beitrag .+ erschien zuerst (auf|bei) .+|" +
            "\\[(…|\\.\\.\\.)]\\s*|Continue reading.*|Weiterlesen.*|Read more.*)$",
        RegexOption.IGNORE_CASE,
    )

    /** Macht aus `&nbsp;` und Co. Zahlenverweise, die jeder XML-Parser versteht. */
    fun numericEntities(xml: String): String = entity.replace(xml) { m ->
        val name = m.groupValues[1]
        when {
            name.startsWith("#") || name in setOf("amp", "lt", "gt", "quot", "apos") -> m.value
            else -> named[name]?.map { "&#${it.code};" }?.joinToString("") ?: "&amp;$name;"
        }
    }

    fun decode(text: String): String = entity.replace(text) { m ->
        val name = m.groupValues[1]
        val code = when {
            name.startsWith("#x", ignoreCase = true) -> name.drop(2).toIntOrNull(16)
            name.startsWith("#") -> name.drop(1).toIntOrNull()
            else -> return@replace named[name] ?: m.value
        }
        if (code != null && Character.isValidCodePoint(code)) String(Character.toChars(code)) else ""
    }

    fun plain(html: String): String {
        val withoutTags = tag.replace(blockEnd.replace(invisible.replace(html, " "), " "), "")
        // Manche Feeds maskieren doppelt; ein zweiter Durchgang entfernt auch diese Reste.
        val decoded = tag.replace(decode(decode(withoutTags)), "")
        return space.replace(unscramble(decoded), " ").trim()
    }

    private val scrambled = Regex("[\\u00C2\\u00C3\\u00E2][\\u0080-\\u00BF]")

    /** Repariert doppelt kodierte Umlaute („MÃ¼nster“), aber nur, wenn das ohne Verlust gelingt. */
    private fun unscramble(text: String): String {
        if (!scrambled.containsMatchIn(text) || text.any { it.code > 0xFF }) return text
        return runCatching {
            Charsets.UTF_8.newDecoder().decode(java.nio.ByteBuffer.wrap(text.toByteArray(Charsets.ISO_8859_1))).toString()
        }.getOrDefault(text)
    }

    /** Höchstens [maxSentences] Sätze aus dem Feed-Text, nie mitten im Satz ergänzt. */
    fun teaser(html: String, title: String, maxSentences: Int = 3, maxChars: Int = 360): String? {
        val text = wordpressTail.replace(wordpressTail.replace(plain(html), ""), "").trim()
        if (text.isEmpty() || text.equals(title, ignoreCase = true)) return null
        val out = StringBuilder()
        for (sentence in sentences(text).take(maxSentences)) {
            if (out.isNotEmpty() && out.length + sentence.length > maxChars) break
            if (out.isNotEmpty()) out.append(' ')
            out.append(sentence)
        }
        if (out.length <= maxChars) return out.toString()
        return out.substring(0, maxChars).substringBeforeLast(' ').trimEnd(',', ';', ':', '–', '-') + " …"
    }

    private val abbreviation = Regex(
        "(^|[\\s(„\"])(\\p{L}|Dr|Prof|Mr|Mrs|Ms|St|bzw|ca|etc|vgl|Nr|Mio|Mrd|inkl|rund|sog|ggf|usw|No|Inc|vs|Jr|Sr|\\d{1,4})\\.$",
    )

    fun sentences(text: String): List<String> {
        val out = mutableListOf<String>()
        var start = 0
        for (m in Regex("[.!?…][\"“”»«)]*\\s+(?=[\\p{Lu}„\"»«(\\d])").findAll(text)) {
            val candidate = text.substring(start, m.range.last + 1).trim()
            if (text[m.range.first] == '.' && abbreviation.containsMatchIn(text.substring(start, m.range.first + 1))) continue
            out += candidate
            start = m.range.last + 1
        }
        if (start < text.length) out += text.substring(start).trim()
        return out.filter { it.isNotEmpty() }
    }
}
