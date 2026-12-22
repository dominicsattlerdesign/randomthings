package de.morgennews.core

import java.net.URI

/** Findet zu einer Website oder einem YouTube-Kanal die Adresse des offiziellen Feeds. Rechnet nur, ruft nichts ab. */
object FeedAddress {
    /** Macht aus „example.org“ eine vollständige Adresse. `null`, wenn es keine sein kann. */
    fun normalize(input: String): String? {
        val text = input.trim().replaceFirst(Regex("^http://", RegexOption.IGNORE_CASE), "https://")
        if (text.isEmpty() || text.any { it.isWhitespace() }) return null
        val full = when {
            text.startsWith("https://", ignoreCase = true) -> text
            "://" in text -> return null
            text.startsWith("@") -> "https://www.youtube.com/$text"
            else -> "https://$text"
        }
        val host = runCatching { URI(full).host }.getOrNull() ?: return null
        return full.takeIf { '.' in host && !host.endsWith('.') && !Regex("[\\d.]+").matches(host) }
    }

    fun isYouTube(url: String): Boolean = host(url).let { it == "youtube.com" || it.endsWith(".youtube.com") || it == "youtu.be" }

    private val channel = Regex("UC[\\w-]{22}")

    /** Feed eines Kanals, wenn dessen Kennung in der Adresse oder auf der Kanalseite steht. */
    fun youTubeFeeds(url: String, page: String? = null): List<String> {
        if ("youtube.com/feeds/" in url) return listOf(url)
        val id = Regex("/channel/(UC[\\w-]{22})").find(url)?.groupValues?.get(1)
            ?: page?.let { html ->
                listOf("feeds/videos\\.xml\\?channel_id=(UC[\\w-]{22})", "<link rel=\"canonical\" href=\"https://www\\.youtube\\.com/channel/(UC[\\w-]{22})", "\"externalId\":\"(UC[\\w-]{22})\"")
                    .firstNotNullOfOrNull { Regex(it).find(html)?.groupValues?.get(1) }
            }?.takeIf(channel::matches) ?: return emptyList()
        val base = "https://www.youtube.com/feeds/videos.xml"
        // Die Liste „UULF…“ enthält nur normale Videos, keine Shorts. Es gibt sie nicht für jeden Kanal.
        return listOf("$base?playlist_id=UULF${id.drop(2)}", "$base?channel_id=$id")
    }

    private val linkTag = Regex("<link\\b[^>]*>", RegexOption.IGNORE_CASE)
    private fun attribute(tag: String, name: String) = Regex("\\b$name\\s*=\\s*(\"([^\"]*)\"|'([^']*)'|([^\\s>]+))", RegexOption.IGNORE_CASE).find(tag)
        ?.let { m -> m.groupValues.drop(2).firstOrNull { it.isNotEmpty() } }

    /** Zuerst die Feeds, die die Seite selbst nennt, danach übliche Adressen. */
    fun candidates(pageUrl: String, html: String): List<String> {
        val named = linkTag.findAll(html).map { it.value }
            .filter { attribute(it, "type")?.lowercase() in setOf("application/rss+xml", "application/atom+xml") && attribute(it, "rel")?.lowercase()?.contains("alternate") == true }
            // Kommentar-Feeds sind nicht gemeint.
            .filterNot { tag -> Regex("comments?|kommentare?", RegexOption.IGNORE_CASE).containsMatchIn(tag) }
            .mapNotNull { attribute(it, "href") }.mapNotNull { resolve(pageUrl, HtmlText.decode(it)) }.toList()
        val usual = listOf("/feed", "/rss.xml", "/feed.xml", "/rss", "/atom.xml").mapNotNull { resolve(pageUrl, it) }
        return (named + usual).distinct()
    }

    private fun resolve(base: String, link: String): String? =
        runCatching { URI(base).resolve(link.trim()).toString() }.getOrNull()?.replaceFirst(Regex("^http://"), "https://")?.takeIf { it.startsWith("https://") }

    private fun host(url: String) = runCatching { URI(url).host?.lowercase() }.getOrNull().orEmpty().removePrefix("www.")
}
