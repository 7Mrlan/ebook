package com.eyue.reader.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.eyue.reader.data.AppSkin

internal val LocalAppEinkMode = staticCompositionLocalOf { false }
internal val LocalAppMotionEnabled = staticCompositionLocalOf { true }
internal val LocalAppSkin = staticCompositionLocalOf { AppSkin.BLUE }

private data class SkinPalette(
    val paper: Long, val surface: Long, val ink: Long, val muted: Long,
    val accent: Long, val onAccent: Long, val pale: Long, val line: Long,
    val accent2: Long
)

/**
 * 两套皮肤：蓝色（默认，纯纸面）与玻璃（柔光渐变底，玻璃面有颜色可透）。
 * 两套都保留同一套蓝色主色与排印，只换底色与玻璃的深度。
 */
private fun palette(dark: Boolean, skin: AppSkin): SkinPalette = when (skin) {
    AppSkin.BLUE -> if (dark)
        SkinPalette(0xFF111D31, 0xFF192A43, 0xFFF2F6FF, 0xFFB4C6E0,
            0xFFB2CBFF, 0xFF102343, 0xFF243C60, 0xFF344A6A, 0xFFA78BFA)
    else
        SkinPalette(0xFFF8FAFF, 0xFFFFFFFF, 0xFF1D2E4B, 0xFF6B7C99,
            0xFF3D64C5, 0xFFFFFFFF, 0xFFEDF3FF, 0xFFE4EBF7, 0xFF7FA9F0)
    // 玻璃皮肤：底色被柔光渐变盖住，paper 只作回退；表面留白给卡片，墨色压深保证可读。
    AppSkin.GLASS -> if (dark)
        SkinPalette(0xFF0C1222, 0xFF141C30, 0xFFEDF2FF, 0xFFA6B7D6,
            0xFFA9C7FF, 0xFF0B1A33, 0xFF1F2C4A, 0xFF2C3A57, 0xFFB9A5FF)
    else
        SkinPalette(0xFFEDF3FF, 0xFFFFFFFF, 0xFF182742, 0xFF5C6E8C,
            0xFF3D64C5, 0xFFFFFFFF, 0xFFE3EDFF, 0xFFDCE6F7, 0xFF8B7CF6)
}

internal fun appColors(dark: Boolean, eink: Boolean = false, skin: AppSkin = AppSkin.BLUE): ColorScheme {
    val p = palette(dark, skin)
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

internal val LightAppColors = appColors(dark = false)
internal val DarkAppColors = appColors(dark = true)
internal fun einkAppColors(dark: Boolean) = appColors(dark, eink = true)

/** 蓝色主题排印：书名上限 17，顶栏 15，正文 14，说明 12，辅助 11。 */
private val AppTypography = Typography(
    displayLarge = TextStyle(fontSize = 17.sp, lineHeight = 25.sp, fontWeight = FontWeight.SemiBold),
    displayMedium = TextStyle(fontSize = 17.sp, lineHeight = 25.sp, fontWeight = FontWeight.SemiBold),
    displaySmall = TextStyle(fontSize = 17.sp, lineHeight = 25.sp, fontWeight = FontWeight.SemiBold),
    headlineLarge = TextStyle(fontSize = 17.sp, lineHeight = 25.sp, fontWeight = FontWeight.SemiBold),
    headlineMedium = TextStyle(fontSize = 17.sp, lineHeight = 25.sp, fontWeight = FontWeight.SemiBold),
    headlineSmall = TextStyle(fontSize = 17.sp, lineHeight = 25.sp, fontWeight = FontWeight.SemiBold),
    titleLarge = TextStyle(fontSize = 17.sp, lineHeight = 25.sp, fontWeight = FontWeight.SemiBold),
    titleMedium = TextStyle(fontSize = 15.sp, lineHeight = 23.sp, fontWeight = FontWeight.Medium),
    titleSmall = TextStyle(fontSize = 14.sp, lineHeight = 21.sp, fontWeight = FontWeight.Medium),
    bodyLarge = TextStyle(fontSize = 14.sp, lineHeight = 22.sp),
    bodyMedium = TextStyle(fontSize = 14.sp, lineHeight = 22.sp),
    bodySmall = TextStyle(fontSize = 12.sp, lineHeight = 19.sp),
    labelLarge = TextStyle(fontSize = 14.sp, lineHeight = 21.sp, fontWeight = FontWeight.Medium),
    labelMedium = TextStyle(fontSize = 12.sp, lineHeight = 18.sp, fontWeight = FontWeight.Medium),
    labelSmall = TextStyle(fontSize = 11.sp, lineHeight = 17.sp)
)

@Composable internal fun EReadTheme(dark: Boolean, eink: Boolean, motion: Boolean,
    tintLight: Float = 1f, tintDark: Float = 1f, skin: AppSkin = AppSkin.BLUE,
    content: @Composable () -> Unit) {
    val colors = remember(dark, eink, skin) { appColors(dark, eink, skin) }
    val shapes = remember { Shapes(RoundedCornerShape(8.dp), RoundedCornerShape(10.dp),
        RoundedCornerShape(14.dp), RoundedCornerShape(18.dp), RoundedCornerShape(20.dp)) }
    CompositionLocalProvider(LocalAppMotionEnabled provides motion, LocalAppEinkMode provides eink,
        LocalAppSkin provides skin, LocalAppDarkTheme provides dark,
        LocalGlassTintLight provides tintLight, LocalGlassTintDark provides tintDark) {
        MaterialTheme(colorScheme = colors, typography = AppTypography, shapes = shapes, content = content)
    }
}

@Composable internal fun appShape(radius: Dp = 12.dp): Shape = RoundedCornerShape(radius)

/** 蓝色主题的单层卡面：纯色底 + 可选细边，不使用偏移墨影。 */
@Composable internal fun Modifier.appPanel(shape: Shape, fill: Color): Modifier =
    background(fill, shape).border(1.dp, MaterialTheme.colorScheme.outlineVariant, shape)

val Olive: Color @Composable get() = MaterialTheme.colorScheme.primary
val Ink: Color @Composable get() = MaterialTheme.colorScheme.onSurface
val Muted: Color @Composable get() = MaterialTheme.colorScheme.onSurfaceVariant
val Paper: Color @Composable get() = MaterialTheme.colorScheme.background
val Line: Color @Composable get() = MaterialTheme.colorScheme.outlineVariant
