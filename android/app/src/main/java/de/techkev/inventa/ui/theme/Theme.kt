package de.techkev.inventa.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.sp
import de.techkev.inventa.R

/**
 * Fixed palette from the UI prototype (docs/ui-prototype/inventa-app.html).
 * Dynamic colour is off on purpose; dark mode is derived from the same hues.
 */
@Immutable
data class InventaColors(
    val dark: Boolean,
    val bg: Color,
    val card: Color,
    val ink: Color,
    val ink2: Color,
    val ink3: Color,
    /** Filled buttons, selected states. White text on it. */
    val accent: Color,
    /** Teal text/icons on the background (links, crumbs). */
    val link: Color,
    val tonal: Color,
    val onTonal: Color,
    val chip: Color,
    val onChip: Color,
    val border: Color,
    val borderSoft: Color,
    val selected: Color,
    val field: Color,
    val radioOn: Color,
    val ringOff: Color,
    val navBorder: Color,
    /** Dark button ("QR-Code scannen"), avatar, snackbar. */
    val strong: Color,
    val onStrong: Color,
    val badge: Color,
    val okBg: Color,
    val okInk: Color,
    val warnBg: Color,
    val warnInk: Color,
    val dangerBg: Color,
    val dangerInk: Color,
    val success: Color,
    val shadow: Color,
    val scrim: Color,
)

val LightInventa = InventaColors(
    dark = false,
    bg = Color(0xFFF4F6F7), card = Color.White, ink = Color(0xFF12181C), ink2 = Color(0xFF5B6770), ink3 = Color(0xFF3D4850),
    accent = Color(0xFF0E7490), link = Color(0xFF0E7490), tonal = Color(0xFFE3F1F5), onTonal = Color(0xFF0B4F61),
    chip = Color(0xFFEEF1F2), onChip = Color(0xFF3D4850), border = Color(0xFFCBD3D7), borderSoft = Color(0xFFDCE2E5),
    selected = Color(0xFFCFEAF1), field = Color(0xFFF4F6F7), radioOn = Color(0xFFF0F8FA), ringOff = Color(0xFFA9B5BB),
    navBorder = Color(0xFFE3E8EA), strong = Color(0xFF12181C), onStrong = Color.White, badge = Color(0xFFB45309),
    okBg = Color(0xFFDCF3EA), okInk = Color(0xFF065F46), warnBg = Color(0xFFFEF3C7), warnInk = Color(0xFF92400E),
    dangerBg = Color(0xFFFDECEC), dangerInk = Color(0xFFB42318), success = Color(0xFF047857),
    shadow = Color(0xFF122830), scrim = Color(0x6B0A161A),
)

val DarkInventa = InventaColors(
    dark = true,
    bg = Color(0xFF0E1316), card = Color(0xFF182024), ink = Color(0xFFE7EDF0), ink2 = Color(0xFF9AA9B1), ink3 = Color(0xFFB9C5CB),
    accent = Color(0xFF0E7490), link = Color(0xFF67D3EA), tonal = Color(0xFF17343D), onTonal = Color(0xFFA9E4F2),
    chip = Color(0xFF243035), onChip = Color(0xFFC3CDD2), border = Color(0xFF3A4950), borderSoft = Color(0xFF2C383E),
    selected = Color(0xFF1D4C59), field = Color(0xFF1F282C), radioOn = Color(0xFF15323A), ringOff = Color(0xFF5B6A72),
    navBorder = Color(0xFF243035), strong = Color(0xFFE7EDF0), onStrong = Color(0xFF12181C), badge = Color(0xFFD97706),
    okBg = Color(0xFF12382B), okInk = Color(0xFF7EDCB3), warnBg = Color(0xFF3A2C0C), warnInk = Color(0xFFF7C96B),
    dangerBg = Color(0xFF3D1A17), dangerInk = Color(0xFFFF9B8F), success = Color(0xFF5FD39A),
    shadow = Color(0xFF000000), scrim = Color(0x99000000),
)

val LocalInventaColors = staticCompositionLocalOf { LightInventa }

/** Shortcut: `Ink.ink2`, `Ink.accent` … */
val Ink: InventaColors
    @Composable get() = LocalInventaColors.current

private fun inter(weight: Int) =
    Font(R.font.inter, FontWeight(weight), variationSettings = FontVariation.Settings(FontVariation.weight(weight)))

/** Inter, bundled as variable font (OFL, see android/licenses/Inter-OFL.txt); the weight axis is set per instance. */
val Inter = FontFamily(inter(400), inter(500), inter(600), inter(700), inter(800))

/** Text style with the prototype's size/weight; line height defaults to the font. */
fun ts(size: TextUnit, weight: FontWeight = FontWeight.W400, lineHeight: TextUnit = TextUnit.Unspecified, letterSpacing: TextUnit = TextUnit.Unspecified) =
    TextStyle(fontFamily = Inter, fontSize = size, fontWeight = weight, lineHeight = lineHeight, letterSpacing = letterSpacing)

private fun Typography.withInter(): Typography = copy(
    displayLarge = displayLarge.copy(fontFamily = Inter), displayMedium = displayMedium.copy(fontFamily = Inter),
    displaySmall = displaySmall.copy(fontFamily = Inter, fontWeight = FontWeight.W800),
    headlineLarge = headlineLarge.copy(fontFamily = Inter), headlineMedium = headlineMedium.copy(fontFamily = Inter, fontWeight = FontWeight.W700),
    headlineSmall = headlineSmall.copy(fontFamily = Inter, fontWeight = FontWeight.W700),
    titleLarge = titleLarge.copy(fontFamily = Inter, fontWeight = FontWeight.W700), titleMedium = titleMedium.copy(fontFamily = Inter, fontWeight = FontWeight.W600),
    titleSmall = titleSmall.copy(fontFamily = Inter, fontWeight = FontWeight.W600),
    bodyLarge = bodyLarge.copy(fontFamily = Inter), bodyMedium = bodyMedium.copy(fontFamily = Inter), bodySmall = bodySmall.copy(fontFamily = Inter),
    labelLarge = labelLarge.copy(fontFamily = Inter, fontWeight = FontWeight.W600), labelMedium = labelMedium.copy(fontFamily = Inter),
    labelSmall = labelSmall.copy(fontFamily = Inter),
)

private val AppTypography = Typography().withInter()

private fun scheme(c: InventaColors) = if (c.dark) darkColorScheme(
    primary = c.accent, onPrimary = Color.White, primaryContainer = c.tonal, onPrimaryContainer = c.onTonal,
    secondary = c.link, secondaryContainer = c.selected, onSecondaryContainer = c.onTonal,
    background = c.bg, onBackground = c.ink, surface = c.bg, onSurface = c.ink, onSurfaceVariant = c.ink2,
    surfaceVariant = c.chip, surfaceContainerLowest = c.card, surfaceContainerLow = c.card, surfaceContainer = c.card,
    surfaceContainerHigh = c.card, surfaceContainerHighest = c.field, outline = c.border, outlineVariant = c.borderSoft,
    error = c.dangerInk, inverseSurface = c.strong, inverseOnSurface = c.onStrong, inversePrimary = Color(0xFF67E8F9),
) else lightColorScheme(
    primary = c.accent, onPrimary = Color.White, primaryContainer = c.tonal, onPrimaryContainer = c.onTonal,
    secondary = c.link, secondaryContainer = c.selected, onSecondaryContainer = c.onTonal,
    background = c.bg, onBackground = c.ink, surface = c.bg, onSurface = c.ink, onSurfaceVariant = c.ink2,
    surfaceVariant = c.chip, surfaceContainerLowest = c.card, surfaceContainerLow = c.card, surfaceContainer = c.card,
    surfaceContainerHigh = c.card, surfaceContainerHighest = c.field, outline = c.border, outlineVariant = c.borderSoft,
    error = c.dangerInk, inverseSurface = c.strong, inverseOnSurface = c.onStrong, inversePrimary = Color(0xFF67E8F9),
)

@Composable
fun InventaTheme(content: @Composable () -> Unit) {
    val colors = if (isSystemInDarkTheme()) DarkInventa else LightInventa
    CompositionLocalProvider(LocalInventaColors provides colors) {
        MaterialTheme(colorScheme = scheme(colors), typography = AppTypography, content = content)
    }
}

// Common text styles (sizes 24 / 16 / 14 / 12 sp from the prototype).
object Type {
    val h1 = ts(24.sp, FontWeight.W700, letterSpacing = (-0.3).sp)
    val title = ts(24.sp, FontWeight.W700, lineHeight = 30.sp)
    val h2 = ts(16.sp, FontWeight.W700)
    val body = ts(16.sp)
    val bodySemi = ts(16.sp, FontWeight.W600)
    val small = ts(14.sp)
    val smallSemi = ts(14.sp, FontWeight.W600)
    val caption = ts(12.sp)
    val captionSemi = ts(12.sp, FontWeight.W600)
    val overline = ts(12.sp, FontWeight.W700, letterSpacing = 0.6.sp)
}
