package com.eyue.reader.ui

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** The surface a settings group sits on. Shared so scrolled edges can fade into the same colour. */
@Composable
internal fun readerSectionFill(): Color {
    val colors = MaterialTheme.colorScheme
    return if (LocalAppDarkTheme.current) colors.surfaceContainerHigh.copy(alpha = .62f)
    else colors.background.copy(alpha = .72f)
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
    Column(Modifier.fillMaxWidth().padding(bottom = 10.dp).clip(shape)
        .background(readerSectionFill())
        .border(1.dp, colors.outlineVariant.copy(alpha = .72f), shape)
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

@Composable
internal fun ReaderSettingChoice(label: String, selected: Boolean, onClick: () -> Unit,
    modifier: Modifier = Modifier, role: Role = Role.RadioButton, leading: (@Composable () -> Unit)? = null) {
    val colors = MaterialTheme.colorScheme
    val dark = LocalAppDarkTheme.current
    val shape = appShape(8.dp)
    val fill by animateColorAsState(
        if (selected) colors.primary.copy(alpha = if (dark) .24f else .13f) else Color.Transparent,
        tween(180, easing = MotionTokens.EaseInOut), label = "setting_choice_fill")
    val ink by animateColorAsState(
        if (selected) colors.primary else colors.onSurfaceVariant,
        tween(180, easing = MotionTokens.EaseInOut), label = "setting_choice_ink")
    // 关掉 Material 涟漪：它在选项块上铺一块方形灰罩。改成与选项同圆角的极淡主色按压。
    val interaction = rememberPressInteraction()
    Surface(color = fill, contentColor = ink, shape = shape,
        modifier = modifier.clip(shape).pressTint(interaction, 8.dp)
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
