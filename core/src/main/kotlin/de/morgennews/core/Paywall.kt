package de.morgennews.core

/** Erkennt einzelne Bezahlartikel an Kennzeichen, die Feed oder Adresse selbst liefern. */
object Paywall {
    private val inTitle = Regex(
        "^\\s*\\[?(F\\+|S\\+|heise\\+)|^\\s*(\\[?(WELTplus|Plus|Premium|Abo|Paid|Subscribers? only)]?\\s*[:|–-])|" +
            "\\((Plus|Premium|Abo|Paid|\\+)\\)\\s*$|\\|\\s*heise\\+|\\bheise\\+\\s*\\||\\bWELTplus\\b",
        RegexOption.IGNORE_CASE,
    )
    private val inUrl = Regex("/(plus|premium|abo|heiseplus|bezahlinhalt|paid)(/|-?\\d)|/plus-|[?&](paywall|premium)=(1|true)", RegexOption.IGNORE_CASE)
    private val inCategory = setOf("plus", "premium", "abo", "bezahlinhalt", "heise+", "weltplus", "f+", "paid")

    fun isPaid(item: FeedItem): Boolean =
        item.premiumFlag || inTitle.containsMatchIn(item.title) || inUrl.containsMatchIn(item.link) ||
            item.categories.any { it.lowercase() in inCategory }
}
