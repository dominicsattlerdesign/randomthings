package de.morgennews.ui

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.ui.graphics.Color
import de.morgennews.core.Section

private val light = lightColorScheme(
    primary = Color(0xFF2F4858), onPrimary = Color.White,
    primaryContainer = Color(0xFFE3E9EC), onPrimaryContainer = Color(0xFF2F4858),
    secondaryContainer = Color(0xFFE3E9EC), onSecondaryContainer = Color(0xFF2F4858),
    background = Color(0xFFFAF8F4), onBackground = Color(0xFF1C1E21),
    surface = Color(0xFFFAF8F4), onSurface = Color(0xFF1C1E21),
    surfaceContainer = Color(0xFFF3F0EA), surfaceContainerLow = Color.White,
    onSurfaceVariant = Color(0xFF5A5E64), outlineVariant = Color(0xFFE2DED6),
)
private val dark = darkColorScheme(
    primary = Color(0xFF9DB8C9), onPrimary = Color(0xFF14161A),
    primaryContainer = Color(0xFF2B343B), onPrimaryContainer = Color(0xFF9DB8C9),
    secondaryContainer = Color(0xFF2B343B), onSecondaryContainer = Color(0xFF9DB8C9),
    background = Color(0xFF14161A), onBackground = Color(0xFFECEBE8),
    surface = Color(0xFF14161A), onSurface = Color(0xFFECEBE8),
    surfaceContainer = Color(0xFF1A1D21), surfaceContainerLow = Color(0xFF1E2126),
    onSurfaceVariant = Color(0xFFA9ADB3), outlineVariant = Color(0xFF33373D),
)

@Composable
fun MorgenNewsTheme(content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = if (isSystemInDarkTheme()) dark else light, content = content)
}

/** Kennfarbe der Sparte, passend zum hellen oder dunklen Design. */
val Section.accent: Color
    @Composable @ReadOnlyComposable
    get() = if (isSystemInDarkTheme()) colors.second else colors.first

private val Section.colors: Pair<Color, Color>
    get() = when (this) {
        Section.HEUTE -> Color(0xFF2F4858) to Color(0xFF9DB8C9)
        Section.GOOD_NEWS -> Color(0xFF5B741C) to Color(0xFFBFD884)
        Section.NBA -> Color(0xFF5B3A8C) to Color(0xFFB99BE0)
        Section.DEUTSCHLAND -> Color(0xFF8C3B3B) to Color(0xFFE0A0A0)
        Section.SCHWEIZ -> Color(0xFFB0413E) to Color(0xFFF0A19B)
        Section.USA -> Color(0xFF2F5D8C) to Color(0xFF94BCE3)
        Section.FUSSBALL -> Color(0xFF3B6B3F) to Color(0xFF9CCB9F)
        Section.ENERGIE -> Color(0xFF1F7A6D) to Color(0xFF85CDC1)
        Section.WIRTSCHAFT -> Color(0xFF7A5C1E) to Color(0xFFD9BC7C)
        Section.KI -> Color(0xFF4A4E9E) to Color(0xFFA9ADEB)
        Section.TIEFGANG -> Color(0xFF565C64) to Color(0xFFB7BDC6)
        Section.VIDEOS -> Color(0xFF8A3F6B) to Color(0xFFDE9DC2)
    }
