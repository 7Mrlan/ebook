package com.eyue.reader.ui

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.VectorConverter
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.eyue.reader.data.LibraryMode

/**
 * 小说 / 漫画：两个入口始终可见，选中项用主色文字，一条短下划线以滑动胶囊方式
 * 在两项之间移动（见 interface-continuity-spec 模式 g）。仍是独立的模式筛选，不是书籍类型标签。
 *
 * 位置必须取窗口坐标再减去 Row 自己的窗口原点。早先用 positionInParent 测每个下划线占位，
 * 拿到的是"相对所在 Column"的偏移——两个 Column 内部占位的局部 x 几乎相同，滑条因此永远
 * 停在 小说 下面，而文字已经换成 漫画 的主色（用户看到的就是这个错位）。
 * 下划线本身只做绘图层位移，减弱动效/墨水屏下直接落到目标。
 */
@Composable internal fun LibraryModeSwitch(mode: LibraryMode, onMode: (LibraryMode) -> Unit, modifier: Modifier = Modifier) {
    val colors = MaterialTheme.colorScheme
    val motion = LocalAppMotionEnabled.current && !LocalAppEinkMode.current
    val density = LocalDensity.current
    val underlineWpx = with(density) { 20.dp.toPx() }
    val underlineHpx = with(density) { 3.dp.toPx() }
    val radiusPx = with(density) { 1.5.dp.toPx() }

    var rowOrigin by remember { mutableStateOf(Offset.Zero) }
    var marker0 by remember { mutableStateOf(Offset.Unspecified) }
    var marker1 by remember { mutableStateOf(Offset.Unspecified) }
    val underline = remember { Animatable(Offset.Zero, Offset.VectorConverter) }
    // 位置是二维的，MotionTokens.pill 只适用于 Float，这里单独给一条 Offset 规格，
    // 时长与曲线仍取同一份 token，不另造节奏。
    val slide = tween<Offset>(MotionTokens.PillMs, easing = MotionTokens.EaseInOut)

    // 第一次测量到落点时直接 snap：否则滑条会从 Row 左上角飞过来，第一次进书架就看到一道乱飞的下划线。
    var placed by remember { mutableStateOf(false) }
    LaunchedEffect(mode, marker0, marker1, rowOrigin) {
        val target = if (mode == LibraryMode.NOVEL) marker0 else marker1
        if (target == Offset.Unspecified) return@LaunchedEffect
        val local = target - rowOrigin - Offset(underlineWpx / 2f, 0f)
        if (!motion || !placed) underline.snapTo(local)
        else underline.animateTo(local, slide)
        placed = true
    }

    Row(modifier.height(44.dp).selectableGroup()
        .onGloballyPositioned { rowOrigin = it.boundsInWindow().topLeft }
        .drawBehind {
            // placed 之前 underline 还是 Offset.Zero：那会在 Row 左上角闪一道下划线。
            if (!placed) return@drawBehind
            drawRoundRect(colors.primary, underline.value, Size(underlineWpx, underlineHpx),
                CornerRadius(radiusPx, radiusPx))
        }, verticalAlignment = Alignment.CenterVertically) {
        listOf(LibraryMode.NOVEL to "小说", LibraryMode.COMIC to "漫画").forEachIndexed { index, (value, label) ->
            val selected = mode == value
            // 文字颜色也做短过渡：切到 漫画 时"漫画"从灰渐变成主色，而不是瞬切。
            val ink by animateColorAsState(
                if (selected) colors.primary else colors.onSurfaceVariant,
                tween(220, easing = MotionTokens.EaseInOut), label = "mode_ink")
            // 涟漪在 44dp 高的整列上铺满一层灰，会盖住刚滑到位的主色下划线；这里关掉，
            // 只用文字与下划线表达选中。
            val interaction = remember { MutableInteractionSource() }
            Column(Modifier.height(44.dp).clip(RoundedCornerShape(8.dp))
                .selectable(selected, interactionSource = interaction, indication = null,
                    role = Role.Tab, onClick = { if (!selected) onMode(value) })
                .testTag(if (value == LibraryMode.NOVEL) "mode_novel" else "mode_comic"),
                verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally) {
                Text(label, fontSize = 15.sp, maxLines = 1,
                    fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                    color = ink,
                    modifier = Modifier.padding(horizontal = 4.dp))
                Spacer(Modifier.height(4.dp))
                // 透明占位：始终存在，用窗口坐标登记滑条落点（见上方注释）。
                Box(Modifier.width(20.dp).height(3.dp).onGloballyPositioned { c ->
                    val b = c.boundsInWindow()
                    val center = Offset(b.left + b.width / 2f, b.top)
                    if (index == 0) marker0 = center else marker1 = center
                })
            }
            if (value == LibraryMode.NOVEL) Spacer(Modifier.width(18.dp))
        }
    }
}
