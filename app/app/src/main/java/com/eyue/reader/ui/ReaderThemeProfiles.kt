package com.eyue.reader.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.animation.core.snap
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.eyue.reader.data.ReaderBackground
import com.eyue.reader.data.ReaderSettings
import com.eyue.reader.data.ReaderThemeProfile
import com.eyue.reader.data.applyAppearanceProfile
import com.eyue.reader.data.removeAppearanceProfile

/**
 * Profiles are a single row of chips, not preview cards: the card previews spent ~78dp of the
 * sheet repeating one 「阅」 glyph, while the name plus paper swatch already tells them apart.
 * Chips share the height of every other choice row in this panel so the sheet scans as one grid.
 */
@Composable
internal fun ReaderThemeProfiles(settings: ReaderSettings, onSettings: (ReaderSettings) -> Unit,
    editingProfileId: String?, onEditProfile: (String?) -> Unit, onNewProfile: () -> Unit) {
    var deleting by remember { mutableStateOf<ReaderThemeProfile?>(null) }
    val editing = editingProfileId != null
    val rowState = rememberLazyListState()
    // The active profile is what the panel below is editing, so it must never be the clipped one.
    // Managing adds a delete target to every chip, which widens them; requestScrollToItem re-anchors
    // during the next measure pass, so the new widths are already known.
    LaunchedEffect(settings.appearanceProfiles, settings.activeAppearanceProfileId, editing) {
        val index = settings.appearanceProfiles.indexOfFirst { it.id == settings.activeAppearanceProfileId }
        if (index >= 0 && (rowState.firstVisibleItemIndex != index || rowState.firstVisibleItemScrollOffset != 0)) {
            rowState.requestScrollToItem(index)
        }
    }
    ReaderSettingSection("阅读配置", trailing = {
        if (editing) TextButton(onClick = { onEditProfile(null) },
            contentPadding = PaddingValues(horizontal = 8.dp),
            modifier = Modifier.height(28.dp).testTag("reader_finish_manage")) {
            Text("完成", fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
        } else Text("长按管理", style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant)
    }) {
        // The add action stays pinned: with three or more profiles the scrolling row fills up and
        // a trailing in-list button would sit half-clipped at the edge.
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Box(Modifier.weight(1f)) {
                val motion = LocalAppMotionEnabled.current && !LocalAppEinkMode.current
                LazyRow(Modifier.fillMaxWidth(), state = rowState, horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically) {
                    items(settings.appearanceProfiles, key = { it.id }) { profile ->
                        // 新增/删除配置是列表重排（规范 h）：其余芯片从旧位置滑到新位置，
                        // 新芯片淡入、被删的淡出。只做 transform，不重排布局。
                        ReaderThemeChip(profile, settings.activeAppearanceProfileId == profile.id, editing,
                            onClick = {
                                onEditProfile(null)
                                onSettings(settings.applyAppearanceProfile(profile))
                            }, onLongClick = {
                                onSettings(settings.applyAppearanceProfile(profile))
                                onEditProfile(profile.id)
                            }, onDelete = { deleting = profile },
                            modifier = Modifier.animateItem(
                                fadeInSpec = if (motion) MotionTokens.itemFade else snap(),
                                fadeOutSpec = if (motion) MotionTokens.itemFade else snap(),
                                placementSpec = if (motion) MotionTokens.reflow else snap()))
                    }
                }
                // A faded edge reads as "there is more" instead of looking like a clipped card.
                val fade = readerSectionFill()
                if (rowState.canScrollBackward) Box(Modifier.align(Alignment.CenterStart).width(20.dp).fillMaxHeight()
                    .background(Brush.horizontalGradient(listOf(fade, fade.copy(alpha = 0f)))))
                if (rowState.canScrollForward) Box(Modifier.align(Alignment.CenterEnd).width(20.dp).fillMaxHeight()
                    .background(Brush.horizontalGradient(listOf(fade.copy(alpha = 0f), fade))))
            }
            ReaderNewProfileChip(onNewProfile)
        }
    }
    deleting?.let { profile -> AlertDialog(onDismissRequest = { deleting = null },
        title = { Text("删除${profile.name}？") }, text = { Text("删除后自动选中其他配置；仅剩一个配置时，将保留当前界面为新配置。") },
        confirmButton = { TextButton(onClick = {
            onSettings(settings.removeAppearanceProfile(profile.id))
            if (editingProfileId == profile.id) onEditProfile(null)
            deleting = null
        }, modifier = Modifier.testTag("reader_delete_theme_confirm")) { Text("删除") } },
        dismissButton = { TextButton(onClick = { deleting = null }) { Text("取消") } }) }
}

/** Paper swatch, name, and either the selected check or a small delete target while managing. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun ReaderThemeChip(profile: ReaderThemeProfile, selected: Boolean, editing: Boolean,
    onClick: () -> Unit, onLongClick: () -> Unit, onDelete: () -> Unit, modifier: Modifier = Modifier) {
    val colors = MaterialTheme.colorScheme
    val shape = appShape(6.dp)
    val background = profile.appearance.background
    val einkMode = LocalAppEinkMode.current
    val previewColors = appColors(dark = false, eink = einkMode)
    val palette = readerPalette(background, background == ReaderBackground.DARK, previewColors, einkMode)
    val paper = if (background == ReaderBackground.IMAGE) colors.surfaceVariant else palette.background
    val interaction = rememberPressInteraction()
    // 与阅读面板其它选项同一语言：选中是主色淡染块，未选中透明；描边只留发丝级。
    val selectedFill = colors.primary.copy(alpha = if (LocalAppDarkTheme.current) .24f else .13f)
    Surface(color = if (selected) selectedFill else Color.Transparent, shape = shape,
        border = BorderStroke(.5.dp, if (selected) colors.primary.copy(alpha = .55f) else colors.outlineVariant),
        modifier = modifier.clip(shape)
            .pressTint(interaction, 6.dp)
            .combinedClickable(interactionSource = interaction, indication = null,
                onClick = onClick, onLongClick = onLongClick, onLongClickLabel = "编辑${profile.name}")
            .semantics { this.selected = selected }
            .testTag("reader_theme_${profile.id}")) {
        Row(Modifier.heightIn(min = 34.dp).padding(start = 8.dp, end = if (editing) 2.dp else 8.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Box(Modifier.size(13.dp).clip(appShape(3.dp)).background(paper)
                .border(.5.dp, colors.outlineVariant, appShape(3.dp)))
            Text(profile.name, Modifier.widthIn(max = 84.dp), style = MaterialTheme.typography.labelMedium, maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                color = if (selected) colors.primary else colors.onSurface,
                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal)
            if (editing) Box(Modifier.size(26.dp).clip(shape)
                .clickable(interactionSource = rememberPressInteraction(), indication = null, onClick = onDelete)
                .semantics { contentDescription = "删除${profile.name}" }.testTag("reader_delete_theme_${profile.id}"),
                contentAlignment = Alignment.Center) {
                KubaiGlyphIcon(KubaiIcon.CLOSE, modifier = Modifier.size(13.dp))
            } else if (selected) KubaiGlyphIcon(KubaiIcon.CHECK, modifier = Modifier.size(13.dp)
                .semantics { contentDescription = "当前配置" })
        }
    }
}

/** The add action reads as an action: primary tint on a hairline outline, same height as the chips. */
@Composable
private fun ReaderNewProfileChip(onClick: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    val shape = appShape(6.dp)
    val interaction = rememberPressInteraction()
    Surface(color = Color.Transparent, shape = shape, border = BorderStroke(.5.dp, colors.outlineVariant),
        modifier = Modifier.clip(shape).pressTint(interaction, 6.dp)
            .clickable(interactionSource = interaction, indication = null, onClick = onClick)
            .testTag("reader_new_theme")) {
        Row(Modifier.heightIn(min = 34.dp).padding(horizontal = 10.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            KubaiGlyphIcon(KubaiIcon.PLUS_SQUARE, modifier = Modifier.size(14.dp))
            Text("新建", style = MaterialTheme.typography.labelMedium, color = colors.primary)
        }
    }
}
