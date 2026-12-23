package de.morgennews.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class RankingTest {
    private val hour = 3_600_000L
    private val now = 1_000 * hour
    private var next = 0

    private fun item(
        title: String, section: Section = Section.DEUTSCHLAND, source: String = "Quelle ${next}", lean: Lean = Lean.MITTE, hours: Double = 1.0,
        teaser: String? = null, video: Boolean = false, opinion: Boolean = false, more: Set<Section> = emptySet(), publisher: String = source,
    ) = NewsItem("id${next++}", title, teaser, source, publisher, lean, now - (hours * hour).toLong(), setOf(section) + more, isVideo = video, isOpinion = opinion)

    /** Überschriften ohne gemeinsame Wörter, damit nichts versehentlich zusammengefasst wird. */
    private fun word(n: Int) = "Thema" + ('a' + n / 26) + ('a' + n % 26) + " Vorgang" + ('a' + n % 26) + ('a' + n / 26)
    private fun edition(items: List<NewsItem>, strength: FocusStrength = FocusStrength.LEICHT) = Ranking(RankingSettings(strength)).edition(items, now)
    private fun page(items: List<NewsItem>, section: Section = Section.DEUTSCHLAND, strength: FocusStrength = FocusStrength.LEICHT) =
        edition(items, strength).sections.getValue(section)

    /** Eine Meldung neben einer neutralen, denn allein auf der Seite dürfte sie wegen der 50-%-Regel keinen Bonus haben. */
    private fun one(item: NewsItem, section: Section = Section.DEUTSCHLAND, strength: FocusStrength = FocusStrength.LEICHT) =
        page(listOf(item, item("Neues Museum öffnet", section, hours = 5.0)), section, strength).single { it.lead.id == item.id }

    // Dubletten

    private fun together(vararg titles: Pair<String, String?>): Boolean {
        val filler = (0 until 60).map { item(word(it)) }
        return Duplicates.group(titles.map { item(it.first, teaser = it.second) } + filler).any { it.size == titles.size }
    }

    @Test fun `dasselbe Ereignis aus verschiedenen Medien wird zusammengefasst`() {
        assertTrue(together("Krise: EZB rät wegen Cyberangriffen auf Banken zu Bargeldvorrat" to null, "EZB-Bankenaufsicht rät wegen Cyberangriffen zu einem Bargeldvorrat" to null))
        assertTrue(together("Müller mit Vancouver erstmals MLS-Champion" to null, "1:0-Finalsieg – Müllers Vancouver Whitecaps erstmals MLS-Champion" to null))
        assertTrue(together("Kuss-Eklat in Spanien: Urteil gegen Rubiales bestätigt" to null, "Gericht bestätigt Rubiales-Verurteilung wegen WM-Kusses" to null))
    }

    @Test fun `verschiedene Ereignisse bleiben getrennt`() {
        assertFalse(together("Was ist Ihr gesamtes Weihnachtsgeschenk?" to null, "„Fast Tech“ als Weihnachtsgeschenk – die versteckten Risiken" to null))
        assertFalse(together("Hansa Rostock trennt sich von Sportdirektor Amir Shapourzadeh" to null, "Nach Krösche: Frankfurt trennt sich auch von Sportdirektor Hardung" to null))
        assertFalse(together("Gute Nachrichten in der Geschichte, 20. Dezember" to null, "Heute in der Geschichte des Obersten Gerichtshofs: 20. Dezember 1976" to null))
        assertFalse(together("Baden-Württemberg startet Mobilfunk-Offensive" to null, "Baden-Württemberg: Offenbar Anschlag auf Rüstungsfirma vereitelt" to null))
    }

    @Test fun `ähnliche Meldungen mit großem zeitlichen Abstand und Videos bleiben getrennt`() {
        val old = item("EZB rät Banken zu Bargeldvorrat", hours = 60.0)
        assertTrue(Duplicates.group(listOf(old, item("EZB rät Banken zu Bargeldvorrat"))).all { it.size == 1 })
        assertTrue(Duplicates.group(listOf(item("Bulls bei Heat Highlights", video = true), item("Bulls bei Heat Highlights", video = true))).all { it.size == 1 })
    }

    @Test fun `vorn steht die ausgewogene Quelle, nie die Meinung`() {
        val opinion = item("Bundestag beschließt Rentenpaket", opinion = true, teaser = "x")
        val left = item("Bundestag beschließt Rentenpaket", lean = Lean.LINKS, teaser = "x")
        val middle = item("Bundestag beschließt Rentenpaket")
        assertEquals(middle, Duplicates.group(listOf(opinion, left, middle)).single().first())
    }

    // Punkte

    @Test fun `zwei Quellen zählen mehr als jeder Schwerpunkt`() {
        for (strength in FocusStrength.entries) {
            val focus = item("SPD fordert höheren Mindestlohn in Stuttgart", lean = Lean.LINKS, hours = 1.0)
            val big = listOf(item("Erdbeben erschüttert Kölner Bucht", hours = 1.0), item("Erdbeben erschüttert Kölner Bucht schwer", hours = 1.0))
            assertEquals("$strength", big.map { it.id }.toSet(), page(listOf(focus) + big, strength = strength).first().items.map { it.id }.toSet())
        }
    }

    @Test fun `der Bonus verdrängt keine mehrfach gemeldete Nachricht, die ohne ihn vorn stünde`() {
        for (strength in FocusStrength.entries) for (age in 1..22) {
            // Ohne Bonus knapp dahinter, mit Bonus läge die Einzelmeldung vorn.
            val focus = item("SPD fordert höheren Mindestlohn in Stuttgart", lean = Lean.LINKS, hours = 0.1)
            val big = listOf(item("Erdbeben erschüttert Kölner Bucht", hours = age.toDouble()), item("Erdbeben erschüttert Kölner Bucht schwer", hours = age.toDouble()))
            val with = page(listOf(focus) + big, strength = strength)
            val without = page(listOf(focus) + big, strength = FocusStrength.AUS)
            if (without.first().publishers == 2) assertEquals("$strength, $age Stunden", 2, with.first().publishers)
        }
    }

    @Test fun `zwei Feeds desselben Hauses sind eine Quelle`() {
        val pair = listOf(item("Erdbeben erschüttert Kölner Bucht", publisher = "srf.ch"), item("Erdbeben erschüttert Kölner Bucht", publisher = "srf.ch"))
        assertEquals(1, page(pair).single().publishers)
        assertEquals("bbci.co.uk", SourceCatalog.all.first { it.name == "BBC Business" }.publisher)
        assertEquals("srf.ch", SourceCatalog.all.first { it.name == "SRF Schweiz" }.publisher)
        assertEquals(1, SourceCatalog.all.filter { it.name in setOf("Lakers Nation", "Silver Screen and Roll") }.map { it.publisher }.distinct().size)
    }

    @Test fun `Lakers und Baden-Württemberg stehen bei gleichem Alter vorn`() {
        assertEquals("Lakers holen fünften Sieg", page(listOf(item("Celtics verlieren", Section.NBA), item("Lakers holen fünften Sieg", Section.NBA)), Section.NBA).first().lead.title)
        assertEquals("Stuttgart sperrt Neckartalstraße", page(listOf(item("Flughafen in Kassel schließt"), item("Stuttgart sperrt Neckartalstraße"))).first().lead.title)
        assertEquals("Speicher", "Batteriespeicher ans Netz gegangen", page(listOf(item("Neue Grafikkarte vorgestellt", Section.ENERGIE), item("Batteriespeicher ans Netz gegangen", Section.ENERGIE)), Section.ENERGIE).first().lead.title)
    }

    @Test fun `Werbung, Wett-Tipps, Ticker und fremde Landespolitik rücken nach hinten`() {
        val bad = listOf("heise-Angebot: iX-Workshop Netzwerke", "Beste Wetten für den Spieltag", "LIVE! Isaksen trifft", "Gewinnspiel zum Advent", "Podcast: Folge 12", "Sunderland will Amad zurück - der Klatsch am Mittwoch", "Trusty weckt Interesse - Klatsch")
        for (title in bad) assertNotNull(title, Clutter.of(title, ""))
        for (title in listOf("Regierung sagt Wettbüros den Kampf an", "Live-Musik kehrt in die Clubs zurück", "Anzeigen wegen Betrugs nehmen zu", "Tesla bringt Assisted Driving", "Klatsche für den Tabellenführer")) assertNull(title, Clutter.of(title, ""))
        assertTrue(Ranking.onlyOtherState("Bayerischer Landtag streitet über Skipisten"))
        assertFalse(Ranking.onlyOtherState("Bayerns Ministerpräsident will Bundesrat anrufen"))
        assertFalse(Ranking.onlyOtherState("Landtag in Stuttgart beschließt Haushalt"))
        assertEquals("Neues Museum öffnet", page(listOf(item("Gewinnspiel zum Advent", hours = 0.1), item("Neues Museum öffnet", hours = 20.0))).first().lead.title)
    }

    @Test fun `Fußball aus anderen Ländern rückt nach hinten, auch wenn viele berichten`() {
        val abroad = listOf("Lazio gewinnt die Supercoppa gegen Inter", "PSG verliert in Marseille", "Celtic's Trusty zieht MLS-Interesse auf sich")
        for (title in abroad) assertTrue(title, SectionFilter.onlyAbroad(listOf(item(title, Section.FUSSBALL))))
        for (title in listOf("Arsenal holt Stürmer von PSG", "Inter fordert den FC Bayern in der Champions League", "Neymar verlängert Vertrag", "Lazio-Profi verstärkt das deutsche Nationalteam", "FC Basel verpflichtet Talent von Ajax"))
            assertFalse(title, SectionFilter.onlyAbroad(listOf(item(title, Section.FUSSBALL))))
    }

    @Test fun `das Zeitfenster wächst nur, wenn eine Sparte zu wenig hat`() {
        val fresh = (0 until 12).map { item(word(it), Section.KI) }
        val old = item("Vorgestern", Section.KI, hours = 40.0)
        assertFalse(page(fresh + old, Section.KI).any { it.lead.id == old.id })
        assertTrue(page(fresh.take(3) + old, Section.KI).any { it.lead.id == old.id })
        assertTrue(page(listOf(item("Vor drei Tagen", Section.KI, hours = 60.0)), Section.KI).isEmpty())
        assertEquals(1, page(listOf(item("Vor drei Tagen", Section.ENERGIE, hours = 60.0)), Section.ENERGIE).size)
        assertEquals(1, page(listOf(item("Alter Essay", Section.TIEFGANG, hours = 300.0)), Section.TIEFGANG).size)
    }

    // Regeln gegen die Bubble

    @Test fun `höchstens die Hälfte der ersten zehn trägt den Bonus, und nichts verschwindet`() {
        for (section in Ranking.POLITICS) for (strength in FocusStrength.entries) for (neutral in listOf(0, 1, 3, 8)) {
            val items = (0 until 12).map { item("Klimaschutz ${word(it)}", section, "taz", Lean.LINKS, hours = 0.5) } +
                (0 until neutral).map { item(word(20 + it), section, hours = 20.0) }
            val page = page(items, section, strength)
            assertEquals(items.size, page.size)
            assertTrue("$section $strength $neutral", page.take(10).count { it.focus != null } <= 5)
        }
    }

    @Test fun `mindestens zwei der ersten zehn kommen aus Medien anderer Ausrichtung`() {
        val left = (0 until 15).map { item(word(it), source = "taz", lean = Lean.LINKS, hours = 0.5) }
        val conservative = (0 until 3).map { item(word(20 + it), source = "WELT", lean = Lean.KONSERVATIV_LIBERAL, hours = 23.0) }
        val middle = (0 until 5).map { item(word(30 + it), source = "ZDF", lean = Lean.MITTE, hours = 1.0) }
        assertTrue(page(left + conservative + middle).take(10).count { it.lead.lean == Lean.KONSERVATIV_LIBERAL } >= 2)
        // Ohne Hervorhebung stünden sie nach Punkten hinten und werden ausdrücklich nach vorn geholt.
        assertTrue(page(left.mapIndexed { i, l -> l.copy(publisher = "links$i") } + conservative, strength = FocusStrength.AUS).take(10).filter { it.lead.lean == Lean.KONSERVATIV_LIBERAL }.all { it.lifted })
        // Gibt es an dem Tag keine, zählt die Mitte.
        assertTrue(page(left + middle.map { it.copy(published = now - 23 * hour) }).take(10).count { it.lead.lean == Lean.MITTE } >= 2)
        assertEquals(1, page(left + conservative.take(1)).take(10).count { it.lead.lean == Lean.KONSERVATIV_LIBERAL })
        val deep = left.map { it.copy(sections = setOf(Section.TIEFGANG)) } + conservative.map { it.copy(sections = setOf(Section.TIEFGANG), published = now - 200 * hour) }
        assertTrue(page(deep, Section.TIEFGANG).take(10).count { it.lead.lean == Lean.KONSERVATIV_LIBERAL } >= 2)
    }

    @Test fun `gute und schlechte Nachrichten über nahestehende Parteien zählen gleich`() {
        val good = one(item("Grüne gewinnen Wahl deutlich"))
        val bad = one(item("Grüne verlieren Wahl deutlich"))
        assertEquals(good.score, bad.score)
        assertEquals("Nahestehende Parteien", bad.focus)
    }

    @Test fun `Schwerpunkte gelten nur in Politiksparten und lassen sich abschalten`() {
        assertNull(one(item("Streik legt Nvidia lahm", Section.KI), Section.KI).focus)
        assertNull(one(item("Streik legt Bahn lahm"), strength = FocusStrength.AUS).focus)
        assertNotNull(one(item("Streik legt Bahn lahm")).focus)
        for (title in listOf("Lohnt sich der Umzug?", "Amoktat an Schule", "Eine grüne Wiese", "Auf der linken Spur")) assertNull(title, one(item(title)).focus)
    }

    // Startseite

    @Test fun `Das Wichtigste heute hat höchstens zwei Meldungen je Sparte und jedes Ereignis nur einmal`() {
        val items = Ranking.WEIGHTS.keys.flatMapIndexed { i, s -> (0 until 8).map { item(word(i * 10 + it), s, hours = 1.0 + it) } } +
            item("Telekom baut KI-Rechenzentrum", Section.KI, more = setOf(Section.WIRTSCHAFT, Section.ENERGIE), hours = 0.1) +
            item("Telekom baut großes KI-Rechenzentrum", Section.DEUTSCHLAND, hours = 0.2)
        val edition = edition(items)
        assertEquals(5, edition.top.size)
        assertTrue(edition.top.groupBy { it.section }.values.all { it.size <= 2 })
        val shown = (edition.top + edition.today.values.flatten()).flatMap { it.items }.map { it.id }
        assertEquals(shown.size, shown.toSet().size)
        assertTrue(edition.today.filterKeys { it in Ranking.WEIGHTS }.values.all { it.size in 2..3 })
    }

    @Test fun `die Kurzliste einer Politiksparte mischt Quellen und Schwerpunkte`() {
        val left = (0 until 8).map { item("Klimaschutz ${word(it)}", source = "taz", lean = Lean.LINKS, hours = 0.5) }
        val others = listOf(item(word(30), source = "ZDF", hours = 4.0), item(word(31), source = "WELT", lean = Lean.KONSERVATIV_LIBERAL, hours = 6.0), item(word(32), source = "ZDF", hours = 7.0))
        val short = edition(left + others).today.getValue(Section.DEUTSCHLAND)
        assertTrue(short.count { it.focus != null } <= 1)
        assertTrue(short.map { it.lead.publisher }.distinct().size >= 2)
    }

    @Test fun `die Begründung nennt die Bestandteile`() {
        val story = one(item("Streik legt Bahn lahm", hours = 3.0))
        assertEquals("Steht hier, weil: Sparte Deutschland, 3 Stunden alt, dein Schwerpunkt „Löhne und Arbeit“.", story.why())
    }

    @Test fun `englische Beiträge in deutschen Feeds werden erkannt`() {
        assertEquals("en", LanguageGuess.actual("de", "The Age of Verification", "This is the story of how the state came to check what we do."))
        assertEquals("de", LanguageGuess.actual("de", "The Mobility House übernimmt Sonnen", "Das Unternehmen kauft die Tochter für einen Preis, der nicht genannt wird."))
        assertEquals("de", LanguageGuess.actual("de", "Best of the Rest", null))
        assertEquals("en", LanguageGuess.actual("en", "Trade news", null))
    }

    @Test fun `Meinungen werden an Rubrik, Überschrift und Adresse erkannt`() {
        fun of(title: String, link: String = "https://a.de/1", vararg categories: String) = Opinion.isOpinion(FeedItem(title, link, null, null, null, null, null, categories.toList(), null, false))
        assertTrue(of("Zu viel Bargeld", categories = arrayOf("Kommentar")))
        assertTrue(of("Kommentar: Zu viel Bargeld"))
        assertTrue(of("Zu viel Bargeld", "https://a.de/meinung/1"))
        assertFalse(of("Meinungsfreiheit in Gefahr"))
        assertFalse(of("SPD-Chef ohne Kommentar"))
    }
}
