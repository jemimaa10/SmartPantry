package com.example.mts.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** Brand colors, with a darker-surface variant of each for dark mode. */
@Immutable
data class Palette(
    val cream: Color,
    val creamDeep: Color,
    val leaf: Color,
    val leafDark: Color,
    val leafSoft: Color,
    val carrot: Color,
    val carrotSoft: Color,
    val ink: Color,
    val inkSoft: Color,
    val tomato: Color,
    val tomatoSoft: Color,
    val honey: Color,
    val honeySoft: Color,
    val surface: Color,
    val outline: Color,
    val outlineVariant: Color,
    val onCarrotSoft: Color,
)

private val LightPalette = Palette(
    cream = Color(0xFFFBF6EE),
    creamDeep = Color(0xFFF3EADB),
    leaf = Color(0xFF2F7D4F),
    leafDark = Color(0xFF1F5A38),
    leafSoft = Color(0xFFDDEEDF),
    carrot = Color(0xFFE8792F),
    carrotSoft = Color(0xFFFCE6D4),
    ink = Color(0xFF26231E),
    inkSoft = Color(0xFF6F685D),
    tomato = Color(0xFFC93C2C),
    tomatoSoft = Color(0xFFF9DFDA),
    honey = Color(0xFFB9820F),
    honeySoft = Color(0xFFFBEFCB),
    surface = Color.White,
    outline = Color(0xFFD9CFBF),
    outlineVariant = Color(0xFFE9E0D2),
    onCarrotSoft = Color(0xFF7A3A0E),
)

// Accents stay saturated enough to carry white text; "soft" fills become dark tints.
private val DarkPalette = Palette(
    cream = Color(0xFF161512),
    creamDeep = Color(0xFF2A2722),
    leaf = Color(0xFF3B8C5C),
    leafDark = Color(0xFFA9D8B8),
    leafSoft = Color(0xFF1F3A2A),
    carrot = Color(0xFFEE8A45),
    carrotSoft = Color(0xFF45291A),
    ink = Color(0xFFEDE7DC),
    inkSoft = Color(0xFFB3AA9C),
    tomato = Color(0xFFEC7262),
    tomatoSoft = Color(0xFF4A2420),
    honey = Color(0xFFE0B04A),
    honeySoft = Color(0xFF3D3117),
    surface = Color(0xFF211F1B),
    outline = Color(0xFF4A453D),
    outlineVariant = Color(0xFF35312B),
    onCarrotSoft = Color(0xFFFFC9A3),
)

private val LocalPalette = staticCompositionLocalOf { LightPalette }

val Cream: Color @Composable @ReadOnlyComposable get() = LocalPalette.current.cream
val CreamDeep: Color @Composable @ReadOnlyComposable get() = LocalPalette.current.creamDeep
val Leaf: Color @Composable @ReadOnlyComposable get() = LocalPalette.current.leaf
val LeafDark: Color @Composable @ReadOnlyComposable get() = LocalPalette.current.leafDark
val LeafSoft: Color @Composable @ReadOnlyComposable get() = LocalPalette.current.leafSoft
val Carrot: Color @Composable @ReadOnlyComposable get() = LocalPalette.current.carrot
val CarrotSoft: Color @Composable @ReadOnlyComposable get() = LocalPalette.current.carrotSoft
val Ink: Color @Composable @ReadOnlyComposable get() = LocalPalette.current.ink
val InkSoft: Color @Composable @ReadOnlyComposable get() = LocalPalette.current.inkSoft
val Tomato: Color @Composable @ReadOnlyComposable get() = LocalPalette.current.tomato
val TomatoSoft: Color @Composable @ReadOnlyComposable get() = LocalPalette.current.tomatoSoft
val Honey: Color @Composable @ReadOnlyComposable get() = LocalPalette.current.honey
val HoneySoft: Color @Composable @ReadOnlyComposable get() = LocalPalette.current.honeySoft

private fun schemeFor(p: Palette, dark: Boolean) = (if (dark) darkColorScheme() else lightColorScheme()).copy(
    primary = p.leaf,
    onPrimary = Color.White,
    primaryContainer = p.leafSoft,
    onPrimaryContainer = p.leafDark,
    secondary = p.carrot,
    onSecondary = Color.White,
    secondaryContainer = p.carrotSoft,
    onSecondaryContainer = p.onCarrotSoft,
    tertiary = p.honey,
    background = p.cream,
    onBackground = p.ink,
    surface = p.surface,
    onSurface = p.ink,
    surfaceVariant = p.creamDeep,
    onSurfaceVariant = p.inkSoft,
    surfaceContainer = p.surface,
    surfaceContainerLow = p.surface,
    surfaceContainerHigh = p.surface,
    surfaceContainerHighest = p.creamDeep,
    outline = p.outline,
    outlineVariant = p.outlineVariant,
    error = p.tomato,
)

private val LightScheme = schemeFor(LightPalette, dark = false)
private val DarkScheme = schemeFor(DarkPalette, dark = true)

private val Display = FontFamily.Serif

private val AppTypography = Typography(
    displaySmall = TextStyle(fontFamily = Display, fontWeight = FontWeight.Bold, fontSize = 32.sp, lineHeight = 38.sp),
    headlineMedium = TextStyle(fontFamily = Display, fontWeight = FontWeight.Bold, fontSize = 26.sp, lineHeight = 32.sp),
    headlineSmall = TextStyle(fontFamily = Display, fontWeight = FontWeight.Bold, fontSize = 22.sp, lineHeight = 28.sp),
    titleLarge = TextStyle(fontFamily = Display, fontWeight = FontWeight.SemiBold, fontSize = 20.sp, lineHeight = 26.sp),
    titleMedium = TextStyle(fontWeight = FontWeight.SemiBold, fontSize = 16.sp, lineHeight = 22.sp),
    titleSmall = TextStyle(fontWeight = FontWeight.SemiBold, fontSize = 14.sp, lineHeight = 20.sp),
    bodyLarge = TextStyle(fontSize = 16.sp, lineHeight = 24.sp),
    bodyMedium = TextStyle(fontSize = 14.sp, lineHeight = 20.sp),
    labelLarge = TextStyle(fontWeight = FontWeight.SemiBold, fontSize = 14.sp, lineHeight = 20.sp),
    labelMedium = TextStyle(fontWeight = FontWeight.Medium, fontSize = 12.sp, lineHeight = 16.sp),
)

private val AppShapes = Shapes(
    small = RoundedCornerShape(10.dp),
    medium = RoundedCornerShape(16.dp),
    large = RoundedCornerShape(22.dp),
    extraLarge = RoundedCornerShape(28.dp),
)

@Composable
fun SmartPantryTheme(dark: Boolean = isSystemInDarkTheme(), content: @Composable () -> Unit) {
    CompositionLocalProvider(LocalPalette provides if (dark) DarkPalette else LightPalette) {
        MaterialTheme(
            colorScheme = if (dark) DarkScheme else LightScheme,
            typography = AppTypography,
            shapes = AppShapes,
            content = content,
        )
    }
}
