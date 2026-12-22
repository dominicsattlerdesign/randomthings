package de.morgennews.ui

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.luminance
import de.morgennews.core.Section
import org.junit.Assert.assertEquals
import org.junit.Test

class ContrastTest {
    private fun contrast(a: Color, b: Color): Double {
        val (dark, light) = listOf(a.luminance(), b.luminance()).sorted()
        return (light + 0.05) / (dark + 0.05)
    }

    /** Alle Kombinationen aus Schrift und Grund, die in der App vorkommen. */
    @Test fun `jede Schrift hat mindestens 4,5 zu 1 Kontrast`() {
        val weak = mutableListOf<String>()
        fun check(name: String, text: Color, ground: Color) = contrast(text, ground).let { if (it < 4.5) weak += "$name: %.2f".format(it) }
        for ((mode, scheme) in listOf("hell" to light, "dunkel" to dark)) {
            val isDark = scheme == dark
            fun <T> Pair<T, T>.pick() = if (isDark) second else first
            val grounds = mapOf("Grund" to scheme.background, "Karte" to scheme.surfaceContainerLow, "Leiste" to scheme.surfaceContainer, "Good News" to goodNewsBackground.pick(), "Menü" to scheme.surfaceContainerHigh)
            for ((ground, color) in grounds) {
                check("$mode, Text auf $ground", scheme.onSurface, color)
                check("$mode, ruhiger Text auf $ground", scheme.onSurfaceVariant, color)
                check("$mode, Hauptfarbe auf $ground", scheme.primary, color)
                for (section in Section.entries) if (ground != "Leiste") check("$mode, ${section.title} auf $ground", section.colors.pick(), color)
            }
            for (section in Section.entries) check("$mode, Filter ${section.title}", scheme.onSecondaryContainer, section.colors.pick().copy(alpha = 0.18f).compositeOver(scheme.background))
            check("$mode, Hinweis", scheme.onSurface, scheme.secondaryContainer)
        }
        assertEquals(emptyList<String>(), weak)
    }
}
