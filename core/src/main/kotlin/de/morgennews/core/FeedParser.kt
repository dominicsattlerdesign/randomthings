package de.morgennews.core

import java.io.StringReader
import java.nio.ByteBuffer
import java.nio.charset.Charset
import java.time.Instant
import java.time.LocalDateTime
import java.time.OffsetDateTime
import java.time.ZoneId
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.time.format.DateTimeFormatterBuilder
import java.util.Locale
import javax.xml.parsers.SAXParserFactory
import org.xml.sax.Attributes
import org.xml.sax.InputSource
import org.xml.sax.helpers.DefaultHandler

class FeedFormatException(message: String, cause: Throwable? = null) : Exception(message, cause)

/** Ein gelesener Feed mit dem Namen, den er sich selbst gibt. */
class ParsedFeed(val title: String, val items: List<FeedItem>)

/** Liest RSS 2.0, RSS 1.0 und Atom, auch wenn der Feed kleine Fehler hat. */
object FeedParser {
    private const val MEDIA = "http://search.yahoo.com/mrss"
    private const val ATOM = "http://www.w3.org/2005/Atom"

    /** Gewünschte Bildbreite: scharf genug für die große Karte, ohne unnötig Daten zu laden. */
    private const val TARGET_WIDTH = 1200

    fun parse(bytes: ByteArray, charsetFromHttp: String? = null): List<FeedItem> = parseFeed(bytes, charsetFromHttp).items

    fun parseFeed(bytes: ByteArray, charsetFromHttp: String? = null): ParsedFeed {
        val handler = Handler()
        try {
            val factory = SAXParserFactory.newInstance().apply { isNamespaceAware = true }
            // Externe Entitäten nie nachladen. Androids Parser kennt die Schalter nicht und tut es ohnehin nicht.
            for (feature in listOf(
                "http://xml.org/sax/features/external-general-entities",
                "http://xml.org/sax/features/external-parameter-entities",
            )) try {
                factory.setFeature(feature, false)
            } catch (_: Exception) {
            }
            factory.newSAXParser().parse(InputSource(StringReader(repair(decode(bytes, charsetFromHttp)))), handler)
        } catch (e: Exception) {
            // Bricht der Feed hinten ab, sind die bis dahin gelesenen Meldungen trotzdem brauchbar.
            if (handler.items.isEmpty()) throw FeedFormatException("Kein lesbarer Feed", e)
        }
        if (!handler.isFeed) throw FeedFormatException("Die Adresse liefert keinen Feed")
        return ParsedFeed(HtmlText.plain(handler.feedTitle), handler.items)
    }

    private fun decode(bytes: ByteArray, fromHttp: String?): String {
        // Gültiges UTF-8 ist eindeutig, die Angaben im Kopf sind es leider nicht immer.
        runCatching { Charsets.UTF_8.newDecoder().decode(ByteBuffer.wrap(bytes)).toString() }.getOrNull()
            ?.let { return it.trimStart('\uFEFF', ' ', '\n', '\r', '\t') }
        val head = String(bytes, 0, minOf(bytes.size, 200), Charsets.ISO_8859_1)
        val declared = Regex("encoding=[\"']([^\"']+)").find(head)?.groupValues?.get(1)
        val charset = listOfNotNull(declared, fromHttp)
            .firstNotNullOfOrNull { runCatching { Charset.forName(it) }.getOrNull() } ?: Charsets.UTF_8
        return String(bytes, charset).trimStart('\uFEFF', ' ', '\n', '\r', '\t')
    }

    private fun repair(xml: String): String {
        val body = xml.replace(Regex("^<\\?xml[^>]*\\?>"), "")
            .replace(Regex("(?is)<!DOCTYPE[^>\\[]*(\\[.*?])?\\s*>"), "")
            .replace(Regex("[\\u0000-\\u0008\\u000B\\u000C\\u000E-\\u001F]"), "")
        return HtmlText.numericEntities(dropDuplicateRootAttributes(body))
    }

    private fun dropDuplicateRootAttributes(xml: String): String {
        val root = Regex("<(rss|feed|rdf:RDF)\\b[^>]*>").find(xml) ?: return xml
        val seen = mutableSetOf<String>()
        val cleaned = Regex("\\s([\\w:.-]+)\\s*=\\s*(\"[^\"]*\"|'[^']*')").replace(root.value) { m ->
            if (seen.add(m.groupValues[1])) m.value else ""
        }
        return xml.replaceRange(root.range, cleaned)
    }

    private data class Image(val url: String, val width: Int?)

    private class Handler : DefaultHandler() {
        val items = mutableListOf<FeedItem>()
        var isFeed = false
        var feedTitle = ""
        private val text = StringBuilder()
        private var inItem = false
        private var depth = 0

        private var title = ""
        private var link = ""
        private var guid = ""
        private var summary = ""
        private var content = ""
        private var date: Instant? = null
        private var updated: Instant? = null
        private var author = ""
        private var credit = ""
        private var videoId = ""
        private var premium = false
        private val images = mutableListOf<Image>()
        private val categories = mutableListOf<String>()

        override fun startElement(uri: String, local: String, qName: String, a: Attributes) {
            text.setLength(0)
            if (local in setOf("rss", "RDF", "feed", "channel")) isFeed = true
            if (local == "item" || local == "entry") {
                reset()
                inItem = true
                depth = 0
                return
            }
            if (!inItem) return
            depth++
            val media = uri.startsWith(MEDIA)
            when {
                local == "link" && a.getValue("href") != null ->
                    if ((a.getValue("rel") ?: "alternate") == "alternate" && link.isEmpty()) link = a.getValue("href")
                    else if (a.getValue("rel") == "enclosure") addImage(a, a.getValue("href"))
                local == "enclosure" -> addImage(a, a.getValue("url"))
                media && local == "content" -> addImage(a, a.getValue("url"))
                media && local == "thumbnail" -> a.getValue("url")?.let { images += Image(it, a.getValue("width")?.toIntOrNull()) }
                local == "category" && a.getValue("term") != null -> categories += a.getValue("term")
            }
        }

        override fun characters(ch: CharArray, start: Int, length: Int) {
            text.append(ch, start, length)
        }

        override fun endElement(uri: String, local: String, qName: String) {
            if (!inItem) {
                // Der erste Titel gehört dem Feed. Spätere stehen etwa bei seinem Bild.
                if (local == "title" && feedTitle.isEmpty() && items.isEmpty()) feedTitle = text.toString().trim()
                return
            }
            if (local == "item" || local == "entry") {
                finish()
                inItem = false
                return
            }
            val value = text.toString().trim()
            text.setLength(0)
            depth--
            val media = uri.startsWith(MEDIA)
            when {
                media -> when (local) {
                    "credit", "copyright" -> if (credit.isEmpty()) credit = value
                    "description" -> if (summary.isEmpty()) summary = value
                }
                // Atom kennt verschachtelte Elemente (author/name, source/title), deshalb die Tiefe.
                local == "title" && depth == 0 -> if (title.isEmpty()) title = value
                local == "link" && uri != ATOM && value.isNotEmpty() -> if (link.isEmpty()) link = value
                local == "guid" || local == "id" && depth == 0 -> guid = value
                local == "description" || local == "summary" -> if (summary.isEmpty()) summary = value
                local == "encoded" || local == "content" -> if (content.isEmpty()) content = value
                local in setOf("pubDate", "published", "date") -> date = date ?: FeedDates.parse(HtmlText.plain(value))
                local == "updated" -> updated = FeedDates.parse(HtmlText.plain(value))
                local == "creator" || local == "name" || local == "author" && value.isNotEmpty() ->
                    if (author.isEmpty()) author = value
                local == "category" && value.isNotEmpty() -> categories += value
                local == "videoId" -> videoId = value
                local.lowercase() in setOf("premium", "paid", "ispremium", "paywall") ->
                    premium = value.lowercase() in setOf("true", "1", "yes", "ja")
            }
        }

        private fun addImage(a: Attributes, url: String?) {
            url ?: return
            val type = (a.getValue("type") ?: "") + (a.getValue("medium") ?: "")
            if ("image" in type || type.isEmpty() && Regex("\\.(jpe?g|png|webp)(\\?|$)", RegexOption.IGNORE_CASE).containsMatchIn(url))
                images += Image(url, a.getValue("width")?.toIntOrNull())
        }

        private fun reset() {
            title = ""; link = ""; guid = ""; summary = ""; content = ""; date = null; updated = null
            author = ""; credit = ""; videoId = ""; premium = false
            images.clear(); categories.clear()
        }

        private fun finish() {
            val cleanTitle = HtmlText.plain(title)
            val url = HtmlText.decode(link.ifEmpty { guid }).trim()
            if (cleanTitle.isEmpty() || !url.startsWith("http")) return
            items += FeedItem(
                title = cleanTitle,
                link = url,
                teaser = HtmlText.teaser(summary.ifEmpty { content }, cleanTitle),
                published = date ?: updated,
                imageUrl = pickImage(url),
                imageCredit = HtmlText.plain(credit).ifEmpty { null },
                author = HtmlText.plain(author).substringAfter("(").trimEnd(')').ifEmpty { null },
                categories = categories.map(HtmlText::plain).filter { it.isNotEmpty() }.distinct(),
                videoId = videoId.ifEmpty { null },
                premiumFlag = premium,
                words = maxOf(countWords(summary), countWords(content)),
            )
        }

        private fun countWords(html: String) = if (html.length < 1_500) 0 else HtmlText.plain(html).count { it == ' ' } + 1

        private fun pickImage(base: String): String? {
            val sized = images.filter { it.width != null }
            val best = sized.filter { it.width!! >= TARGET_WIDTH }.minByOrNull { it.width!! }
                ?: sized.maxByOrNull { it.width!! }
                ?: images.firstOrNull()
            val url = best?.url ?: imageInHtml(summary) ?: imageInHtml(content) ?: return null
            val absolute = when {
                url.startsWith("//") -> "https:$url"
                url.startsWith("http") -> url
                else -> runCatching { java.net.URI(base).resolve(url).toString() }.getOrNull() ?: return null
            }
            return HtmlText.decode(absolute).replaceFirst(Regex("^http://"), "https://")
        }

        private fun imageInHtml(html: String): String? =
            Regex("<img\\b[^>]*>", RegexOption.IGNORE_CASE).findAll(html).map { it.value }
                // Zählpixel und Emojis sind keine Artikelbilder.
                .filterNot { Regex("(width|height)=[\"']?[01][\"'\\s>]|/emoji/|pixel|feedburner", RegexOption.IGNORE_CASE).containsMatchIn(it) }
                .firstNotNullOfOrNull { Regex("\\ssrc=[\"']([^\"']+)", RegexOption.IGNORE_CASE).find(it)?.groupValues?.get(1) }
                ?.takeUnless { it.startsWith("data:") }
    }
}

object FeedDates {
    private val zones = mapOf(
        "EST" to "-0500", "EDT" to "-0400", "CST" to "-0600", "CDT" to "-0500", "MST" to "-0700", "MDT" to "-0600",
        "PST" to "-0800", "PDT" to "-0700", "GMT" to "+0000", "UT" to "+0000", "UTC" to "+0000", "Z" to "+0000",
        "CET" to "+0100", "MEZ" to "+0100", "CEST" to "+0200", "MESZ" to "+0200", "BST" to "+0100",
    )
    private val rfc822 = DateTimeFormatterBuilder().parseCaseInsensitive()
        .appendPattern("d MMM yyyy H:mm[:ss] ")
        .appendOffset("+HHMM", "+0000")
        .toFormatter(Locale.ENGLISH)

    fun parse(raw: String): Instant? {
        val text = raw.trim()
        if (text.isEmpty()) return null
        if (text[0].isDigit() && text.length > 4 && text[4] == '-') {
            return runCatching { OffsetDateTime.parse(text.replace(' ', 'T')).toInstant() }.getOrNull()
                ?: runCatching { OffsetDateTime.parse(text, DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm:ssZ")).toInstant() }.getOrNull()
                ?: runCatching { LocalDateTime.parse(text.replace(' ', 'T')).atZone(BERLIN).toInstant() }.getOrNull()
        }
        val body = text.substringAfter(", ").replace(Regex("\\s+"), " ")
            .replace(Regex("^(\\d{1,2} \\p{L}{3}) (\\d{2}) "), "$1 20$2 ")
        val zone = body.substringAfterLast(' ')
        val normalized = body.substringBeforeLast(' ') + " " + (zones[zone.uppercase()] ?: zone.replace(":", ""))
        return runCatching { ZonedDateTime.parse(normalized, rfc822).toInstant() }.getOrNull()
    }
}

val BERLIN: ZoneId = ZoneId.of("Europe/Berlin")
