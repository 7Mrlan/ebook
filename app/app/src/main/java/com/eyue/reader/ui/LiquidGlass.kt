package com.eyue.reader.ui

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.eyue.reader.data.AppSkin

/**
 * 液态玻璃材质（参考 vibedesign.tips 第 010 期：投影 / 模糊提亮 / 边缘折射 / 着色 / 边缘光 / 文字着色）。
 *
 * 本应用只有一层纯色纸面，没有壁纸或视频，所以按原文自己的边界（"盖在纯色底上只会像发灰的
 * 半透明色块"）不做背景模糊与边缘折射——背后没有可折射的内容，模糊只会白白多一层离屏合成。
 * 保留能在纸面上读作玻璃的四层：半透明着色、左上内高光、上亮下弱的边缘光、细描边，外加软投影。
 *
 * 深浅两套色值分开，随主题切换做短过渡，不跟着整窗快照硬切。
 */
internal val LocalAppDarkTheme = staticCompositionLocalOf { false }

/** 玻璃着色强度：0 只剩描边与投影，1 为设计值，1.5 为最浓。浅色与深色各存一份。 */
internal val LocalGlassTintLight = staticCompositionLocalOf { 1f }
internal val LocalGlassTintDark = staticCompositionLocalOf { 1f }

internal data class GlassStyle(
    /** 玻璃自身的着色层。 */
    val tint: Color,
    /** 选中/按下时叠在玻璃上的更亮一层，替代系统涟漪的灰色遮罩。 */
    val highlight: Color,
    val highlightRim: Color,
    val rim: Color,
    val rimSoft: Color,
    val hairline: Color,
    val innerLight: Color,
    val shadow: Color,
)

private fun glassStyle(dark: Boolean, tintScale: Float, eink: Boolean, skin: AppSkin): GlassStyle {
    // 墨水屏只认黑白灰，玻璃退化为同色系不透明底（原文的无障碍回退思路）。
    if (eink) return if (dark) GlassStyle(
        tint = Color(0xFF202020), highlight = Color.White.copy(alpha = 0.16f),
        highlightRim = Color.White.copy(alpha = 0.35f), rim = Color.White.copy(alpha = 0.18f),
        rimSoft = Color.White.copy(alpha = 0.08f), hairline = Color.Black.copy(alpha = 0.5f),
        innerLight = Color.Transparent, shadow = Color.Transparent
    ) else GlassStyle(
        tint = Color(0xFFF0F0F0), highlight = Color.Black.copy(alpha = 0.10f),
        highlightRim = Color.Black.copy(alpha = 0.25f), rim = Color.Black.copy(alpha = 0.14f),
        rimSoft = Color.Black.copy(alpha = 0.06f), hairline = Color.Black.copy(alpha = 0.35f),
        innerLight = Color.Transparent, shadow = Color.Transparent
    )
    val scale = tintScale.coerceIn(0f, 1.5f)
    if (skin == AppSkin.GLASS) {
        // 玻璃皮肤按原文的起步参数：浅色白 6–22%，深色 rgb(20 20 24) 16–38%。
        // 浓度低，背后的柔光渐变才透得出来；边缘光相应加强，厚度靠这一圈高光交代。
        return if (dark) GlassStyle(
            tint = Color(0xFF141418).copy(alpha = 0.24f * scale),
            highlight = Color.White.copy(alpha = 0.12f),
            highlightRim = Color.White.copy(alpha = 0.20f),
            rim = Color.White.copy(alpha = 0.22f),
            rimSoft = Color.White.copy(alpha = 0.08f),
            hairline = Color.Black.copy(alpha = 0.26f),
            innerLight = Color.White.copy(alpha = 0.05f),
            shadow = Color.Black.copy(alpha = 0.36f)
        ) else GlassStyle(
            tint = Color.White.copy(alpha = 0.16f * scale),
            highlight = Color.White.copy(alpha = 0.76f),
            highlightRim = Color.White.copy(alpha = 0.92f),
            rim = Color.White.copy(alpha = 0.95f),
            rimSoft = Color.White.copy(alpha = 0.52f),
            hairline = Color.Black.copy(alpha = 0.05f),
            innerLight = Color.White.copy(alpha = 0.34f),
            shadow = Color.Black.copy(alpha = 0.08f)
        )
    }
    return if (dark) GlassStyle(
        tint = Color(0xFF141418).copy(alpha = 0.72f * scale),
        highlight = Color.White.copy(alpha = 0.14f),
        highlightRim = Color.White.copy(alpha = 0.22f),
        rim = Color.White.copy(alpha = 0.26f),
        rimSoft = Color.White.copy(alpha = 0.09f),
        hairline = Color.Black.copy(alpha = 0.34f),
        innerLight = Color.White.copy(alpha = 0.07f),
        shadow = Color.Black.copy(alpha = 0.40f)
    ) else GlassStyle(
        // 浅色玻璃的着色不是纯白：纯白叠在纸面上等于没有着色，设置里的浓淡滑块也就失效了。
        // 取一层极淡的冷蓝，既读作玻璃，也随 scale 明显变浓变淡。
        tint = Color(0xFFE8EFFF).copy(alpha = 0.78f * scale),
        highlight = Color.White.copy(alpha = 0.76f),
        highlightRim = Color.White.copy(alpha = 0.92f),
        rim = Color.White.copy(alpha = 0.95f),
        rimSoft = Color.White.copy(alpha = 0.48f),
        hairline = Color.Black.copy(alpha = 0.06f),
        innerLight = Color.White.copy(alpha = 0.40f),
        shadow = Color.Black.copy(alpha = 0.10f)
    )
}

/**
 * 当前主题下的玻璃样式。着色、边缘光与投影随深浅主题做 ~320ms 过渡，
 * 主题切换时玻璃是"换了背后的光"，不是整块硬切。
 */
@Composable
internal fun rememberGlassStyle(): GlassStyle {
    val dark = LocalAppDarkTheme.current
    val eink = LocalAppEinkMode.current
    val skin = LocalAppSkin.current
    val scale = if (dark) LocalGlassTintDark.current else LocalGlassTintLight.current
    val target = glassStyle(dark, scale, eink, skin)
    val spec = tween<Color>(320, easing = MotionTokens.EaseOutExpo)
    val tint by animateColorAsState(target.tint, spec, label = "glass-tint")
    val highlight by animateColorAsState(target.highlight, spec, label = "glass-highlight")
    val highlightRim by animateColorAsState(target.highlightRim, spec, label = "glass-highlight-rim")
    val rim by animateColorAsState(target.rim, spec, label = "glass-rim")
    val rimSoft by animateColorAsState(target.rimSoft, spec, label = "glass-rim-soft")
    val hairline by animateColorAsState(target.hairline, spec, label = "glass-hairline")
    val innerLight by animateColorAsState(target.innerLight, spec, label = "glass-inner")
    val shadow by animateColorAsState(target.shadow, spec, label = "glass-shadow")
    return GlassStyle(tint, highlight, highlightRim, rim, rimSoft, hairline, innerLight, shadow)
}

/**
 * 玻璃皮肤的底：一层静态柔光渐变。
 *
 * 纯色纸面上玻璃只能读成灰块，原文自己写了这个边界。这里铺五团色斑——
 * 天蓝在左上、薰衣草在右上、薄荷在左下、一点暖橙在右下——色相都压在蓝紫一系，
 * 让玻璃的着色与边缘光有颜色可透，又不会和蓝色主色打架。
 *
 * 它必须是静态的：随滚动/手势每帧重绘多层径向渐变会吃掉主线程，玻璃效果不值这个价。
 */
@Composable
internal fun GlassBackdrop(dark: Boolean, modifier: Modifier = Modifier) {
    val base = if (dark) Color(0xFF0B1220) else Color(0xFFEAF2FF)
    val sky = if (dark) Color(0xFF16305C) else Color(0xFFB4D3FF)
    val lilac = if (dark) Color(0xFF2A1F4E) else Color(0xFFD6C9FF)
    val mint = if (dark) Color(0xFF0F3A36) else Color(0xFFC2EFE3)
    val warm = if (dark) Color(0xFF3A2334) else Color(0xFFFFE3CE)
    Canvas(modifier.fillMaxSize()) {
        drawRect(base)
        drawRect(Brush.radialGradient(listOf(sky.copy(alpha = if (dark) .85f else .9f), Color.Transparent),
            center = Offset(size.width * .12f, size.height * .06f), radius = size.maxDimension * .78f))
        drawRect(Brush.radialGradient(listOf(lilac.copy(alpha = if (dark) .7f else .8f), Color.Transparent),
            center = Offset(size.width * .92f, size.height * .22f), radius = size.maxDimension * .62f))
        drawRect(Brush.radialGradient(listOf(mint.copy(alpha = if (dark) .6f else .7f), Color.Transparent),
            center = Offset(size.width * .08f, size.height * .92f), radius = size.maxDimension * .62f))
        drawRect(Brush.radialGradient(listOf(warm.copy(alpha = if (dark) .45f else .55f), Color.Transparent),
            center = Offset(size.width * .88f, size.height * .84f), radius = size.maxDimension * .5f))
        // 顶部薄光：给状态栏一带一点亮度差，避免整屏一个色阶。
        drawRect(Brush.verticalGradient(listOf(Color.White.copy(alpha = if (dark) .04f else .22f), Color.Transparent),
            startY = 0f, endY = size.height * .32f))
    }
}

/**
 * 圆角玻璃面。fill 用于需要保留身份色的实心按钮（主操作蓝底）：给了 fill 就以它作为着色层，
 * 边缘光与内高光照常叠在上面，按钮因此有厚度而不是一块平涂色。
 */
@Composable
internal fun Modifier.liquidGlass(radius: Dp, fill: Color? = null): Modifier {
    val style = rememberGlassStyle()
    val radiusPx = with(LocalDensity.current) { radius.toPx() }
    return drawBehind { drawGlassSurface(if (fill != null) style.copy(tint = fill) else style, radiusPx) }
}

/**
 * 按下反馈：只加亮玻璃本身，不画灰色涟漪（原文：高亮是更亮的一层玻璃，不是灰色水洗）。
 * 调用方需把 interaction 同时交给 clickable/selectable，并关掉默认 indication。
 */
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

/** 画一块圆角玻璃：外投影 → 着色 → 左上内高光 → 边缘光 → 细描边。 */
internal fun DrawScope.drawGlassSurface(style: GlassStyle, radiusPx: Float) {
    val corner = CornerRadius(radiusPx, radiusPx)
    // 投影：drawBehind 里没有模糊，直接偏移一块实心圆角矩形会读成一道硬灰边，
    // 所以改成卡片底缘下方一条渐隐的竖向色带，边缘两侧再收窄一点，近似软投影。
    if (style.shadow.alpha > 0f) {
        val drop = 6.dp.toPx()
        drawRect(
            brush = Brush.verticalGradient(
                colors = listOf(style.shadow, Color.Transparent),
                startY = size.height - radiusPx * 0.2f,
                endY = size.height + drop
            ),
            topLeft = Offset(radiusPx * 0.5f, size.height - radiusPx * 0.2f),
            size = Size((size.width - radiusPx).coerceAtLeast(0f), drop + radiusPx * 0.2f)
        )
    }
    drawRoundRect(style.tint, cornerRadius = corner)
    if (style.innerLight.alpha > 0f) drawRoundRect(
        brush = Brush.radialGradient(
            colors = listOf(style.innerLight, Color.Transparent),
            center = Offset(size.width * 0.22f, 0f),
            radius = size.maxDimension * 0.9f
        ),
        cornerRadius = corner
    )
    val inset = 0.75.dp.toPx()
    drawRoundRect(
        brush = Brush.linearGradient(
            colors = listOf(style.rim, style.rimSoft),
            start = Offset.Zero,
            end = Offset(size.width, size.height)
        ),
        topLeft = Offset(inset, inset),
        size = Size((size.width - inset * 2f).coerceAtLeast(0f), (size.height - inset * 2f).coerceAtLeast(0f)),
        cornerRadius = CornerRadius((radiusPx - inset).coerceAtLeast(0f)),
        style = Stroke(1.dp.toPx())
    )
    val hair = 0.5.dp.toPx()
    drawRoundRect(
        color = style.hairline,
        topLeft = Offset(hair, hair),
        size = Size((size.width - hair * 2f).coerceAtLeast(0f), (size.height - hair * 2f).coerceAtLeast(0f)),
        cornerRadius = CornerRadius((radiusPx - hair).coerceAtLeast(0f)),
        style = Stroke(hair)
    )
}

/**
 * 底部导航整条玻璃：上两角圆角、顶部边缘光、向上投影。
 * 单独写而不是复用 drawGlassSurface，是因为导航条贴着屏幕底部，只有上方看得见形状。
 */
internal fun DrawScope.drawGlassBar(style: GlassStyle, barTint: Color, radiusPx: Float) {
    val topCorner = CornerRadius(radiusPx, radiusPx)
    val lift = 20.dp.toPx()
    // 向上投影：压在正文上，交代玻璃浮在内容之上。
    if (style.shadow.alpha > 0f) drawRect(
        brush = Brush.verticalGradient(colors = listOf(Color.Transparent, style.shadow), startY = -lift, endY = 0f),
        topLeft = Offset(0f, -lift),
        size = Size(size.width, lift)
    )
    // 玻璃本体向下多画一个圆角半径，让下方两个圆角落在屏幕外——导航条只露上边两道圆角。
    // 先铺主题底色（导航下面是 Scaffold 的空位，没有内容可透），再叠玻璃着色，
    // 这样设置里的着色强度滑块对导航条同样生效。
    val body = Size(size.width, size.height + radiusPx)
    drawRoundRect(barTint, size = body, cornerRadius = topCorner)
    if (style.tint.alpha > 0f) drawRoundRect(style.tint, size = body, cornerRadius = topCorner)
    // 竖向薄光：上浓下淡，读作一块有厚度的板而不是一层平涂底色。
    drawRoundRect(
        brush = Brush.verticalGradient(
            colors = listOf(style.innerLight, Color.Transparent),
            startY = 0f, endY = size.height * 0.85f
        ),
        size = body, cornerRadius = topCorner
    )
    if (style.innerLight.alpha > 0f) drawRoundRect(
        brush = Brush.radialGradient(
            colors = listOf(style.innerLight, Color.Transparent),
            center = Offset(size.width * 0.5f, 0f),
            radius = size.maxDimension * 0.55f
        ),
        size = body, cornerRadius = topCorner
    )
    // 顶部边缘光 + 发丝线：只有这一道边露在外面，其余三边贴着屏幕。
    drawLine(style.rim, Offset(0f, 0.5.dp.toPx()), Offset(size.width, 0.5.dp.toPx()), 1.dp.toPx())
    drawLine(style.hairline, Offset(0f, 1.8.dp.toPx()), Offset(size.width, 1.8.dp.toPx()), 0.5.dp.toPx())
}

/**
 * 选中胶囊：一块独立的小玻璃，着色用主题的浅主色（否则白玻璃叠在白导航上等于没有选中态），
 * 边缘带自己的高光，左上再补一道内高光，看起来是嵌进导航条里的一枚凸起镜片。
 */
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
