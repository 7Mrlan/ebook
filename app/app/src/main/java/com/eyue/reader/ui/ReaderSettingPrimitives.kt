package com.eyue.reader.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.ChevronRight
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.eyue.reader.data.AppSkin

@Composable
internal fun ReaderSettingsHeading(title: String, subtitle: String? = null, modifier: Modifier = Modifier) {
    Column(modifier.fillMaxWidth().padding(bottom = 10.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(title, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold)
        subtitle?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
    }
}

/** The surface a settings group sits on. Shared so scrolled edges can fade into the same colour. */
@Composable
internal fun readerSectionFill(): Color {
    val colors = MaterialTheme.colorScheme
    return when (LocalAppSkin.current) {
        AppSkin.EDITORIAL -> colors.surface
        AppSkin.TOON -> colors.surfaceContainerLow
        AppSkin.PIXEL -> colors.surface
    }
}

/**
 * Group geometry follows the app skin; spacing and reading order stay identical across skins.
 * Spacing stays tight on purpose: this sheet is scanned top to bottom, so the divider separates
 * groups instead of padded emptiness.
 */
@Composable
internal fun ReaderSettingSection(title: String, subtitle: String? = null,
    trailing: (@Composable () -> Unit)? = null, content: @Composable ColumnScope.() -> Unit) {
    val skin = LocalAppSkin.current
    val colors = MaterialTheme.colorScheme
    val inset = if (skin == AppSkin.EDITORIAL) 0.dp else 12.dp
    val fill = if (skin == AppSkin.EDITORIAL) Color.Transparent else readerSectionFill()
    Surface(color = fill, shape = appShape(if (skin == AppSkin.TOON) 18.dp else 4.dp),
        border = if (skin == AppSkin.PIXEL) BorderStroke(1.dp, colors.outlineVariant) else null,
        modifier = Modifier.fillMaxWidth().padding(bottom = 10.dp)) {
        Column(Modifier.fillMaxWidth().padding(horizontal = inset, vertical = if (skin == AppSkin.EDITORIAL) 0.dp else 10.dp)) {
            Row(Modifier.fillMaxWidth().padding(bottom = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                if (skin == AppSkin.PIXEL) Box(Modifier.padding(end = 8.dp).size(6.dp).background(colors.primary))
                Text(title, Modifier.weight(1f), style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                trailing?.invoke()
            }
            subtitle?.let { Text(it, Modifier.padding(bottom = 6.dp), style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant) }
            content()
            if (skin == AppSkin.EDITORIAL) HorizontalDivider(Modifier.padding(top = 12.dp), color = colors.outlineVariant)
        }
    }
}

@Composable
internal fun ReaderSettingChoice(label: String, selected: Boolean, onClick: () -> Unit,
    modifier: Modifier = Modifier, role: Role = Role.RadioButton, leading: (@Composable () -> Unit)? = null) {
    val colors = MaterialTheme.colorScheme
    val shape = appShape(if (LocalAppSkin.current == AppSkin.TOON) 12.dp else 6.dp)
    Surface(color = if (selected) colors.primaryContainer else colors.surface,
        contentColor = if (selected) colors.onPrimaryContainer else colors.onSurfaceVariant,
        shape = shape, border = BorderStroke(if (selected) 1.5.dp else .5.dp, if (selected) colors.primary else colors.outlineVariant),
        modifier = modifier.clip(shape).selectable(selected, onClick = onClick, role = role)) {
        Row(Modifier.heightIn(min = 34.dp).padding(horizontal = 8.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.Center) {
            leading?.let { it(); Spacer(Modifier.width(5.dp)) }
            Text(label, style = MaterialTheme.typography.labelMedium, maxLines = 1,
                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal)
        }
    }
}

@Composable
internal fun ReaderSettingToggle(label: String, checked: Boolean, modifier: Modifier = Modifier,
    description: String? = null, onChange: (Boolean) -> Unit) {
    Row(modifier.fillMaxWidth().heightIn(min = 40.dp).toggleable(checked, role = Role.Switch, onValueChange = onChange),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Column(Modifier.weight(1f).padding(vertical = 4.dp)) {
            Text(label, style = MaterialTheme.typography.bodyMedium)
            description?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
        }
        Switch(checked, onCheckedChange = null)
    }
}

@Composable
internal fun ReaderSettingAction(label: String, onClick: () -> Unit, modifier: Modifier = Modifier,
    description: String? = null, selected: Boolean = false, content: (@Composable () -> Unit)? = null) {
    Row(modifier.fillMaxWidth().heightIn(min = 40.dp).clickable(onClick = onClick).padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Column(Modifier.weight(1f)) {
            Text(label, style = MaterialTheme.typography.bodyMedium,
                color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface)
            description?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
        }
        if (content != null) content()
        else Icon(if (selected) Icons.Outlined.Check else Icons.Outlined.ChevronRight,
            if (selected) "已选择" else null, Modifier.size(20.dp), tint = MaterialTheme.colorScheme.primary)
    }
}

/** A labeled row of equal-width segments, for mutually exclusive options that should read as one control. */
@Composable
internal fun ReaderSettingOptions(label: String?, content: @Composable RowScope.() -> Unit) {
    Row(Modifier.fillMaxWidth().padding(vertical = 2.dp), verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        if (label != null) Text(label, Modifier.width(40.dp), style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurface, maxLines = 1)
        Row(Modifier.weight(1f), horizontalArrangement = Arrangement.spacedBy(6.dp), content = content)
    }
}

/** A labeled row of compact choices: short label, then the choices, wrapping only when needed.
 *  The label stays on the first line's baseline when the choices wrap to a second row. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun ReaderSettingRow(label: String?, content: @Composable FlowRowScope.() -> Unit) {
    Row(Modifier.fillMaxWidth().padding(vertical = 2.dp), verticalAlignment = Alignment.Top) {
        if (label != null) Text(label, Modifier.width(40.dp).padding(top = 9.dp), style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurface, maxLines = 1)
        FlowRow(Modifier.weight(1f), horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp), content = content)
    }
}
