package de.morgennews.core

/** Was statt einer verdeckten Sportmeldung zu sehen ist. */
data class Cover(val title: String, /** Ein Video darf man direkt öffnen, denn sein Titel ist schon ersetzt. */ val opensDirectly: Boolean)

/** „Ergebnisse verbergen“: lieber eine Meldung zu viel verdecken als ein Ergebnis verraten. */
object Spoilers {
    private val telling = wordRegex(
        "\\b\\d{1,3}\\s?[:–-]\\s?\\d{1,3}\\b|\\b(" +
            "gewinn\\w*|gewann\\w*|gewonnen\\w*|besieg\\w*|bezwing\\w*|bezwang\\w*|schl(ägt|agen|ug|ugen)|geschlagen\\w*|\\w*sieg(e|en|es|t|er|te|ten|reich\\w*)?|\\w*niederlagen?|unterlieg\\w*|unterlag\\w*|verlier\\w*|verlor\\w*|" +
            "\\w*pleite\\w*|remis|unentschieden|punkteteilung|comebacks?|\\w*serie|torlos\\w*|\\w*tor|\\w*tore|\\w*toren|\\w*treffer\\w*|trifft|traf|doppelpack\\w*|dreierpack\\w*|hattrick\\w*|\\w*punkte\\w*|ausgleich\\w*|" +
            "führung|tabellen\\w*|\\w*spitze|herbstmeister\\w*|meister\\w*|pokal\\w*|titel\\w*|finale\\w*|halbfinal\\w*|viertelfinal\\w*|achtelfinal\\w*|ausgeschieden|scheide\\w*|weiter|einzug|aufst(ieg|eig)\\w*|abst(ieg|eig)\\w*|" +
            "krise\\w*|spielernoten|noten|highlights|zusammenfassung\\w*|spielbericht\\w*|nachspielzeit|elfmeter\\w*|last-minute\\w*|overtime|verlängerung|triumph\\w*|jubel\\w*|debakel\\w*|blamage\\w*|dominan\\w*|dominier\\w*|überroll\\w*|" +
            "wins?|won|beats?|beaten|defeat\\w*|loss(es)?|lose[sd]?|lost|victor\\w*|rall(y|ied)|streak|grades|recap|scor(e|es|ed|ing)|goals?|draws?|drew|winners?|equali[sz]er|title|champion\\w*|standings|record|" +
            "gana\\w*|victoria\\w*|derrota\\w*|gol(es|azo)?|empate\\w*|resumen|pts)\\b",
    )

    /** @return `null`, wenn die Meldung offen gezeigt werden darf */
    fun cover(item: NewsItem): Cover? {
        val sport = SPORTS.firstOrNull { it in item.sections } ?: return null
        if (item.isVideo) return Matches.of(item)?.let { Cover("${it.pairing}: ${if (it.kind == RecapKind.OTHER) "Video zum Spiel" else it.kind.label}", opensDirectly = true) } ?: Cover("${sport.title}: Video mit möglichem Ergebnis", opensDirectly = false)
        val text = listOfNotNull(item.title, item.teaser, item.originalTitle, item.originalTeaser).joinToString(". ")
        val teams = if (sport == Section.NBA) Matches.nbaTeams(item.originalTitle) else emptySet()
        if (teams.size < 2 && !telling.containsMatchIn(text)) return null
        return Cover(if (teams.size == 2) "Meldung zu ${teams.joinToString(" und ")}" else "${sport.title}: Meldung mit möglichem Ergebnis", opensDirectly = false)
    }

    val SPORTS = listOf(Section.NBA, Section.FUSSBALL)
}
