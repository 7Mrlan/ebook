package com.eyue.reader.ui

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/**
 * 液态玻璃材质（参考 vibedesign.tips 第 010 期）。玻璃不是主题，也不是可调参数：
 * 只有一套配方，浮在纸面上的表面（导航条、顶栏按钮、卡片、搜索框、导入按钮）共用它。
 *
 * 纸面上没有壁纸可模糊，所以不做背景模糊与边缘折射。玻璃靠四层读出来：
 * 上亮下暗的半透着色、顶部内高光、跟随圆角的上缘光、细描边，外面再加一层真实软投影。
 * 深浅两套色值随主题做短过渡。
 */
internal val LocalAppDarkTheme = staticCompositionLocalOf { false }

internal data class GlassStyle(
    /** 着色层：顶部更亮、底部带一点冷色，避免整块平涂成浅蓝。 */
    val tintTop: Color,
    val tintBottom: Color,
    /** 按下时叠在玻璃上的更亮一层，替代灰色涟漪。 */
    val highlight: Color,
    /** 选中胶囊的边缘光。 */
    val highlightRim: Color,
    val rim: Color,
    val rimSoft: Color,
    val hairline: Color,
    val innerLight: Color,
    val shadowAmbient: Color,
    val shadowSpot: Color,
    val elevation: Dp,
)

private fun glassStyle(dark: Boolean, eink: Boolean): GlassStyle {
    // 墨水屏只认黑白灰：玻璃退化为同色系不透明底，投影关闭。
    if (eink) return if (dark) GlassStyle(
        tintTop = Color(0xFF202020), tintBottom = Color(0xFF202020),
        highlight = Color.White.copy(alpha = 0.16f),
        highlightRim = Color.White.copy(alpha = 0.35f), rim = Color.White.copy(alpha = 0.18f),
        rimSoft = Color.White.copy(alpha = 0.08f), hairline = Color.Black.copy(alpha = 0.5f),
        innerLight = Color.Transparent, shadowAmbient = Color.Transparent,
        shadowSpot = Color.Transparent, elevation = 0.dp
    ) else GlassStyle(
        tintTop = Color(0xFFF0F0F0), tintBottom = Color(0xFFF0F0F0),
        highlight = Color.Black.copy(alpha = 0.10f),
        highlightRim = Color.Black.copy(alpha = 0.25f), rim = Color.Black.copy(alpha = 0.14f),
        rimSoft = Color.Black.copy(alpha = 0.06f), hairline = Color.Black.copy(alpha = 0.35f),
        innerLight = Color.Transparent, shadowAmbient = Color.Transparent,
        shadowSpot = Color.Transparent, elevation = 0.dp
    )
    return if (dark) GlassStyle(
        tintTop = Color(0xFF1C2942).copy(alpha = 0.88f),
        tintBottom = Color(0xFF111B2D).copy(alpha = 0.76f),
        highlight = Color.White.copy(alpha = 0.12f),
        highlightRim = Color.White.copy(alpha = 0.22f),
        rim = Color.White.copy(alpha = 0.18f),
        rimSoft = Color.White.copy(alpha = 0.07f),
        hairline = Color.Black.copy(alpha = 0.32f),
        innerLight = Color.White.copy(alpha = 0.07f),
        shadowAmbient = Color.Black.copy(alpha = 0.28f),
        shadowSpot = Color.Black.copy(alpha = 0.42f),
        elevation = 9.dp
    ) else GlassStyle(
        // 浅色玻璃要"看得出是玻璃"：卡面比纸面明显冷一档（顶部更深、底部收浅），
        // 白色上缘光与投影才有对照。纸面 F7F9FD，卡面顶部压到 E4ECF8。
        tintTop = Color(0xFFE4ECF8).copy(alpha = 0.94f),
        tintBottom = Color(0xFFF4F8FD).copy(alpha = 0.70f),
        highlight = Color.White.copy(alpha = 0.82f),
        highlightRim = Color.White.copy(alpha = 1f),
        rim = Color.White.copy(alpha = 1f),
        rimSoft = Color.White.copy(alpha = 0.55f),
        hairline = Color(0xFF1B2B47).copy(alpha = 0.12f),
        innerLight = Color.White.copy(alpha = 0.42f),
        shadowAmbient = Color(0xFF26426E).copy(alpha = 0.14f),
        shadowSpot = Color(0xFF26426E).copy(alpha = 0.20f),
        elevation = 12.dp
    )
}

/** 当前主题下的玻璃样式。主题切换时玻璃是"换了背后的光"，不是整块硬切。 */
@Composable
internal fun rememberGlassStyle(): GlassStyle {
    val dark = LocalAppDarkTheme.current
    val eink = LocalAppEinkMode.current
    val target = glassStyle(dark, eink)
    val spec = tween<Color>(320, easing = MotionTokens.EaseOutExpo)
    val tintTop by animateColorAsState(target.tintTop, spec, label = "glass-tint-top")
    val tintBottom by animateColorAsState(target.tintBottom, spec, label = "glass-tint-bottom")
    val highlight by animateColorAsState(target.highlight, spec, label = "glass-highlight")
    val highlightRim by animateColorAsState(target.highlightRim, spec, label = "glass-highlight-rim")
    val rim by animateColorAsState(target.rim, spec, label = "glass-rim")
    val rimSoft by animateColorAsState(target.rimSoft, spec, label = "glass-rim-soft")
    val hairline by animateColorAsState(target.hairline, spec, label = "glass-hairline")
    val innerLight by animateColorAsState(target.innerLight, spec, label = "glass-inner")
    val shadowAmbient by animateColorAsState(target.shadowAmbient, spec, label = "glass-shadow-ambient")
    val shadowSpot by animateColorAsState(target.shadowSpot, spec, label = "glass-shadow-spot")
    return GlassStyle(tintTop, tintBottom, highlight, highlightRim, rim, rimSoft, hairline,
        innerLight, shadowAmbient, shadowSpot, target.elevation)
}

/**
 * 圆角玻璃面。fill 用于需要保留身份色的实心按钮（主操作蓝底）：给了 fill 就以它作为着色层，
 * 边缘光与内高光照常叠在上面，按钮因此有厚度而不是一块平涂色。
 *
 * 投影用 Modifier.shadow（RenderNode 的真实模糊），不再在手绘层里叠渐变色带：
 * 后者在浅色纸上是一条灰边，看起来像多画了一根线。
 */
@Composable
internal fun Modifier.liquidGlass(radius: Dp, fill: Color? = null): Modifier {
    val style = rememberGlassStyle()
    val radiusPx = with(LocalDensity.current) { radius.toPx() }
    val shape = RoundedCornerShape(radius)
    val shadowed = if (style.elevation > 0.dp) shadow(
        elevation = style.elevation,
        shape = shape,
        clip = false,
        ambientColor = style.shadowAmbient,
        spotColor = style.shadowSpot
    ) else this
    return shadowed.drawBehind { drawGlassSurface(style, radiusPx, fill) }
}

/** 按下反馈：只加亮玻璃本身，不画灰色涟漪。 */
@Composable
internal fun Modifier.glassPress(
    shapeRadius: Dp,
    interaction: MutableInteractionSource,
    scaleTo: Float = 1f,
): Modifier {
    val pressed by interaction.collectIsPressedAsState()
    val style = rememberGlassStyle()
    val radiusPx = with(LocalDensity.current) { shapeRadius.toPx() }
    val strength by animateFloatAsState(if (pressed) 1f else 0f, tween(120), label = "glass-press")
    val scale by animateFloatAsState(if (pressed) scaleTo else 1f, motionSpring, label = "glass-press-scale")
    return drawBehind {
        if (strength > 0.01f) drawRoundRect(
            color = style.highlight.copy(alpha = style.highlight.alpha * 0.55f * strength),
            cornerRadius = CornerRadius(radiusPx, radiusPx)
        )
    }.graphicsLayer { scaleX = scale; scaleY = scale }
}

/** 画一块圆角玻璃：着色 → 左上内高光 → 上缘光 → 发丝边。 */
internal fun DrawScope.drawGlassSurface(style: GlassStyle, radiusPx: Float, fill: Color? = null) {
    val corner = CornerRadius(radiusPx, radiusPx)
    val fillBrush = if (fill != null) Brush.linearGradient(
        colors = listOf(fill.copy(alpha = 0.96f), fill),
        start = Offset.Zero, end = Offset(size.width, size.height)
    ) else Brush.verticalGradient(
        colors = listOf(style.tintTop, style.tintBottom),
        startY = 0f, endY = size.height
    )
    drawRoundRect(brush = fillBrush, cornerRadius = corner)
    if (style.innerLight.alpha > 0f) drawRoundRect(
        brush = Brush.radialGradient(
            colors = listOf(style.innerLight, Color.Transparent),
            center = Offset(size.width * 0.22f, 0f),
            radius = size.maxDimension * 0.95f
        ),
        cornerRadius = corner
    )
    // 先画外圈发丝边，再往内收 1dp 画白色上缘光，两道线不会互相盖掉。
    val hair = 0.5.dp.toPx()
    drawRoundRect(
        color = style.hairline,
        topLeft = Offset(hair, hair),
        size = Size((size.width - hair * 2f).coerceAtLeast(0f), (size.height - hair * 2f).coerceAtLeast(0f)),
        cornerRadius = CornerRadius((radiusPx - hair).coerceAtLeast(0f)),
        style = Stroke(hair)
    )
    val rimInset = 1.25.dp.toPx()
    drawRoundRect(
        brush = Brush.linearGradient(
            colors = listOf(style.rim, style.rimSoft),
            start = Offset.Zero,
            end = Offset(size.width, size.height)
        ),
        topLeft = Offset(rimInset, rimInset),
        size = Size((size.width - rimInset * 2f).coerceAtLeast(0f), (size.height - rimInset * 2f).coerceAtLeast(0f)),
        cornerRadius = CornerRadius((radiusPx - rimInset).coerceAtLeast(0f)),
        style = Stroke(1.dp.toPx())
    )
}

/**
 * 底部导航整条玻璃：只露上边两道圆角。所有笔画都沿同一条圆角路径走，
 * 不再横跨整屏拉一条直线——那条线会在圆角之外悬空，看起来像一根莫名其妙的细线。
 */
internal fun DrawScope.drawGlassBar(style: GlassStyle, barTint: Color, radiusPx: Float) {
    val bodyPath = Path().apply {
        addRoundRect(RoundRect(
            rect = Rect(0f, 0f, size.width, size.height + radiusPx),
            topLeft = CornerRadius(radiusPx, radiusPx),
            topRight = CornerRadius(radiusPx, radiusPx),
            bottomRight = CornerRadius.Zero,
            bottomLeft = CornerRadius.Zero
        ))
    }
    drawPath(bodyPath, barTint)
    if (style.tintTop.alpha > 0f) drawPath(bodyPath, Brush.verticalGradient(
        colors = listOf(style.tintTop, style.tintBottom),
        startY = 0f, endY = size.height
    ))
    drawPath(bodyPath, Brush.radialGradient(
        colors = listOf(style.innerLight, Color.Transparent),
        center = Offset(size.width * 0.5f, 0f),
        radius = size.maxDimension * 0.62f
    ))
    // 只留一道上缘光，沿圆角走；不再叠第二条整宽细线，避免看起来像多画了一根线。
    drawPath(
        path = bodyPath,
        brush = Brush.linearGradient(
            colors = listOf(style.rim, style.rimSoft),
            start = Offset.Zero,
            end = Offset(size.width, radiusPx * 2f)
        ),
        style = Stroke(1.dp.toPx())
    )
}

/** 选中胶囊：一块独立的小玻璃，着色用主题的浅主色，边缘带自己的高光。 */
internal fun DrawScope.drawGlassPill(style: GlassStyle, fill: Color, left: Float, right: Float,
    top: Float, bottom: Float, radiusPx: Float) {
    val corner = CornerRadius(radiusPx, radiusPx)
    val w = (right - left).coerceAtLeast(0f)
    val h = (bottom - top).coerceAtLeast(0f)
    drawRoundRect(fill, topLeft = Offset(left, top), size = Size(w, h), cornerRadius = corner)
    drawRoundRect(
        brush = Brush.radialGradient(
            colors = listOf(style.highlightRim.copy(alpha = style.highlightRim.alpha * 0.55f), Color.Transparent),
            center = Offset(left + w * 0.25f, top),
            radius = maxOf(w, h) * 0.85f
        ),
        topLeft = Offset(left, top), size = Size(w, h), cornerRadius = corner
    )
    val inset = 0.75.dp.toPx()
    drawRoundRect(
        color = style.highlightRim,
        topLeft = Offset(left + inset, top + inset),
        size = Size((w - inset * 2f).coerceAtLeast(0f), (h - inset * 2f).coerceAtLeast(0f)),
        cornerRadius = CornerRadius((radiusPx - inset).coerceAtLeast(0f)),
        style = Stroke(1.dp.toPx())
    )
}
