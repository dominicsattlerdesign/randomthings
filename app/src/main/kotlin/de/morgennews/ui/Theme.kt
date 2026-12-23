package de.morgennews.ui

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.Hyphens
import androidx.compose.ui.text.style.LineBreak
import androidx.compose.ui.unit.sp
import de.morgennews.core.Section

internal val light = lightColorScheme(
    primary = Color(0xFF2F4858), onPrimary = Color.White,
    primaryContainer = Color(0xFFE3E9EC), onPrimaryContainer = Color(0xFF2F4858),
    secondary = Color(0xFF2F4858), onSecondary = Color.White,
    secondaryContainer = Color(0xFFE3E9EC), onSecondaryContainer = Color(0xFF2F4858),
    background = Color(0xFFFAF8F4), onBackground = Color(0xFF1C1E21),
    surface = Color(0xFFFAF8F4), onSurface = Color(0xFF1C1E21),
    surfaceContainerLowest = Color.White, surfaceContainerLow = Color.White, surfaceContainer = Color(0xFFF3F0EA),
    surfaceContainerHigh = Color(0xFFFFFFFF), surfaceContainerHighest = Color(0xFFEFEBE4), surfaceVariant = Color(0xFFEFEBE4),
    onSurfaceVariant = Color(0xFF5A5E64), outline = Color(0xFF7C8086), outlineVariant = Color(0xFFE2DED6),
)
internal val dark = darkColorScheme(
    primary = Color(0xFF9DB8C9), onPrimary = Color(0xFF14161A),
    primaryContainer = Color(0xFF2B343B), onPrimaryContainer = Color(0xFF9DB8C9),
    secondary = Color(0xFF9DB8C9), onSecondary = Color(0xFF14161A),
    secondaryContainer = Color(0xFF2B343B), onSecondaryContainer = Color(0xFF9DB8C9),
    background = Color(0xFF14161A), onBackground = Color(0xFFECEBE8),
    surface = Color(0xFF14161A), onSurface = Color(0xFFECEBE8),
    surfaceContainerLowest = Color(0xFF0F1114), surfaceContainerLow = Color(0xFF1E2126), surfaceContainer = Color(0xFF1A1D21),
    surfaceContainerHigh = Color(0xFF23272D), surfaceContainerHighest = Color(0xFF2A2F35), surfaceVariant = Color(0xFF2A2F35),
    onSurfaceVariant = Color(0xFFA9ADB3), outline = Color(0xFF8A8E95), outlineVariant = Color(0xFF33373D),
)

/** „Only Good News“ bekommt einen eigenen, besonders freundlichen Hintergrund. */
internal val goodNewsBackground = Color(0xFFFEFEF6) to Color(0xFF1A1E16)

/** Akzent der Lakers-Karte. Nur für Linien, nie für Text: Auf Weiß wäre er zu blass. */
val LakersGold = Color(0xFFE0A526)

/** Überschriften in der Serifenschrift des Geräts, wie in einer Zeitung. Getrennt werden sie nur bei großer Schrift, wenn lange Wörter sonst nicht passen. */
private fun typography(largeFont: Boolean, scale: Float) = Typography().run {
    val hyphenation = if (largeFont) Hyphens.Auto else Hyphens.None
    fun TextStyle.headline(size: Int, line: Int, weight: FontWeight = FontWeight.Bold) =
        copy(fontFamily = FontFamily.Serif, fontWeight = weight, fontSize = size.sp, lineHeight = line.sp, letterSpacing = 0.sp, hyphens = hyphenation, lineBreak = LineBreak.Heading)
    copy(
        headlineMedium = headlineMedium.headline(28, 34), headlineSmall = headlineSmall.headline(23, 29),
        titleLarge = titleLarge.headline(20, 26), titleMedium = titleMedium.headline(17, 23),
        bodyLarge = bodyLarge.copy(letterSpacing = 0.1.sp, hyphens = Hyphens.Auto, lineBreak = LineBreak.Paragraph), bodyMedium = bodyMedium.copy(letterSpacing = 0.1.sp, hyphens = Hyphens.Auto, lineBreak = LineBreak.Paragraph),
        labelMedium = labelMedium.copy(letterSpacing = 0.1.sp), labelSmall = labelSmall.copy(letterSpacing = 0.1.sp),
    )
}.run {
    fun TextStyle.scaled() = copy(fontSize = fontSize * scale, lineHeight = lineHeight * scale)
    if (scale == 1f) this else Typography(
        displayLarge.scaled(), displayMedium.scaled(), displaySmall.scaled(), headlineLarge.scaled(), headlineMedium.scaled(), headlineSmall.scaled(),
        titleLarge.scaled(), titleMedium.scaled(), titleSmall.scaled(), bodyLarge.scaled(), bodyMedium.scaled(), bodySmall.scaled(),
        labelLarge.scaled(), labelMedium.scaled(), labelSmall.scaled(),
    )
}

/** @param fontScale Schriftgröße aus den Einstellungen der App. Sie wirkt zusätzlich zur Schriftgröße des Geräts. */
@Composable
fun MorgenNewsTheme(fontScale: Float = 1f, content: @Composable () -> Unit) {
    val largeFont = LocalDensity.current.fontScale * fontScale > 1.2f
    val typography = remember(largeFont, fontScale) { typography(largeFont, fontScale) }
    MaterialTheme(colorScheme = if (isSystemInDarkTheme()) dark else light, typography = typography, content = content)
}

/** Kennfarbe der Sparte, passend zum hellen oder dunklen Design. */
val Section.accent: Color
    @Composable @ReadOnlyComposable
    get() = if (isSystemInDarkTheme()) colors.second else colors.first

internal val Section.colors: Pair<Color, Color>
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
