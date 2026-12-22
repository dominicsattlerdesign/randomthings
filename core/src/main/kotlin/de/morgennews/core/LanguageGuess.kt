package de.morgennews.core

/** Erkennt die Sprache eines Textes an häufigen kleinen Wörtern. */
object LanguageGuess {
    private val common = mapOf(
        "de" to "der die das und ist nicht mit für auf ein eine einen einem einer des dem den von zu im wird sind nach gegen über wie auch bei sich aus werden zum zur vom warum was",
        "en" to "the and is not with for on a an of to in it by from are after against over how also at as this that has have will was be why what its his her new",
        "es" to "el la los las y es no con para en un una unos del al de que por se su sus más como esta este sobre tras contra ha han qué cómo",
        "fr" to "le la les et est pas avec pour dans un une des du au aux de que qui par se sa son ses plus comme cette ce sur après contre a ont où",
        "it" to "il lo la gli le e è non con per in un una del della dei delle al alla di che da si sua suo più come questa questo su dopo contro ha hanno",
    ).mapValues { it.value.split(' ').toSet() }

    /** `null`, wenn keine Sprache klar vorn liegt. */
    fun of(text: String): String? {
        val ranked = hits(text).entries.sortedByDescending { it.value }
        return ranked[0].takeIf { it.value > 0 && it.value > ranked[1].value }?.key
    }

    /** Deutsche Medien veröffentlichen vereinzelt auf Englisch. Bei wenig Text gilt die Sprache des Feeds. */
    fun actual(feedLanguage: String, title: String, teaser: String?): String {
        if (feedLanguage != "de") return feedLanguage
        val hits = hits("$title. ${teaser.orEmpty()}")
        return if (hits.getValue("en") >= 4 && hits.getValue("en") >= 3 * hits.getValue("de")) "en" else "de"
    }

    private fun hits(text: String): Map<String, Int> {
        val words = Regex("\\p{L}+").findAll(text.lowercase()).map { it.value }.toList()
        return common.mapValues { (_, list) -> words.count { it in list } }
    }
}
