package de.morgennews.core

/** Manche Feeds stellen dem Anriss den Namen der Quelle oder noch einmal die Überschrift voran. */
object Teaser {
    private val glue = Regex("^[\\s:|·–—.\\-]+")

    /** Kürzt nur ganze Wiederholungen am Anfang. Bleibt nichts übrig, gibt es keinen Anriss. */
    fun clean(teaser: String, title: String, source: String): String? {
        var text = teaser.trim()
        while (true) {
            val repeated = listOf(title.trim(), source.trim()).firstOrNull { it.isNotEmpty() && text.startsWith(it, ignoreCase = true) && isWhole(text, it) } ?: break
            text = text.substring(repeated.length).replace(glue, "")
        }
        return text.ifBlank { null }
    }

    /** „NBA besiegelt …“ ist ein Satz, „NBA: …“ und „NBA Überschrift …“ sind Wiederholungen. */
    private fun isWhole(text: String, start: String): Boolean {
        val rest = text.substring(start.length)
        return rest.isEmpty() || !rest[0].isLetterOrDigit() && (rest[0] != ' ' || rest.trimStart().firstOrNull()?.isLowerCase() != true)
    }
}
