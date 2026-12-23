package de.morgennews.core

import kotlin.math.max
import kotlin.math.min

/** Ein Bestandteil der Punktzahl. `text` erscheint unter „Warum sehe ich das?“. */
data class Points(val text: String, val value: Int, val kind: Kind = Kind.PLAIN) {
    /** Nur [FOCUS] und [TASTE] sind persönliche Vorlieben. Für sie gelten die Regeln gegen die Bubble. */
    enum class Kind { PLAIN, FOCUS, TASTE }
}

/** Eine Meldung mit den weiteren Quellen zum selben Ereignis und der Begründung ihres Platzes. */
data class Story(
    val lead: NewsItem,
    val others: List<NewsItem>,
    val section: Section,
    val points: List<Points>,
    /** Der angewendete Schwerpunkt, sonst `null`. Nur dann trägt die Meldung das Zeichen „Mein Schwerpunkt“. */
    val focus: String? = null,
    /** Steht wegen der Regeln gegen die Bubble weiter vorn, als es die Punkte ergeben. */
    val lifted: Boolean = false,
    /** Zusammenfassung des Spiels, von dem der Bericht handelt. */
    val video: NewsItem? = null,
    /** Das Schlüsselwort des Nutzers, das die Meldung enthält. */
    val keyword: String? = null,
) {
    val score: Int get() = points.sumOf { it.value }
    val items: List<NewsItem> get() = listOf(lead) + others
    /** Hat durch eine persönliche Vorliebe Punkte gewonnen. */
    val favoured: Boolean get() = points.any { it.kind != Points.Kind.PLAIN && it.value > 0 }
    /** Unabhängige Quellen; eine amtliche Mitteilung ist keine. */
    val publishers: Int get() = items.filter { it.lean != Lean.AMTLICH }.distinctBy { it.publisher }.size.coerceAtLeast(1)

    fun why(): String {
        if (lifted) return "Steht hier, damit auch Medien mit anderer Ausrichtung vorn vertreten sind."
        val reasons = points.filter { it.value > 0 }.sortedByDescending { it.value }.map { it.text }
        val malus = points.filter { it.value < 0 }.map { it.text }
        return "Steht hier, weil: " + reasons.joinToString(", ") + (if (malus.isEmpty()) "." else ". Abzug: " + malus.joinToString(", ") + ".")
    }
}

/** Eine fertige Ausgabe. */
data class Edition(
    val top: List<Story>,
    val today: Map<Section, List<Story>>,
    val sections: Map<Section, List<Story>>,
    /** Neueste Lakers-Meldungen für die Karte auf der Startseite. */
    val lakers: List<Story> = emptyList(),
    /** Die Spartenseiten bei gewähltem Filter. Auch für sie gelten die Regeln gegen die Bubble. */
    val filtered: Map<SectionFilter, List<Story>> = emptyMap(),
    val lakersGame: LakersGame? = null,
)

data class RankingSettings(
    val focusStrength: FocusStrength = FocusStrength.LEICHT,
    val topics: List<FocusTopic> = FocusTopic.default,
    val taste: Taste = Taste.NONE,
    /** Schlüsselwörter, die immer erscheinen sollen, und solche, die nie erscheinen sollen. */
    val always: List<Keyword> = emptyList(),
    val never: List<Keyword> = emptyList(),
    /** Ausgeblendete Sparten. Ihre Meldungen erscheinen nirgends, außer sie passen auch in eine andere. */
    val hidden: Set<Section> = emptySet(),
)

/**
 * Stellt aus allen gespeicherten Meldungen die Ausgabe zusammen. Rechnet nur auf dem Gerät.
 *
 * Punkte: Sparte 15–30, Aktualität 0–20, Schwerpunkte höchstens [MAX_BONUS], jede weitere Quelle mehr als das, Abzüge 15–40.
 */
class Ranking(private val settings: RankingSettings = RankingSettings()) {

    /** @param now Zeitpunkt des letzten Abrufs. So bleibt eine alte Ausgabe auch ohne Internet vollständig. */
    fun edition(all: List<NewsItem>, now: Long): Edition {
        val items = all.mapNotNull { item ->
            if (settings.never.any { it.matches(item) }) null
            else if (settings.hidden.isEmpty()) item
            else (item.sections - settings.hidden).takeIf { it.isNotEmpty() }?.let { item.copy(sections = it) }
        }
        val groups = Duplicates.group(items)
        val sections = Section.entries.filter { it != Section.HEUTE }
            .associateWith { if (it == Section.GOOD_NEWS) goodNews(items, now) else page(it, groups, now) }
        val news = sections.filterKeys { it in WEIGHTS }
        val top = top(news.values.flatten())
        val used = top.flatMapTo(HashSet()) { story -> story.items.map { it.id } }
        val lakers = sections.getValue(Section.NBA)
            .filter { s -> SectionFilter.LAKERS.matches(s.lead) && !s.lead.isVideo && s.items.none { it.id in used } && !s.penalized }
            .take(LAKERS_CARD).onEach { s -> s.items.mapTo(used) { it.id } }
        val today = LinkedHashMap<Section, List<Story>>()
        // Gewichtige Sparten dürfen zuerst wählen, denn auf der Startseite steht jedes Ereignis nur einmal.
        for (section in WEIGHTS.keys.sortedByDescending { WEIGHTS.getValue(it) } + Section.TIEFGANG + Section.GOOD_NEWS) {
            val limit = if (section in WEIGHTS) 3 else 1
            val open = sections.getValue(section).filter { s -> !s.lead.isVideo && s.items.none { it.id in used } && !s.penalized }
            // Das Good-News-Bild steht groß auf der Startseite, deshalb hat eine der ersten Meldungen mit Bild Vorrang.
            val choice = if (section == Section.GOOD_NEWS) open.take(6).sortedByDescending { it.lead.hasImage } else open
            // Was ein Schlüsselwort enthält, soll man auch auf der Startseite finden.
            today[section] = shortlist(choice.sortedByDescending { it.keyword != null }, section, limit)
                .onEach { s -> s.items.mapTo(used) { it.id } }
        }
        val games = Matches.Assignment(items)
        fun <K> Map<K, List<Story>>.attached() = mapValues { (_, stories) -> stories.map(games::attach) }
        return Edition(
            top.map(games::attach), today.attached(), sections.attached(), lakers.map(games::attach),
            SectionFilter.entries.associateWith { filtered(it, groups, now) }.attached(), games.lakers(now),
        )
    }

    private val Story.penalized get() = points.any { it.value < 0 && it.kind == Points.Kind.PLAIN }

    /** Verschiedene Quellen zuerst. In Politiksparten trägt höchstens die Hälfte den Schwerpunkt-Bonus. */
    private fun shortlist(open: List<Story>, section: Section, limit: Int): List<Story> {
        val result = mutableListOf<Story>()
        fun fill(allowed: (Story) -> Boolean) {
            for (s in open) if (result.size < limit && s !in result && allowed(s)) result += s
        }
        val balanced: (Story) -> Boolean = { s -> section !in POLITICS || !s.favoured || result.count { it.favoured } < limit / 2 }
        fill { s -> balanced(s) && result.none { it.lead.publisher == s.lead.publisher } }
        fill(balanced)
        return result.sortedBy { open.indexOf(it) }
    }

    /**
     * „Only Good News“ läuft außerhalb des Punktesystems: nur freigegebene Meldungen, die neuen zuerst, danach ältere noch ungesehene.
     * Weitere Quellen zum selben Ereignis werden nicht angeboten, denn die hat der Filter nicht geprüft.
     */
    private fun goodNews(items: List<NewsItem>, now: Long): List<Story> {
        val section = Section.GOOD_NEWS
        val left = Duplicates.group(items.filter { it.goodTopic != null && section in it.sections && now - it.published <= section.keepDays * 24 * HOUR })
            .map { g -> Story(g.maxWith(compareBy<NewsItem> { it.hasImage }.thenBy { it.published }), emptyList(), section, emptyList()) }
            .sortedByDescending { it.lead.published }.toMutableList()
        val (fresh, older) = left.partition { now - it.lead.published <= GOOD_FRESH * HOUR }
        val unseen = older.filter { !it.lead.seen }
        // Bevor die Seite fast leer ist, darf auch schon Gesehenes noch einmal erscheinen.
        val again = older.filter { it.lead.seen }.take((GOOD_MIN - fresh.size - unseen.size).coerceAtLeast(0))
        val result = mutableListOf<Story>()
        for (part in listOf(fresh, unseen, again)) result += varied(part, result)
        return result.take(LONG_PAGE)
    }

    /** Aktualität mit Abwechslung: Jede weitere Meldung zum selben Thema oder aus derselben Quelle zählt wie ein halber Tag. */
    private fun varied(stories: List<Story>, before: List<Story>): List<Story> {
        val left = stories.toMutableList()
        val topics = before.groupingBy { it.lead.goodTopic }.eachCountTo(HashMap())
        val sources = before.groupingBy { it.lead.publisher }.eachCountTo(HashMap())
        val result = mutableListOf<Story>()
        while (left.isNotEmpty()) {
            val next = left.maxBy { it.lead.published / HOUR - 12L * ((topics[it.lead.goodTopic] ?: 0) + (sources[it.lead.publisher] ?: 0)) }
            left -= next
            result += next
            topics.merge(next.lead.goodTopic, 1, Int::plus)
            sources.merge(next.lead.publisher, 1, Int::plus)
        }
        return result
    }

    private fun page(section: Section, groups: List<List<NewsItem>>, now: Long): List<Story> {
        val fitting = groups.filter { g -> g.any { section in it.sections } }
        if (section == Section.VIDEOS) {
            // Videos sind nur eine Sammelansicht.
            return fitting.map { story(it, section, listOf(Points("neueste zuerst", 1))) }
                .filter { now - it.lead.published <= section.keepDays * 24 * HOUR }.sortedByDescending { it.lead.published }.take(PAGE)
        }
        val hours = window(section, fitting, now)
        val scored = fitting.mapNotNull { score(it, section, now, hours) }
        return arrange(capBonus(scored), section)
    }

    /** Ein Filter lässt wenig übrig, deshalb gilt hier immer das weiteste Zeitfenster. */
    private fun filtered(filter: SectionFilter, groups: List<List<NewsItem>>, now: Long): List<Story> {
        val section = filter.section
        val scored = groups.filter { g -> g.any { section in it.sections && filter.matches(it) } }.mapNotNull { score(it, section, now, steps(section).last()) }
        return arrange(capBonus(scored), section)
    }

    /** 24 Stunden; hat eine Sparte zu wenig, reicht das Fenster weiter zurück. */
    private fun window(section: Section, groups: List<List<NewsItem>>, now: Long): Int {
        val steps = steps(section)
        return steps.firstOrNull { h -> groups.count { g -> now - newest(g, section) <= h * HOUR } >= ENOUGH } ?: steps.last()
    }

    private fun steps(section: Section) = when (section) {
        Section.TIEFGANG -> listOf(14 * 24)
        Section.ENERGIE -> listOf(24, 48, 72)
        else -> listOf(24, 48)
    }

    private fun newest(group: List<NewsItem>, section: Section) = group.filter { section in it.sections }.maxOf { it.published }

    private fun story(group: List<NewsItem>, section: Section, points: List<Points>, focus: String? = null): Story {
        val lead = group.first { section in it.sections }
        return Story(lead, (group - lead).distinctBy { it.publisher to it.title }, section, points, focus)
    }

    private fun score(group: List<NewsItem>, section: Section, now: Long, hours: Int): Story? {
        val age = max(0, now - newest(group, section))
        val keyword = settings.always.firstOrNull { k -> group.any { section in it.sections && k.matches(it) } }?.text
        if (age > (if (keyword == null) hours else max(hours, steps(section).last())) * HOUR) return null
        if (section == Section.TIEFGANG) return depth(group, keyword)
        val points = mutableListOf<Points>()
        val wish = settings.taste.section(section)
        WEIGHTS[section]?.let { points += Points("Sparte ${section.title}" + (if (wish == 0) "" else if (wish > 0) " (davon willst du mehr)" else " (davon willst du weniger)"), it + wish) }
        val ageHours = (age / HOUR).toInt()
        val span = max(24, hours)
        points += Points(if (ageHours < 1) "ganz neu" else if (ageHours < 48) "$ageHours Stunden alt" else "${ageHours / 24} Tage alt", (20 * (span - ageHours) / span).coerceAtLeast(0))
        val base = story(group, section, emptyList())
        if (base.publishers > 1) points += Points("${base.publishers} Quellen berichten", REPORTED[min(base.publishers, REPORTED.size) - 1])

        val lead = base.lead
        val text = "${lead.title}. ${lead.teaser.orEmpty()}"
        val special = special(section, base.items)
        special?.let { points += it }
        var focus: String? = null
        if (section in POLITICS && settings.focusStrength != FocusStrength.AUS) {
            focus = focusOf(base, section)
            if (focus != null) points += Points("dein Schwerpunkt „$focus“", min(settings.focusStrength.points, MAX_BONUS - (special?.value ?: 0)), Points.Kind.FOCUS)
        }
        var room = MAX_BONUS - (special?.value ?: 0) - points.filter { it.kind == Points.Kind.FOCUS }.sumOf { it.value }
        val wishes = listOfNotNull(keyword?.let { Points("dein Schlüsselwort „$it“", KEYWORD, Points.Kind.TASTE) }) + settings.taste.of(lead)
        for (p in wishes) {
            // Ein Ereignis, über das mehrere berichten, rückt in der Politik nicht nach hinten, auch wenn du weniger davon willst.
            if (p.value < 0 && (section !in POLITICS || base.publishers == 1)) points += p
            if (p.value > 0 && room > 0) points += p.copy(value = min(p.value, room)).also { room -= it.value }
        }
        Clutter.of(lead.title, lead.link)?.let { points += Points(it, -40) }
        if (lead.isVideo && section in POLITICS) points += Points("nur als Video", -10)
        if (lead.lean == Lean.AMTLICH && base.publishers == 1) points += Points("amtliche Mitteilung", -15)
        if (section == Section.DEUTSCHLAND && base.publishers == 1 && onlyOtherState(text)) points += Points("Landespolitik ohne bundesweite Bedeutung", -25)
        if (section == Section.FUSSBALL && SectionFilter.onlyAbroad(base.items)) points += Points("Fußball aus einem anderen Land", -45)
        return base.copy(points = points, focus = focus, keyword = keyword)
    }

    /** „Tiefgang“ zählt, wie gründlich ein Beitrag ist und ob er zu deinen Themen passt. Die Uhrzeit spielt keine Rolle. */
    private fun depth(group: List<NewsItem>, keyword: String?): Story {
        val base = story(group, Section.TIEFGANG, emptyList())
        val lead = base.lead
        val points = mutableListOf(Points("Hintergrund statt Tagesmeldung", 5))
        lead.kind?.let { points += Points(it.label, it.points) }
        lead.minutes?.let { points += Points("$it Minuten Lesezeit", (it / 2).coerceIn(1, 8)) }
        if (lead.followed) points += Points("du folgst dieser Stimme", 15)
        if (settings.focusStrength != FocusStrength.AUS) settings.topics.firstOrNull { it.matches(lead.title) }?.let { points += Points("dein Thema „${it.name}“", 6) }
        keyword?.let { points += Points("dein Schlüsselwort „$it“", KEYWORD, Points.Kind.TASTE) }
        points += settings.taste.of(lead)
        if (lead.seen) points += Points("schon gesehen", -12)
        (Depth.aside(lead.title, lead.teaser) ?: Clutter.of(lead.title, lead.link))?.let { points += Points(it, -40) }
        return base.copy(points = points, keyword = keyword)
    }

    /** Lakers, Baden-Württemberg und Energie. */
    private fun special(section: Section, items: List<NewsItem>): Points? = when (section) {
        Section.NBA -> if (items.any { Subjects.lakers.containsMatchIn(it.title) }) Points("Lakers", 18) else null
        Section.DEUTSCHLAND -> if (items.any(Subjects::isBadenWuerttemberg)) Points("Baden-Württemberg", 14) else null
        Section.ENERGIE -> if (items.any(Subjects::isEnergy)) Points("Schwerpunkt Energie", 12) else null
        else -> null
    }

    /** Ein Treffer in der Überschrift genügt; im Anriss braucht es zwei, sonst reicht jede Randbemerkung. */
    private fun focusOf(story: Story, section: Section): String? {
        val topics = settings.topics.filter { it.appliesTo(section) }
        topics.firstOrNull { it.matches(story.lead.title) }?.let { return it.name }
        topics.filter { t -> t.matches(story.lead.teaser.orEmpty()) }.let { if (it.map { t -> t.name }.distinct().size >= 2) return it.first().name }
        // Nur wenn ausschließlich solche Medien berichten. Sonst zählt schon, dass mehrere Quellen berichten.
        return if (story.items.all { it.lean == Lean.LINKS }) "Medien mit ähnlicher Haltung" else null
    }

    /**
     * Eine persönliche Vorliebe darf eine Nachricht nicht verdrängen, die mehr Quellen melden und die ohne sie weiter vorn stünde.
     * Die Punkte sind schon so gewählt, dass das selten vorkommt; hier wird es für jeden Fall ausgeschlossen.
     */
    private fun capBonus(stories: List<Story>): List<Story> {
        val bare = stories.map { it.publishers to it.withoutBonus().score }
        return stories.map { s ->
            if (!s.points.any(::isBonus)) return@map s
            val plain = s.withoutBonus().score
            val limit = bare.filter { (publishers, score) -> publishers > s.publishers && score > plain }.minOfOrNull { it.second } ?: return@map s
            var excess = s.score - (limit - 1)
            if (excess <= 0) return@map s
            // Zuerst schrumpft, was zuletzt dazukam. Der Schwerpunkt bleibt am längsten.
            val points = s.points.reversed().mapNotNull { p ->
                if (!isBonus(p)) return@mapNotNull p
                val cut = min(excess, p.value)
                excess -= cut
                p.copy(value = p.value - cut).takeIf { it.value > 0 }
            }.reversed()
            s.copy(points = points, focus = s.focus.takeIf { points.any { it.kind == Points.Kind.FOCUS } })
        }
    }

    private fun isBonus(p: Points) = p.kind != Points.Kind.PLAIN && p.value > 0
    private fun Story.withoutBonus() = copy(points = points.filterNot(::isBonus), focus = null)

    /** Sortiert nach Punkten, sorgt für Abwechslung bei den Quellen und wendet die Regeln gegen die Bubble an. */
    private fun arrange(stories: List<Story>, section: Section): List<Story> {
        val left = stories.sortedWith(ORDER).toMutableList()
        val result = mutableListOf<Story>()
        val perPublisher = HashMap<String, Int>()
        val perTopic = HashMap<DepthTopic, Int>()
        val size = if (section == Section.TIEFGANG) LONG_PAGE else PAGE
        val balanced = section in POLITICS || section == Section.TIEFGANG
        // Der Anteil des Bevorzugten ist nur in der Politik begrenzt. Zwei andere Ausrichtungen vorn gibt es auch in „Tiefgang“.
        val favoured: (Story) -> Boolean = { section in POLITICS && it.favoured }
        val first = min(FIRST, left.size)
        val maxFavoured = first / 2
        val other: (Story) -> Boolean =
            if (left.count { it.lead.lean == Lean.KONSERVATIV_LIBERAL } >= 2) { s -> s.lead.lean == Lean.KONSERVATIV_LIBERAL }
            else { s -> s.lead.lean == Lean.KONSERVATIV_LIBERAL || s.lead.lean == Lean.MITTE }
        val wantedOther = if (balanced) min(2, left.count(other)) else 0

        fun rank(s: Story) = s.score - if (s.publishers > 1) 0 else min(perPublisher[s.lead.publisher] ?: 0, 6) * 4 -
            // In „Tiefgang“ wechseln sich auch die Themen ab.
            if (section == Section.TIEFGANG) min(perTopic[topicOf(s)] ?: 0, 6) * 2 else 0

        while (left.isNotEmpty() && result.size < size) {
            val inFirst = balanced && result.size < first
            var pick = left.maxWith(compareBy<Story> { rank(it) }.thenBy { it.lead.published })
            var place = pick
            if (inFirst && favoured(pick) && result.count(favoured) >= maxFavoured) {
                // Große Ereignisse behalten ihren Platz, nur ohne Bonus. Einzelmeldungen rücken hinter die ersten zehn.
                val neutral = left.filterNot(favoured).maxByOrNull(::rank)
                if (pick.publishers == 1 && neutral != null) { pick = neutral; place = neutral }
                else {
                    val stripped = pick.withoutBonus()
                    left[left.indexOf(pick)] = stripped
                    continue
                }
            }
            if (inFirst) {
                val missing = wantedOther - result.count(other)
                if (missing >= first - result.size && missing > 0 && !other(pick)) {
                    val lifted = left.filter { other(it) && (!favoured(it) || result.count(favoured) < maxFavoured) }.maxByOrNull(::rank)
                        ?: left.filter(other).maxBy(::rank)
                    pick = lifted
                    place = (if (result.count(favoured) >= maxFavoured) lifted.withoutBonus() else lifted).copy(lifted = true)
                }
            }
            left.remove(pick)
            result += place
            perPublisher.merge(place.lead.publisher, 1, Int::plus)
            if (section == Section.TIEFGANG) perTopic.merge(topicOf(place), 1, Int::plus)
        }
        // Was ein Schlüsselwort enthält, fällt nicht hinten herunter. Der Platz ganz vorn bleibt davon unberührt.
        for (wanted in left.filter { it.keyword != null }) {
            val place = result.indexOfLast { it.keyword == null }.takeIf { it >= FIRST } ?: break
            result.removeAt(place)
            result += wanted
        }
        return result
    }

    private fun topicOf(s: Story) = Depth.topic(s.lead.source, s.lead.title, s.lead.teaser)

    /** „Das Wichtigste heute“: jedes Ereignis einmal, höchstens zwei aus einer Sparte, höchstens die Hälfte mit Schwerpunkt-Bonus. */
    private fun top(stories: List<Story>): List<Story> {
        val best = stories.filter { !it.lead.isVideo && !it.lead.isOpinion && it.points.none { p -> p.value <= -HEAVY && p.kind == Points.Kind.PLAIN } }
            .sortedWith(ORDER).distinctBy { it.items.map { i -> i.id }.sorted().first() }
        val result = mutableListOf<Story>()
        for (s in best) {
            if (result.size == TOP) break
            if (result.count { it.section == s.section } >= 2) continue
            if (s.section in POLITICS && s.favoured && result.count { it.section in POLITICS && it.favoured } >= TOP / 2) {
                if (s.publishers > 1) result += s.withoutBonus()
                continue
            }
            result += s
        }
        return result
    }

    companion object {
        val WEIGHTS = linkedMapOf(
            Section.NBA to 30, Section.DEUTSCHLAND to 30, Section.SCHWEIZ to 22, Section.USA to 22,
            Section.FUSSBALL to 22, Section.ENERGIE to 22, Section.WIRTSCHAFT to 15, Section.KI to 15,
        )
        val POLITICS = setOf(Section.DEUTSCHLAND, Section.SCHWEIZ, Section.USA)

        /** Alle Vorlieben zusammen bleiben unter dem, was eine zweite Quelle zählt, auch samt der gewünschten Verschiebung der Sparte. */
        const val MAX_BONUS = 20
        private val REPORTED = listOf(0, 25, 38, 48, 55)
        private const val KEYWORD = 12
        private const val HEAVY = 25
        private const val HOUR = 3_600_000L
        private const val ENOUGH = 10
        private const val FIRST = 10
        private const val TOP = 5
        private const val PAGE = 21
        private const val LAKERS_CARD = 3
        /** Diese Seiten haben Themenfilter und brauchen deshalb mehr Auswahl. */
        private const val LONG_PAGE = 60
        private const val GOOD_FRESH = 48
        private const val GOOD_MIN = 5
        private val ORDER = compareByDescending<Story> { it.score }.thenByDescending { it.lead.published }

        private val STATES = wordPattern(
            ("Bayern,Bayerns,bayerisch*,Bayerisch*,Söder,Sachsen*,sächsisch*,Hessen*,hessisch*,Hamburg*,Nordrhein-Westfalen*,NRW*,Niedersachsen*,niedersächsisch*,Thüringen*,thüringisch*,Thüringer*,Brandenburg*," +
                "Schleswig-Holstein*,Rheinland-Pfalz*,rheinland-pfälzisch*,Saarland*,saarländisch*,Mecklenburg-Vorpommern*,Schwerin*,Bremen*,Bremer*,Berliner,Sachsen-Anhalt*,Magdeburg*").split(','),
        )
        private val STATE_POLITICS = wordPattern("Landtag*,Landesregierung*,Ministerpräsident*,Landesminister*,Kultusminister*,Innenminister*,Senat,Senator*,Senats*,Abgeordnetenhaus*,Bürgerschaft*,Landeschef*,Landesverband*,Bürgermeister*,Kommunalwahl*,Staatskanzlei*".split(','))
        private val NATIONAL = wordPattern("Bund,Bundes*,bundes*,Deutschland*,deutschlandweit*,Kanzler*,Merz,Länder,Karlsruhe,AfD*,Landtagswahl*,Verfassungsschutz*".split(','))
        internal fun onlyOtherState(text: String) =
            STATES.containsMatchIn(text) && STATE_POLITICS.containsMatchIn(text) && !NATIONAL.containsMatchIn(text) && !Subjects.badenWuerttemberg.containsMatchIn(text)
    }
}
