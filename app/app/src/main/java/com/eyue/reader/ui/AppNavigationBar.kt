package com.eyue.reader.ui

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.launch
import kotlin.math.PI
import kotlin.math.sin

/**
 * 底部主导航：图标在上、标签在下，选中项一块浅蓝圆角"胶囊"以滑动方式跟随选中指位。
 *
 * 胶囊连续性（见 interface-continuity-spec 模式 g）：行进方向的前缘先动、尾缘延迟 ~50ms 跟上，
 * 行程中胶囊被拉长、高度压缩约 15%，落位后回落。全程只做绘图层位移，不触发布局动画。
 * 减弱动效/墨水屏下直接 snap 到位。
 *
 * 材质：整条导航是一块液态玻璃。图标统一用 Kubai 双色图形，选中态与标签同色，
 * 未选中用主题的次级墨色；不再按皮肤切换第二套图标。
 */
@Composable internal fun AppNavigationBar(selected: Int, onSelect: (Int) -> Unit) {
    val colors = MaterialTheme.colorScheme
    val motion = LocalAppMotionEnabled.current && !LocalAppEinkMode.current
    val dark = LocalAppDarkTheme.current
    val glass = rememberGlassStyle()
    val barRadius = 22.dp
    val barRadiusPx = with(LocalDensity.current) { barRadius.toPx() }
    // 导航条要压住身后的内容，底色比普通卡片更实；透明度只留到能透出一点纸面。
    val barTint = colors.surface.copy(alpha = if (dark) .90f else .84f)
    val barShape = RoundedCornerShape(topStart = barRadius, topEnd = barRadius)
    // drawBehind 必须在 navigationBarsPadding 之前：padding 之后绘制的区域会停在内缩边之上，
    // 底部导航栏那一条就会露出没有玻璃的纸底。
    Column(Modifier.fillMaxWidth()
        .shadow(if (glass.elevation > 0.dp) 12.dp else 0.dp, barShape, clip = false,
            ambientColor = glass.shadowAmbient, spotColor = glass.shadowSpot)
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
            val pulseFill = colors.primaryContainer
            Box(Modifier.matchParentSize().drawBehind {
                val l = left.value
                val r = right.value
                val squash = 1f - MotionTokens.PillSquash * sin(PI.toFloat() * pulse.value.coerceIn(0f, 1f))
                val h = heightPx * squash
                val y = topPx + (heightPx - h) / 2f
                drawGlassPill(glass, pulseFill, l, r, y, y + h, pillRadiusPx)
            })
            Row(Modifier.fillMaxSize().selectableGroup(), verticalAlignment = Alignment.CenterVertically) {
                listOf(Triple("阅读", KubaiIcon.READ, 0), Triple("书架", KubaiIcon.LIBRARY, 1), Triple("设置", KubaiIcon.SETTINGS, 2))
                    .forEach { (label, glyph, index) ->
                        val active = selected == index
                        // 关掉默认涟漪：Material 涟漪画在整格 1/3 上、颜色取 onSurface，在浅色纸面上
                        // 就是一块横跨整条导航的灰罩。改用玻璃按压高亮。
                        val interaction = remember { MutableInteractionSource() }
                        // 图标与标签同色、一起做短过渡；玻璃换色或选中变化时都不硬切。
                        // 选中时图标回到它自己的主色（与站点 mixed 模式一致），未选中压成中性灰。
                        val activeIcon = kubaiAccent(glyph, null)
                        val iconInk by animateColorAsState(
                            if (active) activeIcon else colors.onSurfaceVariant,
                            tween(220, easing = MotionTokens.EaseInOut), label = "nav_icon_$index")
                        val ink by animateColorAsState(
                            if (active) colors.primary else colors.onSurfaceVariant,
                            tween(220, easing = MotionTokens.EaseInOut), label = "nav_ink_$index")
                        Box(Modifier.weight(1f).fillMaxHeight()
                            .selectable(active, interactionSource = interaction, indication = null,
                                role = Role.Tab, onClick = { if (!active) onSelect(index) })
                            .glassPress(20.dp, interaction)
                            .testTag("app_nav_$index"), contentAlignment = Alignment.Center) {
                            Column(Modifier.width(76.dp).height(56.dp),
                                verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally) {
                                KubaiGlyphIcon(glyph, iconInk, Modifier.size(24.dp), interaction = interaction)
                                Spacer(Modifier.height(4.dp))
                                Text(label, fontSize = 11.sp,
                                    fontWeight = if (active) FontWeight.SemiBold else FontWeight.Normal,
                                    color = ink)
                            }
                        }
                    }
            }
        }
    }
}
