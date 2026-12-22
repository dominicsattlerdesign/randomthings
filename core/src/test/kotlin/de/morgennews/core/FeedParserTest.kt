package de.morgennews.core

import java.time.Instant
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class FeedParserTest {
    private fun rss(item: String, attributes: String = "") =
        """<?xml version="1.0" encoding="UTF-8"?><rss version="2.0" $attributes><channel><title>Kanal</title>$item</channel></rss>"""

    private fun parse(xml: String) = FeedParser.parse(xml.toByteArray())
    private val mediaNs = "xmlns:media=\"http://search.yahoo.com/mrss/\""

    @Test fun `liest RSS mit allen Angaben`() {
        val item = parse(rss("""<item><title>Größter Solarpark &amp;amp; Speicher</title><link>https://a.de/1?x=1&amp;y=2</link>
            <pubDate>Tue, 22 Dec 2026 06:30:00 +0100</pubDate><description><![CDATA[<p>Erster Satz. Zweiter Satz!</p>]]></description>
            <category>Energie</category></item>""")).single()
        assertEquals("Größter Solarpark & Speicher", item.title)
        assertEquals("https://a.de/1?x=1&y=2", item.link)
        assertEquals("Erster Satz. Zweiter Satz!", item.teaser)
        assertEquals(Instant.parse("2026-12-22T05:30:00Z"), item.published)
        assertEquals(listOf("Energie"), item.categories)
    }

    @Test fun `liest Atom und verwechselt Autorname und Quelltitel nicht`() {
        val item = parse("""<feed xmlns="http://www.w3.org/2005/Atom"><title>F</title><entry><source><title>Fremd</title></source>
            <title>Richtig</title><link rel="self" href="https://a.de/self"/><link href="https://a.de/2"/><id>x</id>
            <author><name>Anna Muster</name><uri>https://a.de</uri></author><updated>2026-12-21T10:00:00Z</updated></entry></feed>""").single()
        assertEquals("Richtig", item.title)
        assertEquals("https://a.de/2", item.link)
        assertEquals("Anna Muster", item.author)
        assertEquals(Instant.parse("2026-12-21T10:00:00Z"), item.published)
    }

    @Test fun `liest YouTube-Feeds`() {
        val item = parse("""<feed xmlns:yt="http://www.youtube.com/xml/schemas/2015" $mediaNs xmlns="http://www.w3.org/2005/Atom"><entry>
            <id>yt:video:abc</id><yt:videoId>abcdefghijk</yt:videoId><title>PACERS at LAKERS | HIGHLIGHTS</title>
            <link rel="alternate" href="https://www.youtube.com/watch?v=abcdefghijk"/><published>2026-12-22T05:00:00+00:00</published>
            <media:group><media:title>anders</media:title><media:content url="https://www.youtube.com/v/abc" type="application/x-shockwave-flash"/>
            <media:thumbnail url="https://i.ytimg.com/vi/abc/hq.jpg" width="480" height="360"/></media:group></entry></feed>""").single()
        assertEquals("abcdefghijk", item.videoId)
        assertEquals("PACERS at LAKERS | HIGHLIGHTS", item.title)
        assertEquals("https://i.ytimg.com/vi/abc/hq.jpg", item.imageUrl)
    }

    @Test fun `verkraftet doppelte Attribute im Kopf und HTML-Entitäten`() {
        val item = parse(rss("<item><title>Gr&uuml;n&nbsp;gewinnt</title><link>https://a.de/3</link></item>", "$mediaNs\n $mediaNs")).single()
        assertEquals("Grün gewinnt", item.title)
        assertNull("Kein Anriss im Feed heißt kein Anriss in der App", item.teaser)
    }

    @Test fun `ein abgeschnittener Feed liefert die vollständigen Meldungen`() {
        val xml = rss("<item><title>Ganz</title><link>https://a.de/4</link></item><item><title>Hal")
        assertEquals(listOf("Ganz"), parse(xml.substringBefore("</channel>")).map { it.title })
    }

    @Test fun `beachtet den Zeichensatz aus dem XML-Kopf`() {
        val xml = """<?xml version="1.0" encoding="ISO-8859-1"?><rss><channel><item><title>Zürich</title><link>https://a.de/5</link></item></channel></rss>"""
        assertEquals("Zürich", FeedParser.parse(xml.toByteArray(Charsets.ISO_8859_1)).single().title)
    }

    @Test fun `traut gültigem UTF-8 mehr als einem falschen Kopf und repariert doppelte Kodierung`() {
        val broken = String("Münster – Speicher".toByteArray(), Charsets.ISO_8859_1)
        val xml = """<?xml version="1.0" encoding="ISO-8859-1"?><rss><channel><item><title>Zürich – neu</title><link>https://a.de/5</link><description>$broken</description></item></channel></rss>"""
        val item = parse(xml)
        assertEquals("Zürich – neu", item.single().title)
        assertEquals("Münster – Speicher", item.single().teaser)
    }

    @Test fun `eine HTML-Seite ist kein Feed`() {
        assertThrows(FeedFormatException::class.java) { parse("<html><body><p>Hallo</p></body></html>") }
        assertThrows(FeedFormatException::class.java) { parse("") }
    }

    @Test fun `ein gültiger leerer Feed ist kein Fehler`() = assertTrue(parse(rss("")).isEmpty())

    @Test fun `wählt die passende Bildgröße`() {
        fun images(vararg w: Int) = w.joinToString("") { """<media:content url="https://b.de/$it.jpg" medium="image" width="$it"/>""" }
        fun pick(s: String) = parse(rss("<item><title>T</title><link>https://a.de/6</link>$s</item>", mediaNs)).single().imageUrl
        assertEquals("https://b.de/1280.jpg", pick(images(140, 4000, 1280)))
        assertEquals("https://b.de/700.jpg", pick(images(140, 700)))
        assertEquals("https://b.de/e.jpg", pick("""<enclosure url="http://b.de/e.jpg" type="image/jpeg" length="1"/>"""))
        assertNull(pick("""<enclosure url="https://b.de/p.mp3" type="audio/mpeg" length="1"/>"""))
    }

    @Test fun `findet Bilder in der Beschreibung, aber keine Zählpixel`() {
        fun pick(html: String) = parse(rss("<item><title>T</title><link>https://a.de/x/7</link><description><![CDATA[$html]]></description></item>")).single().imageUrl
        assertEquals("https://b.de/i.jpg", pick("""<img src="https://t.de/z.gif" width="1" height="1"/><img alt="" src="https://b.de/i.jpg">"""))
        assertEquals("https://a.de/bild.png", pick("""<img src="/bild.png">"""))
        assertNull(pick("""<img src="https://t.de/z.gif" width="1" height="1"/>"""))
    }

    @Test fun `versteht übliche Datumsformate`() {
        val expected = Instant.parse("2026-07-01T10:00:00Z")
        for (s in listOf("Wed, 01 Jul 2026 12:00:00 +0200", "Wed, 1 Jul 2026 10:00:00 GMT", "Wed, 01 Jul 2026 06:00:00 EDT", "01 Jul 2026 10:00 UT", "Wed, 01 Jul 26 12:00:00 +0200",
            "2026-07-01T12:00:00+02:00", "2026-07-01T10:00:00.000Z", "2026-07-01T12:00:00+0200", "2026-07-01 12:00:00")) assertEquals(s, expected, FeedDates.parse(s))
        assertNull(FeedDates.parse("gestern"))
    }

    @Test fun `findet das Datum auch zwischen HTML-Resten`() {
        val item = parse(rss("<item><title>T</title><link>https://a.de/8</link><pubDate>Mon, 30 Nov 26 &lt;time datetime=&quot;x&quot;&gt;07:20:00 +0100&lt;/time&gt;\n</pubDate></item>")).single()
        assertEquals(Instant.parse("2026-11-30T06:20:00Z"), item.published)
    }

    @Test fun `Anriss hat höchstens drei Sätze und trennt nicht an Abkürzungen`() {
        assertEquals("Am 3. Mai kam Dr. Meier. Zwei. Drei.", HtmlText.teaser("Am 3. Mai kam Dr. Meier. Zwei. Drei. Vier.", "T"))
        assertEquals("Text.", HtmlText.teaser("<p>Text.</p> <p>The post Titel appeared first on Blog.</p>", "T"))
        assertNull(HtmlText.teaser("Gleich", "gleich"))
        assertTrue(HtmlText.teaser("wort ".repeat(200), "T")!!.length <= 363)
    }

    @Test fun `erkennt Bezahlartikel nur an echten Kennzeichen`() {
        fun item(title: String, link: String = "https://a.de/x", cats: List<String> = emptyList(), flag: Boolean = false) =
            FeedItem(title, link, null, null, null, null, null, cats, null, flag)
        assertTrue(Paywall.isPaid(item("heise+ | Router im Test")))
        assertTrue(Paywall.isPaid(item("F+ Kommentar: Zinsen")))
        assertTrue(Paywall.isPaid(item("T", "https://www.welt.de/politik/plus123456/x.html")))
        assertTrue(Paywall.isPaid(item("T", cats = listOf("Premium"))))
        assertTrue(Paywall.isPaid(item("T", flag = true)))
        assertFalse(Paywall.isPaid(item("Premier League: Arsenal im Plus")))
        assertFalse(Paywall.isPaid(item("Deutschlandticket: Abo wird teurer", "https://a.de/abo-wird-teurer")))
        assertFalse(Paywall.isPaid(item("Plus 3 Prozent: Löhne steigen")))
    }
}
