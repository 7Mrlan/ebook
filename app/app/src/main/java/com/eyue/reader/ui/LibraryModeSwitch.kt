package com.eyue.reader.ui

import androidx.compose.animation.core.*
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.eyue.reader.data.AppSkin
import com.eyue.reader.data.LibraryMode

@Composable internal fun LibraryModeSwitch(mode: LibraryMode, onMode: (LibraryMode) -> Unit, modifier: Modifier = Modifier) {
    val skin = LocalAppSkin.current
    val motion = LocalAppMotionEnabled.current
    val direction = if (LocalLayoutDirection.current == LayoutDirection.Rtl) -1f else 1f
    val shape = appShape(12.dp)
    val selectedShape = appShape(8.dp)
    val colors = MaterialTheme.colorScheme
    val selectedFill = when (skin) { AppSkin.EDITORIAL -> colors.surface; AppSkin.TOON -> Color(0xFFFFE583); AppSkin.PIXEL -> Color(0xFFB7E6C3) }
    val selectedInk = when (skin) { AppSkin.EDITORIAL -> colors.primary; AppSkin.TOON -> Color(0xFF302945); AppSkin.PIXEL -> Color(0xFF25334B) }
    BoxWithConstraints(modifier.height(48.dp).clip(shape).background(colors.surfaceContainerHigh)
        .border(1.dp, if (skin == AppSkin.EDITORIAL) colors.outlineVariant else colors.outline, shape)
        .padding(4.dp).selectableGroup()) {
        val slot = maxWidth / 2
        val target = if (mode == LibraryMode.NOVEL) 0.dp else slot
        val spec: FiniteAnimationSpec<androidx.compose.ui.unit.Dp> = when {
            !motion -> snap()
            skin == AppSkin.PIXEL -> tween(240, easing = FastOutSlowInEasing)
            skin == AppSkin.TOON -> spring(dampingRatio = .72f, stiffness = 520f)
            else -> spring(dampingRatio = .9f, stiffness = 650f)
        }
        val offset by animateDpAsState(target, spec, label = "library-mode-indicator")
        Box(Modifier.graphicsLayer { translationX = offset.toPx() * direction }.width(slot).fillMaxHeight().testTag("mode_indicator")
            .appPanel(selectedShape, selectedFill))
        Row(Modifier.fillMaxSize()) {
            listOf(LibraryMode.NOVEL to "小说", LibraryMode.COMIC to "漫画").forEach { (value, label) ->
                val selected = mode == value
                Row(Modifier.weight(1f).fillMaxHeight().clip(selectedShape)
                    .selectable(selected, role = Role.Tab, onClick = { if (!selected) onMode(value) })
                    .testTag(if (value == LibraryMode.NOVEL) "mode_novel" else "mode_comic"),
                    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.Center) {
                    val color = if (selected) selectedInk else colors.onSurfaceVariant
                    Icon(appIcon(if (value == LibraryMode.NOVEL) AppIcon.NOVEL else AppIcon.COMIC), null, Modifier.size(17.dp), tint = color)
                    Spacer(Modifier.width(6.dp))
                    Text(label, fontSize = 12.sp, color = color, maxLines = 1)
                }
            }
        }
    }
}
