package de.morgennews.core

/** Stärke der Hervorhebung politischer Schwerpunkte. Auch [STARK] bleibt unter dem, was eine zweite Quelle zählt. */
enum class FocusStrength(val label: String, val points: Int) { AUS("aus", 0), LEICHT("leicht", 7), STARK("stark", 14) }

/** Ein vom Nutzer änderbarer Schwerpunkt. `sections` ist leer, wenn er in allen Politiksparten gilt. */
data class FocusTopic(val name: String, val sections: Set<Section>, val words: List<String>) {
    private val pattern = wordPattern(words)
    fun matches(text: String): Boolean = pattern.containsMatchIn(text)
    fun appliesTo(section: Section) = sections.isEmpty() || section in sections

    companion object {
        val default: List<FocusTopic> by lazy {
            table("schwerpunkte.tsv").map { (name, sections, words) ->
                FocusTopic(name, if (sections == "alle") emptySet() else sections.split(',').mapNotNull(Section::of).toSet(), words.split(',').map { it.trim() })
            }
        }
    }
}

/** Gründe, aus denen eine Meldung nach hinten rückt, etwa Werbung oder Wett-Tipps. */
internal object Clutter {
    private val rules = table("abzuege.tsv").map { (reason, pattern) -> reason to wordRegex(pattern) }
    fun of(title: String, link: String): String? =
        rules.firstOrNull { it.second.containsMatchIn(title) }?.first
            ?: when {
                Regex("/(liveblog|liveticker|live-?blog)", RegexOption.IGNORE_CASE).containsMatchIn(link) -> "Liveticker"
                Regex("/podcasts?/", RegexOption.IGNORE_CASE).containsMatchIn(link) -> "Podcast"
                else -> null
            }
}

/** Meinungsbeiträge anhand der Angaben im Feed und der Adresse. */
object Opinion {
    private val label = wordRegex("^(meinung|kommentare?|kolumnen?|leitartikel|gastbeitr(ag|äge)|gastkommentar|essays?|glosse|opinions?|op-ed|commentary|debatte)$")
    private val title = wordRegex("^(kommentar|meinung|kolumne|leitartikel|gastbeitrag|gastkommentar|essay|glosse|opinion)\\b\\s*(:|\\||–|-|zu\\b|zum\\b|zur\\b|über\\b)|[|–(]\\s*(kommentar|meinung|kolumne|gastkommentar|leitartikel)\\)?$")
    private val path = Regex("/(meinung|kommentare?|kolumnen?|opinion|debatte)/", RegexOption.IGNORE_CASE)

    fun isOpinion(item: FeedItem) =
        item.categories.any { label.matches(it.trim()) } || title.containsMatchIn(item.title) || path.containsMatchIn(item.link)
}

internal fun table(name: String): List<List<String>> =
    requireNotNull(Section::class.java.getResourceAsStream("/auswahl/$name")) { "$name fehlt" }.bufferedReader().readLines()
        .filter { it.isNotBlank() && !it.startsWith("#") }.map { it.split('\t') }

internal fun wordPattern(words: List<String>): Regex {
    val parts = words.filter { it.isNotBlank() }.map { word -> word.split('*').joinToString("\\p{L}*") { Regex.escape(it) } }
    return if (parts.isEmpty()) Regex("(?!)") else Regex("(?<![\\p{L}\\d])(?:${parts.joinToString("|")})(?![\\p{L}\\d])")
}

/** Kennt diese Laufzeit den Schalter `(?U)`? Auf dem PC braucht ihn `\w` für Umlaute. Android lehnt ihn ab und kann Umlaute ohnehin. */
private val unicodeSwitch = runCatching { Regex("(?U)a") }.isSuccess

/** Ein Muster, in dem `\w` und `\b` auf dem Handy und in den Tests dieselben Buchstaben meinen. Groß- und Kleinschreibung zählt nicht. */
internal fun wordRegex(pattern: String): Regex = Regex(if (unicodeSwitch) "(?U)$pattern" else pattern, RegexOption.IGNORE_CASE)
