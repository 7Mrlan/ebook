package com.eyue.reader.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.shape.CutCornerShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.drawOutline
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.eyue.reader.data.AppSkin

internal val LocalAppSkin = staticCompositionLocalOf { AppSkin.EDITORIAL }
internal val LocalAppEinkMode = staticCompositionLocalOf { false }
internal val LocalAppMotionEnabled = staticCompositionLocalOf { true }

private data class SkinPalette(
    val paper: Long, val surface: Long, val ink: Long, val muted: Long,
    val accent: Long, val onAccent: Long, val pale: Long, val line: Long,
    val accent2: Long
)

private fun palette(skin: AppSkin, dark: Boolean): SkinPalette = when (skin) {
    AppSkin.EDITORIAL -> if (dark) SkinPalette(0xFF121C18, 0xFF1B2922, 0xFFEEF6F0, 0xFFA1B5A8,
        0xFF9BD9B9, 0xFF12291D, 0xFF243F30, 0xFF354C3F, 0xFFB9D5C5)
    else SkinPalette(0xFFF8FAF9, 0xFFFFFFFF, 0xFF17241F, 0xFF637368,
        0xFF22684F, 0xFFFFFFFF, 0xFFE4F0E9, 0xFFDDE6DF, 0xFF416B58)
    AppSkin.TOON -> if (dark) SkinPalette(0xFF252138, 0xFF332D48, 0xFFF9F1FF, 0xFFBFB0D3,
        0xFFB6E2BE, 0xFF252C27, 0xFF42364F, 0xFF5E5277, 0xFFDDBA78)
    else SkinPalette(0xFFF7F3FF, 0xFFFFFDFB, 0xFF302945, 0xFF726580,
        0xFF3D7059, 0xFFFFFDFB, 0xFFE8DFFA, 0xFFDDD4EF, 0xFF836433)
    AppSkin.PIXEL -> if (dark) SkinPalette(0xFF151C2B, 0xFF202C40, 0xFFEEF4FF, 0xFF9BACC8,
        0xFFB3A6FF, 0xFF201D39, 0xFF393354, 0xFF41516E, 0xFFB7E6C3)
    else SkinPalette(0xFFEEF2F9, 0xFFFBFDFF, 0xFF25334B, 0xFF5E6E88,
        0xFF6250D5, 0xFFFFFFFF, 0xFFE5E0FA, 0xFFCFD8E9, 0xFF346849)
}

internal fun appColors(skin: AppSkin, dark: Boolean, eink: Boolean = false): ColorScheme {
    val p = palette(skin, dark)
    val base = (if (dark) darkColorScheme() else lightColorScheme()).copy(
        primary = Color(p.accent), onPrimary = Color(p.onAccent),
        primaryContainer = Color(p.pale), onPrimaryContainer = Color(p.ink),
        secondary = Color(p.accent), onSecondary = Color(p.onAccent),
        secondaryContainer = Color(p.pale), onSecondaryContainer = Color(p.ink),
        tertiary = Color(p.accent2), onTertiary = Color(p.onAccent),
        tertiaryContainer = Color(p.pale), onTertiaryContainer = Color(p.ink),
        background = Color(p.paper), onBackground = Color(p.ink),
        surface = Color(p.surface), onSurface = Color(p.ink),
        surfaceVariant = Color(p.pale), onSurfaceVariant = Color(p.muted),
        surfaceContainerLowest = Color(p.surface), surfaceContainerLow = Color(p.paper),
        surfaceContainer = Color(p.paper), surfaceContainerHigh = Color(p.pale),
        surfaceContainerHighest = Color(p.line), outline = Color(p.muted), outlineVariant = Color(p.line),
        inverseSurface = Color(p.ink), inverseOnSurface = Color(p.paper), inversePrimary = Color(p.accent),
        surfaceBright = Color(p.surface), surfaceDim = Color(p.paper),
        surfaceTint = Color.Transparent,
        error = if (dark) Color(0xFFF4B5AB) else Color(0xFFA33F38)
    )
    if (!eink) return base
    val paper = if (dark) Color.Black else Color.White
    val text = if (dark) Color.White else Color.Black
    val muted = if (dark) Color(0xFFD0D0D0) else Color(0xFF303030)
    val panel = if (dark) Color(0xFF202020) else Color(0xFFF0F0F0)
    return base.copy(primary = text, onPrimary = paper, primaryContainer = panel, onPrimaryContainer = text,
        secondary = text, onSecondary = paper, secondaryContainer = panel, onSecondaryContainer = text,
        tertiary = text, onTertiary = paper, tertiaryContainer = panel, onTertiaryContainer = text,
        background = paper, onBackground = text, surface = paper, onSurface = text,
        surfaceVariant = panel, onSurfaceVariant = muted,
        surfaceContainerLowest = paper, surfaceContainerLow = paper, surfaceContainer = panel,
        surfaceContainerHigh = panel, surfaceContainerHighest = panel, surfaceBright = paper, surfaceDim = paper,
        inverseSurface = text, inverseOnSurface = paper, inversePrimary = paper,
        outline = text, outlineVariant = muted, error = text, onError = paper,
        errorContainer = panel, onErrorContainer = text)
}

internal val LightAppColors = appColors(AppSkin.EDITORIAL, dark = false)
internal val DarkAppColors = appColors(AppSkin.EDITORIAL, dark = true)
internal fun einkAppColors(dark: Boolean) = appColors(AppSkin.EDITORIAL, dark, eink = true)

private val AppTypography = Typography(
    displayLarge = TextStyle(fontSize = 20.sp, lineHeight = 29.sp, fontWeight = FontWeight.Medium),
    displayMedium = TextStyle(fontSize = 20.sp, lineHeight = 29.sp, fontWeight = FontWeight.Medium),
    displaySmall = TextStyle(fontSize = 20.sp, lineHeight = 28.sp, fontWeight = FontWeight.Medium),
    headlineLarge = TextStyle(fontSize = 20.sp, lineHeight = 29.sp, fontWeight = FontWeight.Medium),
    headlineMedium = TextStyle(fontSize = 18.sp, lineHeight = 27.sp, fontWeight = FontWeight.Medium),
    headlineSmall = TextStyle(fontSize = 18.sp, lineHeight = 27.sp, fontWeight = FontWeight.Medium),
    titleLarge = TextStyle(fontSize = 18.sp, lineHeight = 27.sp, fontWeight = FontWeight.Medium),
    titleMedium = TextStyle(fontSize = 16.sp, lineHeight = 24.sp, fontWeight = FontWeight.Medium),
    titleSmall = TextStyle(fontSize = 14.sp, lineHeight = 21.sp, fontWeight = FontWeight.Medium),
    bodyLarge = TextStyle(fontSize = 15.sp, lineHeight = 24.sp),
    bodyMedium = TextStyle(fontSize = 14.sp, lineHeight = 22.sp),
    bodySmall = TextStyle(fontSize = 12.sp, lineHeight = 19.sp),
    labelLarge = TextStyle(fontSize = 13.sp, lineHeight = 20.sp, fontWeight = FontWeight.Medium),
    labelMedium = TextStyle(fontSize = 12.sp, lineHeight = 18.sp, fontWeight = FontWeight.Medium),
    labelSmall = TextStyle(fontSize = 11.sp, lineHeight = 17.sp)
)

@Composable internal fun EReadTheme(skin: AppSkin, dark: Boolean, eink: Boolean, motion: Boolean,
    content: @Composable () -> Unit) {
    val effectiveSkin = if (eink) AppSkin.EDITORIAL else skin
    val colors = remember(skin, dark, eink) { appColors(skin, dark, eink) }
    val shapes = remember(effectiveSkin) { when (effectiveSkin) {
        AppSkin.EDITORIAL -> Shapes(RoundedCornerShape(5.dp), RoundedCornerShape(8.dp), RoundedCornerShape(12.dp), RoundedCornerShape(16.dp), RoundedCornerShape(20.dp))
        AppSkin.TOON -> Shapes(RoundedCornerShape(8.dp, 12.dp, 9.dp, 11.dp), RoundedCornerShape(10.dp, 15.dp, 12.dp, 11.dp),
            RoundedCornerShape(14.dp, 18.dp, 13.dp, 16.dp), RoundedCornerShape(18.dp, 23.dp, 17.dp, 20.dp), RoundedCornerShape(22.dp, 25.dp, 19.dp, 21.dp))
        AppSkin.PIXEL -> Shapes(CutCornerShape(2.dp), CutCornerShape(3.dp), CutCornerShape(4.dp), CutCornerShape(5.dp), CutCornerShape(6.dp))
    }
    }
    CompositionLocalProvider(LocalAppSkin provides effectiveSkin, LocalAppMotionEnabled provides motion, LocalAppEinkMode provides eink) {
        MaterialTheme(colorScheme = colors, typography = AppTypography, shapes = shapes, content = content)
    }
}

@Composable internal fun appShape(radius: Dp = 12.dp): Shape = when (LocalAppSkin.current) {
    AppSkin.EDITORIAL -> RoundedCornerShape(radius)
    AppSkin.TOON -> RoundedCornerShape(radius, radius + 4.dp, radius - minOf(radius, 2.dp), radius + 2.dp)
    AppSkin.PIXEL -> CutCornerShape(minOf(radius, 4.dp))
}

/** Cache the outline by size; offset ink is geometry, never a blur/filter or bitmap. */
@Composable internal fun Modifier.appPanel(shape: Shape, fill: Color): Modifier {
    val skin = LocalAppSkin.current
    val ink = MaterialTheme.colorScheme.onSurface
    val offset = if (skin == AppSkin.EDITORIAL) 0.dp else 3.dp
    val shadowed = if (offset == 0.dp) this else drawWithCache {
        val outline = shape.createOutline(size, layoutDirection, this)
        onDrawBehind { translate(offset.toPx(), offset.toPx()) { drawOutline(outline, ink) } }
    }
    return shadowed.background(fill, shape).then(if (skin == AppSkin.EDITORIAL) Modifier else Modifier.border(1.dp, ink, shape))
}

val Olive: Color @Composable get() = MaterialTheme.colorScheme.primary
val Ink: Color @Composable get() = MaterialTheme.colorScheme.onSurface
val Muted: Color @Composable get() = MaterialTheme.colorScheme.onSurfaceVariant
val Paper: Color @Composable get() = MaterialTheme.colorScheme.background
val Line: Color @Composable get() = MaterialTheme.colorScheme.outlineVariant
