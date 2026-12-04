package com.eyue.reader.ui

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.eyue.reader.data.AppSkin
import kotlinx.coroutines.launch
import kotlin.math.PI
import kotlin.math.sin

/** 未选中导航图标的中性色；彩色只留给选中项。 */
private val NavIdle = Color(0xFFA8B8D2)
private val NavCoral = Color(0xFFFF8B7B)
private val NavAmber = Color(0xFFFFC24B)
private val NavMint = Color(0xFF5FD0A0)
private val NavViolet = Color(0xFFA78BFA)
private val NavSoft = Color(0xFF7FA9F0)

/**
 * 底部主导航：图标在上、标签在下，选中项一块浅蓝圆角"胶囊"以滑动方式跟随选中指位。
 * 三个目的地仍是阅读 / 书架 / 设置，没有新增入口。
 *
 * 胶囊连续性（见 interface-continuity-spec 模式 g）：行进方向的前缘先动、尾缘延迟 ~50ms 跟上，
 * 行程中胶囊被拉长、高度压缩约 15%，落位后回落。全程只做绘图层位移，不触发布局动画。
 * 减弱动效/墨水屏下直接 snap 到位。
 *
 * 材质：整条导航是一块液态玻璃（见 LiquidGlass.kt）。原先 divider + 纯 surface 的组合在深色
 * 主题下会压出一条灰带；玻璃用自己的着色与顶部边缘光，不再依赖主题 surface 与分隔线。
 */
@Composable internal fun AppNavigationBar(selected: Int, onSelect: (Int) -> Unit) {
    val colors = MaterialTheme.colorScheme
    val motion = LocalAppMotionEnabled.current && !LocalAppEinkMode.current
    val glass = rememberGlassStyle()
    val glassSkin = LocalAppSkin.current == AppSkin.GLASS
    val barRadiusPx = with(LocalDensity.current) { 22.dp.toPx() }
    // 蓝色皮肤：导航条下面是 Scaffold 预留的空位，没有内容可透，着色取主题 surface。
    // 玻璃皮肤：背后是柔光渐变，底色不能全不透明，否则渐变被盖死、玻璃又变回一块白板。
    val barTint = if (glassSkin) colors.surface.copy(alpha = .42f) else colors.surface
    // drawBehind 必须在 navigationBarsPadding 之前：padding 之后绘制的区域会停在内缩边之上，
    // 底部导航栏那一条就会露出没有玻璃的纸底。
    Column(Modifier.fillMaxWidth()
        .drawBehind { drawGlassBar(glass, barTint, barRadiusPx) }
        .navigationBarsPadding()) {
        BoxWithConstraints(Modifier.fillMaxWidth().height(68.dp)) {
            val density = LocalDensity.current
            val slotWidthDp = maxWidth / 3f
            val baseDp = minOf(76.dp, slotWidthDp)
            val slotPx = with(density) { slotWidthDp.toPx() }
            val basePx = with(density) { baseDp.toPx() }
            val topPx = with(density) { 6.dp.toPx() }
            val heightPx = with(density) { 56.dp.toPx() }
            val pillRadiusPx = with(density) { 20.dp.toPx() }

            fun slotCenter(i: Int) = (i + .5f) * slotPx
            fun slotBounds(i: Int) = (slotCenter(i) - basePx / 2f) to (slotCenter(i) + basePx / 2f)

            // 每次槽宽变化（旋转/窗口尺寸）时重建到当前选中位，视为 snap。
            val left = remember(slotPx) { Animatable(slotBounds(selected).first) }
            val right = remember(slotPx) { Animatable(slotBounds(selected).second) }
            // 高度压缩的阶段量：0 起步、1 落定；行程正中压缩到最大值须由绘制端用 sin 推导。
            val pulse = remember { Animatable(1f) }
            var pivot by remember { mutableIntStateOf(selected) }

            LaunchedEffect(selected, slotPx, motion) {
                if (!motion) {
                    pivot = selected
                    val target = slotBounds(selected)
                    left.snapTo(target.first); right.snapTo(target.second); pulse.snapTo(1f)
                    return@LaunchedEffect
                }
                if (selected == pivot) return@LaunchedEffect
                val fromPivot = pivot
                val target = slotBounds(selected)
                pivot = selected
                pulse.snapTo(0f)
                val lead = tween<Float>(MotionTokens.PillMs, easing = MotionTokens.EaseInOut)
                // 前缘先行，尾缘延迟跟上；行程中胶囊在行进方向被拉长。
                val follow = tween<Float>(MotionTokens.PillMs, delayMillis = 50, easing = MotionTokens.EaseInOut)
                if (selected > fromPivot) {
                    launch { right.animateTo(target.second, lead) }
                    launch { left.animateTo(target.first, follow) }
                } else {
                    launch { left.animateTo(target.first, lead) }
                    launch { right.animateTo(target.second, follow) }
                }
                launch { pulse.animateTo(1f, lead) }
            }

            // 滑动胶囊画在最底层，随前/后缘与 pulse 逐帧重绘：纯绘图层，无尺寸动画。
            // 蓝色皮肤用 primaryContainer 拉开选中态；玻璃皮肤按原文"选中的行是一层更亮的玻璃"，
            // 浅色用白 62%、深色用白 14%，叠在渐变上就是一块凸起的磨砂片。
            val pulseFill = if (glassSkin)
                Color.White.copy(alpha = if (LocalAppDarkTheme.current) .14f else .62f)
            else colors.primaryContainer
            Box(Modifier.matchParentSize().drawBehind {
                val l = left.value
                val r = right.value
                val squash = 1f - MotionTokens.PillSquash * sin(PI.toFloat() * pulse.value.coerceIn(0f, 1f))
                val h = heightPx * squash
                val y = topPx + (heightPx - h) / 2f
                drawGlassPill(glass, pulseFill, l, r, y, y + h, pillRadiusPx)
            })
            Row(Modifier.fillMaxSize().selectableGroup(), verticalAlignment = Alignment.CenterVertically) {
                listOf(Triple("阅读", AppIcon.READ, 0), Triple("书架", AppIcon.LIBRARY, 1), Triple("设置", AppIcon.SETTINGS, 2))
                    .forEach { (label, glyph, index) ->
                        val active = selected == index
                        // 关掉默认涟漪：Material 涟漪画在整格 1/3 上、颜色取 onSurface，在浅色纸面上
                        // 就是一块横跨整条导航的灰罩（图三的灰色背景即它按住的残影）。改用玻璃按压高亮。
                        val interaction = remember { MutableInteractionSource() }
                        // 标签颜色与图标色一起做短过渡：主题切换与选中变化时字色渐变，
                        // 不会在玻璃换色的同一帧里硬切。
                        val labelInk by animateColorAsState(
                            if (active) colors.primary else colors.onSurfaceVariant,
                            tween(220, easing = MotionTokens.EaseInOut), label = "nav_ink_$index")
                        val iconAccent by animateColorAsState(colors.primary,
                            tween(320, easing = MotionTokens.EaseOutExpo), label = "nav_accent_$index")
                        Box(Modifier.weight(1f).fillMaxHeight()
                            .selectable(active, interactionSource = interaction, indication = null,
                                role = Role.Tab, onClick = { if (!active) onSelect(index) })
                            .glassPress(20.dp, interaction)
                            .testTag("app_nav_$index"), contentAlignment = Alignment.Center) {
                            Column(Modifier.width(76.dp).height(56.dp),
                                verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally) {
                                // 玻璃皮肤换 kubai 双色图标：背面层是图标色的 40% 白混，正面层是本色，
                                // 和玻璃的浅着色是同一种"半透"语言。蓝色皮肤保留原来手绘多色图标。
                                if (glassSkin) KubaiGlyphIcon(
                                    when (glyph) {
                                        AppIcon.READ -> KubaiIcon.READ
                                        AppIcon.LIBRARY -> KubaiIcon.LIBRARY
                                        else -> KubaiIcon.SETTINGS
                                    },
                                    // 渐变底上 NavIdle 的对比度太低，未选中态改用 onSurfaceVariant；
                                    // 颜色同样走一次短过渡，不与胶囊滑动硬切。
                                    labelInk, Modifier.size(24.dp))
                                else AppNavIcon(glyph, active, iconAccent, Modifier.size(24.dp))
                                Spacer(Modifier.height(4.dp))
                                Text(label, fontSize = 11.sp,
                                    fontWeight = if (active) FontWeight.SemiBold else FontWeight.Normal,
                                    color = labelInk)
                            }
                        }
                    }
            }
        }
    }
}

@Composable
private fun AppNavIcon(glyph: AppIcon, active: Boolean, accent: Color, modifier: Modifier) {
    Canvas(modifier) {
        val s = size.minDimension / 24f
        withTransform({ scale(s, s, pivot = Offset.Zero) }) {
            when (glyph) {
                AppIcon.LIBRARY -> drawShelf(active)
                AppIcon.SETTINGS -> drawSliders(active, accent)
                else -> drawRead(active, accent)
            }
        }
    }
}

/** 打开的双页书：左页主色、右页浅主色、珊瑚书签带。 */
private fun DrawScope.drawRead(active: Boolean, accent: Color) {
    val left = Path().apply {
        moveTo(2.4f, 7.8f); quadraticTo(7f, 5f, 11.6f, 7.4f)
        lineTo(11.6f, 20.4f); quadraticTo(7f, 18.4f, 2.4f, 19.8f); close()
    }
    val right = Path().apply {
        moveTo(12.4f, 7.4f); quadraticTo(17f, 5f, 21.6f, 7.8f)
        lineTo(21.6f, 19.8f); quadraticTo(17f, 18.4f, 12.4f, 20.4f); close()
    }
    if (active) {
        drawPath(left, accent)
        drawPath(right, NavSoft)
        val ribbon = Path().apply {
            moveTo(8.2f, 3.4f); lineTo(11.2f, 2.6f); lineTo(11.2f, 8.6f)
            lineTo(9.7f, 7.4f); lineTo(8.2f, 8.8f); close()
        }
        drawPath(ribbon, NavCoral)
    } else {
        drawPath(left, NavIdle)
        drawPath(right, NavIdle)
    }
}

/** 书架：三本不同高矮的书 + 一块隔板。 */
private fun DrawScope.drawShelf(active: Boolean) {
    val corner = CornerRadius(1.2f, 1.2f)
    val tall = if (active) NavAmber else NavIdle
    val mid = if (active) NavMint else NavIdle
    val lean = if (active) NavViolet else NavIdle
    val board = if (active) NavSoft else NavIdle
    drawRoundRect(tall, Offset(3f, 5.2f), Size(4.8f, 12f), corner)
    drawRoundRect(mid, Offset(8.8f, 8f), Size(4.4f, 9.2f), corner)
    drawRoundRect(lean, Offset(14.4f, 4.4f), Size(4.6f, 12.4f), corner)
    drawRoundRect(board, Offset(2.2f, 17.4f), Size(19.6f, 2.6f), corner)
    if (active) drawLine(Color.White, Offset(3.8f, 9.6f), Offset(6.8f, 9.6f), 1.1f, StrokeCap.Round)
}

/** 设置：三行滑杆，每行一个圆钮。 */
private fun DrawScope.drawSliders(active: Boolean, accent: Color) {
    val rows = listOf(5.6f, 12f, 18.4f)
    val knobColors = listOf(NavCoral, NavMint, NavAmber)
    val knobX = listOf(8.4f, 15.6f, 9.8f)
    rows.forEach { y ->
        drawLine(if (active) accent else NavIdle, Offset(3.6f, y), Offset(20.4f, y), 2.4f, StrokeCap.Round)
    }
    rows.forEachIndexed { i, y ->
        val center = Offset(knobX[i], y)
        if (active) {
            drawCircle(Color.White, radius = 3.6f, center = center)
            drawCircle(knobColors[i], radius = 3.2f, center = center)
        } else {
            drawCircle(NavIdle, radius = 3.2f, center = center)
        }
    }
}