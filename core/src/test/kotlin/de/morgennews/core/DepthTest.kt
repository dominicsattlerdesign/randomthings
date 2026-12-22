package de.morgennews.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DepthTest {
    private val hour = 3_600_000L
    private val now = 1_000 * 24 * hour
    private var next = 0

    private fun feed(title: String, teaser: String? = null, vararg categories: String) = FeedItem(title, "https://a.de/1", teaser, null, null, null, null, categories.toList(), null, false)
    private fun item(title: String, source: String, days: Int = 1, lean: Lean = Lean.LINKS, kind: DepthKind? = DepthKind.ANALYSE, minutes: Int? = null, seen: Boolean = false, followed: Boolean = false, teaser: String? = null) =
        NewsItem("${next++}", title, teaser, source, source, lean, now - days * 24 * hour, setOf(Section.TIEFGANG), kind = kind, minutes = minutes, seen = seen, followed = followed)
    private fun page(vararg items: NewsItem) = Ranking().edition(items.toList(), now).sections.getValue(Section.TIEFGANG)

    @Test fun `erkennt die Art des Beitrags oder lässt sie offen`() {
        assertEquals(DepthKind.INTERVIEW, Depth.kind("Republik", feed("Historiker Bartov im Interview")))
        assertEquals(DepthKind.MEINUNG, Depth.kind("Surplus Magazin", feed("Kommentar: Die Schuldenbremse muss weg")))
        assertEquals(DepthKind.RECHERCHE, Depth.kind("Correctiv", feed("TikTok spielt massenhaft Betrugsanzeigen aus")))
        assertEquals(DepthKind.ANALYSE, Depth.kind("Makronom", feed("Das Großerbenprivileg")))
        assertNull(Depth.kind("Republik", feed("Wie geht linke Asylpolitik?")))
        assertNull(Depth.kind("Makronom", feed("Wir machen Winterpause …")))
    }

    @Test fun `Lesezeit nur bei vollständigem Text`() {
        assertNull(Depth.minutes(139))
        assertEquals(6, Depth.minutes(1330))
        val text = "Wort ".repeat(900)
        val rss = "<rss><channel><title>Testblog</title><item><title>A</title><link>https://a.de/1</link><description>kurz</description>" +
            "<content:encoded xmlns:content=\"http://purl.org/rss/1.0/modules/content/\"><![CDATA[<p>$text</p>]]></content:encoded></item></channel></rss>"
        val feed = FeedParser.parseFeed(rss.toByteArray())
        assertEquals("Testblog", feed.title)
        assertEquals(4, Depth.minutes(feed.items.single().words))
    }

    @Test fun `ordnet Beiträge den vier Themen zu`() {
        assertEquals(DepthTopic.WIRTSCHAFT, Depth.topic("Republik", "Die Fed erhöht die Zinsen", null))
        assertEquals(DepthTopic.KLIMA, Depth.topic("Infosperber", "Wie Deutschlands Energiewende am Klima vorbei plant", null))
        assertEquals(DepthTopic.MEDIEN, Depth.topic("Übermedien", "Die Tricks der Verbrauchermagazine", null))
        assertEquals(DepthTopic.POLITIK, Depth.topic("Republik", "Wie geht linke Asylpolitik?", null))
        assertEquals(DepthTopic.POLITIK, Depth.topic("Unbekannt", "Ohne jedes Stichwort", null))
    }

    @Test fun `nennt nur echte Namen als Autor`() {
        assertEquals("Maurice Höfgen", Depth.author("Geld für die Welt", "Maurice Höfgen"))
        for (no in listOf("Makronom", "Blätter Redaktion", "Red.", "", "a@b.de", "Carbon Brief Staff")) assertNull(no, Depth.author("Makronom", no))
    }

    @Test fun `Tiefe zählt, die Uhrzeit nicht`() {
        val old = item("Lange Recherche über Pflegeheime", "Correctiv", days = 12, kind = DepthKind.RECHERCHE, minutes = 14)
        val new = item("Kurze Notiz zum Haushalt", "Makronom", days = 0, kind = null)
        assertEquals(listOf(old.id, new.id), page(new, old).map { it.lead.id })
    }

    @Test fun `wem ich folge steht vorn, Gesehenes und Mitteilungen in eigener Sache rücken nach hinten`() {
        val followed = item("Warum die Bundesbank irrt", "Geld für die Welt", followed = true)
        val plain = item("Das Verfahren vor dem Verfahren", "Verfassungsblog")
        val seen = item("Die Wanderungsfalle in Europa", "Makronom", seen = true)
        val aside = item("Wir machen Winterpause …", "Übermedien", followed = true)
        assertEquals(listOf(followed, plain, seen, aside).map { it.id }, page(aside, seen, plain, followed).map { it.lead.id })
        assertTrue(page(followed).single().why().contains("du folgst"))
    }

    @Test fun `unter den ersten zehn stehen zwei Beiträge anderer Ausrichtung`() {
        val words = "Miete Rente Steuer Pflege Schule Bahn Hafen Krankenhaus Rundfunk Wasser Bargeld Theater Kohle Weizen Fischerei".split(' ')
        val left = words.mapIndexed { i, w -> item("$w unter Druck", "Links $i", kind = DepthKind.RECHERCHE, minutes = 16) }
        val other = listOf("Gewinnsteuern", "Viertagewoche").mapIndexed { i, w -> item("$w im Vergleich", "Anders $i", days = 13, lean = Lean.KONSERVATIV_LIBERAL, kind = null) }
        val page = page(*(left + other).toTypedArray())
        assertEquals(2, page.take(10).count { it.lead.lean == Lean.KONSERVATIV_LIBERAL })
        assertTrue(page.take(10).filter { it.lead.lean == Lean.KONSERVATIV_LIBERAL }.all { "anderer Ausrichtung" in it.why() })
    }

    @Test fun `findet den Feed einer Website`() {
        assertEquals("https://example.org", FeedAddress.normalize(" example.org "))
        assertEquals("https://example.org/a", FeedAddress.normalize("http://example.org/a"))
        assertEquals("https://www.youtube.com/@kanal", FeedAddress.normalize("@kanal"))
        for (no in listOf("", "kein Feed", "localhost", "ftp://a.de", "https://192.168.0.1/")) assertNull(no, FeedAddress.normalize(no))
        val html = """<head><link rel="stylesheet" href="/a.css"><link rel="alternate" type="application/rss+xml" title="Blog » Kommentare" href="/comments/feed/">
            <link href='/feed/?a=1&amp;b=2' type='application/rss+xml' rel='alternate'></head>"""
        val found = FeedAddress.candidates("https://example.org/blog/", html)
        assertEquals("https://example.org/feed/?a=1&b=2", found.first())
        assertTrue(found.none { "comments" in it })
        assertTrue("https://example.org/feed" in found)
    }

    @Test fun `findet den Feed eines YouTube-Kanals`() {
        val id = "UCv1WDP5EiipMQ__C4Cg6aow"
        val feeds = listOf("https://www.youtube.com/feeds/videos.xml?playlist_id=UULFv1WDP5EiipMQ__C4Cg6aow", "https://www.youtube.com/feeds/videos.xml?channel_id=$id")
        assertEquals(feeds, FeedAddress.youTubeFeeds("https://www.youtube.com/channel/$id/videos"))
        assertEquals(feeds, FeedAddress.youTubeFeeds("https://www.youtube.com/@kanal", "<script>{\"externalId\":\"$id\"}</script>"))
        assertEquals(emptyList<String>(), FeedAddress.youTubeFeeds("https://www.youtube.com/@kanal", "<html></html>"))
        assertTrue(FeedAddress.isYouTube("https://m.youtube.com/@a"))
        assertTrue(!FeedAddress.isYouTube("https://notyoutube.com/@a"))
    }

    // „Only Good News“ in der Rangfolge
    private fun good(title: String, days: Int, topic: GoodTopic? = GoodTopic.NATUR, seen: Boolean = false, source: String = "Q", image: Boolean = false) =
        NewsItem("${next++}", title, null, source, source, Lean.KEINE, now - days * 24 * hour, setOf(Section.GOOD_NEWS), goodTopic = topic, seen = seen, hasImage = image)

    @Test fun `Good News zeigt nur Freigegebenes, Neues zuerst, dann Älteres, das noch nicht gesehen wurde`() {
        val words = "Biber Störche Wale Luchse Bäume Moore".split(' ')
        val old = words.mapIndexed { i, w -> good("$w kehren zurück", 4 + i) }
        val fresh = good("Schule für alle eröffnet", 0, GoodTopic.MENSCHEN)
        val rejected = good("Dürre im Süden", 0, topic = null)
        val seen = good("Otter gerettet am Fluss", 3, seen = true)
        val edition = Ranking().edition(old + fresh + rejected + seen, now)
        val page = edition.sections.getValue(Section.GOOD_NEWS)
        assertEquals(fresh.id, page.first().lead.id)
        assertEquals(old.map { it.id }.toSet() + fresh.id, page.map { it.lead.id }.toSet())
        assertTrue(page.all { it.others.isEmpty() })
        assertNotNull(edition.today.getValue(Section.GOOD_NEWS).single().lead.goodTopic)
    }

    @Test fun `Good News wird nicht leer, wenn alles schon gesehen ist`() {
        val seen = "Biber Störche Wale Luchse Bäume Moore Schulen".split(' ').mapIndexed { i, w -> good("$w kehren zurück", 4 + i, seen = true) }
        assertEquals(5, Ranking().edition(seen, now).sections.getValue(Section.GOOD_NEWS).size)
    }

    @Test fun `Good News wechselt Themen und Quellen ab und stellt auf der Startseite eine Meldung mit Bild vorn`() {
        val a = "Biber Störche Wale Luchse".split(' ').map { good("$it kehren zurück", 0, source = "A") }
        val b = good("Impfstoff wirkt bei Kindern", 1, GoodTopic.FORSCHUNG, source = "B", image = true)
        val edition = Ranking().edition(a + b, now)
        assertTrue(edition.sections.getValue(Section.GOOD_NEWS).indexOfFirst { it.lead.id == b.id } <= 2)
        assertEquals(b.id, edition.today.getValue(Section.GOOD_NEWS).single().lead.id)
    }
}
