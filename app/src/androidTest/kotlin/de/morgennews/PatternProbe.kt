package de.morgennews

import android.os.Bundle
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import de.morgennews.core.Depth
import de.morgennews.core.GoodCandidate
import de.morgennews.core.GoodSources
import de.morgennews.core.Lean
import de.morgennews.core.NewsItem
import de.morgennews.core.PatternGoodNewsFilter
import de.morgennews.core.Ranking
import de.morgennews.core.Section
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Android benutzt eine andere Bibliothek für Suchmuster als der PC. Diese Prüfung lädt auf einem Gerät alle Muster und vergleicht
 * die Urteile des Good-News-Filters mit denen vom PC (`core/build/urteile.tsv`, schreibt `GoodNewsFilterTest`).
 */
@RunWith(AndroidJUnit4::class)
class PatternProbe {
    @Test fun run() {
        val filter = PatternGoodNewsFilter()
        val lines = InstrumentationRegistry.getInstrumentation().context.assets.open("urteile.tsv").bufferedReader().readLines()
        // Lädt nebenbei auch die Muster der Rangfolge.
        Ranking().edition(listOf(NewsItem("1", "Straße für Bäume gesperrt", null, "Test", "test", Lean.MITTE, 0, setOf(Section.DEUTSCHLAND))), 0)
        val start = System.nanoTime()
        val different = lines.filter { line ->
            val (expected, source, language, title, teaser) = line.split('\t')
            Depth.topic(source, title, teaser)
            Depth.aside(title, teaser)
            filter.judge(GoodCandidate(title, teaser.ifEmpty { null }, source, GoodSources.tier(source), language)).topic?.id.orEmpty() != expected
        }
        val status = Bundle().apply { putString("ergebnis", "${lines.size} Schlagzeilen, ${different.size} abweichend, ${(System.nanoTime() - start) / 1_000_000} ms, Schalter (?U): ${runCatching { Regex("(?U)a") }}") }
        InstrumentationRegistry.getInstrumentation().sendStatus(0, status)
        assertEquals(emptyList<String>(), different.map { it.split('\t').let { f -> f[0] + "|" + f[3].take(70) } })
    }
}
