package com.eyue.reader.ui

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.eyue.reader.data.BitmapLoader
import com.eyue.reader.data.ReaderBackground
import com.eyue.reader.data.ReaderSettings
import com.eyue.reader.data.ReaderThemeProfile
import com.eyue.reader.data.applyAppearanceProfile
import com.eyue.reader.data.removeAppearanceProfile
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

@Composable
internal fun ReaderThemeProfiles(settings: ReaderSettings, onSettings: (ReaderSettings) -> Unit,
    editingProfileId: String?, onEditProfile: (String?) -> Unit, onNewProfile: () -> Unit) {
    var deleting by remember { mutableStateOf<ReaderThemeProfile?>(null) }
    // The panel heading already says edits are saved; the section only needs the hidden gesture.
    ReaderSettingSection("阅读配置", trailing = {
        Text("长按管理", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }) {
        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            items(settings.appearanceProfiles, key = { it.id }) { profile ->
                ReaderThemeThumbnail(profile, settings.activeAppearanceProfileId == profile.id, editingProfileId != null,
                    onClick = {
                        onEditProfile(null)
                        onSettings(settings.applyAppearanceProfile(profile))
                    }, onLongClick = {
                        onSettings(settings.applyAppearanceProfile(profile))
                        onEditProfile(profile.id)
                    }, onDelete = { deleting = profile })
            }
            item {
                OutlinedButton(onClick = onNewProfile,
                    modifier = Modifier.width(56.dp).height(78.dp).testTag("reader_new_theme"),
                    contentPadding = androidx.compose.foundation.layout.PaddingValues(4.dp), shape = appShape(10.dp)) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Icon(Icons.Outlined.Add, null, Modifier.size(16.dp))
                        Text("新建", style = MaterialTheme.typography.labelSmall)
                    }
                }
            }
        }
        if (editingProfileId != null) TextButton(onClick = { onEditProfile(null) }) { Text("完成管理") }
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

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun ReaderThemeThumbnail(profile: ReaderThemeProfile, selected: Boolean, editing: Boolean,
    onClick: () -> Unit, onLongClick: () -> Unit, onDelete: () -> Unit) {
    val background = profile.appearance.background
    val path = profile.appearance.backgroundImagePath.takeIf { background == ReaderBackground.IMAGE }
    val bitmap by produceState<ImageBitmap?>(null, path) {
        value = withContext(Dispatchers.IO) { path?.let { runCatching {
            BitmapLoader.decodeBounded(File(it), 144, 144, 20_736)?.asImageBitmap()
        }.getOrNull() } }
    }
    val color = when (background) {
        ReaderBackground.WHITE -> Color.White
        ReaderBackground.GREEN -> Color(0xFFE5EBD9)
        ReaderBackground.DARK -> Color(0xFF141B15)
        else -> Color(0xFFF6F6EF)
    }
    val shape = appShape(10.dp)
    Box(Modifier.width(84.dp).heightIn(min = 78.dp)) {
        Column(Modifier.fillMaxWidth().clip(shape)
            .border(if (selected) 2.dp else 1.dp, if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant, shape)
            .combinedClickable(onClick = onClick, onLongClick = onLongClick, onLongClickLabel = "编辑${profile.name}")
            .semantics { this.selected = selected }
            .testTag("reader_theme_${profile.id}")) {
            Box(Modifier.fillMaxWidth().height(52.dp).background(color)) {
                bitmap?.let { Image(it, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop) }
                Column(Modifier.padding(8.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                    Text("阅", fontSize = 16.sp, fontWeight = if (profile.appearance.bold) FontWeight.Bold else FontWeight.Normal,
                        color = if (bitmap != null || background == ReaderBackground.DARK) Color.White else Color(0xFF25332B),
                        style = TextStyle(shadow = if (bitmap != null) Shadow(Color.Black, Offset(0f, 1f), 3f) else null))
                    Box(Modifier.width(48.dp).height(2.dp).background((if (background == ReaderBackground.DARK) Color.White else Color.Black).copy(alpha = .16f)))
                    Box(Modifier.width(34.dp).height(2.dp).background((if (background == ReaderBackground.DARK) Color.White else Color.Black).copy(alpha = .12f)))
                }
            }
            Row(Modifier.fillMaxWidth().background(if (selected) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surface)
                .heightIn(min = 26.dp).padding(horizontal = 6.dp, vertical = 3.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(profile.name, Modifier.weight(1f), maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                    style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurface)
                if (selected) Icon(Icons.Outlined.Check, "当前配置", Modifier.size(12.dp), tint = MaterialTheme.colorScheme.primary)
            }
        }
        if (editing) IconButton(onClick = onDelete,
            modifier = Modifier.align(Alignment.TopEnd).size(36.dp).testTag("reader_delete_theme_${profile.id}")) {
            Icon(Icons.Outlined.Close, "删除${profile.name}", Modifier.size(16.dp)
                .background(MaterialTheme.colorScheme.surface, appShape(6.dp)), tint = MaterialTheme.colorScheme.onSurface)
        }
    }
}
