package de.morgennews.core

import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import org.jsoup.Jsoup
import org.jsoup.nodes.Document
import org.jsoup.nodes.Element
import org.jsoup.nodes.Node
import org.jsoup.nodes.TextNode
import org.jsoup.select.NodeVisitor
import org.jsoup.select.Selector

enum class BlockKind(val id: Char) { TEXT('t'), HEADING('h'), ITEM('l'), QUOTE('q') }

/** Ein Absatz, eine Zwischenüberschrift, ein Listenpunkt oder ein Zitat. */
data class ArticleBlock(val kind: BlockKind, val text: String)

/**
 * Der lesbare Teil einer Artikelseite.
 *
 * @param partial Die Seite sagt selbst, dass der Rest nur mit Abo zu lesen ist. Er wird nie angezeigt, auch wenn er im Quelltext steht.
 */
data class ArticleText(val blocks: List<ArticleBlock>, val partial: Boolean = false) {
    fun encode(): String = blocks.joinToString("\n") { "${it.kind.id}${it.text.replace('\n', ' ')}" }

    companion object {
        private const val MIN_CHARS = 350
        private const val GOOD_PARAGRAPH = 60
        private const val SHORT = 2_500
        private const val DROP =
            "script, style, noscript, template, svg, iframe, form, button, input, select, nav, aside, footer, figure, figcaption, picture, video, audio, table, dialog, [hidden], [aria-hidden=true], " +
                "[role=navigation], [role=complementary], [role=dialog], [role=banner], [style~=(?i)display:\\s*none]"
        private val noise = Regex(
            "(^|[\\s_-])(related|recommend\\w*|newsletter\\w*|comment\\w*|kommentar\\w*|community\\w*|share\\w*|sharing|social\\w*|disqus\\w*|promo\\w*|advert\\w*|ads?|anzeige|werbung|sponsor\\w*|cookie\\w*|consent\\w*|breadcrumbs?|" +
                "sidebar|teaser(s|list|box)?|more-?(on|stories|articles)|read-?(more|next)|see-?also|mehr-?zum-?thema|weiterlesen|(post-?)?authors?-?(box|bio|biography|info|card|list)|outro\\w*|bio|recirc\\w*|most-?popular|post-?grid|latest|membership\\w*|produktteaser|slider|article-?footer|trust-?box|cards?-?(list|grid)|byline|caption\\w*|credits?|tags?|taglist|" +
                "topics?|pagination|post-?nav\\w*|subscribe\\w*|subscription|donat\\w*|spenden?\\w*|popup|modal|toc|table-of-contents|jp-relatedposts|sharedaddy|metadata|post-?meta|entry-?meta|" +
                "copyright|print-?only|sr-only|screen-reader\\w*|visually-?hidden|a-?wrapper--teaser)(?=$|[\\s_-])",
            RegexOption.IGNORE_CASE,
        )
        /** Davon das, was auch länger sein darf als der Artikel. */
        private val others = Regex("(^|[\\s_-])(comment|kommentar|disqus|related|recommend|recirc|cookie|consent)", RegexOption.IGNORE_CASE)
        /** Einzelne Zeilen, die mitten im Text um Aufmerksamkeit bitten. */
        private val boilerplate = Regex(
            "^(anzeige|werbung|advertisement|lesen sie (auch|mehr|dazu)|lies auch|mehr zum thema|auch interessant|read more|read also|also read|related( articles| stories)?|share this|teilen|sign up (for|to)|subscribe to|" +
                "newsletter|jetzt (abonnieren|spenden)|click here|hier klicken|follow us|folge uns|quellen?:?$|foto:|bild:|image( credit)?:|photo( by|:)|getty images|listen to this article|empfohlener redaktioneller inhalt|" +
                "externe[nr]? inhalt|video laden|the post .+ appeared first|der beitrag .+ erschien zuerst|all rights reserved|alle rechte vorbehalten|copyright|©)",
            RegexOption.IGNORE_CASE,
        )
        /** Aufrufe und Angaben zur Seite selbst. Bewusst ganze Wendungen, denn über Spenden oder Cookies schreiben auch echte Artikel. */
        private val appeal = Regex(
            "unser\\w* (kostenlose\\w* )?newsletter|our (\\w+ )?newsletters?|newsletters? deliver|themenspezifische newsletter|kostenlos täglich|receive our|free email|people who already subscribe|" +
                "support us|(unterstütz\\w*|spende\\w*) (uns|unsere|bitte)\\b|unterstützt uns|your support helps|help us (spread|grow|close)|help(s)? us continue|ihre spende|dank ihrer hilfe|dank ihren spenden|unbezahlter arbeit und spenden|" +
                "membership drive|hit our goal of raising|raise \\$|cookies (that|to give)|technisch notwendige cookies|kommentarfunktion|bitte kommentiere|kommentieren sie den|urheberrechtlich geschützt|partnerlinks?\\b|" +
                "neue abos|probeabo|bei google (anzeigen|nach informationen)|\\blese(zeit|dauer)\\b|\\bmin(ute)?s? read\\b|dieses thema im programm|berichtete (das zdf|zdfheute)|early peek|front of the line|substack ist|weitere kommentare|" +
                "sind sie bereit für mehr|©|mandatory credit|getty images|^tagged:?|^see more:?$|you can follow .{3,60} on|follow .{3,40} on (twitter|x|instagram)|staff writer|partnerships? with lakers|geben sie ihre e-mail|enter your email|" +
                "which ones you want|auf dem laufenden bleiben|artikel anhören|ki-stimme|ai voice|nach oben scrollen|erhalten sie die neusten|rabattcode|^videos by |job-platform|was used in this report|gnm app|gnm\\+|link kopieren|" +
                "^(cover |header |banner )?image: |^bild: |^doi: |preferred source on google|did this solution stand out|für dein postfach|deinen blick auf die welt|bis jahresende brauchen wir|^feedback: |jederzeit kündbar|wochentaz|kein konzern\\. kein verleger|ist (politik|sozial|wirtschafts)?wissenschaftler\\w* und co-|war dieser artikel nützlich|artikel empfehlen|mit twint|^(ja|nein|quelle|thema|zeit):?$|this website uses|^more tips here|scrolls (forwards|backwards)|jumps to next unread|marks all comments|billed annually|biggest impact|/month$",
            RegexOption.IGNORE_CASE,
        )
        /** Ab hier folgt nichts mehr, was zum Artikel gehört. */
        private val ending = Regex(
            "^(verwandte themen|you might also be interested in|want to know more|topics|über die autor:?innen|about the authors?|past versions|aktuelles|weiterlesen mit .*|mehr zum thema|weitere (artikel|themen|beiträge)|weiterführende informationen|themenbezogene interessenbindung|related (articles|stories|posts|content)|more (in|from|on|stories)\\b.*|latest|latest news|" +
                "you (may|might) also like|recommended( for you)?|export metadata|suggested citation|ergänzungen|\\d+ (kommentare?|ergänzungen|comments?)|kommentare?|comments?|kommentieren sie den artikel|reuse this work freely|" +
                "download the new sb nation app|ausserdem heute im magazin|in eigener sache|im kontext|das könnte (dich|sie) auch interessieren|auch interessant|passend zum thema|leserkommentare|älteste|subscribe|support us[.!]?|" +
                "bitte unterstützt uns[.!]?|sind sie bereit für mehr\\?|über'n tellerrand|get an early peek.*|psst.*|war dieser artikel nützlich\\?|about the author|über (den autor|die autorin))(?=$|[:.!?])",
            RegexOption.IGNORE_CASE,
        )
        private val locked = Regex(
            "exklusiv für|nur für (abonnent|mitglied|unterstützer)|(bereits|schon) (abonnent|mitglied|registriert|ein abo)|(mit|im) (dem )?(plus-?|probe)?abo weiterlesen|jetzt weiterlesen|weiterlesen mit|already a (subscriber|member)|" +
                "subscribers? only|subscribe to (continue|read)|dieser (artikel|beitrag|text) ist (nur )?(für|mit)|this (post|article) is for",
            RegexOption.IGNORE_CASE,
        )
        private val space = Regex("[\\s\\u00A0\\u200B\\u00AD]+")

        fun decode(text: String, partial: Boolean = false) = ArticleText(
            text.split('\n').mapNotNull { line -> BlockKind.entries.find { it.id == line.firstOrNull() }?.let { ArticleBlock(it, line.drop(1)) } }, partial,
        )

        /** Sucht den Artikel auf seiner Seite. `null`, wenn dort keiner zu erkennen ist. */
        fun of(html: String, url: String, title: String): ArticleText? = read(Jsoup.parse(html, url), title)

        /** Mit den Bytes erkennt jsoup die Zeichenkodierung auch an der Angabe in der Seite. */
        fun of(html: ByteArray, charset: String?, url: String, title: String): ArticleText? = read(Jsoup.parse(html.inputStream(), charset, url), title)

        private fun read(page: Document, title: String): ArticleText? {
            val facts = facts(page)
            for (selector in facts.locked) try { page.select(selector).remove() } catch (_: Selector.SelectorParseException) { /* fehlerhafte Angabe der Seite */ }
            page.select(DROP).remove()
            // Vor dem Aufräumen nachsehen, denn die Bezahlschranke selbst zählt als Beiwerk.
            val barrier = page.body().select("p, div, span, h2, h3, h4, a, button").any { e ->
                e.ownText().let { it.length in 8..160 && locked.containsMatchIn(it) } && (e.parents() + e).none { others.containsMatchIn("${it.className()} ${it.id()}") || isCard(it) }
            }
            strip(page) { it.normalName() !in setOf("article", "main", "p") && !it.normalName().matches(Regex("h[1-6]")) && noise.containsMatchIn("${it.className()} ${it.id()}") }
            strip(page, ::isCard)
            val raw = blocks(container(page))
            val blocks = clean(raw, title)
            val length = blocks.sumOf { it.text.length }
            val body = facts.body?.takeIf { !facts.paid }?.let { clean(paragraphs(it), title) }.orEmpty()
            val best = if (body.sumOf { it.text.length } > length * 1.5) body else blocks
            val chars = best.filter { it.kind != BlockKind.HEADING }.sumOf { it.text.length }
            val cut = facts.paid || chars < SHORT && best === blocks && barrier
            // Vor einer Bezahlschranke steht oft nur der Vorspann. Auch der ist lesenswert.
            return if (chars >= if (facts.paid) 2 * GOOD_PARAGRAPH else MIN_CHARS) ArticleText(best, cut) else null
        }

        /** Entfernt Beiwerk, aber nie so viel, dass vom Artikel nichts übrig bliebe. */
        private fun strip(page: Document, unwanted: (Element) -> Boolean) {
            val body = page.body()
            val total = weight(body)
            val found = LinkedHashSet<Element>()
            for (element in body.getAllElements()) {
                if (element === body || element.parents().any(found::contains) || !unwanted(element)) continue
                // Heißt der Behälter des ganzen Artikels zufällig wie Beiwerk, bleibt er stehen.
                if (element.selectFirst("h1") != null && weight(element) * 5 >= total * 2) continue
                found.add(element)
            }
            fun foreign(element: Element) = others.containsMatchIn("${element.className()} ${element.id()}")
            fun letters(element: Element) = element.select("p").sumOf { it.text().length }
            // Manche Seiten bestehen aus lauter verlinkten Kurzmeldungen. Dann sind die Karten der Inhalt.
            val (known, unsure) = found.partition(::foreign)
            if (unsure.sumOf(::letters) * 5 > (letters(body) - known.sumOf(::letters)) * 4) found.removeAll(unsure.toSet())
            // Das Größte zuletzt: Es könnte der Artikel selbst sein.
            var rest = total
            for ((element, weight) in found.map { it to weight(it) }.sortedBy { it.second }) {
                if (weight > 0 && (rest - weight < MIN_CHARS || !foreign(element) && weight * 10 > total * 3)) continue
                rest -= weight
                element.remove()
            }
        }

        /** Hinweis auf einen anderen Artikel: verlinkte Überschrift, dazu höchstens ein kurzer Anriss. */
        private fun isCard(element: Element): Boolean {
            if (element.normalName() !in setOf("article", "li", "div", "section", "a") || element.text().length > 700) return false
            val heading = element.selectFirst("h2, h3, h4, h5") ?: return false
            return (heading.closest("a") != null || heading.selectFirst("a[href]")?.text()?.length.let { it != null && it * 10 >= heading.text().length * 9 }) && element.select("p").size <= 3
        }

        /** Was die Seite in ihren Angaben für Suchmaschinen über sich sagt. */
        private class Facts(val paid: Boolean, val body: String?, val locked: List<String>)

        private fun facts(page: Document): Facts {
            val found = page.select("script[type=application/ld+json]").flatMap { script ->
                try { objects(Json.parseToJsonElement(script.data().trim())) } catch (_: SerializationException) { emptyList() }
            }
            fun JsonObject.text(key: String) = (this[key] as? JsonPrimitive)?.content
            fun JsonObject.paid() = text("isAccessibleForFree").equals("false", ignoreCase = true)
            return Facts(found.any { it.paid() }, found.mapNotNull { it.text("articleBody") }.maxByOrNull { it.length }, found.filter { it.paid() }.mapNotNull { it.text("cssSelector") })
        }

        private fun objects(json: JsonElement): List<JsonObject> = when (json) {
            is JsonObject -> listOf(json) + json.values.flatMap(::objects)
            is JsonArray -> json.flatMap(::objects)
            else -> emptyList()
        }

        private fun plain(text: String) = space.replace(text.replace("\u00AD", ""), " ").trim()

        /** Zeichen in richtigen Absätzen. Kurze Zeilen und Linklisten zählen nicht. */
        private fun weight(element: Element): Int = element.select("p, blockquote, li").filter { it.select("p, li").size <= if (it.normalName() == "blockquote") 0 else 1 }.sumOf(::ownWeight) + if (element.selectFirst("p") == null) looseText(element) else 0

        private fun looseText(element: Element) = element.ownText().length.takeIf { it >= GOOD_PARAGRAPH } ?: 0

        private fun ownWeight(paragraph: Element): Int {
            val text = paragraph.text().length
            val links = paragraph.select("a").sumOf { it.text().length }
            return if (text < GOOD_PARAGRAPH || links * 2 > text) 0 else text - links
        }

        /** Das kleinste Element, das fast den ganzen Text enthält. */
        private fun container(page: Document): Element {
            val scopes = page.select("[itemprop=articleBody], article, main, [role=main]").toList()
            val all = weight(page.body())
            var here = scopes.map { it to weight(it) }.filter { it.second * 2 >= all && it.second > 0 }.minByOrNull { it.second }?.first
                ?: scopes.maxByOrNull(::weight)?.takeIf { weight(it) >= 1_000 } ?: page.body()
            while (true) here = here.children().firstOrNull { weight(it) * 10 >= weight(here) * 9 && weight(it) > 0 && it.normalName() !in setOf("p", "ul", "ol", "blockquote") } ?: return here
        }

        private fun blocks(root: Element): List<ArticleBlock> {
            val out = mutableListOf<ArticleBlock>()
            val loose = StringBuilder()
            var kind = BlockKind.TEXT
            fun flush() {
                val text = plain(loose.toString())
                loose.clear()
                if (text.isNotEmpty()) out += ArticleBlock(kind, text)
            }
            fun kindOf(node: Node?): BlockKind {
                var at = node
                while (at is Element && at !== root) {
                    when (at.normalName()) {
                        "h1", "h2", "h3", "h4", "h5", "h6" -> return BlockKind.HEADING
                        "li" -> return BlockKind.ITEM
                        "blockquote" -> return BlockKind.QUOTE
                    }
                    at = at.parent()
                }
                return BlockKind.TEXT
            }
            root.traverse(object : NodeVisitor {
                override fun head(node: Node, depth: Int) {
                    if (node is TextNode) loose.append(node.wholeText)
                    else if (node is Element && (node.isBlock || node.normalName() == "br")) {
                        // Ein einzelner Umbruch gliedert keine Absätze, zwei schon.
                        if (node.normalName() == "br") { if (loose.endsWith("\n")) flush() else loose.append('\n') } else { flush(); kind = kindOf(node) }
                    }
                }
                override fun tail(node: Node, depth: Int) {
                    if (node is Element && node.isBlock) { flush(); kind = kindOf(node.parent()) }
                }
            })
            flush()
            // Zeilen, die nur aus Links bestehen, sind Verweise und kein Text.
            val links = root.select("p, li, div, h2, h3, h4").filter { e -> e.text().length in 1..150 && e.select("a").sumOf { it.text().length } >= e.text().length * 0.9 }.mapTo(HashSet()) { plain(it.text()) }
            return out.filter { it.text !in links }
        }

        private fun paragraphs(body: String): List<ArticleBlock> {
            val text = if ('<' in body) return blocks(Jsoup.parseBodyFragment(body).body()) else HtmlText.decode(body)
            val lines = text.split(Regex("\\n+")).map(::plain).filter { it.isNotEmpty() }
            if (lines.size > 1) return lines.map { ArticleBlock(BlockKind.TEXT, it) }
            // Ohne Absätze liest sich ein langer Text schlecht.
            return HtmlText.sentences(plain(text)).chunked(4).map { ArticleBlock(BlockKind.TEXT, it.joinToString(" ")) }
        }

        private fun clean(blocks: List<ArticleBlock>, title: String): List<ArticleBlock> {
            val seen = HashSet<String>()
            var kept = blocks.filter { b ->
                b.text.any(Char::isLetter) && !(b.text.length < 200 && boilerplate.containsMatchIn(b.text)) && !b.text.equals(plain(title), ignoreCase = true) && (b.kind == BlockKind.HEADING || seen.add(b.text))
            }
            fun sentence(b: ArticleBlock) = b.kind != BlockKind.HEADING && b.text.length >= GOOD_PARAGRAPH && b.text.any { it in ".!?…:" }
            kept.indices.firstOrNull { i -> ending.containsMatchIn(kept[i].text) && kept[i].text.length < 80 && kept.subList(0, i).any(::sentence) }?.let { kept = kept.subList(0, it) }
            kept = kept.filterNot { it.text.length < 420 && appeal.containsMatchIn(it.text) }
            // Vor dem ersten richtigen Satz stehen Datum, Autor und Rubrik, danach Schlagwörter und Verweise.
            val first = kept.indexOfFirst(::sentence)
            if (first < 0) return emptyList()
            kept = kept.subList(first, kept.indexOfLast(::sentence) + 1)
            // Zwischen Vorspann und Text stehen oft noch einmal Autor und Datum.
            kept = kept.filterIndexed { i, b -> i !in 1..7 || b.kind != BlockKind.TEXT || b.text.length >= GOOD_PARAGRAPH || b.text.last() in ".!?…:“”\"»" }
            // Eine Zwischenüberschrift ohne Text darunter gehörte zu etwas Entferntem.
            return kept.filterIndexed { i, b -> b.kind != BlockKind.HEADING || kept.getOrNull(i + 1)?.kind.let { it != null && it != BlockKind.HEADING } }
        }
    }
}
