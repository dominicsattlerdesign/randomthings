package de.morgennews.core

/**
 * Manche Feeds mischen Themen. Für diese Paare aus Quelle und Sparte muss die Meldung
 * selbst zur Sparte passen, sonst erscheint sie dort nicht.
 */
object SectionRouter {
    private val usa = words(
        "USA?", "US-\\p{L}+", "U\\.S\\.", "Amerika(ner(in(nen)?)?|nisch\\w*)?", "Trump\\w*", "Vance", "Washington", "Weisse[sn]? Haus(es)?",
        "Weiße[sn]? Haus(es)?", "Pentagon", "Supreme Court", "Kongress", "Republikaner\\w*", "Demokraten", "New York", "Kalifornien", "Texas", "Florida",
    )
    private val ki = words(
        "KI", "KI-\\p{L}+", "AI", "Künstliche[rn]? Intelligenz", "ChatGPT", "OpenAI", "Anthropic", "Claude", "Gemini", "Copilot", "LLMs?",
        "Sprachmodell\\p{L}*", "Mistral", "DeepSeek", "Llama", "GPT-?\\S*", "Maschinelles Lernen", "Chatbots?", "neuronale\\p{L}*",
    )
    private val schweiz = words(
        "Schweiz\\p{L}*", "Bundesr(at|ats|ates|ätin|ätinnen|äte)", "Nationalr\\p{L}+", "Ständer\\p{L}+", "Bern(er)?", "Zürich\\p{L}*", "Basel\\p{L}*", "Genf\\p{L}*",
        "Kanton\\p{L}*", "SVP", "FDP Schweiz", "Eidgen\\p{L}+", "UBS", "Swisscom", "SBB", "SRG", "Luzern\\p{L}*", "Tessin\\p{L}*", "Waadt\\p{L}*", "Wallis\\p{L}*", "Volksinitiative\\p{L}*",
    )
    private val zdfInland = Regex("zdfheute\\.de/(politik/deutschland|panorama|wirtschaft|ratgeber|nachrichten/(politik/deutschland|panorama))", RegexOption.IGNORE_CASE)
    private val deutschland = words(
        "Deutsch\\p{L}*", "Bundes(tag|tags|rat|regierung|kanzler\\p{L}*|minister\\p{L}*|wehr|länder|polizei|präsident\\p{L}*|bank|verfassungsgericht\\p{L}*)", "Kanzler\\p{L}*",
        "Berlin\\p{L}*", "AfD", "CDU", "CSU", "SPD", "Grünen?", "Linken?", "FDP", "BSW", "Ampel", "Koalition\\p{L}*", "Bahn", "Baden-Württemberg\\p{L}*", "Stuttgart\\p{L}*",
        "Bayern", "Sachsen\\p{L}*", "Hessen", "Hamburg\\p{L}*", "München\\p{L}*", "Köln\\p{L}*", "Nordrhein-Westfalen", "Niedersachsen", "Thüringen", "Brandenburg\\p{L}*",
        "Länder", "Bund", "Schleswig-Holstein\\p{L}*", "Rheinland-Pfalz", "Saarland", "Mecklenburg-Vorpommern", "Bremen", "Dresden", "Leipzig", "Frankfurt",
        "Merz", "Bürgergeld\\p{L}*", "Landtag\\p{L}*", "Landesregierung\\p{L}*", "Ministerpräsident\\p{L}*",
    )

    private val rules: Map<Pair<String, Section>, (FeedItem) -> Boolean> = mapOf<Pair<String, Section>, (FeedItem) -> Boolean>(
        ("SRF International" to Section.USA) to { it.mentions(usa) },
        ("tagesschau Ausland" to Section.USA) to { it.mentions(usa) },
        ("heise" to Section.KI) to { it.mentions(ki) },
        ("Infosperber" to Section.SCHWEIZ) to { it.mentions(schweiz) },
        ("Republik" to Section.SCHWEIZ) to { it.mentions(schweiz) },
        ("ZDFheute" to Section.DEUTSCHLAND) to { zdfInland.containsMatchIn(it.link) && it.mentions(deutschland) || it.link.contains("/politik/deutschland/") },
    ) + listOf("tagesschau", "taz Politik", "RND Politik", "n-tv Politik", "WELT Politik")
        .associate { (it to Section.DEUTSCHLAND) to { item: FeedItem -> item.mentions(deutschland) } }

    fun sectionsFor(source: Source, item: FeedItem): Set<Section> {
        val fitting = source.sections.filterTo(mutableSetOf()) { rules[source.name to it]?.invoke(item) ?: true }
        if (source.isVideo) fitting += Section.VIDEOS
        return fitting
    }

    private fun FeedItem.mentions(pattern: Regex) = pattern.containsMatchIn("$title ${teaser.orEmpty()}")

    private fun words(vararg patterns: String) =
        Regex("(?<![\\p{L}\\d])(${patterns.joinToString("|")})(?![\\p{L}\\d])")
}
