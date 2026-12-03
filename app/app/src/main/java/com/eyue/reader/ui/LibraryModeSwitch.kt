package com.eyue.reader.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInParent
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
 * 两格都保留一个透明的下划线占位，供测量下滑条落位的位置；滑条本身画在 Row 底层，
 * 只做绘图层位移，减弱动效/墨水屏下直接落到目标。
 */
@Composable internal fun LibraryModeSwitch(mode: LibraryMode, onMode: (LibraryMode) -> Unit, modifier: Modifier = Modifier) {
    val colors = MaterialTheme.colorScheme
    val motion = LocalAppMotionEnabled.current && !LocalAppEinkMode.current
    val density = LocalDensity.current
    val underlineWpx = with(density) { 20.dp.toPx() }
    val underlineHpx = with(density) { 3.dp.toPx() }
    val radiusPx = with(density) { 1.5.dp.toPx() }

    var markerX0 by remember { mutableFloatStateOf(0f) }
    var markerX1 by remember { mutableFloatStateOf(0f) }
    var markerY by remember { mutableFloatStateOf(0f) }
    var measured by remember { mutableStateOf(false) }
    val underlineX = remember { Animatable(0f) }

    LaunchedEffect(mode, measured, markerX0, markerX1) {
        if (!measured) return@LaunchedEffect
        val target = if (mode == LibraryMode.NOVEL) markerX0 else markerX1
        if (!motion) underlineX.snapTo(target)
        else underlineX.animateTo(target, MotionTokens.pill)
    }

    Row(modifier.height(44.dp).selectableGroup().drawBehind {
        if (!measured) return@drawBehind
        val x = underlineX.value
        drawRoundRect(colors.primary,
            Offset(x - underlineWpx / 2f, markerY),
            Size(underlineWpx, underlineHpx), CornerRadius(radiusPx, radiusPx))
    }, verticalAlignment = Alignment.CenterVertically) {
        listOf(LibraryMode.NOVEL to "小说", LibraryMode.COMIC to "漫画").forEachIndexed { index, (value, label) ->
            val selected = mode == value
            Column(Modifier.height(44.dp).clip(RoundedCornerShape(8.dp))
                .selectable(selected, role = Role.Tab, onClick = { if (!selected) onMode(value) })
                .testTag(if (value == LibraryMode.NOVEL) "mode_novel" else "mode_comic"),
                verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally) {
                Text(label, fontSize = 15.sp, maxLines = 1,
                    fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                    color = if (selected) colors.primary else colors.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 4.dp))
                Spacer(Modifier.height(4.dp))
                // 透明占位：始终存在以提供滑条落点；选中色块由滑条绘制。
                Box(Modifier.width(20.dp).height(3.dp).onGloballyPositioned { c ->
                    val pos = c.positionInParent()
                    markerY = pos.y
                    if (index == 0) markerX0 = pos.x + c.size.width / 2f
                    else markerX1 = pos.x + c.size.width / 2f
                    measured = true
                })
            }
            if (value == LibraryMode.NOVEL) Spacer(Modifier.width(18.dp))
        }
    }
}