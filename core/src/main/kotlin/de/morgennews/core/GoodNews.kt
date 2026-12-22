package de.morgennews.core

/** Die Filter innerhalb der Sparte „Only Good News“. */
enum class GoodTopic(val id: String, val title: String) {
    NATUR("natur", "Natur und Tiere"), UMWELT("umwelt", "Umwelt und Klima"), MENSCHEN("menschen", "Menschen"), FORSCHUNG("forschung", "Forschung und Gesundheit")
}

/** Wie streng eine Quelle geprüft wird. */
enum class GoodTier {
    /** Wählt selbst schon nur Gutes aus. */
    GOOD_NEWS_MEDIUM,
    /** Umweltmedien und Datenportale: Hier braucht es zusätzlich ein klares positives Signal. */
    GEMISCHT
}

/** Text einer Meldung in der Originalsprache, denn Übersetzungsfehler sollen nichts entscheiden. */
data class GoodCandidate(val title: String, val teaser: String?, val source: String, val tier: GoodTier, val language: String)

/** `topic` ist nur bei guten Meldungen gesetzt. `reason` dient Tests und Fehlersuche, nie der Anzeige. */
data class GoodVerdict(val topic: GoodTopic?, val score: Double, val reason: String) {
    val isGood: Boolean get() = topic != null
}

/** Austauschbar, etwa gegen ein Sprachmodell. */
fun interface GoodNewsFilter {
    fun judge(candidate: GoodCandidate): GoodVerdict
}

/**
 * Zwei Prüfungen nacheinander:
 *
 * 1. Ausschluss über Wort- und Satzmuster aus `goodnews/muster.tsv`. Wendungen wie „Armut sinkt“ werden zuerst erkannt und
 *    herausgenommen. Was danach noch an Schlechtem übrig ist, schließt die Meldung aus.
 * 2. Klar gut muss sie außerdem klingen. Das misst ein kleines Wortmodell aus `goodnews/modell.tsv`, gelernt an von Hand eingeordneten Schlagzeilen.
 *
 * @param rejected Meldungen, die der Nutzer mit „Das ist keine Good News“ entfernt hat
 */
class PatternGoodNewsFilter(rejected: List<GoodCandidate> = emptyList()) : GoodNewsFilter {
    private val learned = rejected.map { keywords(it.title) }
    private val strikes = rejected.groupingBy { it.source }.eachCount()

    override fun judge(candidate: GoodCandidate): GoodVerdict {
        val check = check(candidate)
        check.excluded?.let { return GoodVerdict(null, 0.0, it) }
        // Umweltmedien und Datenportale bringen auch Ratgeber und Hintergründe. Hier muss schon die Überschrift ein gutes Ereignis nennen.
        if (candidate.tier == GoodTier.GEMISCHT && "#titel-gut" !in check.hits) return GoodVerdict(null, 0.0, "kein klares Signal in der Überschrift")
        val features = features(candidate, check)
        val score = model.score(features)
        val words = keywords(candidate.title)
        if (learned.any { bad -> words.count { it in bad } >= 2 }) return GoodVerdict(null, score, "ähnlich wie abgelehnt")
        val needed = model.threshold(candidate.tier) + learned.count { bad -> words.any { it in bad } } * 0.5 + (strikes[candidate.source] ?: 0).coerceAtMost(6) * 0.15
        // Eine geklärte Wendung in der Überschrift wie „Armut sinkt auf Rekordtief“ ist für sich schon ein klares Signal.
        val clear = "#wendung" in features && needed <= model.threshold(candidate.tier)
        if (score < needed && !clear) return GoodVerdict(null, score, "nicht klar genug")
        return GoodVerdict(GoodTopic.entries.filter { it in check.topics }.maxByOrNull { check.topics.getValue(it) } ?: GoodTopic.MENSCHEN, score, "gut")
    }

    internal class Check(val excluded: String?, val topics: Map<GoodTopic, Int>, val hits: Set<String>)

    internal fun check(candidate: GoodCandidate): Check {
        val title = tidy(candidate.title)
        var teaser = tidy(candidate.teaser.orEmpty())
        fun out(reason: String) = Check(reason, emptyMap(), emptySet())
        if (title.trimEnd('“', '”', '"', ' ', '\'').endsWith("?")) return out("Frage")
        if (WHY.containsMatchIn(title)) return out("Erklärstück")
        // Manches hat hier auch dann nichts verloren, wenn es abnimmt.
        rules.never.find("$title. $teaser")?.let { return out("Nie: ${it.value}") }

        val topics = HashMap<GoodTopic, Int>()
        val hits = HashSet<String>()
        var restTitle = title
        var restTeaser = teaser
        rules.good.forEachIndexed { index, rule ->
            val inTitle = rule.pattern.containsMatchIn(title)
            if (!inTitle && !rule.pattern.containsMatchIn(teaser)) return@forEachIndexed
            if (rule.solves) {
                restTitle = rule.pattern.replace(restTitle, " · ")
                restTeaser = rule.pattern.replace(restTeaser, " · ")
                // Sagt die Überschrift, dass etwas Schlechtes abnimmt, darf der Anriss es noch einmal nennen.
                if (inTitle) hits += "#wendung"
                if (inTitle) restTeaser = rules.bad.replace(restTeaser, " · ")
            }
            topics.merge(rule.topic!!, if (inTitle) 2 * rule.weight else rule.weight, Int::plus)
            hits += "#gut-${rule.topic.id}"
            if (inTitle) hits += "#titel-gut"
            hits += "#gut$index"
        }
        for ((topic, pattern) in rules.topics) {
            if (pattern.containsMatchIn(title)) topics.merge(topic, 8, Int::plus)
            if (pattern.containsMatchIn(teaser)) topics.merge(topic, 3, Int::plus)
        }
        val rest = "$restTitle. $restTeaser"
        // Die Umkehrungen gelten für den ganzen Text, sonst verdeckt eine gute Wendung die schlechte.
        val full = "$title. $teaser"
        for (rule in rules.out) {
            if (rule.englishOnly && candidate.language == "de") continue
            rule.pattern.find(if (rule.combined) full else rest)?.let { return out("${rule.name}: ${it.value}") }
        }
        // Angekündigtes zählt nicht. Im Anriss steht oft ein Ausblick auf etwas, das schon geschehen ist: Das macht die Meldung nur weniger klar.
        for (rule in rules.open) {
            rule.pattern.find(restTitle)?.let { return out("${rule.name}: ${it.value}") }
            if (rule.pattern.containsMatchIn(teaser)) hits += "#offen"
        }
        for (rule in rules.minus) if (rule.pattern.containsMatchIn(rest)) hits += "#${rule.name}"
        return Check(null, topics, hits)
    }

    /** Merkmale für das Wortmodell. Das Training liest sie aus dem Testlauf, damit beide Seiten gleich rechnen. */
    internal fun features(candidate: GoodCandidate, check: Check = check(candidate)): Set<String> {
        val result = LinkedHashSet(check.hits)
        for ((prefix, text) in listOf("t:" to tidy(candidate.title), "" to tidy(candidate.title) + " . " + tidy(candidate.teaser.orEmpty()))) {
            val words = WORD.findAll(text.lowercase()).map { it.value }.toList()
            for (w in words) { result += prefix + w; if (w.length > 5) result += prefix + w.take(5) + "*" }
            if (prefix.isEmpty()) words.zipWithNext { a, b -> result += "$a $b" }
        }
        result += "@${candidate.source}"
        result += "@${candidate.tier}"
        return result
    }

    private class Model {
        private val weights = HashMap<String, Double>()
        init {
            for (line in resource("modell.tsv")) line.split('\t').let { weights[it[0]] = it[1].toDouble() }
        }
        fun score(features: Set<String>) = (weights["&bias"] ?: 0.0) + features.sumOf { weights[it] ?: 0.0 } / kotlin.math.sqrt(features.size.toDouble())
        fun threshold(tier: GoodTier) = weights[if (tier == GoodTier.GEMISCHT) "&gemischt" else "&medium"] ?: 0.0
    }

    private class Rule(val name: String, val weight: Int, val pattern: Regex, val combined: Boolean, val solves: Boolean, val topic: GoodTopic?, val englishOnly: Boolean = false)

    private class Rules {
        val good = mutableListOf<Rule>()
        val out = mutableListOf<Rule>()
        val open = mutableListOf<Rule>()
        val minus = mutableListOf<Rule>()
        val topics = mutableListOf<Pair<GoodTopic, Regex>>()
        lateinit var never: Regex

        val bad: Regex

        init {
            val classes = HashMap<String, String>()
            for ((kind, weight, name, raw) in resource("muster.tsv").map { it.split('\t', limit = 4) }) {
                val body = Regex("\\{([A-Z]+)\\}").replace(raw) { "(?:" + classes.getValue(it.groupValues[1]) + ")" }
                if (kind == "klasse") { classes[name] = body; continue }
                val pattern = wordRegex("(?<![\\w])(?:$body)(?![\\w])")
                val combined = "{" in raw
                when (kind) {
                    "gut" -> GoodTopic.entries.first { it.id == name }.let { good += Rule(name, weight.toInt(), pattern, combined, combined, it) }
                    "raus", "raus-en" -> out += Rule(name, 0, pattern, combined, false, null, kind == "raus-en")
                    "offen" -> open += Rule(name, weight.toInt(), pattern, combined, false, null)
                    "nie" -> never = pattern
                    "minus" -> minus += Rule(name, weight.toInt(), pattern, combined, false, null)
                    "thema" -> topics += GoodTopic.entries.first { it.id == name } to pattern
                    else -> error("Unbekannte Art $kind")
                }
            }
            bad = wordRegex("(?<![\\w])(?:${classes.getValue("SCHLECHTES")})(?![\\w])")
        }
    }

    companion object {
        private val rules by lazy { Rules() }
        private val model by lazy { Model() }
        private val WORD = Regex("\\p{L}{2,}")
        private fun resource(name: String) = requireNotNull(PatternGoodNewsFilter::class.java.getResourceAsStream("/goodnews/$name")) { "$name fehlt" }
            .bufferedReader().readLines().filter { it.isNotBlank() && !it.startsWith("# ") }
        private val WHY = wordRegex("^(why|warum|weshalb|what|how|wie|when|wenn|no matter|meet the \\w+ who|if)\\b|[:–] (how|why|what|wie|warum)\\b|^(the )?\\d+ (\\w+(-\\w+)? ){0,3}(ways|tricks|tips|reasons|things|steps|habits|ideas|tipps|gründe|ideen)\\b")
        private val BOILERPLATE = Regex("^(BY THE OPTIMIST DAILY EDITORIAL TEAM|Happy Eco News)\\s*")
        private val COMMON = setOf("diese", "dieser", "neue", "neuer", "neues", "nach", "erste", "ersten", "after", "their", "first", "about", "people", "world", "years", "with", "from", "this", "that", "into", "over", "menschen", "deutschland", "good", "news", "gute", "nachrichten")

        private fun tidy(text: String) = BOILERPLATE.replace(text, "").replace("\u00AD", "").replace('’', '\'').trim()

        /** Bedeutungstragende Wörter, grob auf den Stamm gekürzt. */
        internal fun keywords(title: String): Set<String> = Regex("\\p{L}{4,}").findAll(title.lowercase()).map { it.value }
            .filter { it !in COMMON }.map { it.take(7) }.toSet()
    }
}

/** Einstufung der Quellen für Stufe 1. Unbekannte Quellen gelten als gemischt. */
object GoodSources {
    private val media = setOf(
        "Positive News", "Reasons to be Cheerful", "Good News Network", "Optimist Daily", "Good News (goodnews.eu)", "Squirrel News", "Good Good Good", "Nice News", "Good News Magazin",
    )
    fun tier(source: String) = if (source in media) GoodTier.GOOD_NEWS_MEDIUM else GoodTier.GEMISCHT
}
