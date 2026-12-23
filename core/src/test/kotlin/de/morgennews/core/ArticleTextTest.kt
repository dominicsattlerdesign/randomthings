package de.morgennews.core

import org.junit.Test
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue

class ArticleTextTest {
    private val a = "Der erste Absatz erzählt ausführlich, was am Vormittag in der Stadt geschehen ist und wer daran beteiligt war."
    private val b = "Der zweite Absatz ordnet das Geschehen ein, nennt Zahlen und lässt eine Fachfrau aus dem Rathaus zu Wort kommen."
    private val c = "Der dritte Absatz blickt voraus und erklärt, welche Entscheidungen in den nächsten Wochen noch anstehen werden."
    private val d = "Der vierte Absatz schließt mit einem Beispiel aus der Nachbarstadt, in der es schon einmal ganz ähnlich gelaufen ist."

    private fun read(body: String, head: String = "") = ArticleText.of("<html><head>$head</head><body>$body</body></html>", "https://a.de/1", "Ein Titel für den Test")

    @Test fun `findet den Text und lässt alles drumherum weg`() {
        val text = read(
            """<nav><p>Politik Wirtschaft Sport</p></nav>
            <article><h1>Ein Titel für den Test</h1><p>$a</p><h2>Zahlen</h2><p>$b</p>
            <div class="newsletter-box"><p>Jede Woche das Beste direkt in dein Postfach, melde dich gleich an und verpasse nichts.</p></div>
            <ul><li>Erster Punkt der Liste</li><li>Zweiter Punkt der Liste</li></ul><p>$c</p><blockquote><p>$d</p></blockquote></article>
            <div class="comments"><p>Das sehe ich ganz anders, und zwar aus vielen Gründen, die ich hier lang und breit erkläre.</p></div>
            <footer><p>Impressum</p></footer>""",
        )!!
        assertEquals(listOf(a, "Zahlen", b, "Erster Punkt der Liste", "Zweiter Punkt der Liste", c, d), text.blocks.map { it.text })
        assertEquals(listOf(BlockKind.TEXT, BlockKind.HEADING, BlockKind.TEXT, BlockKind.ITEM, BlockKind.ITEM, BlockKind.TEXT, BlockKind.QUOTE), text.blocks.map { it.kind })
        assertFalse(text.partial)
    }

    @Test fun `lange Kommentare und verwandte Artikel schlagen den Text nicht`() {
        val talk = (1..12).joinToString("") { "<p>Kommentar $it: $b $c</p>" }
        val text = read("<div class=content><p>$a</p><p>$b</p><p>$c</p><p>$d</p></div><div id=comments>$talk</div><div class=related>$talk</div>")!!
        assertEquals(listOf(a, b, c, d), text.blocks.map { it.text })
    }

    @Test fun `eine Überschrift mit Sprungmarke bleibt stehen`() {
        assertTrue("Zahlen" in read("<article><p>$a</p><p>$b</p><h2 id=toc_1>Zahlen</h2><p>$c</p><p>$d</p></article>")!!.blocks.map { it.text })
    }

    @Test fun `nimmt den Text aus den Angaben für Suchmaschinen, wenn die Seite selbst leer ist`() {
        val text = read("<div id=app></div>", """<script type="application/ld+json">{"@type":"NewsArticle","articleBody":"$a\n\n$b\n\n$c\n\n$d"}</script>""")!!
        assertEquals(a, text.blocks.first().text)
    }

    @Test fun `Bezahltes bleibt verborgen, auch wenn es im Quelltext steht`() {
        val text = read(
            "<article><p>$a</p><p>$b</p><div class=abo><p>$c</p><p>$d</p></div></article>",
            """<script type="application/ld+json">{"@type":"NewsArticle","isAccessibleForFree":false,"articleBody":"$a $b $c $d","hasPart":{"@type":"WebPageElement","isAccessibleForFree":false,"cssSelector":".abo"}}</script>""",
        )!!
        assertTrue(text.partial)
        assertFalse(text.blocks.any { "Absatz blickt voraus" in it.text || "Nachbarstadt" in it.text })
    }

    @Test fun `ohne Artikel gibt es nichts`() {
        assertNull(read("<nav><a href=/>Start</a></nav><p>Bitte JavaScript einschalten.</p>"))
        assertNull(ArticleText.of("", "https://a.de", "T"))
    }

    @Test fun `übersteht das Speichern`() {
        val text = ArticleText(listOf(ArticleBlock(BlockKind.HEADING, "Titel"), ArticleBlock(BlockKind.TEXT, "Text\tmit Tab"), ArticleBlock(BlockKind.QUOTE, "„Zitat“")), partial = true)
        assertEquals(text, ArticleText.decode(text.encode(), true))
    }
}
