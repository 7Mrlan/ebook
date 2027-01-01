package com.eyue.reader.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.snap
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Headphones
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.ExpandLess
import androidx.compose.material.icons.outlined.ExpandMore
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.Button
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.DialogWindowProvider
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.core.view.WindowCompat
import com.eyue.reader.data.Annotation
import com.eyue.reader.data.AiSpeechBatchProgress
import com.eyue.reader.data.LibraryMode
import com.eyue.reader.data.AnnotationKind
import com.eyue.reader.data.Book
import com.eyue.reader.data.BookFormat
import com.eyue.reader.data.ReaderSettings
import com.eyue.reader.data.UnderlineStyle
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import java.util.Locale

internal val ReaderMarkColors = listOf(
    "黄色" to 0xFFFFD76CL, "绿色" to 0xFFA6DCA4L,
    "蓝色" to 0xFFA9C8F0L, "粉色" to 0xFFFFB5BAL
)

@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
internal fun ReaderMoreSettings(settings: ReaderSettings, onSettings: (ReaderSettings) -> Unit,
    onFonts: () -> Unit, onSpacing: () -> Unit, onClose: () -> Unit,
    onResetDefaults: () -> Unit = {}) {
    ReaderDialogFrame("阅读设置", settings, onClose) { ReaderPreferenceSettings(settings, onSettings, onResetDefaults) }
}

@Composable
internal fun ReaderPreferenceSettings(settings: ReaderSettings, onSettings: (ReaderSettings) -> Unit,
    onResetDefaults: () -> Unit = {}, sourceCssAvailable: Boolean = false) {
    var confirmReset by remember { mutableStateOf(false) }
    Column(Modifier.fillMaxWidth()) {
        if (sourceCssAvailable) ReaderSettingSection("原书排版") {
            ReaderSettingToggle("使用原书 CSS", settings.useSourceCss, Modifier.testTag("reader_use_source_css"),
                description = "保留作者排版，字体仍使用当前选择") { onSettings(settings.copy(useSourceCss = it)) }
        }
        ReaderSettingSection("阅读信息") {
            ReaderSettingToggle("时间", settings.showTime) { onSettings(settings.copy(showTime = it)) }
            ReaderSettingToggle("电量", settings.showBattery) { onSettings(settings.copy(showBattery = it)) }
            ReaderSettingToggle("章节名称", settings.showChapter) { onSettings(settings.copy(showChapter = it)) }
        }
        ReaderSettingSection("屏幕与操作") {
            ReaderSettingToggle("音量键翻页", settings.volumePaging) { onSettings(settings.copy(volumePaging = it)) }
            ReaderSettingToggle("保持屏幕常亮", settings.keepScreenOn) { onSettings(settings.copy(keepScreenOn = it)) }
        }
        ReaderSettingSection("朗读") {
            ReaderAdjustableSlider("语速", "系统朗读语速", settings.ttsSpeed, .5f..2f, .1f,
                { onSettings(settings.copy(ttsSpeed = it)) }, { String.format(Locale.getDefault(), "%.1f×", it) })
            ReaderSettingToggle("页面跟随朗读", settings.ttsFollowPage,
                description = "朗读时自动定位到正在读的内容") { onSettings(settings.copy(ttsFollowPage = it)) }
        }
        ReaderSettingAction("恢复本模式默认设置", { confirmReset = true }, Modifier.testTag("reader_reset_defaults"),
            description = "恢复当前小说或漫画模式的阅读偏好")
    }
    if (confirmReset) AlertDialog(onDismissRequest = { confirmReset = false }, shape = appShape(20.dp),
        title = { Text("恢复本模式默认设置？") },
        text = { Text("恢复当前小说或漫画模式的阅读设置，另一模式的设置保持不变。") },
        confirmButton = { TextButton(onClick = { confirmReset = false; onResetDefaults() },
            modifier = Modifier.testTag("reader_reset_defaults_confirm")) { Text("恢复默认") } },
        dismissButton = { TextButton(onClick = { confirmReset = false }) { Text("取消") } })
}

@Composable
internal fun ReaderFontSettings(settings: ReaderSettings, onSettings: (ReaderSettings) -> Unit, onImport: () -> Unit,
    onClose: () -> Unit, fontSelection: ReaderFontSelectionHandle? = null) {
    val selectFont = fontSelection ?: rememberReaderFontSelection(settings, onSettings)
    ReaderDialogFrame("阅读字体", settings, onClose) {
        ReaderSettingSection("内置字体") {
            com.eyue.reader.data.ReaderFonts.bundled.forEach { font ->
                ReaderSettingAction(font.name, { selectFont(font.name, null) }, Modifier.testTag("reader_bundled_font_${font.name}"),
                    description = font.description, selected = settings.fontPath == null && settings.fontName == font.name)
            }
        }
        ReaderSettingSection("系统字体") {
            listOf("跟随系统", "等宽字体").forEach { name ->
                ReaderSettingAction(name, { selectFont(name, null) }, selected = settings.fontPath == null && settings.fontName == name)
            }
        }
        ReaderSettingSection("我的字体", if (settings.fonts.isEmpty()) "可导入 TTF 或 OTF 字体" else null) {
            settings.fonts.forEach { font ->
                ReaderSettingAction(font.name, { selectFont(font.name, font.path) }, selected = settings.fontPath == font.path)
            }
            ReaderSettingAction("导入字体", onImport, description = "TTF / OTF 文件")
        }
    }
}

@Composable
internal fun ReaderSpacingSettings(settings: ReaderSettings, onSettings: (ReaderSettings) -> Unit, onClose: () -> Unit) {
    ReaderDialogFrame("文字间距", settings, onClose) {
        ReaderSettingSection("排版节奏") {
            ReaderAdjustableSlider("行距", "阅读行间距", settings.lineHeight, 1.2f..2.4f, .05f,
                { onSettings(settings.copy(lineHeight = it)) }, { String.format(Locale.getDefault(), "%.2f", it) })
            ReaderAdjustableSlider("段距", "阅读段间距", settings.paragraphSpacing, 0f..2f, .1f,
                { onSettings(settings.copy(paragraphSpacing = it)) }, { String.format(Locale.getDefault(), "%.1f", it) })
            ReaderAdjustableSlider("字距", "阅读字间距", settings.letterSpacing, -.2f..3f, .1f,
                { onSettings(settings.copy(letterSpacing = it)) }, { String.format(Locale.getDefault(), "%.1f", it) })
        }
    }
}

/**
 * 浮层进场模式。
 *
 * 同一个 `AnimatedReaderDialog` 既托着居中的设置类对话框，也托着占满整窗的目录面板，
 * 两者不能共用一套进场：缩放落位只对「一张卡片」成立。
 */
private enum class DialogEntrance {
    /**
     * 居中对话框：透明度先亮起，再按 027 第 2c 节 `scale(0.94)` + 下移 8dp 落位。
     */
    Centered,

    /**
     * 全屏面板（目录）：只有一条透明度，缩放与位移整段跳过。
     * 整屏内容按一张卡片缩到 0.94 再弹回来，违反界面连续性规范 §4「不整窗缩放」，
     * 也与 027「full panels 不弹」相悖；全屏面板靠内容自己进场，容器只负责淡入。
     */
    FullscreenFade,
}

/**
 * 阅读器浮层（Dialog）的进场/退场驱动（kubai-design-tips 027 第 1c、2c 节）。
 *
 * `Dialog` 自带的窗口动画不动内容，这里叠出「先全亮、再落位」。进场规格按 [entrance] 分派：
 * 居中对话框透明度走 [MotionTokens.overlayFade]（80ms ease-out，先走完），缩放
 * `OverlayEnterScale → 1` 与下移 `OverlayEnterOffsetDp → 0` 走 [MotionTokens.overlayIn] 弹簧；
 * 全屏面板只有一条 [MotionTokens.panelSwapIn] 透明度，不缩放、不位移。
 * 退场对应 [MotionTokens.overlayOut]（140ms ease-in、不回弹）/ [MotionTokens.panelSwapOut]
 * ——因为调用方是用状态把 Dialog 整个移出组合的，没法靠 `AnimatedVisibility` 收尾，所以关闭
 * 统一走 [content] 的 `dismiss`：淡出与落位都收尾后再回调 [onDismiss]，`closing` 期间忽略
 * 重复点击，并把落在浮层上的指针吞掉，退场途中不会再触发里面的按钮。
 *
 * 门控：`LocalAppMotionEnabled` 关闭或墨水屏时所有动画都走 `snap()`，初值直接是 1（与
 * EngineImagePreview / ReaderSelectionSheet 一致），不会先闪一帧空白再到位。
 * 注意 `content` 在 Dialog 自己的子组合里执行，`ReaderDialogAppearance` 这类读 `LocalView`
 * 的调用必须写进 `content` 内，才能拿到 Dialog 窗口。
 *
 * [content] 第一个参数是要挂在浮层根节点上的动效 Modifier。
 */
@Composable
private fun AnimatedReaderDialog(
    onDismiss: () -> Unit,
    properties: DialogProperties = DialogProperties(usePlatformDefaultWidth = false),
    entrance: DialogEntrance = DialogEntrance.Centered,
    content: @Composable (overlay: Modifier, dismiss: () -> Unit) -> Unit,
) {
    val motion = LocalAppMotionEnabled.current && !LocalAppEinkMode.current
    val fullscreen = entrance == DialogEntrance.FullscreenFade
    // 减弱动效下初值就是 1：snap() 虽然一帧到位，但要从 0 起的话第一帧仍是空白的。
    val enter = remember { Animatable(if (motion) 0f else 1f) }
    val fade = remember { Animatable(if (motion) 0f else 1f) }
    var closing by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val fadeInSpec = reducedOr(if (fullscreen) MotionTokens.panelSwapIn else MotionTokens.overlayFade, motion)
    val settleSpec = reducedOr(MotionTokens.overlayIn, motion)
    val outSpec = reducedOr(if (fullscreen) MotionTokens.panelSwapOut else MotionTokens.overlayOut, motion)
    LaunchedEffect(Unit) { fade.animateTo(1f, fadeInSpec) }
    // 全屏面板不跑落位动画：缩放 / 位移整段跳过（见下面的 graphicsLayer）。
    if (!fullscreen) LaunchedEffect(Unit) { enter.animateTo(1f, settleSpec) }
    val dismiss: () -> Unit = {
        if (!closing) {
            closing = true
            scope.launch {
                // coroutineScope：两条退场动画都结束才回调 onDismiss。原先内层 launch 不 await，
                // onDismiss 可能先把浮层移出组合，透明度和落位就断在半路。
                coroutineScope {
                    launch { fade.animateTo(0f, outSpec) }
                    if (!fullscreen) launch { enter.animateTo(0f, outSpec) }
                }
                onDismiss()
            }
        }
    }
    Dialog(onDismissRequest = dismiss, properties = properties) {
        content(Modifier
            .graphicsLayer {
                alpha = fade.value
                if (!fullscreen) {
                    val scale = MotionTokens.OverlayEnterScale + (1f - MotionTokens.OverlayEnterScale) * enter.value
                    scaleX = scale
                    scaleY = scale
                    translationY = (1f - enter.value) * MotionTokens.OverlayEnterOffsetDp.dp.toPx()
                }
            }
            .blockPointersWhen(closing), dismiss)
    }
}

/**
 * [blocking] 为真时把落在浮层上的指针全部吞掉。
 *
 * 走 `Initial` 通道：父节点先于子节点拿到事件，子节点的 clickable / IconButton 随后看到的是
 * 已被消费的 down，不再起按（clickable 默认 `requireUnconsumed`）。退场那百来毫秒里手指还在
 * 点，不该把浮层里的按钮再点一遍。
 */
private fun Modifier.blockPointersWhen(blocking: Boolean): Modifier = if (!blocking) this else pointerInput(Unit) {
    awaitPointerEventScope {
        while (true) {
            awaitPointerEvent(PointerEventPass.Initial).changes.forEach { it.consume() }
        }
    }
}

@Composable
private fun ReaderDialogFrame(title: String, settings: ReaderSettings, onClose: () -> Unit, content: @Composable () -> Unit) {
    AnimatedReaderDialog(onDismiss = onClose) { overlay, dismiss ->
        ReaderDialogAppearance(settings)
        Surface(Modifier.padding(horizontal = 20.dp).widthIn(max = 560.dp).fillMaxWidth().then(overlay), shape = appShape(20.dp),
            color = MaterialTheme.colorScheme.surface) {
            Column(Modifier.padding(20.dp).heightIn(max = 600.dp)) {
                Row(Modifier.fillMaxWidth().padding(bottom = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(title, Modifier.weight(1f), style = MaterialTheme.typography.titleLarge)
                    IconButton(onClick = dismiss, modifier = Modifier.semantics { contentDescription = "关闭$title" }) {
                        KubaiGlyphIcon(KubaiIcon.CLOSE, modifier = Modifier.size(22.dp))
                    }
                }
                val scrollState = rememberScrollState()
                // weight(1f, fill = false)：内容短时对话框按内容高收缩，长时才顶到上面 heightIn 的 600dp。
                Box(Modifier.fillMaxWidth().weight(1f, fill = false)) {
                    // 拇指的命中区是右缘 16dp（tip 032 §1），而这里的滑杆与开关都贴右边，
                    // 所以内容让出 16dp 给拇指，免得拖拇指时误触控件。
                    Column(Modifier.fillMaxWidth().verticalScroll(scrollState).padding(end = 16.dp)) { content() }
                    // matchParentSize：拇指内部的 fillMaxHeight 不能参与 Box 的尺寸计算。
                    // 直接当普通子项会把 Box 顶到剩余的最大高度，短内容的对话框就被拉满 600dp。
                    Box(Modifier.matchParentSize()) {
                        AppScrollThumb(state = scrollState, modifier = Modifier.align(Alignment.CenterEnd))
                    }
                }
                TextButton(onClick = dismiss, modifier = Modifier.align(Alignment.End)) { Text("完成") }
            }
        }
    }
}

@Composable
internal fun ReaderSelectionEditor(
    settings: ReaderSettings, selection: ReaderSelectedPassage, kind: AnnotationKind, onKind: (AnnotationKind) -> Unit,
    note: String, onNote: (String) -> Unit, color: Long, onColor: (Long) -> Unit,
    onSave: () -> Unit, onDismiss: () -> Unit,
    underlineStyle: UnderlineStyle = UnderlineStyle.STRAIGHT, onUnderlineStyle: (UnderlineStyle) -> Unit = {}
) {
    val size = LocalWindowInfo.current.containerSize
    val anchor = selection.anchor ?: Rect(size.width / 2f, size.height / 2f, size.width / 2f + 1, size.height / 2f + 1)
    ReaderAnnotationPopup(anchor, onDismiss, focusable = kind == AnnotationKind.NOTE) {
        if (selection.quote.isNotBlank()) Text(selection.quote, maxLines = 2, overflow = TextOverflow.Ellipsis,
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        ReaderCompactActionMenu(listOf(
            ReaderCompactAction("note", "笔记", kind == AnnotationKind.NOTE) { onKind(AnnotationKind.NOTE) },
            ReaderCompactAction("highlight", "标记", kind == AnnotationKind.HIGHLIGHT) { onKind(AnnotationKind.HIGHLIGHT) }
        ) + listOfNotNull(if (!selection.raster) ReaderCompactAction("underline", "划线", kind == AnnotationKind.UNDERLINE) {
            onKind(AnnotationKind.UNDERLINE)
        } else null), moreTag = "reader_annotation_kind_more")
        if (kind == AnnotationKind.UNDERLINE) ReaderUnderlineStylePicker(underlineStyle, onUnderlineStyle, onDark = false)
        if (kind != AnnotationKind.UNDERLINE) ReaderColorPicker(color, onColor)
        if (kind == AnnotationKind.NOTE) OutlinedTextField(note, onNote, Modifier.fillMaxWidth().testTag("reader_note_input"),
            label = { Text("写下想法") }, minLines = 2, maxLines = 4)
        ReaderCompactActionMenu(listOf(
            ReaderCompactAction("save", "保存", enabled = kind in listOf(AnnotationKind.HIGHLIGHT, AnnotationKind.UNDERLINE) || note.isNotBlank(), onClick = onSave),
            ReaderCompactAction("cancel", "取消", onClick = onDismiss)
        ), moreTag = "reader_annotation_actions_more")
    }
}

// Dialogs have their own Android window; brightness should remain the same while using reader controls.
@Composable
internal fun ReaderDialogAppearance(settings: ReaderSettings) {
    val view = LocalView.current
    val window = remember(view) {
        (view as? DialogWindowProvider)?.window ?: generateSequence(view.parent) { it.parent }
            .filterIsInstance<DialogWindowProvider>().firstOrNull()?.window
    }
    SideEffect {
        window?.let { owner ->
            WindowCompat.getInsetsController(owner, owner.decorView).apply {
                isAppearanceLightStatusBars = !settings.nightMode
                isAppearanceLightNavigationBars = !settings.nightMode
            }
        }
    }
    DisposableEffect(window, settings.brightness) {
        val previous = window?.attributes?.screenBrightness
        window?.let { owner -> owner.attributes = owner.attributes.apply {
            screenBrightness = if (settings.brightness < 0f) -1f else settings.brightness.coerceIn(0.01f, 1f)
        } }
        onDispose { if (window != null && previous != null) window.attributes = window.attributes.apply { screenBrightness = previous } }
    }
}

@Composable
internal fun ReaderColorPicker(selected: Long, onColor: (Long) -> Unit) {
    Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
        ReaderMarkColors.forEach { (name, value) ->
            Box(Modifier.size(34.dp).background(Color(value), CircleShape)
                .border(if (selected == value) 2.dp else 0.dp, MaterialTheme.colorScheme.primary, CircleShape)
                .clickable { onColor(value) }.semantics { contentDescription = "$name 标记颜色" })
        }
    }
}

@Composable
internal fun ReaderAnnotationsPanel(
    book: Book, raster: Boolean, annotations: List<Annotation>, kind: AnnotationKind?, onKind: (AnnotationKind?) -> Unit,
    query: String, onQuery: (String) -> Unit, onJump: (Annotation) -> Unit, onDelete: (String) -> Unit,
    modifier: Modifier = Modifier,
) = Column(modifier.fillMaxWidth()) {
    val own = annotations.filter { it.bookId == book.id }
    Text(if (own.isEmpty()) "阅读时可以添加书签、笔记或标记" else "共 ${own.size} 条标注",
        Modifier.padding(horizontal = 20.dp, vertical = 2.dp), fontSize = 11.5.sp,
        color = MaterialTheme.colorScheme.onSurfaceVariant)
    OutlinedTextField(query, onQuery, Modifier.fillMaxWidth().padding(start = 20.dp, end = 20.dp, top = 10.dp), singleLine = true,
        placeholder = { Text("搜索摘录、笔记或章节", fontSize = 12.sp) },
        leadingIcon = { KubaiGlyphIcon(KubaiIcon.SEARCH, modifier = Modifier.size(18.dp)) })
    AnnotationFilterRow(kind, onKind, Modifier.padding(horizontal = 20.dp, vertical = 8.dp), tagPrefix = "reader_annotation_filter")
    val matches = annotations.filter { item -> item.bookId == book.id && (kind == null || kind == item.kind) &&
        (query.isBlank() || "${item.quote} ${item.note} ${book.chapters.getOrNull(item.chapterIndex)?.title}".contains(query.trim(), ignoreCase = true))
    }.sortedByDescending { it.createdAt }
    // 行式列表（tip 033）：条目之间只用一条从文字起点开始的发丝线分隔，不再每条一张圆角卡片；
    // 卡片摞卡片会让列表读起来像一堆独立的小表单。
    // 过滤 / 删除时条目淡入淡出 + 让位走 animateItem，门控方式与书架一致（LibraryScreens）。
    val motion = LocalAppMotionEnabled.current && !LocalAppEinkMode.current
    LazyColumn(Modifier.fillMaxWidth().weight(1f), contentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = 4.dp, bottom = 20.dp)) {
        if (matches.isEmpty()) item { Text("暂无匹配记录。长按正文可添加笔记或彩色标记。", color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 12.sp) }
        itemsIndexed(matches, key = { _, item -> item.id }) { index, item ->
            Column(Modifier.fillMaxWidth().animateItem(
                fadeInSpec = if (motion) MotionTokens.itemFade else snap(),
                fadeOutSpec = if (motion) MotionTokens.itemFade else snap(),
                placementSpec = if (motion) MotionTokens.reflow else snap())) {
                ReaderAnnotationRow(item, annotationChapterLabel(item, book, raster), onJump, onDelete)
                // 分割线跟着内容的左边距走，正好从行内文字起点开始，不伸到列表外层的 20dp 内容边距里。
                if (index < matches.lastIndex) HorizontalDivider(thickness = .5.dp, color = Line)
            }
        }
    }
}

/** 标注行：章节 / 摘录 / 笔记 / 删除按钮，行式排版，分割线由列表项负责。 */
@Composable
private fun ReaderAnnotationRow(item: Annotation, chapterLabel: String,
    onJump: (Annotation) -> Unit, onDelete: (String) -> Unit) {
    Row(Modifier.fillMaxWidth().clickable { onJump(item) }.padding(vertical = 12.dp)) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                item.color?.let { Box(Modifier.size(10.dp).background(Color(it), CircleShape)) }
                Text(chapterLabel, color = MaterialTheme.colorScheme.primary, fontSize = 11.5.sp)
            }
            if (item.quote.isNotBlank()) Text(item.quote, maxLines = 3, overflow = TextOverflow.Ellipsis,
                color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 12.5.sp, lineHeight = 19.sp)
            if (item.note.isNotBlank()) Text(item.note, fontSize = 13.sp, lineHeight = 20.sp)
            if (item.quote.isBlank() && item.note.isBlank()) Text(if (item.kind == AnnotationKind.BOOKMARK) "页面书签" else "页面彩色标记", fontSize = 13.sp)
        }
        // Fixed-size hit target: without it the icon competes with the quote for the
        // row's remaining width and the ripple stretches into a coloured block.
        IconButton(onClick = { onDelete(item.id) },
            modifier = Modifier.size(40.dp).testTag("reader_annotation_delete")) {
            KubaiGlyphIcon(KubaiIcon.TRASH, modifier = Modifier.size(18.dp))
        }
    }
}

/** 标注行的章节标签：章节名 + 插图 / 页码后缀。 */
private fun annotationChapterLabel(item: Annotation, book: Book, raster: Boolean): String =
    (book.chapters.getOrNull(item.chapterIndex)?.title ?: "第 ${item.chapterIndex + 1} 章") +
        if (item.imagePath != null) " · 正文插图" else if (raster) " · 第 ${item.pageIndex + 1} 页" else ""

@Composable
@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
internal fun ReaderContentsPanel(book: Book, chapter: Int, page: Int, settings: ReaderSettings,
    onClose: () -> Unit, onChapterRules: (() -> Unit)? = null,
    onGenerateSpeech: ((Set<Int>) -> Unit)? = null, speechGenerationBusy: Boolean = false,
    cachedSpeechChapters: Set<Int> = emptySet(), speechGeneration: AiSpeechBatchProgress? = null,
    speechBookComplete: Boolean = false, onCancelSpeech: (() -> Unit)? = null,
    otherCachedSpeechChapters: Set<Int> = emptySet(), onHierarchyChange: (Boolean) -> Unit = {}, onJump: (Int, Int) -> Unit) {
    val hierarchical = settings.hierarchicalContents
    val entries = remember(book.chapters, book.mode, hierarchical) { readerContentsEntries(book.chapters, hierarchical && book.mode == LibraryMode.NOVEL) }
    val positionIndex = remember(entries) { readerContentsPositionIndex(entries) }
    val current = remember(positionIndex, chapter, page) { positionIndex.current(chapter, page) }
    val parents = remember(entries) { entries.associateBy { it.key } }
    val rootOrdinals = remember(entries) { entries.filter { it.parentKey == null }.mapIndexed { index, item -> item.key to index + 1 }.toMap() }
    val groupKeys = remember(entries) { entries.mapNotNull { it.parentKey }.toSet() }
    fun currentGroups(): Set<String> = buildSet {
        val item = entries.getOrNull(current)
        if (item?.key in groupKeys) add(requireNotNull(item).key)
        var parent = item?.parentKey
        while (parent != null) { add(parent); parent = parents[parent]?.parentKey }
    }
    var expandedGroups by remember(book.id) { mutableStateOf(currentGroups()) }
    fun visibleContents(expanded: Set<String>): List<ReaderContentsEntry> = if (!hierarchical) entries else entries.filter { item ->
        var parent = item.parentKey
        var visible = true
        while (parent != null && visible) { visible = parent in expanded; parent = parents[parent]?.parentKey }
        visible
    }
    val visibleEntries = remember(entries, expandedGroups, hierarchical) { visibleContents(expandedGroups) }
    val visiblePositions = remember(visibleEntries) { visibleEntries.mapIndexed { index, item -> item.key to index }.toMap() }
    val visiblePositionIndex = remember(visibleEntries) { readerContentsPositionIndex(visibleEntries) }
    val selectedKey = remember(visiblePositionIndex, chapter, page) { visibleEntries.getOrNull(visiblePositionIndex.current(chapter, page))?.key }
    val currentKey = entries.getOrNull(current)?.key
    val listState = rememberLazyListState(initialFirstVisibleItemIndex = visiblePositions[currentKey] ?: 0)
    LaunchedEffect(book.id, currentKey, hierarchical) {
        val expanded = expandedGroups + currentGroups()
        val position = if (expanded == expandedGroups) visiblePositions[currentKey] ?: -1 else {
            expandedGroups = expanded
            visibleContents(expanded).indexOfFirst { it.key == currentKey }
        }
        if (position >= 0) listState.scrollToItem(position)
    }
    val sections = if (hierarchical) entries.count { it.parentKey != null } else entries.size - book.chapters.size
    val colors = MaterialTheme.colorScheme
    var selectingSpeech by remember(book.id) { mutableStateOf(false) }
    var speechSelection by remember(book.id) { mutableStateOf<Set<Int>>(emptySet()) }
    val canGenerateSpeech = book.mode == LibraryMode.NOVEL && !book.cloudOnly && onGenerateSpeech != null
    val generation = speechGeneration?.takeIf { it.bookId == book.id && it.running }
    fun toggleSpeechChapters(indices: Set<Int>) {
        speechSelection = if (speechSelection.containsAll(indices)) speechSelection - indices else speechSelection + indices
    }
    // 全屏目录：只用透明度进场（FullscreenFade），整窗不缩放、不下移。
    AnimatedReaderDialog(onDismiss = onClose,
        properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false),
        entrance = DialogEntrance.FullscreenFade) { overlay, dismiss ->
        ReaderDialogAppearance(settings)
        Surface(Modifier.fillMaxSize().testTag("reader_contents_fullscreen").then(overlay), color = colors.surface) {
            Column(Modifier.fillMaxSize().safeDrawingPadding()) {
                Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    ReaderContentsReturnButton(settings.nightMode, dismiss)
                    Column(Modifier.weight(1f).padding(horizontal = 8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text("目录", style = MaterialTheme.typography.titleLarge)
                        Text(book.title, style = MaterialTheme.typography.bodySmall,
                            color = colors.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    Text("${book.chapters.size} 章" + if (sections > 0) " · $sections 小节" else "",
                        style = MaterialTheme.typography.labelSmall, color = colors.onSurfaceVariant,
                        modifier = Modifier.padding(end = 16.dp))
                    onChapterRules?.let { callback ->
                        TextButton(onClick = callback, modifier = Modifier.testTag("reader_contents_rules")) { Text("规则") }
                    }
                    if (canGenerateSpeech) IconButton(onClick = {
                        selectingSpeech = true; speechSelection = emptySet()
                    }, enabled = !speechGenerationBusy, modifier = Modifier.testTag("reader_contents_generate_speech")) {
                        ReaderSpeechStatusIcon(speechBookComplete,
                            if (speechBookComplete) "全书当前音色语音已缓存" else "批量生成 AI 语音",
                            Modifier.testTag("reader_contents_book_speech_status"))
                    }
                }
                Row(Modifier.fillMaxWidth().padding(horizontal = 24.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text("二级目录", Modifier.weight(1f), style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
                    Switch(settings.hierarchicalContents, onHierarchyChange, modifier = Modifier.height(36.dp).testTag("reader_contents_hierarchy"))
                }
                HorizontalDivider()
                if (generation != null && onCancelSpeech != null) Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp),
                    horizontalArrangement = Arrangement.End) {
                    OutlinedButton(onClick = onCancelSpeech, modifier = Modifier.testTag("reader_contents_stop_speech"),
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp)) {
                        Text("中止本书转化", fontSize = 12.sp, fontWeight = FontWeight.Bold)
                    }
                }
                if (selectingSpeech && canGenerateSpeech) FlowRow(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp)
                    .testTag("reader_contents_speech_actions"), horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    FilledTonalButton(onClick = {
                        speechSelection = if (speechSelection.size == book.chapters.size) emptySet() else book.chapters.indices.toSet()
                    }, enabled = !speechGenerationBusy, modifier = Modifier.testTag("reader_contents_speech_select_all"),
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp)) {
                        Text(if (speechSelection.size == book.chapters.size) "全不选" else "全选", fontSize = 12.sp, fontWeight = FontWeight.Bold)
                    }
                    Button(onClick = { onGenerateSpeech?.invoke(speechSelection.toSet()) },
                        enabled = speechSelection.isNotEmpty() && !speechGenerationBusy,
                        modifier = Modifier.testTag("reader_contents_speech_generate"),
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp)) {
                        Text("已选 ${speechSelection.size} 章 · 生成", fontSize = 12.sp, fontWeight = FontWeight.Bold)
                    }
                    OutlinedButton(onClick = { selectingSpeech = false; speechSelection = emptySet() },
                        modifier = Modifier.testTag("reader_contents_speech_cancel"),
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp)) {
                        Text("取消", fontSize = 12.sp, fontWeight = FontWeight.Bold)
                    }
                }
                LazyColumn(Modifier.fillMaxWidth().weight(1f).testTag("reader_contents_list"), state = listState,
                    contentPadding = PaddingValues(bottom = 24.dp)) {
                    items(visibleEntries, key = { it.key }, contentType = { "chapter" }) { item ->
                        val selected = item.key == selectedKey
                        val group = hierarchical && item.key in groupKeys
                        val physical = book.chapters.getOrNull(item.chapter)?.id == item.key
                        Row(Modifier.fillMaxWidth().testTag("reader_contents_entry_${item.key}")
                            .clickable(interactionSource = rememberPressInteraction(), indication = null,
                                enabled = !selectingSpeech || !speechGenerationBusy) {
                                if (selectingSpeech && canGenerateSpeech) toggleSpeechChapters(if (group) item.groupChapters else setOf(item.chapter))
                                else onJump(item.chapter, item.startPage)
                            }
                            .padding(start = 24.dp + 16.dp * item.depth, end = 24.dp, top = 16.dp, bottom = 16.dp),
                            verticalAlignment = Alignment.CenterVertically) {
                            if (selectingSpeech && canGenerateSpeech && (book.mode == LibraryMode.NOVEL || item.depth == 0)) {
                                val indices = if (group) item.groupChapters else setOf(item.chapter)
                                Checkbox(speechSelection.containsAll(indices), { toggleSpeechChapters(indices) }, enabled = !speechGenerationBusy,
                                    modifier = Modifier.testTag(if (group) "reader_contents_select_group_${item.key}" else "reader_contents_select_${item.chapter}"))
                            }
                            Text(if (item.depth == 0) "${if (hierarchical) rootOrdinals[item.key] ?: item.chapter + 1 else item.chapter + 1}".padStart(2, '0') else "·",
                                Modifier.width(32.dp), fontSize = 12.sp, color = colors.onSurfaceVariant)
                            Text(item.title, Modifier.weight(1f), color = if (selected) colors.primary else colors.onSurface,
                                fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal,
                                maxLines = 2, overflow = TextOverflow.Ellipsis)
                            if (physical) {
                                val chapterProgress = generation?.chapterProgress?.get(item.chapter) ?: generation?.takeIf {
                                    item.chapter == it.chapterIndex
                                }?.let { com.eyue.reader.data.AiSpeechChapterProgress(it.chapterCompleted, it.chapterTotal) }
                                if (item.chapter in cachedSpeechChapters) ReaderSpeechStatusIcon(true, "本章当前音色语音已缓存",
                                    Modifier.padding(horizontal = 6.dp).size(22.dp).testTag("reader_contents_cached_speech_${item.chapter}"))
                                else if (generation != null && chapterProgress != null &&
                                    item.chapter !in generation.completedChapters) Column(Modifier.width(58.dp).padding(horizontal = 4.dp)
                                    .testTag("reader_contents_speech_progress_${item.chapter}"), horizontalAlignment = Alignment.CenterHorizontally) {
                                    val fraction = chapterProgress.total.takeIf { it > 0 }?.let {
                                        (chapterProgress.completed.toFloat() / it).coerceIn(0f, 1f)
                                    }
                                    Text(fraction?.let { "${(it * 100).toInt()}%" } ?: "准备中", fontSize = 11.sp, color = colors.primary)
                                    Box(Modifier.fillMaxWidth().height(2.dp).testTag("reader_contents_speech_progress_bar_${item.chapter}")) {
                                        if (fraction == null) LinearProgressIndicator(Modifier.fillMaxSize())
                                        else LinearProgressIndicator(progress = { fraction }, modifier = Modifier.fillMaxSize())
                                    }
                                    KubaiGlyphIcon(KubaiIcon.HEADPHONES, modifier = Modifier.padding(top = 3.dp).size(12.dp)
                                        .testTag("reader_contents_generating_speech_icon_${item.chapter}"))
                                } else if (generation != null && item.chapter in generation.selectedChapters &&
                                    item.chapter !in generation.completedChapters) Text("等待", Modifier.padding(horizontal = 6.dp)
                                    .testTag("reader_contents_speech_waiting_${item.chapter}"), fontSize = 11.sp, color = colors.onSurfaceVariant)
                                else if (item.chapter in otherCachedSpeechChapters) Column(Modifier.padding(horizontal = 6.dp)
                                    .testTag("reader_contents_other_cached_speech_${item.chapter}"), horizontalAlignment = Alignment.CenterHorizontally) {
                                    KubaiGlyphIcon(KubaiIcon.HEADPHONES, modifier = Modifier.size(16.dp))
                                    Text("其他配置", fontSize = 10.sp, color = colors.onSurfaceVariant)
                                }
                            }
                            if (group) IconButton(onClick = {
                                expandedGroups = if (item.key in expandedGroups) expandedGroups - item.key else expandedGroups + item.key
                            }, modifier = Modifier.size(32.dp).testTag("reader_contents_toggle_${item.key}")) {
                                SwordArrow(if (item.key in expandedGroups) SwordDirection.Down else SwordDirection.Right,
                                    contentDescription = if (item.key in expandedGroups) "收起${item.title}" else "展开${item.title}",
                                    dark = !colors.onSurface.luminanceIsDark())
                            }
                            if (selected) Text("在读", fontSize = 11.sp, color = colors.primary)
                        }
                    }
                }
            }
        }
    }
}

@Composable
internal fun ReaderPanelTitle(title: String, subtitle: String) {
    Column(Modifier.padding(start = 24.dp, end = 24.dp, bottom = 20.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(title, style = MaterialTheme.typography.headlineSmall)
        Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

internal fun readerSearchHighlight(text: String, query: String, color: Color): AnnotatedString {
    val result = AnnotatedString.Builder(text)
    if (query.isNotBlank()) {
        var from = 0
        while (from < text.length) {
            val found = text.indexOf(query, from, ignoreCase = true)
            if (found < 0) break
            result.addStyle(SpanStyle(background = color), found, found + query.length)
            from = found + query.length
        }
    }
    return result.toAnnotatedString()
}
