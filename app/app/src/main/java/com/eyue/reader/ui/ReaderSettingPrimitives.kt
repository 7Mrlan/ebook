package com.eyue.reader.ui

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.launch

/**
 * The surface a settings group sits on. Shared so scrolled edges can fade into the same colour.
 *
 * 分组不再画边框，边界全靠这块填充交代，三套配色各有盲区，所以分开取值（规范 033 §7 要求浅色与深色都读得清）：
 * - 浅色：面板底是纯白，原来的 background(纸白).72 铺上去几乎看不出边界；改用实色浅蓝灰。
 * - 深色：surfaceContainerHigh 半透铺在深色纸面上，正好是有层次的一层深蓝灰。
 * - 墨水屏：background/surface 与纸面同为纯白（深色为纯黑），只能用实灰面才分得出组。
 */
@Composable
internal fun readerSectionFill(): Color {
    val colors = MaterialTheme.colorScheme
    return when {
        LocalAppEinkMode.current -> colors.surfaceVariant
        LocalAppDarkTheme.current -> colors.surfaceContainerHigh.copy(alpha = .62f)
        else -> colors.surfaceContainerHigh
    }
}

/**
 * 设置分组：圆角卡片，标题、说明与内容在一张面上。
 * 阅读面板的内容多，卡片把分组边界交代清楚，滚动时不会一长条全是分隔线。
 */
@Composable
internal fun ReaderSettingSection(title: String, subtitle: String? = null,
    trailing: (@Composable () -> Unit)? = null, content: @Composable ColumnScope.() -> Unit) {
    val colors = MaterialTheme.colorScheme
    val shape = appShape(16.dp)
    // 分组只靠浅填充交代边界：面板/sheet 自己已有圆角底和描边，再套一圈边框就成了框套框。
    Column(Modifier.fillMaxWidth().padding(bottom = 10.dp).clip(shape)
        .background(readerSectionFill())
        .padding(14.dp)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(title, Modifier.weight(1f), fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
            trailing?.invoke()
        }
        subtitle?.let {
            Text(it, Modifier.padding(top = 3.dp), fontSize = 11.5.sp, lineHeight = 17.sp, color = colors.onSurfaceVariant)
        }
        Spacer(Modifier.height(7.dp))
        content()
    }
}

/**
 * 一组选项共享一块会滑动的选中胶囊（规范 g）：换选项时前缘先动、尾缘 50ms 后跟上，
 * 途中胶囊被拉长，落位后恢复。与底部导航同一套时长与曲线。
 *
 * 组内每个选项通过 [ReaderSettingChoice] 的 groupIndex 登记自己的位置；
 * 未登记（或不在组内）的选项仍用原来的淡入填充，不影响「加粗」这类独立开关。
 */
internal class ReaderChoiceGroupState {
    var groupTopLeft by mutableStateOf(Offset.Zero)
    var bounds by mutableStateOf<Map<Int, Rect>>(emptyMap())
}

internal val LocalReaderChoiceGroup = staticCompositionLocalOf<ReaderChoiceGroupState?> { null }

@Composable
internal fun ReaderChoiceGroup(selectedIndex: Int, modifier: Modifier = Modifier,
    content: @Composable () -> Unit) {
    val state = remember { ReaderChoiceGroupState() }
    val motion = LocalAppMotionEnabled.current && !LocalAppEinkMode.current
    val colors = MaterialTheme.colorScheme
    val dark = LocalAppDarkTheme.current
    val left = remember { Animatable(0f) }
    val right = remember { Animatable(0f) }
    var placed by remember { mutableStateOf(false) }
    val target = state.bounds[selectedIndex]
    LaunchedEffect(target, motion) {
        val r = target ?: return@LaunchedEffect
        if (!placed || !motion) {
            left.snapTo(r.left); right.snapTo(r.right); placed = true
            return@LaunchedEffect
        }
        // 位置没变（比如只是重排）就不要重播一遍滑动。
        if (kotlin.math.abs(left.value - r.left) < .5f && kotlin.math.abs(right.value - r.right) < .5f) return@LaunchedEffect
        val lead = tween<Float>(MotionTokens.PillMs, easing = MotionTokens.EaseInOut)
        val follow = tween<Float>(MotionTokens.PillMs, delayMillis = 50, easing = MotionTokens.EaseInOut)
        if (r.left >= left.value) {
            launch { right.animateTo(r.right, lead) }
            launch { left.animateTo(r.left, follow) }
        } else {
            launch { left.animateTo(r.left, lead) }
            launch { right.animateTo(r.right, follow) }
        }
    }
    Box(modifier.onGloballyPositioned { state.groupTopLeft = it.boundsInRoot().topLeft }) {
        val r = target
        if (r != null && placed) {
            Box(Modifier.matchParentSize().drawBehind {
                val l = left.value
                val rr = right.value
                if (rr <= l + .5f) return@drawBehind
                drawRoundRect(
                    color = colors.primary.copy(alpha = if (dark) .24f else .13f),
                    topLeft = Offset(l, r.top),
                    size = Size(rr - l, r.height),
                    cornerRadius = CornerRadius(8.dp.toPx())
                )
            })
        }
        CompositionLocalProvider(LocalReaderChoiceGroup provides state) { content() }
    }
}

@Composable
internal fun ReaderSettingChoice(label: String, selected: Boolean, onClick: () -> Unit,
    modifier: Modifier = Modifier, role: Role = Role.RadioButton, leading: (@Composable () -> Unit)? = null,
    groupIndex: Int? = null) {
    val colors = MaterialTheme.colorScheme
    val dark = LocalAppDarkTheme.current
    val shape = appShape(8.dp)
    val group = LocalReaderChoiceGroup.current
    val inGroup = group != null && groupIndex != null
    // 组内由共享胶囊负责填充；独立选项（加粗等）仍用自己的淡入填充。
    val fill by animateColorAsState(
        if (!inGroup && selected) colors.primary.copy(alpha = if (dark) .24f else .13f) else Color.Transparent,
        tween(180, easing = MotionTokens.EaseInOut), label = "setting_choice_fill")
    val registered = if (inGroup) Modifier.onGloballyPositioned { coords ->
        val bounds = coords.boundsInRoot()
        val origin = requireNotNull(group).groupTopLeft
        requireNotNull(group).bounds = requireNotNull(group).bounds + (requireNotNull(groupIndex) to
            Rect(bounds.left - origin.x, bounds.top - origin.y, bounds.right - origin.x, bounds.bottom - origin.y))
    } else Modifier
    val ink by animateColorAsState(
        if (selected) colors.primary else colors.onSurfaceVariant,
        tween(180, easing = MotionTokens.EaseInOut), label = "setting_choice_ink")
    // 关掉 Material 涟漪：它在选项块上铺一块方形灰罩。改成与选项同圆角的极淡主色按压。
    val interaction = rememberPressInteraction()
    Surface(color = fill, contentColor = ink, shape = shape,
        modifier = modifier.clip(shape).then(registered).pressTint(interaction, 8.dp)
            .selectable(selected, interactionSource = interaction, indication = null, onClick = onClick, role = role)) {
        Row(Modifier.heightIn(min = 32.dp).padding(horizontal = 8.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.Center) {
            leading?.let { it(); Spacer(Modifier.width(5.dp)) }
            Text(label, fontSize = 11.5.sp, maxLines = 1,
                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal)
        }
    }
}

@Composable
internal fun ReaderSettingToggle(label: String, checked: Boolean, modifier: Modifier = Modifier,
    description: String? = null, onChange: (Boolean) -> Unit) {
    val interaction = rememberPressInteraction()
    Row(modifier.fillMaxWidth().heightIn(min = 48.dp)
        .pressTint(interaction, 10.dp)
        .toggleable(checked, interactionSource = interaction, indication = null, role = Role.Switch, onValueChange = onChange),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Column(Modifier.weight(1f).padding(vertical = 5.dp)) {
            Text(label, fontSize = 13.sp)
            description?.let { Text(it, Modifier.padding(top = 1.dp), fontSize = 11.5.sp, lineHeight = 16.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant) }
        }
        Switch(checked, onCheckedChange = null)
    }
}

@Composable
internal fun ReaderSettingAction(label: String, onClick: () -> Unit, modifier: Modifier = Modifier,
    description: String? = null, selected: Boolean = false, leading: KubaiIcon? = null,
    content: (@Composable () -> Unit)? = null) {
    val colors = MaterialTheme.colorScheme
    val interaction = rememberPressInteraction()
    Row(modifier.fillMaxWidth().heightIn(min = 48.dp)
        .pressTint(interaction, 10.dp)
        .clickable(interactionSource = interaction, indication = null, onClick = onClick)
        .padding(vertical = 5.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        leading?.let { KubaiGlyphIcon(it, modifier = Modifier.size(18.dp)) }
        Column(Modifier.weight(1f)) {
            Text(label, fontSize = 13.sp,
                color = if (selected) colors.primary else colors.onSurface)
            description?.let { Text(it, Modifier.padding(top = 1.dp), fontSize = 11.5.sp, lineHeight = 16.sp,
                color = colors.onSurfaceVariant) }
        }
        if (content != null) content()
        else if (selected) KubaiGlyphIcon(KubaiIcon.CHECK, modifier = Modifier.size(18.dp))
        else RowChevron(colors.onSurfaceVariant.copy(alpha = .75f))
    }
}

/**
 * 一组互斥选项共用一条浅色轨道，选中的一段是主色淡染的圆角块。
 * 标签单独占左侧，选项等宽，点击目标比原来的小边框块更高。
 */
/**
 * 设置行的左侧标签列。滑杆、选项组、字体行共用同一个宽度与基线，
 * 右侧控件从同一条竖线开始，整块面板才不会一列一列错开。
 */
internal val ReaderLabelWidth = 44.dp

@Composable
internal fun ReaderLabelColumn(content: @Composable () -> Unit) {
    Box(Modifier.width(ReaderLabelWidth), contentAlignment = Alignment.CenterStart) { content() }
}

@Composable
internal fun ReaderSettingOptions(label: String?, content: @Composable RowScope.() -> Unit) {
    val colors = MaterialTheme.colorScheme
    Row(Modifier.fillMaxWidth().padding(vertical = 2.dp), verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        if (label != null) ReaderLabelColumn {
            Text(label, fontSize = 11.5.sp, color = colors.onSurfaceVariant, maxLines = 1)
        }
        Row(Modifier.weight(1f).clip(appShape(10.dp))
            .background(colors.onSurface.copy(alpha = .05f)).padding(3.dp),
            horizontalArrangement = Arrangement.spacedBy(2.dp), content = content)
    }
}

/** A labeled row of compact choices: short label, then the choices, wrapping only when needed.
 *  The label stays on the first line's baseline when the choices wrap to a second row. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun ReaderSettingRow(label: String?, content: @Composable FlowRowScope.() -> Unit) {
    Row(Modifier.fillMaxWidth().padding(vertical = 2.dp), verticalAlignment = Alignment.CenterVertically) {
        if (label != null) ReaderLabelColumn {
            Text(label, fontSize = 11.5.sp, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
        }
        FlowRow(Modifier.weight(1f), horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp), content = content)
    }
}
