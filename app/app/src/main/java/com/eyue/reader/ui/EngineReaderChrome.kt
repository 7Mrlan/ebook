package com.eyue.reader.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.MenuBook
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.eyue.reader.data.ReaderSettings

/** All skins share actions and hit targets; typography, shapes and progress come from the app theme. */
@Composable
internal fun BoxScope.EngineReaderChrome(
    title: String, chapter: String, progress: Float, pageLabel: String, visible: Boolean,
    settings: ReaderSettings, bookmarked: Boolean, activeSpeech: Boolean, playing: Boolean,
    onClose: () -> Unit, onBookmark: () -> Unit, onTheme: () -> Unit, onSearch: () -> Unit,
    onPanel: (String) -> Unit, onSpeech: () -> Unit, onPauseSpeech: () -> Unit, onStopSpeech: () -> Unit,
    onSpeechSettings: () -> Unit, onPreviousChapter: () -> Unit, onNextChapter: () -> Unit,
    onSeek: (Float) -> Unit, onSettings: (ReaderSettings) -> Unit,
    // While the slider is being dragged, the chrome shows where it WOULD land, not where the
    // reader currently is: previewLabel/previewChapter come from the engine's position index.
    previewChapter: String? = null, previewLabel: String? = null, onPreview: (Float) -> Unit = {},
    hasUnsavedText: Boolean = false, saveProgress: com.eyue.reader.data.BookSaveProgress? = null, onSaveText: () -> Unit = {},
) {
    val colors = MaterialTheme.colorScheme
    val motion = LocalAppMotionEnabled.current && !LocalAppEinkMode.current
    val enterTop = if (motion) fadeIn() + slideInVertically { -it } else fadeIn(animationSpec = androidx.compose.animation.core.snap())
    val exitTop = if (motion) fadeOut() + slideOutVertically { -it } else fadeOut(animationSpec = androidx.compose.animation.core.snap())
    var draft by remember { mutableStateOf<Float?>(null) }
    AnimatedVisibility(visible, modifier = Modifier.align(Alignment.TopCenter), enter = enterTop, exit = exitTop) {
        Surface(color = colors.surface.copy(alpha = .98f), tonalElevation = 0.dp) {
            Column(Modifier.fillMaxWidth().statusBarsPadding()) {
                Row(Modifier.fillMaxWidth().height(58.dp).padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                    IconButton(onClick = onClose) { SwordArrow(SwordDirection.Left, contentDescription = "返回书架") }
                    Text(title, Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.titleMedium)
                    IconButton(onClick = onBookmark) { Icon(if (bookmarked) Icons.Outlined.Bookmark else Icons.Outlined.BookmarkBorder, "添加或移除书签") }
                    IconButton(onClick = onTheme) { Icon(if (settings.nightMode) Icons.Outlined.LightMode else Icons.Outlined.DarkMode, "切换夜间模式") }
                    IconButton(onClick = onSearch) { Icon(Icons.Outlined.Search, "搜索正文") }
                    if (hasUnsavedText) TextButton(onClick = onSaveText, enabled = saveProgress == null) { Text(if (saveProgress == null) "保存" else "保存中") }
                }
                if (hasUnsavedText) {
                    Text(saveProgress?.stage ?: "有待保存的修改", Modifier.padding(start = 18.dp, end = 18.dp, bottom = 8.dp),
                        color = colors.onSurfaceVariant, fontSize = 11.sp)
                    if (saveProgress != null) LinearProgressIndicator(Modifier.fillMaxWidth())
                }
                HorizontalDivider(color = colors.outlineVariant, thickness = .5.dp)
            }
        }
    }
    AnimatedVisibility(visible, modifier = Modifier.align(Alignment.BottomCenter),
        enter = if (motion) fadeIn() + slideInVertically { it } else fadeIn(animationSpec = androidx.compose.animation.core.snap()),
        exit = if (motion) fadeOut() + slideOutVertically { it } else fadeOut(animationSpec = androidx.compose.animation.core.snap())) {
        Surface(color = colors.surface.copy(alpha = .98f), shape = appShape(0.dp),
            modifier = Modifier.fillMaxWidth()) {
            Column(Modifier.fillMaxWidth().navigationBarsPadding().padding(horizontal = 18.dp, vertical = 10.dp)) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text(if (draft != null) previewChapter ?: chapter else chapter, Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis,
                        fontSize = 11.sp, color = colors.onSurfaceVariant)
                    Text("${((draft ?: progress) * 100).toInt()}%  ${if (draft != null) previewLabel ?: pageLabel else pageLabel}",
                        fontSize = 11.sp, color = colors.onSurfaceVariant)
                }
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    IconButton(onClick = onPreviousChapter) { Icon(Icons.Outlined.SkipPrevious, "上一章或页") }
                    ReaderProgressSlider(draft ?: progress, { draft = it; onPreview(it) }, {
                        draft?.let(onSeek); draft = null
                    }, modifier = Modifier.weight(1f).height(52.dp).testTag("reader_engine_progress"))
                    IconButton(onClick = onNextChapter) { Icon(Icons.Outlined.SkipNext, "下一章或页") }
                }
                if (activeSpeech) {
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.Center) {
                        IconButton(onClick = onPauseSpeech) { Icon(if (playing) Icons.Outlined.Pause else Icons.Outlined.PlayArrow, if (playing) "暂停朗读" else "继续朗读") }
                        FilterChip(settings.ttsFollowPage, { onSettings(settings.copy(ttsFollowPage = !settings.ttsFollowPage)) }, { Text("跟随朗读") })
                        IconButton(onClick = onSpeechSettings) { Icon(Icons.Outlined.Tune, "朗读设置") }
                        IconButton(onClick = onStopSpeech) { Icon(Icons.Outlined.Close, "结束朗读") }
                    }
                }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    ReaderToolbarAction("目录", Icons.AutoMirrored.Outlined.MenuBook) { onPanel("contents") }
                    ReaderToolbarAction("朗读", Icons.Outlined.Headphones,
                        tint = if (activeSpeech) colors.primary else colors.onSurface, onClick = onSpeech)
                    ReaderToolbarAction("书签", Icons.Outlined.BookmarkBorder) { onPanel("annotations") }
                    ReaderToolbarAction("界面设置", Icons.Outlined.Palette, "界面") { onPanel("interface") }
                    ReaderToolbarAction("阅读设置", Icons.Outlined.Settings, "设置") { onPanel("preferences") }
                }
            }
        }
    }
}
