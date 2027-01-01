package com.eyue.reader.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.core.tween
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
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.toggleableState
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.eyue.reader.data.ReaderSettings

/** Actions and hit targets stay identical across light/dark; typography, shapes and progress come from the app theme. */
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
    // 顶栏/底栏用统一的短淡入 + 边缘滑入，不再用 Compose 默认的整条高度滑入
    // （默认 300ms 位移覆盖整条栏，切换时比页面内容更抢眼）。
    val chromeSlide = tween<androidx.compose.ui.unit.IntOffset>(MotionTokens.SheetMs, easing = MotionTokens.EaseOutExpo)
    val enterTop = if (motion) fadeIn(tween(MotionTokens.FilterFadeMs, easing = MotionTokens.EaseOutExpo)) +
        slideInVertically(chromeSlide) { -it / 6 }
        else fadeIn(animationSpec = androidx.compose.animation.core.snap())
    val exitTop = if (motion) fadeOut(tween(MotionTokens.ReducedMotionFadeMs)) +
        slideOutVertically(tween(MotionTokens.FilterFadeMs)) { -it / 8 }
        else fadeOut(animationSpec = androidx.compose.animation.core.snap())
    var draft by remember { mutableStateOf<Float?>(null) }
    AnimatedVisibility(visible, modifier = Modifier.align(Alignment.TopCenter), enter = enterTop, exit = exitTop) {
        Surface(color = colors.surface.copy(alpha = .98f), tonalElevation = 0.dp) {
            Column(Modifier.fillMaxWidth().statusBarsPadding()) {
                Row(Modifier.fillMaxWidth().height(58.dp).padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                    IconButton(onClick = onClose) { SwordArrow(SwordDirection.Left, contentDescription = "返回书架") }
                    Text(title, Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.titleMedium)
                    ReaderGlyphButton(KubaiIcon.BOOKMARK, "添加或移除书签", onBookmark,
                        tint = if (bookmarked) colors.primary else null)
                    ReaderGlyphButton(if (settings.nightMode) KubaiIcon.SUN else KubaiIcon.MOON, "切换夜间模式", onTheme)
                    ReaderGlyphButton(KubaiIcon.SEARCH, "搜索正文", onSearch)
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
        enter = if (motion) fadeIn(tween(MotionTokens.FilterFadeMs, easing = MotionTokens.EaseOutExpo)) +
            slideInVertically(chromeSlide) { it / 6 }
            else fadeIn(animationSpec = androidx.compose.animation.core.snap()),
        exit = if (motion) fadeOut(tween(MotionTokens.ReducedMotionFadeMs)) +
            slideOutVertically(tween(MotionTokens.FilterFadeMs)) { it / 8 }
            else fadeOut(animationSpec = androidx.compose.animation.core.snap())) {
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
                    ReaderGlyphButton(KubaiIcon.SKIP_BACK, "上一章或页", onPreviousChapter)
                    ReaderProgressSlider(draft ?: progress, { draft = it; onPreview(it) }, {
                        draft?.let(onSeek); draft = null
                    }, modifier = Modifier.weight(1f).height(52.dp).testTag("reader_engine_progress"))
                    ReaderGlyphButton(KubaiIcon.SKIP_FORWARD, "下一章或页", onNextChapter)
                }
                // 三个常用动作 + 一枚更多：界面与阅读都打开设置面板，不该各占一格；
                // 朗读时多出来的暂停/跟随/设置/结束也收进同一个菜单，底栏不再叠两排。
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    ReaderToolbarAction("目录", KubaiIcon.LAYOUT_LIST) { onPanel("contents") }
                    ReaderToolbarAction("朗读", KubaiIcon.HEADPHONES,
                        tint = if (activeSpeech) colors.primary else null, onClick = onSpeech)
                    ReaderToolbarAction("书签", KubaiIcon.BOOKMARK) { onPanel("annotations") }
                    Box {
                        var more by remember { mutableStateOf(false) }
                        ReaderToolbarAction("更多操作", KubaiIcon.MORE, "更多") { more = true }
                        DropdownMenu(expanded = more, onDismissRequest = { more = false }) {
                            if (activeSpeech) {
                                DropdownMenuItem(text = { Text(if (playing) "暂停朗读" else "继续朗读") },
                                    leadingIcon = { KubaiGlyphIcon(if (playing) KubaiIcon.PAUSE else KubaiIcon.PLAY,
                                        modifier = Modifier.size(18.dp)) },
                                    onClick = { more = false; onPauseSpeech() })
                                // 这是一枚开关：语义给 toggleableState（读屏读"已开启/已关闭"），
                                // 用 selected 会被读成"已选中"，像是组内单选项。
                                DropdownMenuItem(text = { Text("跟随朗读") },
                                    trailingIcon = {
                                        if (settings.ttsFollowPage) KubaiGlyphIcon(KubaiIcon.CHECK, modifier = Modifier.size(18.dp))
                                    },
                                    modifier = Modifier.semantics {
                                        toggleableState = ToggleableState(settings.ttsFollowPage)
                                    },
                                    onClick = {
                                        more = false
                                        onSettings(settings.copy(ttsFollowPage = !settings.ttsFollowPage))
                                    })
                                DropdownMenuItem(text = { Text("朗读设置") },
                                    leadingIcon = { KubaiGlyphIcon(KubaiIcon.SLIDERS, modifier = Modifier.size(18.dp)) },
                                    onClick = { more = false; onSpeechSettings() })
                                DropdownMenuItem(text = { Text("结束朗读") },
                                    leadingIcon = { KubaiGlyphIcon(KubaiIcon.CLOSE, modifier = Modifier.size(18.dp)) },
                                    onClick = { more = false; onStopSpeech() })
                                HorizontalDivider()
                            }
                            DropdownMenuItem(text = { Text("界面设置") },
                                leadingIcon = { KubaiGlyphIcon(KubaiIcon.SLIDERS, modifier = Modifier.size(18.dp)) },
                                onClick = { more = false; onPanel("interface") })
                            DropdownMenuItem(text = { Text("阅读设置") },
                                leadingIcon = { KubaiGlyphIcon(KubaiIcon.SETTINGS, modifier = Modifier.size(18.dp)) },
                                onClick = { more = false; onPanel("preferences") })
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ReaderGlyphButton(icon: KubaiIcon, description: String, onClick: () -> Unit,
    tint: Color? = null) {
    val interaction = rememberPressInteraction()
    IconButton(onClick = onClick, interactionSource = interaction,
        modifier = Modifier.semantics { contentDescription = description }) {
        KubaiGlyphIcon(icon, tint, Modifier.size(22.dp), interaction = interaction)
    }
}
