package de.morgennews.core

/** Filter oben auf einer Spartenseite. „Only Good News“ und „Tiefgang“ haben eigene Themen ([GoodTopic], [DepthTopic]). */
enum class SectionFilter(val section: Section, val title: String) {
    LAKERS(Section.NBA, "Lakers"),
    ERGEBNISSE(Section.NBA, "Ergebnisse"),
    TRADES(Section.NBA, "Trades und Gerüchte"),
    NBA_VIDEOS(Section.NBA, "Videos"),
    BADEN_WUERTTEMBERG(Section.DEUTSCHLAND, "Baden-Württemberg"),
    BUND(Section.DEUTSCHLAND, "Bund"),
    FUSSBALL_DEUTSCHLAND(Section.FUSSBALL, "Deutschland"),
    FUSSBALL_ENGLAND(Section.FUSSBALL, "England"),
    FUSSBALL_SPANIEN(Section.FUSSBALL, "Spanien"),
    FUSSBALL_SCHWEIZ(Section.FUSSBALL, "Schweiz"),
    FUSSBALL_VIDEOS(Section.FUSSBALL, "Videos"),
    ENERGIE(Section.ENERGIE, "Energie"),
    TECHNIK(Section.ENERGIE, "Technik"),
    WISSENSCHAFT(Section.ENERGIE, "Wissenschaft");

    fun matches(item: NewsItem): Boolean = when (this) {
        LAKERS -> Subjects.lakers.containsMatchIn(item.title)
        ERGEBNISSE -> results.containsMatchIn(item.title)
        TRADES -> trades.containsMatchIn(item.title)
        NBA_VIDEOS, FUSSBALL_VIDEOS -> item.isVideo
        // Die einzige amtliche Quelle ist die Landesregierung.
        BADEN_WUERTTEMBERG -> item.lean == Lean.AMTLICH || Subjects.isBadenWuerttemberg(item)
        BUND -> item.lean != Lean.AMTLICH && federal.containsMatchIn(item.title)
        FUSSBALL_DEUTSCHLAND, FUSSBALL_ENGLAND, FUSSBALL_SPANIEN, FUSSBALL_SCHWEIZ -> this in countries(item)
        ENERGIE -> Subjects.isEnergy(item)
        WISSENSCHAFT -> !Subjects.isEnergy(item) && science.containsMatchIn(item.title)
        TECHNIK -> item.source in TECH_SOURCES && !Subjects.isEnergy(item) && !science.containsMatchIn(item.title)
    }

    companion object {
        fun of(section: Section): List<SectionFilter> = entries.filter { it.section == section }

        private val TECH_SOURCES = setOf("heise", "Golem", "Cleanthinking")

        private val results = wordRegex(
            "\\b\\d{2,3}\\s?[:–-]\\s?\\d{2,3}\\b|\\b(gewinn(t|en)|gewann(en)?|besieg\\w*|schl(ägt|agen|ug|ugen)|sieg(e|en|es|t|ten)?|niederlagen?|unterlieg\\w*|siegesserie|comebacks?|" +
                "highlights|zusammenfassung|spielernoten|overtime|spiele des abends)\\b",
        )
        private val trades = wordRegex(
            "\\b(trades?|tauscht|getradet|gerüchte?n?|wechsel(t|n)?|verträge|vertrag(s\\w*)?|verpflichte\\w*|free agen(t|ts|cy)|buyout|interesse an|deadline|entlass\\w*|unterschreib\\w*|unterzeichne\\w*)\\b|\\btrade-",
        )
        private val federal = wordPattern(
            ("Bundes*,Bund,Kanzler*,Merz,Klingbeil*,Koalition*,Regierung,Reform*,AfD*,CDU*,CSU*,SPD*,FDP*,BSW*,Grüne,Grünen,Linke,Linken,Linkspartei*,Union,Minister*,*minister,*ministerin," +
                "Verfassungsschutz*,Verfassungsgericht*,Grundgesetz*,Haushalt,Bürgergeld*,Rente*,Mindestlohn*,Wahlrecht*,Schuldenbremse*,Parteitag*").split(','),
        )
        private val science = wordPattern(
            ("Forscher,Forscherin*,Forschende*,Forschung*,*forschung,Studie,Studien,Wissenschaft*,*physik,Physik*,Astronom*,Weltall,Weltraum*,Raumfahrt*,Nasa,NASA,Esa,ESA,Artemis,Teleskop*,*teleskop,Megakamera*,Galax*,Mond,Mars,Venus,Asteroid*," +
                "Universum*,Quanten*,Gene,Genom*,Entwicklungsgen*,Biolog*,Medizin,Mediziner*,Impfstoff*,Chemi*,Protein*,Enzym*,Bakterien,Viren,Archäolog*,Evolution*,Fossil*,Starship*,Rakete*,Satellit*,Klimawandel*,Klimaforsch*,Mathematik*").split(','),
        )

        private val clubs: Map<SectionFilter, Regex> = mapOf(
            FUSSBALL_DEUTSCHLAND to ("Bundesliga*,Bundesligist*,Zweitlig*,Drittlig*,Regionalliga*,DFB*,Nationalelf,deutsche,deutschen,deutscher,Deutschland*,Bayern,Bayerns,Münchner,BVB*,Dortmund*,Leverkusen*,Leipzig*,Frankfurt*,VfB*,Stuttgart*,Freiburg*," +
                "Hoffenheim*,Mainz*,Augsburg*,Wolfsburg*,Bremen*,Werder*,Gladbach*,Mönchengladbach*,Union,Heidenheim*,St. Pauli*,HSV*,Köln*,Schalke*,Hertha*,Kiel*,Bochum*,Hannover*,Nürnberg*,Düsseldorf*,KSC*,Karlsruhe*,Kaiserslautern*," +
                "Magdeburg*,Braunschweig*,Paderborn*,Elversberg*,Fürth*,Darmstadt*,Bielefeld*,Nagelsmann*"),
            FUSSBALL_ENGLAND to ("Premier League,England*,englisch*,FA Cup,FA-Cup*,EFL*,Carabao*,Championship,Arsenal*,Chelsea*,Liverpool*,Man Utd,Man United,Man City,Manchester*,Tottenham*,Spurs,Newcastle*,Everton*,Villa,Aston Villa,West Ham*,Brighton*,Fulham*," +
                "Brentford*,Palace,Wolves,Bournemouth*,Nottingham*,Leeds*,Burnley*,Sunderland*,Leicester*,Southampton*,Ipswich*,Coventry*,Blackburn*,Middlesbrough*,Tuchel*"),
            FUSSBALL_SPANIEN to ("LaLiga*,LALIGA*,La Liga,Spanien*,spanisch*,Copa del Rey,Supercopa,Real Madrid*,Real Sociedad*,Barcelona*,Barça*,Barca*,Atlético*,Atletico*,Sevilla*,Valencia*,Villarreal*,Betis*,Bilbao*,Girona*,Celta*,Osasuna*,Getafe*," +
                "Rayo*,Espanyol*,Mallorca*,Alavés*,Levante*,Elche*,Oviedo*,Rubiales*"),
            FUSSBALL_SCHWEIZ to ("Super League,Challenge League,Schweiz*,Nati,Nati-*,Swiss Football*,YB,Young Boys*,Basel*,FCZ,Zürich*,GC,Grasshopper*,Servette*,Luzern*,Lugano*,St. Gallen*,Sion*,Thun*,Winterthur*,Lausanne*,Yakin*"),
        ).mapValues { wordPattern(it.value.split(',')) }
        private val channels = mapOf("Bundesliga" to FUSSBALL_DEUTSCHLAND, "Premier League" to FUSSBALL_ENGLAND, "LaLiga" to FUSSBALL_SPANIEN)

        /** Bekannte Vereine und Ligen anderer Länder. „Inter Miami“ und „Inter Mailand“ gehören beide dazu. */
        private val abroad = wordPattern(
            ("Serie A,Coppa Italia,Supercoppa,Inter,Lazio*,Juventus*,Juve,AC Milan,AC Mailand,Mailand*,Milan,Napoli,SSC Neapel,AS Rom,AS Roma,Atalanta*,AC Florenz,Fiorentina*,FC Bologna,FC Turin,Ligue 1,Coupe de France,PSG,Paris Saint-Germain," +
                "Olympique*,AS Monaco,OSC Lille,OGC Nizza,Eredivisie,Ajax*,PSV,Feyenoord*,Benfica*,FC Porto,Sporting Lissabon,Süper Lig,Galatasaray*,Fenerbahce*,Fenerbahçe*,Besiktas*,Beşiktaş*,Celtic*,Glasgow*,Rangers,Dundee*,Hibernian*,Hearts," +
                "MLS,MLS-*,Major League Soccer,Saudi Pro League,Al-Nassr*,Al-Hilal*,Al-Ittihad*,Al-Ahli*,Flamengo*,Palmeiras*,FC Santos,Corinthians*,Boca Juniors,River Plate,Copa Libertadores,Österreichische Bundesliga,Rapid Wien,Austria Wien,RB Salzburg,Sturm Graz").split(','),
        )
        private val shared = wordPattern("Champions League,Champions-League-*,Europa League,Conference League,Europapokal*,Länderspiel*,Nationalteam*,Nationalmannschaft*,WM,WM-*,EM,EM-*,Weltmeisterschaft*,deutsch*".split(','))

        /** Fußball ohne Bezug zu Deutschland, England, Spanien oder der Schweiz. Im Zweifel `false`. */
        fun onlyAbroad(items: List<NewsItem>): Boolean = items.all { item ->
            val text = "${item.title}. ${item.teaser.orEmpty()}"
            clubs.values.none { it.containsMatchIn(item.title) } && item.source !in channels && !shared.containsMatchIn(text)
        } && items.any { abroad.containsMatchIn(it.title) }

        /** Die Überschrift entscheidet. Nur wenn sie nichts hergibt, zählt der Anriss. */
        private fun countries(item: NewsItem): Set<SectionFilter> {
            channels[item.source]?.let { return setOf(it) }
            fun inText(text: String) = clubs.filterValues { it.containsMatchIn(text) }.keys
            return inText(item.title).ifEmpty { inText(item.teaser.orEmpty()) }
        }
    }
}

/** Themen, die eine Sparte bevorzugt und nach denen man sie filtern kann. */
internal object Subjects {
    val lakers = wordPattern("Lakers*,LAKERS*,Dončić*,Doncic*,LeBron*,Reaves*,Redick*,Pelinka*,Ayton*".split(','))
    val badenWuerttemberg = wordPattern(
        "Baden-Württemberg*,baden-württemberg*,Südwesten,Stuttgart*,Karlsruhe*,Mannheim*,Freiburg*,Heidelberg*,Ulm,Ulmer*,Heilbronn*,Pforzheim*,Reutlingen*,Tübingen*,Konstanz*,Bodensee*,Schwarzwald*,Schwäbisch*,Ludwigsburg*,Esslingen*,Göppingen*,Südbaden*,Özdemir*,Hagel,Kretschmann*"
            .split(','),
    )
    private val BW_SOURCES = setOf("tagesschau Baden-Württemberg", "SWR Aktuell BW")
    private val energy = wordPattern(
        ("*energie*,*strom,*stromnetz*,*strompreis*,Strom*,Solar*,*solar*,Photovoltaik*,PV-*,PV,Wind*,Offshore*,Batterie*,*batterie*,*speicher*,Netzausbau*,Wasserstoff*,Wärmepumpe*,E-Auto*,Elektroauto*,E-Mobilität*," +
            "Ladesäule*,Ladeinfra*,Geothermie*,Kernkraft*,Atomkraft*,Fusion*,Kernfusion*,Kraftwerk*,*kraftwerk*,Fernwärme*,Biogas*,Gigawatt,Megawatt,Photovoltaik-*").split(','),
    )
    private val noEnergy = wordPattern("Arbeitsspeicher*,Speicherchip*,*speicherchip*,Datenspeicher*,Vorratsdatenspeicher*,Fusionskontroll*,Windows*".split(','))
    private val ENERGY_SOURCES = setOf("pv magazine Deutschland", "Solarserver", "Renewable Energy Industry")

    /** Amtliche Mitteilungen nennen das Land immer, bei ihnen muss es in der Überschrift stehen. */
    fun isBadenWuerttemberg(item: NewsItem) =
        item.source in BW_SOURCES || badenWuerttemberg.containsMatchIn(item.title) || item.lean != Lean.AMTLICH && badenWuerttemberg.containsMatchIn(item.teaser.orEmpty())

    fun isEnergy(item: NewsItem) = item.source in ENERGY_SOURCES || energy.containsMatchIn(noEnergy.replace(item.title, ""))
}
