package de.morgennews.core

/** Die Art eines Beitrags in „Tiefgang“. */
enum class DepthKind(val id: String, val label: String, val points: Int) {
    RECHERCHE("recherche", "Recherche", 16), ANALYSE("analyse", "Analyse", 14), INTERVIEW("interview", "Interview", 12), MEINUNG("meinung", "Meinung", 10);

    companion object {
        fun of(id: String?): DepthKind? = entries.find { it.id == id }
    }
}

/** Die Filter innerhalb der Sparte „Tiefgang“. */
enum class DepthTopic(val title: String) {
    WIRTSCHAFT("Wirtschaft"), POLITIK("Politik und Gesellschaft"), KLIMA("Klima"), MEDIEN("Medien und Recht")
}

object Depth {
    private val interview = wordRegex("\\b(interview|im gespräch|ein gespräch mit|nachgefragt)\\b")
    private val research = wordRegex("\\b(recherchen?|investigation|investigativ\\w*|revealed|enthüllt|geleakt\\w*|faktencheck)\\b|\\bwir haben .{0,40}(ausgewertet|abgewehrt|nachgezählt)\\b")
    private val analysis = wordRegex("\\b(analysen?|analysis|policy paper|studie|policy brief|hintergrund)\\b")

    /** Wofür diese Medien stehen. Fehlt eine Quelle hier und gibt der Feed nichts her, bleibt die Art offen. */
    private val usual = mapOf(
        "Correctiv" to DepthKind.RECHERCHE, "FragDenStaat" to DepthKind.RECHERCHE,
        "Makronom" to DepthKind.ANALYSE, "Verfassungsblog" to DepthKind.ANALYSE, "Carbon Brief" to DepthKind.ANALYSE, "ifo Institut" to DepthKind.ANALYSE,
        "IW Köln" to DepthKind.ANALYSE, "Avenir Suisse" to DepthKind.ANALYSE, "Blätter" to DepthKind.ANALYSE, "Social Europe" to DepthKind.ANALYSE, "Surplus Magazin" to DepthKind.ANALYSE,
        "Geld für die Welt" to DepthKind.ANALYSE, "Die Meinungsmache (Staiy)" to DepthKind.MEINUNG, "Jung & Naiv" to DepthKind.INTERVIEW,
    )

    fun kind(source: String, item: FeedItem): DepthKind? {
        val labels = item.categories.joinToString(" | ")
        // Alles, was kein eigener Beitrag ist, bekommt auch keine Art.
        if (aside(item.title, item.teaser) != null) return null
        return when {
            Opinion.isOpinion(item) -> DepthKind.MEINUNG
            interview.containsMatchIn("$labels | ${item.title} | ${item.teaser.orEmpty()}") -> DepthKind.INTERVIEW
            research.containsMatchIn("$labels | ${item.title}") -> DepthKind.RECHERCHE
            analysis.containsMatchIn("$labels | ${item.title}") -> DepthKind.ANALYSE
            else -> usual[source]
        }
    }

    private val asides = listOf(
        "Mitteilung in eigener Sache" to wordRegex("\\b(in eigener sache|winterpause|sommerpause|spendenaktion|spendenkampagne|stellenausschreibung|wir suchen|newsletter|gewinnspiel|jahresrückblick|lektüren?|lesetipps?|auf einem stick)\\b"),
        "Mitschnitt" to wordRegex("\\b(regierungspressekonferenz|komplette bpk|livestream|mitschnitt)\\b"),
        "monatliche Kennzahl" to wordRegex("\\((januar|februar|märz|april|mai|juni|juli|august|september|oktober|november|dezember) \\d{4}\\)"),
        "Inhaltsübersicht" to Regex("^beitrag öffnen$|^debriefed\\b|^(in dieser|die neue) ausgabe\\b", RegexOption.IGNORE_CASE),
    )

    /** Grund, warum etwas kein Beitrag mit Tiefgang ist, etwa eine Mitteilung in eigener Sache. */
    fun aside(title: String, teaser: String?): String? = asides.firstOrNull { it.second.containsMatchIn(title) || it.second.containsMatchIn(teaser.orEmpty().take(120)) }?.first

    /** Lesezeit nur, wenn der Feed offensichtlich den ganzen Text enthält. Kurze Auszüge sagen nichts über die Länge aus. */
    fun minutes(words: Int): Int? = if (words >= 400) (words + 110) / 220 else null

    private val topics: List<Pair<DepthTopic, Regex>> = listOf(
        DepthTopic.KLIMA to "*klima*,Klima*,climate,Climate,emissions,CO2*,CO₂*,Energiewende*,*energie*,Energie*,Windkraft*,Solar*,Kohle*,Wald*,Wälder*,Umwelt*,Naturschutz*,Verbrenner*,Wärmewende*,El,coral,forest*,Flut*,Hitze*",
        DepthTopic.MEDIEN to "Medien*,Journalis*,ARD,ZDF,NDR,WDR,Rundfunk*,Presse*,*gericht*,Verfassung*,BVerfG,EuGH,Grundrecht*,Urteil*,Klage*,Datenschutz*,Vorratsdaten*,Überwachung*,Informationsfreiheit*,Netz*,Plattform*,TikTok,Google,Meta,court*,Court*,Reality*,Zeitung*,Kolumne*",
        DepthTopic.WIRTSCHAFT to "*wirtschaft*,Wirtschaft*,Steuer*,*steuer*,Inflation*,Zins*,Fed,EZB,Bundesbank*,Schulden*,Haushalt*,Lohn,Löhne,Mindestlohn*,Arbeitsmarkt*,Rente*,Bank*,Euro,Export*,Unternehmen*,Industrie*,*industrie*,Wohnung*,Miete*,Bezahlbar*,Bitcoin*,Vermögen*,Tarif*,Konjunktur*,economy,Economy,wage*,market*,Bargeld*,AHV*,Armut*,sparen,Sparen",
        DepthTopic.POLITIK to "AfD*,CDU,CSU,SPD,Grüne*,Linke*,Merz,Trump*,Politik*,*politik*,Demokratie*,*wahl*,Wahl*,Regierung*,Krieg*,Ukraine*,Russland*,Israel*,China*,Migration*,Asyl*,Europa*,Gesellschaft*,Rechtsextrem*,Protest*,Bundestag*,Bundesrat*",
    ).map { (topic, words) -> topic to wordPattern(words.split(',')) }

    private val usualTopic = mapOf(
        "Carbon Brief" to DepthTopic.KLIMA, "Klimareporter" to DepthTopic.KLIMA, "Übermedien" to DepthTopic.MEDIEN, "netzpolitik.org" to DepthTopic.MEDIEN, "Verfassungsblog" to DepthTopic.MEDIEN,
        "FragDenStaat" to DepthTopic.MEDIEN, "Surplus Magazin" to DepthTopic.WIRTSCHAFT, "Makronom" to DepthTopic.WIRTSCHAFT, "ifo Institut" to DepthTopic.WIRTSCHAFT, "IW Köln" to DepthTopic.WIRTSCHAFT,
        "Geld für die Welt" to DepthTopic.WIRTSCHAFT, "Avenir Suisse" to DepthTopic.WIRTSCHAFT,
    )

    fun topic(source: String, title: String, teaser: String?): DepthTopic {
        val score = HashMap<DepthTopic, Int>()
        usualTopic[source]?.let { score[it] = 2 }
        for ((topic, pattern) in topics) {
            val hits = 2 * pattern.findAll(title).count().coerceAtMost(2) + pattern.findAll(teaser.orEmpty()).count().coerceAtMost(3)
            if (hits > 0) score.merge(topic, hits, Int::plus)
        }
        return score.maxWithOrNull(compareBy<Map.Entry<DepthTopic, Int>> { it.value }.thenByDescending { it.key.ordinal })?.key ?: DepthTopic.POLITIK
    }

    private val nobody = wordRegex("redaktion|^red\\.?$|staff|admin|^team\\b")

    /** Der Name, dem man folgen kann, oder `null`, wenn der Feed nur die Redaktion oder sich selbst nennt. */
    fun author(source: String, author: String?): String? = author?.trim()?.takeUnless {
        it.isEmpty() || it.length > 60 || nobody.containsMatchIn(it) || it.equals(source, ignoreCase = true) || '@' in it ||
            // Hier steht im Feed immer dieselbe Person, die die Beiträge einstellt.
            source == "Avenir Suisse"
    }
}

/** Eine Stimme aus „Tiefgang“, der man folgt oder die man stummschaltet: ein Medium, ein Kanal oder eine Person. */
object Voice {
    fun ofSource(name: String) = "quelle:$name"
    fun ofAuthor(name: String) = "person:$name"
}
