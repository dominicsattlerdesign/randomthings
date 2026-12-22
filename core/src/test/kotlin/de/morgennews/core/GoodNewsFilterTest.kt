package de.morgennews.core

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Gemessen an 1105 echten, von Hand eingeordneten Schlagzeilen. Die ersten Blindtests lagen mit 2 bis 8 Prozent Unpassendem noch über dem Ziel,
 * danach wurde jeweils verschärft. Der letzte (`pruefung6`) kam erst danach dazu und diente nie zum Lernen: von 100 gezeigten 82 gut, 17 Grenzfälle, 1 unpassend.
 */
class GoodNewsFilterTest {
    private data class Labelled(val label: String, val candidate: GoodCandidate)

    private fun load(name: String) = File("src/test/resources/goodnews/$name.tsv").readLines().filter { it.isNotBlank() && !it.startsWith("#") }
        .map { it.split('\t') }.map { Labelled(it[0], GoodCandidate(it[3], it[4].ifEmpty { null }, it[1], GoodSources.tier(it[1]), LanguageGuess.actual(it[2], it[3], it[4]))) }

    private fun measure(name: String): Triple<Int, Int, Int> {
        val filter = PatternGoodNewsFilter()
        val judged = load(name).map { it to filter.judge(it.candidate) }
        val shown = judged.filter { it.second.isGood }
        File("build/goodnews-$name.txt").printWriter().use { out ->
            for ((l, v) in judged.sortedBy { !it.second.isGood }) out.println("${if (v.isGood) "ZEIGT" else "-----"} ${l.label.padEnd(9)} ${v.score} ${v.topic?.id ?: v.reason} | ${l.candidate.title}")
        }
        val counts = Triple(shown.count { it.first.label == "gut" }, shown.count { it.first.label == "grenzfall" }, shown.count { it.first.label == "nicht" })
        println("$name: ${judged.size} Meldungen, davon gut ${judged.count { it.first.label == "gut" }}; gezeigt ${shown.size}: gut ${counts.first}, Grenzfall ${counts.second}, unpassend ${counts.third}")
        return counts
    }

    /** Schreibt die Merkmale für das Training (siehe tools/goodnews/lernen.py). */
    @Test fun merkmale() {
        val filter = PatternGoodNewsFilter()
        File("build/merkmale.tsv").printWriter().use { out ->
            for (name in listOf("entwicklung", "pruefung", "pruefung2", "pruefung3", "pruefung4", "pruefung5")) if (File("src/test/resources/goodnews/$name.tsv").exists()) for (l in load(name)) {
                val check = filter.check(l.candidate)
                out.println(listOf(name, l.label, l.candidate.tier, check.excluded.orEmpty(), l.candidate.title, filter.features(l.candidate, check).joinToString("|")).joinToString("\t"))
            }
        }
    }

    /** Schreibt die Urteile für den Vergleich auf dem Gerät (siehe PatternProbe). */
    @Test fun urteile() {
        val filter = PatternGoodNewsFilter()
        File("build/urteile").mkdirs()
        File("build/urteile/urteile.tsv").printWriter().use { out ->
            for ((_, c) in listOf("entwicklung", "pruefung", "pruefung2", "pruefung3", "pruefung4", "pruefung5", "pruefung6").flatMap(::load))
                out.println(listOf(filter.judge(c).topic?.id.orEmpty(), c.source, c.language, c.title, c.teaser.orEmpty()).joinToString("\t"))
        }
    }

    private val filter = PatternGoodNewsFilter()
    private fun good(title: String, teaser: String? = null, tier: GoodTier = GoodTier.GEMISCHT) =
        filter.judge(GoodCandidate(title, teaser, "Test", tier, LanguageGuess.actual("de", title, teaser).let { if (LanguageGuess.of(title) == "en") "en" else it }))

    @Test fun `höchstens eine von fünfzig gezeigten Meldungen ist unpassend`() {
        val all = listOf("entwicklung", "pruefung", "pruefung2", "pruefung3", "pruefung4", "pruefung5", "pruefung6").map(::measure)
        val shown = all.sumOf { it.first + it.second + it.third }
        assertTrue("$shown gezeigt", shown >= 150)
        assertTrue(all.sumOf { it.third } * 50 <= shown)
        // Der Satz, an dem nie gelernt wurde, muss das Ziel für sich allein erreichen.
        assertTrue(all.last().run { first + second + third >= 50 && third * 50 <= first + second + third })
    }

    @Test fun `die Beispiele aus dem Auftrag`() {
        for (title in listOf("Armut sinkt auf Rekordtief", "Krebstherapie erfolgreich", "Artensterben gestoppt", "Child mortality falls to record low")) assertTrue(title + good(title), good(title).isGood)
        for (title in listOf("Artenschutz gestoppt", "Rekordhitze", "Rekordhitze in Spanien", "Emissionen steigen auf Rekordwert", "Weniger Tierschutz beschlossen", "Species decline")) assertFalse(title, good(title).isGood)
    }

    @Test fun `ein einziger schlechter Teil genügt, auch im Anriss und bei Good-News-Medien`() {
        val title = "Freiwillige pflanzen 10.000 Bäume im Nationalpark"
        assertTrue(good(title, "Sechs gute Nachrichten für einen guten Tag.", GoodTier.GOOD_NEWS_MEDIUM).toString(), good(title, "Sechs gute Nachrichten für einen guten Tag.", GoodTier.GOOD_NEWS_MEDIUM).isGood)
        for (bad in listOf("Zwei Helfer starben.", "Der Krieg geht weiter.", "Kritiker sprechen von einem Skandal.", "Doch die Dürre bedroht den Wald.", "Die Katastrophe kam im Sommer."))
            assertFalse(bad, good(title, "Gute Nachrichten. $bad", GoodTier.GOOD_NEWS_MEDIUM).isGood)
    }

    @Test fun `Angekündigtes, Werbung, Sport, Parteien, Rezepte und Fragen gehören nicht hinein`() {
        for (title in listOf("Neuer Nationalpark soll entstehen", "Vaccine could end malaria", "Gewinnspiel: Bäume für alle", "FC Bayern rettet Punkt in der Bundesliga", "SPD feiert Erfolg im Klimaschutz",
            "Rezept: Kürbissuppe für die Familie", "Ist die Artenvielfalt gerettet?", "Aktien von Solarfirmen auf Rekordhoch", "Why kindness helps people"))
            assertFalse(title, good(title, "Gute Nachrichten für einen guten Tag.", GoodTier.GOOD_NEWS_MEDIUM).isGood)
    }

    @Test fun `ein Einspruch entfernt ähnliche Meldungen und macht bei der Quelle strenger`() {
        val rejected = GoodCandidate("Freiwillige pflanzen Bäume im Stadtpark", null, "Quelle", GoodTier.GOOD_NEWS_MEDIUM, "de")
        val similar = rejected.copy(title = "Freiwillige pflanzen 500 Bäume für Kinder", teaser = "Sechs gute Nachrichten für einen guten Tag.")
        assertTrue(PatternGoodNewsFilter().judge(similar).isGood)
        assertFalse(PatternGoodNewsFilter(listOf(rejected)).judge(similar).isGood)
        val other = GoodCandidate("Kindersterblichkeit sinkt auf Rekordtief", null, "Andere", GoodTier.GOOD_NEWS_MEDIUM, "de")
        assertTrue(PatternGoodNewsFilter(listOf(rejected)).judge(other).isGood)
    }

    @Test fun `ordnet Meldungen den vier Themen zu`() {
        assertEquals(GoodTopic.NATUR, good("Biber kehren nach 200 Jahren zurück, Artenvielfalt steigt").topic)
        assertEquals(GoodTopic.UMWELT, good("CO2-Emissionen sinken auf Rekordtief").topic)
        assertEquals(GoodTopic.FORSCHUNG, good("Krebstherapie erfolgreich").topic)
        assertEquals(GoodTopic.MENSCHEN, good("Armut sinkt auf Rekordtief").topic)
    }
}
