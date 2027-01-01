package com.eyue.reader.ui

import android.app.Activity
import android.content.*
import android.os.BatteryManager
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.*
import androidx.compose.foundation.interaction.DragInteraction
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.MenuBook
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.*
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.*
import androidx.compose.ui.text.input.OffsetMapping
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.*
import androidx.core.view.WindowCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.eyue.reader.data.Annotation
import com.eyue.reader.data.AnnotationKind
import com.eyue.reader.data.Book
import com.eyue.reader.data.BookFormat
import com.eyue.reader.data.BitmapLoader
import com.eyue.reader.data.Chapter
import com.eyue.reader.data.LibraryMode
import com.eyue.reader.data.PageSource
import com.eyue.reader.data.ReaderBackground
import com.eyue.reader.data.ReaderSettings
import com.eyue.reader.data.SourceFootnote
import com.eyue.reader.data.ReadingMode
import com.eyue.reader.data.AiSpeechConfig
import com.eyue.reader.data.UnderlineStyle
import com.eyue.reader.data.ChineseConversion
import com.eyue.reader.data.ChineseTextConverter
import com.eyue.reader.data.loadChapterContent
import com.eyue.reader.engine.ReaderAnchor
import com.eyue.reader.engine.ReaderDecoration
import com.eyue.reader.engine.ReaderSelection
import com.eyue.reader.engine.ReaderEngineException
import com.eyue.reader.engine.*
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import kotlinx.coroutines.Job
import kotlinx.coroutines.yield
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.roundToInt

internal data class ReaderTextPage(val start: Int, val end: Int, val imageIndex: Int = -1)
internal data class ReaderSearchResult(val chapter: Int, val page: Int, val offset: Int, val snippet: String,
    val query: String? = null, val options: ReaderSearchOptions = ReaderSearchOptions(),
    val changes: List<com.eyue.reader.data.TextReplacement> = emptyList())
internal data class ReaderSearchDraft(val query: String, val replacement: String, val options: ReaderSearchOptions = ReaderSearchOptions())
private enum class ReaderPanel { INTERFACE, SETTINGS, FONTS, SPACING, CONTENTS, SEARCH, ANNOTATIONS }
private data class ReaderReturnPosition(val chapter: Int, val page: Int, val offset: Int, val imagePath: String?,
    val imageIndex: Int?, val title: String, val progress: Float, val forward: Boolean)
private data class ReaderTextLayout(val result: TextLayoutResult, val offsets: OffsetMapping)

@OptIn(ExperimentalFoundationApi::class)
private val ReaderScrollBringIntoViewSpec = object : BringIntoViewSpec {
    override fun calculateScrollDistance(offset: Float, size: Float, containerSize: Float): Float = 0f
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalFoundationApi::class)
@Composable
internal fun ReaderScreen(
    book: Book,
    settings: ReaderSettings,
    annotations: List<Annotation>,
    onClose: () -> Unit,
    onProgress: (chapterIndex: Int, pageIndex: Int, characterOffset: Int, progress: Float, imagePath: String?) -> Unit,
    onSettings: (ReaderSettings) -> Unit,
    onAddAnnotation: (Annotation) -> Unit,
    onDeleteAnnotation: (String) -> Unit,
    onImportFont: () -> Unit,
    volumeEvents: Flow<Int>,
    onEditTxt: suspend (chapterIndex: Int, start: Int, end: Int, expected: String, replacement: String) -> Int? =
        { _, _, _, _, _ -> null },
    onChapterRules: () -> Unit = {},
    onImportBackground: () -> Unit = {},
    onSpeechSettings: () -> Unit = {},
    onGenerateSpeech: ((Set<Int>) -> Unit)? = null,
    speechGenerationBusy: Boolean = false,
    speechCacheConfig: AiSpeechConfig? = null,
    speechCacheRevision: Int = 0,
    onResetDefaults: () -> Unit = {},
    onReplaceMatch: ((ReaderSearchResult, String, String) -> Unit)? = null,
    onReplaceAll: ((String, String) -> Unit)? = null,
    textEditBusy: Boolean = false,
    resumeSearch: ReaderSearchDraft? = null,
    onSearchClosed: () -> Unit = {},
    speechGeneration: com.eyue.reader.data.AiSpeechBatchProgress? = null,
    onRoleSelection: ((String) -> Unit)? = null,
    onCancelSpeech: (() -> Unit)? = null,
    commonVoiceRoles: List<com.eyue.reader.data.BookVoiceRole>? = null,
    einkMode: Boolean = false,
    tabletDualPage: Boolean = false,
    hasUnsavedText: Boolean = false,
    saveProgress: com.eyue.reader.data.BookSaveProgress? = null,
    onSaveText: () -> Unit = {},
    onReaderAnchor: (String) -> Unit = {},
    onContentReady: () -> Unit = {},
    onSavePublication: (suspend (String) -> Unit)? = null,
    onReloadPublication: (suspend (String, Boolean, suspend () -> Boolean) -> Unit)? = null,
    onPreviewPublicationBatch: (suspend (List<String>) -> Unit)? = null
) {
    if (book.format !in setOf(BookFormat.EPUB, BookFormat.MOBI) || book.hasTextEdits) {
        LaunchedEffect(book.id, book.contentVersion) { com.eyue.reader.engine.FoliateEngine.discardRecent() }
    }
    if (book.format in setOf(BookFormat.EPUB, BookFormat.MOBI, BookFormat.PDF) && !book.hasTextEdits &&
        (book.sourcePath != null || book.sourceUri != null)) {
        EngineReaderScreen(book, settings, annotations, onClose, onReaderAnchor, onSettings,
            onAddAnnotation, onDeleteAnnotation, onImportFont, onImportBackground, onSpeechSettings, volumeEvents,
            onResetDefaults, onGenerateSpeech, speechGenerationBusy, speechCacheConfig, speechCacheRevision,
            speechGeneration, onCancelSpeech, commonVoiceRoles, onRoleSelection, einkMode, onReplaceMatch, textEditBusy, resumeSearch, onSearchClosed,
            onContentReady, onSavePublication, onReloadPublication,
            hasUnsavedText, saveProgress, onSaveText, onPreviewPublicationBatch)
        return
    }
    ReaderWindowPolicy(settings)
    val context = LocalContext.current
    var nativeDecorations by remember(book.id) { mutableStateOf<List<ReaderDecoration>>(emptyList()) }
    val nativeBaseAnnotations = annotations
    val annotations = remember(nativeBaseAnnotations, nativeDecorations) {
        if (nativeDecorations.isEmpty()) nativeBaseAnnotations else {
            val overlays = nativeDecorations.associateBy { it.id }
            nativeBaseAnnotations.map { annotation -> overlays[annotation.id]?.let { decoration ->
                annotation.copy(color = decoration.color.toLong() and 0xffffffffL,
                    kind = if (decoration.underline) AnnotationKind.UNDERLINE else AnnotationKind.HIGHLIGHT)
            } ?: annotation }
        }
    }
    val requestedSettings = settings
    // Compact settings remains composed underneath the font dialog. Both surfaces
    // share this reader-owned request generation, which also survives dialog dismissal.
    val fontSelection = rememberReaderFontSelection(requestedSettings, onSettings, book.id)
    // Typography is a committed presentation. New fonts/conversion/mode are prepared against
    // the current anchor before replacing it, so ready text never detours through a loader.
    var activeTypography by remember(book.id) { mutableStateOf(requestedSettings) }
    val activeReadingMode = activeTypography.readingMode
    val settings = requestedSettings.copy(readingMode = activeReadingMode,
        fontName = activeTypography.fontName, fontPath = activeTypography.fontPath,
        chineseConversion = activeTypography.chineseConversion)
    val showTextSave = hasUnsavedText || saveProgress != null
    val chineseDisplay by produceState<Pair<ChineseConversion, ChineseTextConverter?>?>(null, requestedSettings.chineseConversion) {
        value = requestedSettings.chineseConversion to ChineseTextConverter.load(context, requestedSettings.chineseConversion)
    }
    var committedConverter by remember(book.id) { mutableStateOf<ChineseTextConverter?>(null) }
    LaunchedEffect(chineseDisplay) {
        chineseDisplay?.takeIf { it.first == activeTypography.chineseConversion }?.let { committedConverter = it.second }
    }
    val chineseConverter = committedConverter.takeUnless { settings.chineseConversion == ChineseConversion.ORIGINAL }
    val requestedConverter = chineseDisplay?.takeIf { it.first == requestedSettings.chineseConversion }?.second
    val requestedConversionReady = requestedSettings.chineseConversion == ChineseConversion.ORIGINAL || requestedConverter != null
    val conversionReady = settings.chineseConversion == ChineseConversion.ORIGINAL || chineseConverter != null
    val importedBook = book
    val nativeTextSession = remember(importedBook.id, importedBook.contentVersion) {
        if (importedBook.format == BookFormat.TXT) NativeTextReaderSession(context, importedBook) else null
    }
    DisposableEffect(nativeTextSession) { onDispose { nativeTextSession?.close() } }
    var document by remember(book.id) { mutableStateOf<ReaderDocument?>(null) }
    val book = importedBook.copy(chapters = document?.chapters?.takeIf { it.size == importedBook.chapters.size } ?: importedBook.chapters)
    val chapterStore = remember(importedBook.id, importedBook.chapters, settings.useSourceCss) {
        ReaderChapterStore(context, importedBook, useSourceCss = settings.useSourceCss)
    }
    val latestChapterStore by rememberUpdatedState(chapterStore)
    val activity = remember(context) {
        generateSequence(context) { (it as? ContextWrapper)?.baseContext }.filterIsInstance<Activity>().firstOrNull()
    }
    val density = LocalDensity.current
    val dualPage = readerUseDualPage(tabletDualPage, settings.readingMode, LocalWindowInfo.current.containerSize, density)
    val layoutDirection = LocalLayoutDirection.current
    val view = LocalView.current
    val pointerConfiguration = LocalViewConfiguration.current
    val scope = rememberCoroutineScope()
    val lifecycleOwner = LocalLifecycleOwner.current
    var readerForeground by remember(lifecycleOwner) { mutableStateOf(lifecycleOwner.lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)) }
    val snackbar = remember { SnackbarHostState() }
    LaunchedEffect(snackbar) {
        snapshotFlow { snackbar.currentSnackbarData }.filterNotNull().collectLatest { message ->
            delay(1000)
            message.dismiss()
        }
    }
    val speechFactory = LocalReaderSpeechFactory.current
    val speech = remember(book.id, speechFactory) { speechFactory(context) }
    val nativeSpeechQueue = remember(book.id, speech) { NativeReaderSpeechQueue(scope, speech) }
    val mediaAudio = remember(book.id) { ReaderAudioSession(context, book.title) }
    val speaking by speech.playing.collectAsState()
    val speechError by speech.error.collectAsState()
    var speechResumePending by remember(book.id) { mutableStateOf(false) }
    var manualDrag by remember(book.id) { mutableStateOf(false) }
    var manualNavigationVersion by remember(book.id) { mutableIntStateOf(0) }
    var speechNavigationVersion by remember(book.id) { mutableIntStateOf(0) }
    var speechMoveCount by remember(book.id) { mutableIntStateOf(0) }
    var pendingSpeechLocation by remember(book.id) { mutableStateOf<Pair<ReaderSpeechSegment, Int>?>(null) }
    var speechOwnsPosition by remember(book.id) { mutableStateOf(false) }
    var speechSessionActive by remember(book.id) { mutableStateOf(false) }
    var restartSpeechForEngine by remember(book.id) { mutableStateOf(false) }
    var spokenLocation by remember(book.id) { mutableStateOf<Pair<ReaderSpeechSegment, Int>?>(null) }
    var followPagePrompt by remember(book.id) { mutableStateOf(false) }
    val latestNightMode by rememberUpdatedState(settings.nightMode)
    val latestTtsSpeed by rememberUpdatedState(settings.ttsSpeed)
    val latestTtsFollowPage by rememberUpdatedState(settings.ttsFollowPage)
    val raster = book.format == BookFormat.IMAGES || book.format == BookFormat.PDF ||
        book.mode == LibraryMode.COMIC && book.format in setOf(BookFormat.EPUB, BookFormat.MOBI)
    val directScroll = !raster && settings.readingMode == ReadingMode.SCROLL
    val editable = !raster && !book.cloudOnly && book.mode == LibraryMode.NOVEL &&
        book.format in setOf(BookFormat.TXT, BookFormat.EPUB, BookFormat.MOBI)
    var chapterIndex by remember(book.id) { mutableIntStateOf((nativeTextSession?.initialAnchor?.chapter ?: book.chapterIndex).coerceIn(0, (book.chapters.size - 1).coerceAtLeast(0))) }
    var pageIndex by remember(book.id) { mutableIntStateOf(book.pageIndex.coerceAtLeast(0)) }
    var characterOffset by remember(book.id) { mutableIntStateOf((nativeTextSession?.initialAnchor?.offset ?: book.characterOffset).coerceAtLeast(0)) }
    var positionImagePath by remember(book.id) { mutableStateOf(book.positionImagePath) }
    var initialPositionPending by remember(book.id) { mutableStateOf(true) }
    var restoreRequest by remember(book.id) { mutableIntStateOf(0) }
    var restoring by remember(book.id) { mutableStateOf(true) }
    var chromeVisible by remember(book.id) { mutableStateOf(false) }
    var progressDraft by remember(book.id) { mutableStateOf<Float?>(null) }
    var returnPosition by remember(book.id) { mutableStateOf<ReaderReturnPosition?>(null) }
    var toolbarHeight by remember { mutableIntStateOf(0) }
    var speechBarHeight by remember { mutableIntStateOf(0) }
    var panel by remember(book.id) { mutableStateOf<ReaderPanel?>(if (resumeSearch != null) ReaderPanel.SEARCH else null) }
    var selectedPassage by remember(book.id) { mutableStateOf<ReaderSelectedPassage?>(null) }
    var txtSelection by remember(book.id) { mutableStateOf<ReaderSelectedPassage?>(null) }
    var tappedNoteIds by remember(book.id) { mutableStateOf<List<String>>(emptyList()) }
    var tappedSourceFootnote by remember(book.id) { mutableStateOf<SourceFootnote?>(null) }
    var activeTextSelections by remember(book.id) { mutableStateOf<Set<Pair<Int, Int>>>(emptySet()) }
    var annotationAnchor by remember(book.id) { mutableStateOf(Rect.Zero) }
    var pointerAnchor by remember(book.id) { mutableStateOf<Rect?>(null) }
    var bodyCoordinates by remember { mutableStateOf<LayoutCoordinates?>(null) }
    var noteTapHandled by remember(book.id) { mutableStateOf(false) }
    var selectionReset by remember(book.id) { mutableIntStateOf(0) }
    var editorKind by remember { mutableStateOf(AnnotationKind.NOTE) }
    var noteDraft by remember { mutableStateOf("") }
    var markColor by remember { mutableStateOf(ReaderMarkColors.first().second) }
    var underlineStyle by remember { mutableStateOf(UnderlineStyle.STRAIGHT) }
    val searchState = remember(book.id, book.contentVersion) { ReaderSearchUiState(resumeSearch?.query.orEmpty(), resumeSearch?.options ?: ReaderSearchOptions()) }
    var searchReturn by remember(book.id, book.contentVersion) { mutableStateOf<ReaderReturnPosition?>(null) }
    var highlightQuery by remember(book.id) { mutableStateOf("") }
    var highlightMatch by remember(book.id, book.contentVersion) { mutableStateOf<ReaderSearchMatch?>(null) }
    var annotationQuery by remember(book.id) { mutableStateOf("") }
    var annotationKind by remember(book.id) { mutableStateOf<AnnotationKind?>(null) }
    var viewport by remember { mutableStateOf(IntSize.Zero) }
    val pageViewport = readerPageViewport(viewport, dualPage, density)
    var textPages by remember(book.id) { mutableStateOf(List(book.chapters.size) { emptyList<ReaderTextPage>() }) }
    var paginatedChapters by remember(book.id) { mutableStateOf<Set<Int>>(emptySet()) }
    var layoutGeneration by remember(book.id) { mutableIntStateOf(0) }
    var activeLayoutKey by remember(book.id) { mutableStateOf<List<Any?>?>(null) }
    var preparedLayoutGeneration by remember(book.id) { mutableIntStateOf(-1) }
    var restoredLayoutGeneration by remember(book.id) { mutableIntStateOf(-1) }
    var lastPagePending by remember(book.id) { mutableStateOf(false) }
    var layoutImageHint by remember(book.id) { mutableStateOf<Int?>(null) }
    var speechPreparation by remember(book.id) { mutableStateOf<Job?>(null) }
    var speechTexts by remember(book.id) { mutableStateOf<List<String>>(emptyList(), referentialEqualityPolicy()) }
    var speechSpeedDraft by remember(settings.ttsSpeed) { mutableFloatStateOf(settings.ttsSpeed) }
    var reflowing by remember(book.id) { mutableStateOf(false) }
    var paginationError by remember(book.id) { mutableStateOf<String?>(null) }
    val listState = rememberLazyListState()
    val scrolling by remember { derivedStateOf { listState.isScrollInProgress } }
    val textLayouts = remember(book.id, settings.fontSize, settings.fontPath, settings.fontName,
        settings.bold, settings.lineHeight, settings.letterSpacing, settings.paragraphSpacing, chineseConverter, pageViewport, settings.readingMode,
        density, layoutDirection, settings.useSourceCss, settings.marginLeft, settings.marginRight, settings.marginTop,
        settings.marginBottom) { linkedMapOf<Pair<Int, Int>, ReaderTextLayout>() }
    // Heights are a lightweight layout index; they do not retain text or TextLayoutResult.
    val scrollBlockHeights = remember(textLayouts) { mutableMapOf<Pair<Int, Int>, Int>() }
    val measurer = rememberTextMeasurer(cacheSize = 0)
    val layoutSpec = remember(settings.fontPath, settings.fontName, settings.fontSize, settings.bold,
        settings.lineHeight, settings.letterSpacing, density, layoutDirection, pageViewport,
        settings.marginLeft, settings.marginRight, settings.marginTop, settings.marginBottom) {
        readerLayoutSpec(settings, density, layoutDirection, pageViewport)
    }
    val colors = MaterialTheme.colorScheme
    val palette = readerPalette(settings.background, settings.nightMode, colors, einkMode, settings.blackText)
    val background = palette.background
    val backgroundPath = settings.backgroundImagePath.takeIf {
        settings.background == ReaderBackground.IMAGE && !settings.nightMode && !einkMode
    }
    val backgroundImage by produceState<androidx.compose.ui.graphics.ImageBitmap?>(null, backgroundPath) {
        value = withContext(Dispatchers.IO) { backgroundPath?.let { path ->
            runCatching { BitmapLoader.decodeBounded(File(path), 1440, 2880, 2_000_000)?.asImageBitmap() }.getOrNull()
        } }
    }
    val foreground = palette.foreground
    val loadingMotion = LocalAppMotionEnabled.current && !einkMode
    var hasPresentedContent by remember(book.id) { mutableStateOf(false) }
    var paintedTextRevision by remember(book.id) { mutableIntStateOf(-1) }
    var txtEditFrame by remember(book.id) { mutableStateOf<ImageBitmap?>(null) }
    val muted = palette.secondary
    val textStyle = layoutSpec.textStyle.copy(color = foreground)
    val textWidth = layoutSpec.textWidth
    val textHeight = layoutSpec.textHeight
    fun layoutKey(candidate: ReaderSettings, spec: ReaderLayoutSpec, converter: ChineseTextConverter?): List<Any?> = listOf(importedBook.id,
        importedBook.contentVersion, importedBook.chapters, spec.textWidth, spec.textHeight, candidate.fontSize,
        candidate.lineHeight, candidate.letterSpacing, candidate.paragraphSpacing, candidate.fontPath, candidate.fontName,
        candidate.bold, density, layoutDirection, candidate.readingMode, candidate.chineseConversion, converter, candidate.useSourceCss,
        candidate.marginLeft, candidate.marginRight, candidate.marginTop, candidate.marginBottom)
    val currentLayoutKey = layoutKey(settings, layoutSpec, chineseConverter)
    val requestedDualPage = readerUseDualPage(tabletDualPage, requestedSettings.readingMode,
        LocalWindowInfo.current.containerSize, density)
    val requestedSpec = remember(requestedSettings, density, layoutDirection, requestedDualPage, viewport) {
        readerLayoutSpec(requestedSettings, density, layoutDirection,
            readerPageViewport(viewport, requestedDualPage, density))
    }
    val requestedLayoutKey = layoutKey(requestedSettings, requestedSpec, requestedConverter)
    val chapter = book.chapters.getOrNull(chapterIndex)
    val chapterTitle = chapter?.let { readerChapterTitle(it, pageIndex) }.orEmpty()
    val progressLabels by key(importedBook.chapters) {
        produceState<List<String>>(emptyList(), chromeVisible) {
            if (value.isEmpty() && chromeVisible) value = withContext(Dispatchers.Default) {
                readerContentsBreadcrumbs(importedBook.chapters)
            }
        }
    }
    val previewChapterIndex = if (!raster) progressDraft?.let { document?.scrollIndex?.location(it)?.chapter } ?: chapterIndex else chapterIndex
    val progressTitle = progressLabels.getOrNull(previewChapterIndex) ?: chapterTitle

    val currentText = document?.text?.getOrNull(chapterIndex).orEmpty()
    val currentPages = textPages.getOrNull(chapterIndex).orEmpty()
    val pageCounts = remember(raster, book.chapters, textPages, directScroll) {
        if (raster) book.chapters.map { it.pages.size }
        else textPages.map { if (directScroll) it.size.coerceAtLeast(1) else it.size }
    }
    val chapterStarts = remember(pageCounts) { pageCounts.runningFold(0, Int::plus).dropLast(1) }
    val chapterPageCount = pageCounts.getOrNull(chapterIndex) ?: 0
    val totalPages = remember(pageCounts) { pageCounts.sum() }
    val visiblePageEnd = readerVisiblePageEnd(pageIndex, chapterPageCount, dualPage)
    val globalPage = (chapterStarts.getOrNull(chapterIndex) ?: 0) + visiblePageEnd
    val scrollPageProgress = if (directScroll) rememberReaderPageProgress(importedBook, settings, layoutSpec,
        chapterIndex, characterOffset, currentPages.getOrNull(pageIndex)?.imageIndex?.takeIf { it >= 0 }) else null
    val atScrollEnd by remember(directScroll, totalPages, listState) { derivedStateOf {
        directScroll && document?.readyChapters?.contains(book.chapters.lastIndex) == true && totalPages > 0 && listState.layoutInfo.totalItemsCount == totalPages &&
            listState.layoutInfo.visibleItemsInfo.isNotEmpty() && !listState.canScrollForward
    } }
    val atPagedEnd = !raster && !directScroll && chapterIndex == book.chapters.lastIndex &&
        chapterIndex in paginatedChapters && chapterPageCount > 0 && visiblePageEnd == chapterPageCount
    val progress = if (atScrollEnd || atPagedEnd) 1f else if (!raster) document?.scrollIndex?.progress(chapterIndex, characterOffset,
        currentPages.getOrNull(pageIndex)?.imageIndex?.takeIf { it >= 0 }) ?: book.progress
        else if (totalPages > 0) (globalPage.toFloat() / totalPages).coerceIn(0f, 1f) else book.progress
    // 032 全书滚动条的三样东西（刻度、当前刻度、拖动气泡）必须和 AppScrollThumb 的拇指同源：
    // 拇指的比例来自 LazyListState 的 item 下标（见 AppScrollThumb 的 lazyScrollThumbMetrics，
    // firstVisibleItemIndex × 平均项高 /(总项高 − 视口)），所以刻度也走 item 下标 —— 滚动视图里
    // 一个 item 就是一段正文块或一页图，pageCounts 的累加既是「各章起始 item 下标」（chapterStarts）
    // 也是「全书 item 总数」（totalPages），chapterStarts / totalPages 就是各章刻度。
    // 早先这里优先用 ReaderScrollIndex 的字符权重：那是 progress / seekProgress 的坐标系
    // （文字多、图多的章权重完全不同），和拇指的条目坐标不同源，于是插图多的书刻度会偏离拇指、
    // dragLabel 报的章名也和拇指所指对不上。百分比仍看底栏与气泡里的那行字。
    // 残留（属 AppScrollThumb.kt，未动）：拇指位置是 (index·平均项高)/(总项高−视口)、并沿
    // travel(= 轨道−拇指长) 走，刻度按 index/totalItems 且沿整条轨道画，两者仍差一个视口/拇指长
    // 的余量；做到严格重合要在 AppScrollThumb 内部按同一几何换算。
    val scrollMarks: List<Float> = remember(directScroll, chapterStarts, totalPages) {
        if (!directScroll || totalPages <= 0) emptyList()
        else chapterStarts.map { (it.toFloat() / totalPages).coerceIn(0f, 1f) }
    }
    // AppScrollThumb 拿 ε 在 marks 里找"当前项"来加粗，所以 activeMark 传当前章的刻度本身，
    // 而不是连续的字节进度 —— 连续进度对不上任何刻度，永远点不亮。百分比仍看右下角那行字。
    val scrollMark = scrollMarks.getOrNull(chapterIndex)
    val scrollThumbLabel: (Float) -> String? = { fraction ->
        if (scrollMarks.isEmpty()) null else {
            val target = scrollMarks.indexOfLast { it <= fraction }.coerceAtLeast(0)
            val raw = book.chapters.getOrNull(target)?.title.orEmpty().trim().ifBlank { "第 ${target + 1} 章" }
            "${if (raw.length > 14) raw.take(13) + "…" else raw} · ${(fraction * 100).roundToInt()}%"
        }
    }
    val currentPageRange = currentPages.getOrNull(pageIndex)
    val currentBookmarks = annotations.filter { item ->
        item.bookId == book.id && item.chapterIndex == chapterIndex && item.kind == AnnotationKind.BOOKMARK &&
            if (raster) item.pageIndex == pageIndex else currentPageRange?.let {
                if (it.imageIndex >= 0) book.chapters[chapterIndex].inlineImages.getOrNull(it.imageIndex)?.path?.let { path ->
                    item.imagePath == path && item.characterOffset == it.start &&
                        (book.chapters[chapterIndex].inlineImages.count { image -> image.offset == it.start && image.path == path } <= 1 || item.pageIndex == pageIndex)
                } == true
                else item.imagePath == null && item.characterOffset >= it.start && (item.characterOffset < it.end ||
                    (pageIndex == currentPages.lastIndex && item.characterOffset == it.end))
            } == true
    }
    val windowHeight = LocalWindowInfo.current.containerSize.height
    // 阅读设置面板与引擎阅读页保持同一高度：设置项多，半屏会把内容压成一条窄缝。
    val settingsSheetHeight = with(density) { windowHeight.toDp() * .74f }

    fun publishChapter(index: Int, loaded: ReaderLoadedChapter, owner: ReaderChapterStore = chapterStore) {
        if (latestChapterStore !== owner) return
        val current = document ?: return
        if (index !in current.text.indices || index !in current.chapters.indices) return
        if (index in current.readyChapters && current.text[index] === loaded.text) return
        val visible = if (directScroll) listState.layoutInfo.visibleItemsInfo.mapNotNull {
            (it.key as? String)?.substringBefore(':')?.toIntOrNull()
        }.toSet() else emptySet()
        val pinned = activeTextSelections.map { it.first }.toSet() + listOfNotNull(selectedPassage?.chapter, txtSelection?.chapter)
        document = current.withLoadedChapter(index, loaded, importedBook.chapters,
            visible + pinned + setOf(chapterIndex - 1, chapterIndex, chapterIndex + 1))
    }

    fun pauseSpeech() { speechPreparation?.cancel(); speechPreparation = null; speechResumePending = false; pendingSpeechLocation = null; speechOwnsPosition = false; if (!nativeSpeechQueue.pause() && !speech.pause()) speech.stop(); mediaAudio.pause() }
    fun stopSpeech() { pauseSpeech(); nativeSpeechQueue.stop(); mediaAudio.stop(); speechTexts = emptyList(); speechSessionActive = false; spokenLocation = null; followPagePrompt = false }
    fun dismissAnnotationBubble() {
        if (selectedPassage != null || tappedNoteIds.isNotEmpty() || tappedSourceFootnote != null || activeTextSelections.isNotEmpty()) {
            selectedPassage = null; tappedNoteIds = emptyList(); tappedSourceFootnote = null; activeTextSelections = emptySet(); selectionReset++
        }
    }
    fun textSelectionChanged(sourceChapter: Int, sourcePage: Int, active: Boolean) {
        val key = sourceChapter to sourcePage
        activeTextSelections = if (active) activeTextSelections + key else activeTextSelections - key
    }
    fun pauseSpeechForNavigation() {
        dismissAnnotationBubble()
        manualNavigationVersion++
        pendingSpeechLocation = null
        speechOwnsPosition = false
        if (speechSessionActive && !latestTtsFollowPage) { followPagePrompt = true; return }
        if (speech.playing.value || nativeSpeechQueue.active.value || speechPreparation?.isActive == true || mediaAudio.pending != null) {
            speechResumePending = true
            speechPreparation?.cancel(); speechPreparation = null
            if (!nativeSpeechQueue.pause() && !speech.pause()) speech.stop()
            mediaAudio.pause()
        }
    }

    fun locatePage(chapterNumber: Int, offset: Int, imagePath: String? = null, imageIndexHint: Int? = null, pageHint: Int = 0): Int {
        val pages = textPages.getOrNull(chapterNumber).orEmpty()
        if (imagePath != null) {
            val matches = pages.indices.filter { index -> pages[index].imageIndex >= 0 &&
                book.chapters.getOrNull(chapterNumber)?.inlineImages?.getOrNull(pages[index].imageIndex)?.path == imagePath }
            val atOffset = matches.filter { pages[it].start == offset }
            atOffset.firstOrNull { pages[it].imageIndex == imageIndexHint }?.let { return it }
            atOffset.firstOrNull { it == pageHint }?.let { return it }
            (atOffset.firstOrNull() ?: matches.firstOrNull())?.let { return it }
        }
        return pages.indexOfLast { it.imageIndex < 0 && it.start <= offset }.coerceAtLeast(0)
    }

    fun jump(chapterNumber: Int, pageNumber: Int = 0, offset: Int = 0, imagePath: String? = null, imageIndexHint: Int? = null,
             fromSpeech: Boolean = false) {
        if (!fromSpeech) { highlightQuery = ""; highlightMatch = null; pauseSpeechForNavigation() }
        lastPagePending = false
        initialPositionPending = false
        restoring = true
        chapterIndex = chapterNumber.coerceIn(0, (book.chapters.size - 1).coerceAtLeast(0))
        if (!raster && (document?.readyChapters?.contains(chapterIndex) != true || !directScroll && chapterIndex !in paginatedChapters))
            reflowing = true
        characterOffset = offset.coerceAtLeast(0)
        positionImagePath = imagePath
        pageIndex = if (raster) pageNumber.coerceIn(0, (pageCounts.getOrNull(chapterIndex)?.minus(1) ?: 0).coerceAtLeast(0))
            else locatePage(chapterIndex, characterOffset, imagePath, imageIndexHint, pageNumber)
        restoreRequest++
    }
    fun jumpPage(chapterNumber: Int, pageNumber: Int) {
        val page = textPages.getOrNull(chapterNumber)?.getOrNull(pageNumber)
        val imagePath = page?.imageIndex?.takeIf { it >= 0 }?.let { book.chapters[chapterNumber].inlineImages[it].path }
        jump(chapterNumber, pageNumber, page?.start ?: 0, imagePath, page?.imageIndex)
    }
    var contentsJump by remember(book.id) { mutableStateOf<Job?>(null) }
    val latestContentsLayout by rememberUpdatedState(currentLayoutKey)
    val latestContentsRequestedLayout by rememberUpdatedState(requestedLayoutKey)
    LaunchedEffect(panel) {
        if (panel != ReaderPanel.CONTENTS) { contentsJump?.cancel(); contentsJump = null }
    }
    fun jumpFromContents(target: Int, targetPage: Int) {
        if (target !in book.chapters.indices) return
        contentsJump?.cancel()
        contentsJump = scope.launch {
            val owner = chapterStore
            val layout = currentLayoutKey
            val generation = layoutGeneration
            val navigation = restoreRequest
            fun ownsPreparation() = panel == ReaderPanel.CONTENTS && latestChapterStore === owner &&
                latestContentsLayout == layout && latestContentsRequestedLayout == layout &&
                layoutGeneration == generation && restoreRequest == navigation && readerForeground
            try {
                if (!ownsPreparation()) return@launch
                if (!raster) {
                    val loaded = owner.load(target)
                    currentCoroutineContext().ensureActive()
                    if (!ownsPreparation()) return@launch
                    val workerDensity = Density(density.density, density.fontScale)
                    val pages = if (directScroll) loaded.blocks else
                        textPages[target].takeIf { target in paginatedChapters }
                            ?: readerCachedChapterPages(context, importedBook, target, settings, workerDensity,
                                layoutDirection, textWidth, textHeight, loaded.text, loaded.chapter) {
                                readerPaginate(context, listOf(loaded.text), textStyle, workerDensity, layoutDirection,
                                    textWidth, textHeight, inlineImages = listOf(loaded.chapter.inlineImages),
                                    sourceStyles = listOf(loaded.styles), paragraphSpacing = settings.paragraphSpacing,
                                    chineseConverter = chineseConverter).single()
                            }
                    currentCoroutineContext().ensureActive()
                    if (!ownsPreparation()) return@launch
                    check(pages.all { readerPageFitsText(loaded.text, it) }) { "分页与正文不一致" }
                    // The contents screen owns preparation. Publish the target's coherent text
                    // and pages before changing chapterIndex, so navigation never exposes a loader.
                    publishChapter(target, loaded, owner)
                    textPages = textPages.toMutableList().apply { this[target] = pages }
                    if (!directScroll) paginatedChapters = paginatedChapters + target
                }
                if (!ownsPreparation()) return@launch
                jumpPage(target, targetPage)
                val token = restoreRequest
                // Retain the real directory until the existing exact-position restore finishes.
                // Closing/reopening, a new click, layout changes or another navigation revoke it.
                snapshotFlow { !restoring || restoreRequest != token || panel != ReaderPanel.CONTENTS ||
                    latestChapterStore !== owner || latestContentsLayout != layout ||
                    latestContentsRequestedLayout != layout || layoutGeneration != generation || !readerForeground }
                    .first { it }
                currentCoroutineContext().ensureActive()
                if (!restoring && restoreRequest == token && panel == ReaderPanel.CONTENTS &&
                    latestChapterStore === owner && latestContentsLayout == layout &&
                    latestContentsRequestedLayout == layout && layoutGeneration == generation && readerForeground) panel = null
            } catch (cancelled: CancellationException) { throw cancelled }
            catch (failure: Exception) { snackbar.showSnackbar(failure.message ?: "章节打开失败，请重试") }
        }
    }
    fun jumpChapter(direction: Int) {
        val target = chapterIndex + direction
        if (target in book.chapters.indices && !reflowing && !restoring) jumpPage(target, 0)
    }
    fun rememberLayout(sourceChapter: Int, sourcePage: Int, layout: TextLayoutResult, sourceDocument: ReaderDocument?,
                       sourcePages: List<List<ReaderTextPage>>, generation: Int, owner: ReaderChapterStore) {
        if (generation != layoutGeneration || latestChapterStore !== owner) return
        val content = readerPageSource(sourceDocument, sourcePages, sourceChapter, sourcePage) ?: return
        val source = content.text
        val page = content.page
        val offsets = readerParagraphText(AnnotatedString(readerPageText(source, page)), textStyle, settings.paragraphSpacing, chineseConverter, source, page.start).offsetMapping
        textLayouts[sourceChapter to sourcePage] = ReaderTextLayout(layout, offsets)
        if (textLayouts.size > 16) textLayouts.remove(textLayouts.keys.first())
    }
    fun syncScrollPosition(index: Int, scrollOffset: Int) {
        if (totalPages == 0) return
        // Loading preceding chapters changes item counts before the list has remeasured.
        // Its visible key still identifies the chapter/block actually on screen.
        val visibleKey = listState.layoutInfo.visibleItemsInfo.firstOrNull { it.index == index }?.key as? String ?: return
        val parts = visibleKey.split(':', limit = 2)
        val visibleChapter = parts.getOrNull(0)?.toIntOrNull()?.takeIf { it in book.chapters.indices } ?: return
        val visiblePage = parts.getOrNull(1)?.toIntOrNull() ?: return
        val visibleDestination = visiblePage.coerceIn(0, (pageCounts[visibleChapter] - 1).coerceAtLeast(0))
        val content = if (raster) null else {
            readerPageSource(document, textPages, visibleChapter, visibleDestination) ?: return
        }
        val previousPage = pageIndex
        val previousChapter = chapterIndex
        chapterIndex = visibleChapter
        pageIndex = visibleDestination
        characterOffset = if (raster) { if (previousPage == pageIndex) characterOffset else 0 } else {
            val source = content!!
            val page = source.page
            positionImagePath = page.imageIndex.takeIf { it >= 0 }?.let { source.chapter.inlineImages[it].path }
            val text = source.text
            val measured = textLayouts[chapterIndex to pageIndex] ?: page.takeIf { it.imageIndex < 0 }?.let {
                val rendered = readerParagraphText(source.styles?.apply(text, it.start, it.end, textStyle)
                    ?: AnnotatedString(readerPageText(text, it)), textStyle, settings.paragraphSpacing, chineseConverter, text, it.start)
                ReaderTextLayout(measurer.measure(rendered.text, style = textStyle, constraints = Constraints(maxWidth = textWidth)), rendered.offsetMapping).also { measured ->
                    textLayouts[chapterIndex to pageIndex] = measured
                    if (textLayouts.size > 16) textLayouts.remove(textLayouts.keys.first())
                }
            }
            (page.start + (measured?.let { it.offsets.transformedToOriginal(it.result.getOffsetForPosition(Offset(0f, scrollOffset.toFloat()))) } ?: 0)).coerceAtMost(page.end)
        }
        if (raster) { positionImagePath = null; if (previousChapter != chapterIndex) characterOffset = 0 }
    }
    val latestSyncScrollPosition by rememberUpdatedState { syncScrollPosition(listState.firstVisibleItemIndex, listState.firstVisibleItemScrollOffset) }
    val latestCommitPosition by rememberUpdatedState {
        if (totalPages > 0 && !reflowing && !restoring && preparedLayoutGeneration == layoutGeneration &&
            restoredLayoutGeneration == layoutGeneration && activeLayoutKey == currentLayoutKey) {
            if (settings.readingMode == ReadingMode.SCROLL && !speechOwnsPosition) latestSyncScrollPosition()
            val visiblePages = textPages.getOrNull(chapterIndex).orEmpty()
            val exactProgress = if (atScrollEnd || atPagedEnd) 1f else if (!raster)
                document?.scrollIndex?.progress(chapterIndex, characterOffset,
                    visiblePages.getOrNull(pageIndex)?.imageIndex?.takeIf { it >= 0 }) ?: book.progress
                else if (totalPages > 0) (((chapterStarts.getOrNull(chapterIndex) ?: 0) +
                    readerVisiblePageEnd(pageIndex, pageCounts.getOrNull(chapterIndex) ?: 0, dualPage)).toFloat() / totalPages).coerceIn(0f, 1f)
                else book.progress
            onProgress(chapterIndex, pageIndex, characterOffset, exactProgress, positionImagePath)
            nativeTextSession?.publish(chapterIndex, characterOffset)?.let { onReaderAnchor(it.encode()) }
        }
    }
    fun closeReader() {
        // A back press can arrive between sampled scroll updates. Commit the actual viewport
        // before the owner clears activeBookId and flushes the position store.
        latestCommitPosition()
        stopSpeech()
        onClose()
    }
    fun seekGlobal(page: Int) {
        if (totalPages == 0) return
        var remainder = page.coerceIn(0, totalPages - 1)
        for (index in pageCounts.indices) {
            if (remainder < pageCounts[index]) {
                jumpPage(index, remainder)
                return
            }
            remainder -= pageCounts[index]
        }
    }
    fun seekProgress(fraction: Float) {
        val previousImage = currentPageRange?.imageIndex?.takeIf { it >= 0 }
        fun rememberReturn(forward: Boolean) {
            returnPosition = ReaderReturnPosition(chapterIndex, pageIndex, characterOffset, positionImagePath,
                previousImage, chapterTitle, progress, forward)
        }
        if (raster) {
            if (totalPages == 0) return
            val target = (fraction * (totalPages - 1)).roundToInt()
            if (target == globalPage - 1) return
            rememberReturn(target < globalPage - 1)
            seekGlobal(target)
        } else {
            val target = document?.scrollIndex?.location(fraction) ?: return
            if (target.chapter == chapterIndex && target.offset == characterOffset && target.imageIndex == previousImage) return
            val forward = when {
                target.chapter != chapterIndex -> target.chapter < chapterIndex
                target.offset != characterOffset -> target.offset < characterOffset
                else -> (target.imageIndex ?: Int.MAX_VALUE) < (previousImage ?: Int.MAX_VALUE)
            }
            rememberReturn(forward)
            val imagePath = target.imageIndex?.let { book.chapters[target.chapter].inlineImages[it].path }
            jump(target.chapter, offset = target.offset, imagePath = imagePath, imageIndexHint = target.imageIndex)
        }
    }
    fun move(direction: Int) {
        if (book.chapters.isEmpty() || document == null || reflowing || restoring) return
        highlightQuery = ""; highlightMatch = null
        pauseSpeechForNavigation()
        chromeVisible = false
        if (settings.readingMode == ReadingMode.SCROLL &&
            (direction > 0 && listState.canScrollForward || direction < 0 && listState.canScrollBackward)) {
            speechMoveCount++
            scope.launch {
                try {
                    if (einkMode) listState.scrollBy(viewport.height * 0.82f * direction)
                    else listState.animateScrollBy(viewport.height * 0.82f * direction)
                }
                finally { speechMoveCount-- }
            }
            return
        }
        val adjacent = readerAdjacentPage(chapterIndex, pageIndex, pageCounts, direction, dualPage)
        when {
            adjacent != null && adjacent.chapter == chapterIndex -> jumpPage(adjacent.chapter, adjacent.page)
            adjacent != null && direction > 0 -> jumpPage(adjacent.chapter, adjacent.page)
            adjacent != null -> {
                val previous = chapterIndex - 1
                val needsLastPage = !raster && !directScroll && previous !in paginatedChapters
                jumpPage(previous, adjacent.page)
                lastPagePending = needsLastPage
            }
            else -> scope.launch { snackbar.showSnackbar(if (direction > 0) "已到全书末尾" else "已到全书开头") }
        }
    }
    fun openPanel(value: ReaderPanel) {
        dismissAnnotationBubble()
        if (value == ReaderPanel.CONTENTS) scope.launch { listState.stopScroll() }
        panel = value; chromeVisible = false
    }
    fun tapPage() {
        if (panel == ReaderPanel.INTERFACE || panel == ReaderPanel.SETTINGS) { panel = null; chromeVisible = false }
        else chromeVisible = !chromeVisible
    }
    fun toggleBookmark() {
        if (currentBookmarks.isNotEmpty()) {
            currentBookmarks.forEach { onDeleteAnnotation(it.id) }
            scope.launch { snackbar.showSnackbar("已移除本页书签") }
        } else {
            val text = if (raster) document?.pageText?.getOrNull(chapterIndex)?.getOrNull(pageIndex).orEmpty() else currentText
            val offset = characterOffset.coerceIn(0, text.length)
            onAddAnnotation(Annotation(bookId = book.id, chapterIndex = chapterIndex, pageIndex = pageIndex,
                characterOffset = characterOffset, quote = if (positionImagePath != null) "正文插图" else text.substring(offset, minOf(text.length, offset + 180)),
                kind = AnnotationKind.BOOKMARK, imagePath = positionImagePath,
                readerAnchor = nativeTextSession?.anchor(chapterIndex, characterOffset)?.encode()))
            scope.launch { snackbar.showSnackbar("已添加书签") }
        }
    }
    fun openSelection(selection: ReaderSelectedPassage, kind: AnnotationKind,
        color: Long = ReaderMarkColors.first().second, style: UnderlineStyle = UnderlineStyle.STRAIGHT) {
        tappedNoteIds = emptyList()
        tappedSourceFootnote = null
        selectedPassage = selection.copy(anchor = selection.anchor ?: pointerAnchor)
        editorKind = kind
        noteDraft = ""
        // The sheet already collected these, so keep them instead of resetting to defaults.
        markColor = color
        underlineStyle = style
        chromeVisible = false
    }
    fun openTxtEditor(selection: ReaderSelectedPassage) {
        latestCommitPosition()
        pauseSpeech()
        selectedPassage = null
        tappedNoteIds = emptyList()
        tappedSourceFootnote = null
        selectionReset++
        txtSelection = selection
        panel = null
        chromeVisible = false
    }
    fun showNotes(notes: List<Annotation>, anchor: Rect?): Boolean {
        if (notes.isEmpty()) return false
        selectionReset++
        selectedPassage = null
        tappedSourceFootnote = null
        annotationAnchor = anchor ?: pointerAnchor ?: Rect(view.width / 2f, view.height / 2f, view.width / 2f + 1, view.height / 2f + 1)
        tappedNoteIds = notes.map { it.id }
        chromeVisible = false
        return true
    }
    fun tapText(sourceChapter: Int, offset: Int, anchor: Rect) {
        val footnote = readerSourceFootnoteAt(document?.chapters?.getOrNull(sourceChapter)?.sourceFootnotes.orEmpty(), offset)
        if (footnote != null) {
            selectedPassage = null; tappedNoteIds = emptyList(); selectionReset++
            annotationAnchor = anchor; tappedSourceFootnote = footnote; noteTapHandled = true
            return
        }
        val sourceText = document?.text?.getOrNull(sourceChapter).orEmpty()
        if (showNotes(readerTextAnnotations(sourceText, annotations, book.id, sourceChapter, offset), anchor)) noteTapHandled = true
    }
    fun tapImage(sourceChapter: Int, sourcePage: Int, sourceOffset: Int = 0, imagePath: String? = null) {
        val footnote = imagePath?.let { readerSourceFootnoteAt(document?.chapters?.getOrNull(sourceChapter)?.sourceFootnotes.orEmpty(), sourceOffset, it) }
        if (footnote != null) {
            selectedPassage = null; tappedNoteIds = emptyList(); selectionReset++
            annotationAnchor = pointerAnchor ?: Rect(view.width / 2f, view.height / 2f, view.width / 2f + 1, view.height / 2f + 1)
            tappedSourceFootnote = footnote; noteTapHandled = true
            return
        }
        val notes = annotations.filter { item -> item.bookId == book.id && item.chapterIndex == sourceChapter &&
            item.kind != AnnotationKind.BOOKMARK && (item.kind != AnnotationKind.NOTE || item.note.isNotBlank()) &&
            if (imagePath == null) item.imagePath == null && item.pageIndex == sourcePage
            else item.imagePath == imagePath && item.characterOffset == sourceOffset }
        if (showNotes(notes, pointerAnchor)) noteTapHandled = true else tapPage()
    }
    fun imageSelection(sourceChapter: Int, sourcePage: Int) {
        val text = document?.pageText?.getOrNull(sourceChapter)?.getOrNull(sourcePage).orEmpty()
        openSelection(ReaderSelectedPassage(sourceChapter, sourcePage, 0, text.length, text.take(180), raster = true), AnnotationKind.NOTE)
    }
    fun inlineImageSelection(sourceChapter: Int, sourcePage: Int, page: ReaderTextPage) {
        val image = book.chapters[sourceChapter].inlineImages[page.imageIndex]
        openSelection(ReaderSelectedPassage(sourceChapter, sourcePage, page.start, page.end,
            "正文插图", raster = true, imagePath = image.path), AnnotationKind.NOTE)
    }
    fun followSpeech(segment: ReaderSpeechSegment, offset: Int) {
        spokenLocation = segment to offset
        if (!settings.ttsFollowPage) return
        val loadedDocument = document ?: return
        if (speechResumePending || manualDrag) return
        if (selectedPassage != null || tappedNoteIds.isNotEmpty() || activeTextSelections.isNotEmpty()) {
            pendingSpeechLocation = segment to offset
            return
        }
        if (!readerForeground || reflowing || settings.readingMode == ReadingMode.SCROLL && restoring) {
            pendingSpeechLocation = segment to offset
            return
        }
        pendingSpeechLocation = null
        val targetChapter = segment.chapter.coerceIn(0, book.chapters.lastIndex)
        if (!raster && (targetChapter !in loadedDocument.readyChapters || !directScroll && targetChapter !in paginatedChapters)) {
            pendingSpeechLocation = segment to offset
            chapterIndex = targetChapter
            characterOffset = offset
            restoring = true
            return
        }
        val targetText = if (raster) document?.pageText?.getOrNull(targetChapter)?.getOrNull(segment.page).orEmpty()
            else document?.text?.getOrNull(targetChapter).orEmpty()
        val targetOffset = offset.coerceIn(0, targetText.length)
        val targetPage = if (raster) segment.page else locatePage(targetChapter, targetOffset)
        characterOffset = targetOffset
        positionImagePath = null
        if (settings.readingMode != ReadingMode.SCROLL) {
            chapterIndex = targetChapter
            pageIndex = targetPage
            return
        }
        val globalIndex = (chapterStarts.getOrNull(targetChapter) ?: 0) + targetPage
        val visible = listState.layoutInfo.visibleItemsInfo.firstOrNull { it.index == globalIndex }
        val layout = textLayouts[targetChapter to targetPage]
        val lineVisible = if (raster) visible != null else if (visible != null && layout != null) {
            val start = textPages.getOrNull(targetChapter)?.getOrNull(targetPage)?.start ?: 0
            val local = layout.offsets.originalToTransformed((targetOffset - start).coerceIn(0,
                layout.offsets.transformedToOriginal(layout.result.layoutInput.text.length)))
            val line = layout.result.getLineForOffset(local)
            visible.offset + layout.result.getLineTop(line) >= listState.layoutInfo.viewportStartOffset &&
                visible.offset + layout.result.getLineBottom(line) <= listState.layoutInfo.viewportEndOffset -
                    speechBarHeight - if (chromeVisible) toolbarHeight else with(density) { 36.dp.roundToPx() }
        } else false
        chapterIndex = targetChapter
        pageIndex = targetPage
        if (!lineVisible) jump(targetChapter, targetPage, targetOffset, fromSpeech = true)
    }
    val latestFollowSpeech by rememberUpdatedState<(ReaderSpeechSegment, Int) -> Unit>({ segment, offset -> followSpeech(segment, offset) })
    fun spokenRange(sourceChapter: Int): IntRange? = if (speaking && spokenLocation?.first?.chapter == sourceChapter)
        readerSpeechParagraph(document?.text?.getOrNull(sourceChapter)?.takeIf { it.isNotEmpty() }
            ?: speechTexts.getOrNull(sourceChapter).orEmpty(), spokenLocation?.second ?: 0) else null
    fun pdfSpeechOffset(sourceChapter: Int, sourcePage: Int): Int? = spokenLocation?.takeIf {
        speaking && it.first.chapter == sourceChapter && it.first.page == sourcePage
    }?.second
    fun startSpeechAt(startChapter: Int, startPage: Int, startOffset: Int) {
        speechPreparation?.cancel()
        speechPreparation = null
        speechResumePending = false
        speechNavigationVersion = manualNavigationVersion
        nativeSpeechQueue.stop()
        pendingSpeechLocation = null
        followPagePrompt = false
        speechSessionActive = true
        // The chapter-sized queue owns text loading. The compatibility list only pins the
        // active neighbourhood for sentence stepping; it cannot retain a whole novel.
        speechTexts = nativeSpeechTextWindow(importedBook.chapters.size, speechTexts, startChapter)
        mediaAudio.play {
            nativeSpeechQueue.start(context, importedBook, raster, startChapter, startPage, startOffset,
                speed = { latestTtsSpeed }, onText = { index, text ->
                    speechTexts = nativeSpeechTextWindow(importedBook.chapters.size, speechTexts, index, text)
                }, onLocation = { segment, offset ->
                    if (speech.playing.value) latestFollowSpeech(segment, offset)
                }, onComplete = {
                    speechSessionActive = false; speechOwnsPosition = false; mediaAudio.stop()
                }, onError = { error ->
                    speechSessionActive = false; speechOwnsPosition = false; mediaAudio.stop()
                    scope.launch { snackbar.showSnackbar(error.message ?: "朗读失败，原文已保留") }
                })
            speechOwnsPosition = latestTtsFollowPage
            mediaAudio.update(false, true, latestTtsSpeed)
        }
    }
    fun startSpeech() {
        if (settings.readingMode == ReadingMode.SCROLL && !restoring && !reflowing) latestSyncScrollPosition()
        startSpeechAt(chapterIndex, pageIndex, characterOffset)
    }
    fun canResumeSpokenNode(): Boolean {
        val (segment, offset) = spokenLocation ?: return false
        if (raster) return readerPageIsVisible(segment.chapter, segment.page, chapterIndex, pageIndex, dualPage)
        val spokenPage = locatePage(segment.chapter, offset)
        if (settings.readingMode != ReadingMode.SCROLL)
            return readerPageIsVisible(segment.chapter, spokenPage, chapterIndex, pageIndex, dualPage)
        val globalIndex = (chapterStarts.getOrNull(segment.chapter) ?: return false) + spokenPage
        val visible = listState.layoutInfo.visibleItemsInfo.firstOrNull { it.index == globalIndex } ?: return false
        val layout = textLayouts[segment.chapter to spokenPage] ?: return false
        val start = textPages.getOrNull(segment.chapter)?.getOrNull(spokenPage)?.start ?: return false
        val local = layout.offsets.originalToTransformed((offset - start).coerceIn(0,
            layout.offsets.transformedToOriginal(layout.result.layoutInput.text.length)))
        val line = layout.result.getLineForOffset(local)
        return visible.offset + layout.result.getLineTop(line) >= listState.layoutInfo.viewportStartOffset &&
            visible.offset + layout.result.getLineBottom(line) <= listState.layoutInfo.viewportEndOffset -
                speechBarHeight - if (chromeVisible) toolbarHeight else with(density) { 36.dp.roundToPx() }
    }
    fun resumeSpeech() {
        // A user-paused queue stays paused during navigation, but sync resumes from the new page.
        if (latestTtsFollowPage && speechNavigationVersion != manualNavigationVersion) {
            if (settings.readingMode == ReadingMode.SCROLL && !restoring && !reflowing) latestSyncScrollPosition()
            if (!canResumeSpokenNode()) { startSpeech(); return }
            val (segment, offset) = requireNotNull(spokenLocation)
            val text = if (raster) document?.pageText?.getOrNull(segment.chapter)?.getOrNull(segment.page).orEmpty()
                else document?.text?.getOrNull(segment.chapter)?.takeIf { it.isNotEmpty() }
                    ?: speechTexts.getOrNull(segment.chapter).orEmpty()
            val sentenceStart = readerSpeechSentenceStart(text, offset)
            startSpeechAt(segment.chapter, if (raster) segment.page else locatePage(segment.chapter, sentenceStart), sentenceStart)
            return
        }
        mediaAudio.play {
            if (nativeSpeechQueue.resume() || speech.resume()) { speechOwnsPosition = latestTtsFollowPage; mediaAudio.update(speech.playing.value, true, latestTtsSpeed) }
            else {
                val location = spokenLocation
                if (location == null) startSpeech() else startSpeechAt(location.first.chapter,
                    if (raster) location.first.page else locatePage(location.first.chapter, location.second), location.second)
            }
        }
    }
    fun stepSpeech(direction: Int) {
        val location = spokenLocation
        val point = location?.second ?: characterOffset
        val initialChapter = location?.first?.chapter ?: chapterIndex
        val initialPage = location?.first?.page ?: pageIndex
        val residentSpeech = speechTexts
        val residentDocument = document
        pauseSpeech()
        speechPreparation = scope.launch {
            try {
                val target = withContext(Dispatchers.IO) {
                    fun rasterText(chapter: Int, page: Int): String = residentDocument?.pageText?.getOrNull(chapter)?.getOrNull(page)
                        ?: importedBook.chapters[chapter].pages.getOrNull(page)?.textPath?.let { File(it).readText() }.orEmpty()
                    suspend fun text(chapter: Int, page: Int): String = if (raster) rasterText(chapter, page) else
                        residentSpeech.getOrNull(chapter)?.takeIf { it.isNotEmpty() }
                            ?: residentDocument?.text?.getOrNull(chapter)?.takeIf { it.isNotEmpty() }
                            ?: loadChapterContent(context, importedBook, chapter).text
                    var chapter = initialChapter
                    var page = initialPage
                    val content = text(chapter, page)
                    var offset = readerSpeechStep(content, point, direction)
                    if (direction > 0 && offset >= content.length) {
                        if (raster && page + 1 < importedBook.chapters[chapter].pages.size) page++
                        else if (chapter < importedBook.chapters.lastIndex) { chapter++; page = 0 }
                        else return@withContext null
                        offset = 0
                    } else if (direction < 0 && offset == 0 && point <= 1 && (chapter > 0 || raster && page > 0)) {
                        if (raster && page > 0) page-- else { chapter--; page = if (raster) importedBook.chapters[chapter].pages.lastIndex else 0 }
                        val previous = text(chapter, page)
                        offset = readerSpeechParagraph(previous, previous.lastIndex)?.first ?: 0
                    }
                    Triple(chapter, page, offset)
                }
                currentCoroutineContext().ensureActive()
                speechPreparation = null
                target?.let { (chapter, page, offset) -> startSpeechAt(chapter, if (raster) page else locatePage(chapter, offset), offset) }
            } catch (cancelled: CancellationException) { throw cancelled }
              catch (error: Exception) { speechPreparation = null; snackbar.showSnackbar(error.message ?: "无法读取朗读章节") }
        }
    }
    val latestStartSpeech by rememberUpdatedState<() -> Unit>({ resumeSpeech() })
    fun toggleSpeech() {
        if (speechSessionActive) { if (speech.playing.value || nativeSpeechQueue.active.value && !nativeSpeechQueue.paused.value) pauseSpeech() else resumeSpeech() } else startSpeech()
    }

    SideEffect {
        mediaAudio.onPause = ::pauseSpeech
        mediaAudio.onPlay = ::resumeSpeech
        mediaAudio.onStop = ::stopSpeech
        mediaAudio.onError = { message -> nativeSpeechQueue.stop(); speechSessionActive = false; speechOwnsPosition = false; scope.launch { snackbar.showSnackbar(message) } }
        mediaAudio.update(speaking, speechSessionActive, settings.ttsSpeed)
    }
    DisposableEffect(speech, mediaAudio) { onDispose {
        restartSpeechForEngine = speechSessionActive &&
            (restartSpeechForEngine || speech.playing.value || nativeSpeechQueue.active.value || speechPreparation?.isActive == true || mediaAudio.pending != null)
        speechPreparation?.cancel(); speechPreparation = null; speechOwnsPosition = false
        nativeSpeechQueue.close(); mediaAudio.pause(); speech.release()
    } }
    DisposableEffect(mediaAudio) { onDispose { mediaAudio.stop() } }
    LaunchedEffect(speech) {
        if (restartSpeechForEngine) {
            restartSpeechForEngine = false
            if (speechSessionActive) {
                val location = spokenLocation
                if (location == null) startSpeech() else startSpeechAt(location.first.chapter,
                    if (raster) location.first.page else locatePage(location.first.chapter, location.second), location.second)
            }
        }
    }
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_PAUSE) latestCommitPosition()
            readerForeground = lifecycleOwner.lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }
    LaunchedEffect(chromeVisible) { if (!chromeVisible) { returnPosition = null; speechBarHeight = 0 } }
    LaunchedEffect(speech, settings.ttsSpeed) { speech.setSpeed(settings.ttsSpeed) }
    LaunchedEffect(settings.ttsFollowPage) {
        if (!settings.ttsFollowPage) speechResumePending = false
        speechOwnsPosition = settings.ttsFollowPage && speaking
        followPagePrompt = false
        if (settings.ttsFollowPage) {
            if (speechNavigationVersion != manualNavigationVersion) {
                speechOwnsPosition = false
                if (speaking) pauseSpeechForNavigation()
            } else spokenLocation?.let { latestFollowSpeech(it.first, it.second) }
        }
    }
    LaunchedEffect(readerForeground) {
        if (readerForeground && speaking) spokenLocation?.let { latestFollowSpeech(it.first, it.second) }
    }
    LaunchedEffect(book.id, pendingSpeechLocation, restoring, reflowing, speechResumePending, manualDrag, speaking, readerForeground,
        selectedPassage, tappedNoteIds, activeTextSelections) {
        if (readerForeground && !restoring && !reflowing && !speechResumePending && !manualDrag &&
            selectedPassage == null && tappedNoteIds.isEmpty() && activeTextSelections.isEmpty()) {
            val pending = pendingSpeechLocation
            pendingSpeechLocation = null
            if (pending != null) latestFollowSpeech(pending.first, pending.second)
        }
    }
    LaunchedEffect(book.id, listState, speech) {
        listState.interactionSource.interactions.collect { interaction ->
            when (interaction) {
                is DragInteraction.Start -> { highlightQuery = ""; highlightMatch = null; manualDrag = true; pauseSpeechForNavigation() }
                is DragInteraction.Stop, is DragInteraction.Cancel -> manualDrag = false
            }
        }
    }
    LaunchedEffect(book.id, speechResumePending, manualNavigationVersion, manualDrag, scrolling, speechMoveCount,
        restoring, reflowing, progressDraft, readerForeground, settings.ttsFollowPage, followPagePrompt) {
        if (readerForeground && (speechResumePending || followPagePrompt) && !manualDrag && !scrolling &&
            speechMoveCount == 0 && !restoring && !reflowing && progressDraft == null) {
            delay(1_000)
            followPagePrompt = false
            if (speechResumePending && !manualDrag && !listState.isScrollInProgress && speechMoveCount == 0 && !restoring && !reflowing && progressDraft == null) {
                if (settings.readingMode == ReadingMode.SCROLL) latestSyncScrollPosition()
                speechResumePending = false
                latestStartSpeech()
            }
        }
    }
    LaunchedEffect(scrolling) { if (scrolling) dismissAnnotationBubble() }
    LaunchedEffect(chapterIndex, pageIndex) { dismissAnnotationBubble() }
    BackHandler(enabled = selectedPassage != null || tappedNoteIds.isNotEmpty() || tappedSourceFootnote != null) { dismissAnnotationBubble() }
    BackHandler(enabled = (panel == null || panel == ReaderPanel.INTERFACE || panel == ReaderPanel.SETTINGS) && selectedPassage == null && txtSelection == null &&
        tappedNoteIds.isEmpty() && tappedSourceFootnote == null && speechError == null) {
        if (panel == ReaderPanel.INTERFACE || panel == ReaderPanel.SETTINGS) panel = null
        else if (searchReturn != null) {
            searchReturn?.let { jump(it.chapter, it.page, it.offset, it.imagePath, it.imageIndex) }
            searchReturn = null
        } else if (chromeVisible) chromeVisible = false else closeReader()
    }
    DisposableEffect(activity, settings.nightMode) {
        val controller = activity?.let { WindowCompat.getInsetsController(it.window, it.window.decorView) }
        controller?.isAppearanceLightStatusBars = !settings.nightMode
        controller?.isAppearanceLightNavigationBars = !settings.nightMode
        onDispose {
            controller?.isAppearanceLightStatusBars = !latestNightMode
            controller?.isAppearanceLightNavigationBars = !latestNightMode
        }
    }
    LaunchedEffect(importedBook.id, importedBook.chapters, settings.useSourceCss) {
        document = null
        if (!raster) {
            val lengths = readerChapterLengths(context, importedBook)
            nativeTextSession?.updateLengths(lengths)
            document = ReaderDocument(List(book.chapters.size) { "" }, emptyList(), emptyList(),
                List(book.chapters.size) { null }, List(book.chapters.size) { emptyList() },
                ReaderScrollIndex(lengths, importedBook.chapters.map { it.inlineImages }, emptyList()), importedBook.chapters,
                readText = { index -> withContext(Dispatchers.IO) { importedBook.chapters[index].textPath?.let { path ->
                    runCatching { File(path).readText() }.getOrDefault("") }.orEmpty() } })
            return@LaunchedEffect
        }
        document = withContext(Dispatchers.IO) {
            val errors = mutableListOf<String>()
            fun read(path: String?): String = path?.let { runCatching { File(it).readText(Charsets.UTF_8) }.getOrElse {
                errors += "文件读取失败：${File(path).name}"; ""
            } }.orEmpty()
            ReaderDocument(book.chapters.map { "" }, book.chapters.map { item -> item.pages.map { read(it.textPath) } }, errors,
                chapters = importedBook.chapters, readyChapters = book.chapters.indices.toSet())
        }
        document?.errors?.firstOrNull()?.let { snackbar.showSnackbar(it) }
    }
    // Keep the committed typography until the requested current chapter has usable pages.
    LaunchedEffect(requestedLayoutKey, chapterStore, document != null, chapterIndex, restoreRequest, reflowing, restoring) {
        if (requestedLayoutKey == currentLayoutKey || document == null || reflowing || restoring || !conversionReady || !requestedConversionReady ||
            requestedSpec.textWidth <= 1 || requestedSpec.textHeight <= 1) return@LaunchedEffect
        if (settings.readingMode == ReadingMode.SCROLL) latestSyncScrollPosition()
        val target = chapterIndex
        val owner = chapterStore
        val navigation = restoreRequest
        try {
            val loaded = if (raster) null else owner.load(target)
            val targetPages = when {
                loaded == null -> emptyList()
                requestedSettings.readingMode == ReadingMode.SCROLL -> loaded.blocks
                else -> readerCachedChapterPages(context, importedBook, target, requestedSettings, requestedSpec.density,
                    layoutDirection, requestedSpec.textWidth, requestedSpec.textHeight, loaded.text, loaded.chapter) {
                    readerPaginate(context, listOf(loaded.text), requestedSpec.textStyle, requestedSpec.density, layoutDirection,
                        requestedSpec.textWidth, requestedSpec.textHeight, inlineImages = listOf(loaded.chapter.inlineImages),
                        sourceStyles = listOf(loaded.styles), paragraphSpacing = requestedSettings.paragraphSpacing,
                        chineseConverter = requestedConverter).single()
                }
            }
            currentCoroutineContext().ensureActive()
            if (latestChapterStore !== owner || chapterIndex != target || restoreRequest != navigation || document == null) return@LaunchedEffect
            val imageHint = textPages.getOrNull(target)?.getOrNull(pageIndex)?.imageIndex?.takeIf { it >= 0 }
            val offset = characterOffset
            val imagePath = positionImagePath
            if (loaded != null) publishChapter(target, loaded, owner)
            val loadedDocument = document ?: return@LaunchedEffect
            val nextPages = if (raster) textPages else if (requestedSettings.readingMode == ReadingMode.SCROLL)
                loadedDocument.scrollBlocks.toMutableList().apply { this[target] = targetPages }
                else List(book.chapters.size) { if (it == target) targetPages else emptyList() }
            textPages = nextPages
            paginatedChapters = if (!raster && requestedSettings.readingMode != ReadingMode.SCROLL) setOf(target) else emptySet()
            pageIndex = if (raster) readerSpreadStart(pageIndex, requestedDualPage)
                else readerSpreadStart(locatePage(target, offset, imagePath, imageHint, pageIndex), requestedDualPage)
            characterOffset = offset
            positionImagePath = imagePath
            layoutImageHint = null
            lastPagePending = false
            initialPositionPending = false
            layoutGeneration++
            preparedLayoutGeneration = layoutGeneration
            activeLayoutKey = requestedLayoutKey
            restoring = true
            restoreRequest++
            committedConverter = requestedConverter
            activeTypography = requestedSettings
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            currentCoroutineContext().ensureActive()
            snackbar.showSnackbar("阅读模式切换失败：${error.localizedMessage.orEmpty().take(80)}")
        }
    }
    LaunchedEffect(currentLayoutKey) {
        if (activeLayoutKey == currentLayoutKey) return@LaunchedEffect
        val textRevisionChanged = activeLayoutKey != null && activeLayoutKey?.get(1) != importedBook.contentVersion
        if (txtSelection != null && textRevisionChanged) {
            chapterIndex = importedBook.chapterIndex.coerceIn(0, importedBook.chapters.lastIndex.coerceAtLeast(0))
            pageIndex = importedBook.pageIndex
            characterOffset = importedBook.characterOffset
            positionImagePath = importedBook.positionImagePath
        }
        restoreRequest++
        restoring = true
        layoutGeneration++
        preparedLayoutGeneration = -1
        activeLayoutKey = currentLayoutKey
        if (raster) { preparedLayoutGeneration = layoutGeneration; return@LaunchedEffect }
        layoutImageHint = textPages.getOrNull(chapterIndex)?.getOrNull(pageIndex)?.imageIndex?.takeIf { it >= 0 }
        textPages = if (directScroll) document?.scrollBlocks ?: List(book.chapters.size) { emptyList() }
            else List(book.chapters.size) { emptyList() }
        paginatedChapters = emptySet()
    }
    LaunchedEffect(book.id, document?.scrollIndex, chapterIndex, restoreRequest, layoutGeneration, viewport, conversionReady) {
        val initialDocument = document ?: return@LaunchedEffect
        if (!conversionReady || activeLayoutKey != currentLayoutKey) return@LaunchedEffect
        if (raster || viewport.width == 0 || viewport.height == 0 || textWidth <= 1 || textHeight <= 1) return@LaunchedEffect
        val generation = layoutGeneration
        val owner = chapterStore
        val target = chapterIndex
        val navigation = restoreRequest
        fun ownsPreparation() = generation == layoutGeneration && latestChapterStore === owner &&
            chapterIndex == target && restoreRequest == navigation && activeLayoutKey == currentLayoutKey
        suspend fun requirePreparation() {
            currentCoroutineContext().ensureActive()
            if (!ownsPreparation()) throw CancellationException("排版目标已改变")
        }
        val ready = if (directScroll) target in initialDocument.readyChapters && textPages[target].isNotEmpty()
            else target in paginatedChapters && target in initialDocument.readyChapters
        reflowing = !ready
        if (!ready) restoring = true
        paginationError = null
        try {
            val workerDensity = Density(density.density, density.fontScale)
            suspend fun prepare(index: Int, visible: Boolean): List<ReaderTextPage> {
                val loaded = owner.load(index)
                requirePreparation()
                if (visible) publishChapter(index, loaded, owner)
                val pages = if (directScroll) loaded.blocks else textPages[index].takeIf { index in paginatedChapters }
                    ?: readerCachedChapterPages(context, importedBook, index,
                    settings, workerDensity, layoutDirection, textWidth, textHeight, loaded.text, loaded.chapter) {
                    readerPaginate(context, listOf(loaded.text), textStyle, workerDensity, layoutDirection, textWidth, textHeight,
                        inlineImages = listOf(loaded.chapter.inlineImages), sourceStyles = listOf(loaded.styles), paragraphSpacing = settings.paragraphSpacing,
                        chineseConverter = chineseConverter).single()
                }
                requirePreparation()
                check(pages.all { readerPageFitsText(loaded.text, it) }) { "分页与正文不一致，请重新排版" }
                textPages = textPages.toMutableList().apply { this[index] = pages }
                if (!directScroll) paginatedChapters = paginatedChapters + index
                return pages
            }
            val previousImageIndex = layoutImageHint ?: textPages.getOrNull(target)?.getOrNull(pageIndex)?.imageIndex
            val pages = prepare(target, true)
            requirePreparation()
            if (!ready || restoring || initialPositionPending) {
                val loaded = document ?: return@LaunchedEffect
                characterOffset = characterOffset.coerceIn(0, loaded.text[target].length)
                if (characterOffset in 1 until loaded.text[target].length && Character.isLowSurrogate(loaded.text[target][characterOffset]) &&
                    Character.isHighSurrogate(loaded.text[target][characterOffset - 1])) characterOffset--
                val first = pages.firstOrNull()
                if (initialPositionPending && positionImagePath == null && book.progress == 0f && pageIndex == 0 && characterOffset == 0 && first != null && first.imageIndex >= 0)
                    positionImagePath = loaded.chapters[target].inlineImages[first.imageIndex].path
                if (lastPagePending) {
                    pageIndex = readerSpreadStart(pages.lastIndex, dualPage)
                    characterOffset = pages[pageIndex].start
                    positionImagePath = pages[pageIndex].imageIndex.takeIf { it >= 0 }?.let { loaded.chapters[target].inlineImages[it].path }
                    lastPagePending = false
                } else pageIndex = locatePage(target, characterOffset, positionImagePath, previousImageIndex, pageIndex)
                initialPositionPending = false
                layoutImageHint = null
                // Publishing pages/pageIndex already wakes restoration. Advancing its token here
                // would cancel this producer; only a new navigation/layout request owns that token.
            }
            requirePreparation()
            preparedLayoutGeneration = generation
            reflowing = false
            withFrameNanos { }
            val nearby = listOf(target + 1, target - 1).filter { it in book.chapters.indices }
            for (index in nearby) {
                try { prepare(index, true) }
                catch (cancelled: CancellationException) { throw cancelled }
                catch (_: Exception) { }
                yield()
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            currentCoroutineContext().ensureActive()
            if (ownsPreparation()) {
                paginationError = "正文排版失败：${error.localizedMessage.orEmpty().take(120)}"
                reflowing = false
            }
        }
    }
    LaunchedEffect(book.id, document, restoreRequest, chapterIndex, pageIndex, characterOffset,
        settings.readingMode, raster, reflowing, layoutGeneration, preparedLayoutGeneration, textPages, restoring) {
        // A coroutine may start after a newer chapter was published. Capture every input here;
        // mixing a fresh document with composition-time currentText/currentPages is not safe.
        val sourceDocument = document ?: return@LaunchedEffect
        val sourcePages = textPages
        val targetChapter = chapterIndex
        val requestedPage = pageIndex
        val targetOffset = characterOffset
        val restoreToken = restoreRequest
        val generation = layoutGeneration
        val owner = chapterStore
        val counts = if (raster) sourceDocument.chapters.map { it.pages.size }
            else sourcePages.map { if (directScroll) it.size.coerceAtLeast(1) else it.size }
        val pageCount = counts.getOrNull(targetChapter) ?: return@LaunchedEffect
        if (!restoring || pageCount == 0 || (!raster && reflowing) || activeLayoutKey != currentLayoutKey ||
            preparedLayoutGeneration != generation) return@LaunchedEffect
        val destination = requestedPage.coerceIn(0, pageCount - 1)
        val source = if (raster) null else {
            readerPageSource(sourceDocument, sourcePages, targetChapter, destination) ?: return@LaunchedEffect
        }
        fun ownsRestore() = restoreToken == restoreRequest && generation == layoutGeneration &&
            latestChapterStore === owner && chapterIndex == targetChapter && pageIndex == requestedPage &&
            characterOffset == targetOffset && textPages === sourcePages && activeLayoutKey == currentLayoutKey &&
            (raster || readerPageSourceStillResident(source!!, document, targetChapter))
        if (!ownsRestore()) return@LaunchedEffect
        if (settings.readingMode == ReadingMode.SCROLL) {
            val targetKey = "$targetChapter:$destination"
            val globalIndex = counts.take(targetChapter).sum() + destination
            val expectedItems = counts.sum()
            val scrollOffset = source?.takeIf { it.page.imageIndex < 0 }?.let { content ->
                val page = content.page
                val visible = readerPageText(content.text, page)
                val local = (targetOffset - page.start).coerceIn(0, visible.length)
                val rendered = readerParagraphText(content.styles?.apply(content.text, page.start, page.end, textStyle)
                    ?: AnnotatedString(visible), textStyle, settings.paragraphSpacing, chineseConverter, content.text, page.start)
                val measured = measurer.measure(rendered.text, style = textStyle, constraints = Constraints(maxWidth = textWidth))
                measured.getLineTop(measured.getLineForOffset(rendered.offsetMapping.originalToTransformed(local))).toInt().coerceAtLeast(0)
            } ?: 0
            snapshotFlow { listState.layoutInfo.totalItemsCount == expectedItems || !ownsRestore() }.first { it }
            currentCoroutineContext().ensureActive()
            if (!ownsRestore()) return@LaunchedEffect
            listState.scrollToItem(globalIndex, scrollOffset)
            currentCoroutineContext().ensureActive()
            if (!ownsRestore()) return@LaunchedEffect
            snapshotFlow { listState.layoutInfo.visibleItemsInfo.any { it.key == targetKey } || !ownsRestore() }.first { it }
        }
        currentCoroutineContext().ensureActive()
        if (ownsRestore() && !reflowing && preparedLayoutGeneration == generation) {
            restoredLayoutGeneration = generation
            restoring = false
        }
    }
    LaunchedEffect(book.id, document != null, listState, settings.readingMode, currentLayoutKey, layoutGeneration) {
        if (document == null || settings.readingMode != ReadingMode.SCROLL) return@LaunchedEffect
        val updates = ReaderScrollUpdateGate()
        // Readiness is part of the observation: a user can stop on an evicted chapter before
        // its IO finishes. The unchanged viewport must be synchronized when that text returns.
        snapshotFlow {
            val index = listState.firstVisibleItemIndex
            val key = listState.layoutInfo.visibleItemsInfo.firstOrNull { it.index == index }?.key
            val visibleChapter = (key as? String)?.substringBefore(':')?.toIntOrNull()
            val resident = raster || visibleChapter in document?.readyChapters.orEmpty()
            Triple(Triple(index, listState.firstVisibleItemScrollOffset, key), listState.isScrollInProgress, resident)
        }.distinctUntilChanged().collect { (anchor, moving, resident) ->
            if (!reflowing && !restoring && preparedLayoutGeneration == layoutGeneration && restoredLayoutGeneration == layoutGeneration &&
                activeLayoutKey == currentLayoutKey && totalPages > 0 && !speechOwnsPosition &&
                updates.shouldUpdate(anchor.third to resident, moving, android.os.SystemClock.uptimeMillis())) {
                latestSyncScrollPosition()
            }
        }
    }
    LaunchedEffect(book.id, chapterIndex, pageIndex, characterOffset, positionImagePath, totalPages, progress, reflowing, restoring,
        layoutGeneration, preparedLayoutGeneration, restoredLayoutGeneration) {
        if (totalPages > 0 && !reflowing && !restoring && preparedLayoutGeneration == layoutGeneration &&
            restoredLayoutGeneration == layoutGeneration && activeLayoutKey == currentLayoutKey) {
            onProgress(chapterIndex, pageIndex, characterOffset, progress, positionImagePath)
            nativeTextSession?.publish(chapterIndex, characterOffset)?.let { onReaderAnchor(it.encode()) }
        }
    }
    LaunchedEffect(book.id, document, volumeEvents, settings.volumePaging, settings.readingMode, chapterIndex, pageIndex, textPages, speech) {
        volumeEvents.collect { if (settings.volumePaging) move(it) }
    }

    suspend fun loadScrollChapter(sourceChapter: Int, owner: ReaderChapterStore, generation: Int) {
        try {
            val loaded = owner.load(sourceChapter)
            currentCoroutineContext().ensureActive()
            if (latestChapterStore !== owner || generation != layoutGeneration ||
                activeReadingMode != ReadingMode.SCROLL || document == null) return
            publishChapter(sourceChapter, loaded, owner)
            textPages = textPages.toMutableList().apply { this[sourceChapter] = loaded.blocks }
        } catch (cancelled: CancellationException) { throw cancelled }
          catch (error: Exception) { paginationError = "章节读取失败：${error.message.orEmpty()}" }
    }

    val latestContentReady by rememberUpdatedState(onContentReady)
    LaunchedEffect(hasPresentedContent, onContentReady) {
        if (hasPresentedContent) latestContentReady()
    }
    LaunchedEffect(book.id, paginationError, reflowing, restoring, layoutGeneration, restoredLayoutGeneration,
        preparedLayoutGeneration, currentLayoutKey) {
        if (paginationError != null || book.chapters.isEmpty()) {
            hasPresentedContent = true
        } else if (document != null && !reflowing && !restoring && conversionReady &&
            preparedLayoutGeneration == layoutGeneration && restoredLayoutGeneration == layoutGeneration &&
            activeLayoutKey == currentLayoutKey) {
            withFrameNanos { }
            paintedTextRevision = importedBook.contentVersion
            hasPresentedContent = true
        }
    }

    // Lazy/animated content can be measured after document has been reset for new settings.
    val renderDocument = document
    val renderPages = textPages
    val renderChapters = book.chapters
    val renderStore = chapterStore
    val renderGeneration = layoutGeneration
    val nativeReaderContent: @Composable (Modifier) -> Unit = { nativeModifier ->
    Box(nativeModifier.background(background).safeDrawingPadding()) {
        backgroundImage?.let { bitmap ->
            Image(bitmap, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
            Box(Modifier.fillMaxSize().background(if (settings.nightMode) Color.Black.copy(alpha = .72f) else Color.White.copy(alpha = .72f)))
        }
        // Permanent gutters keep typography and page counts unchanged when controls appear.
        val tapObserver = Modifier.pointerInput(book.id, raster) {
            awaitEachGesture {
                val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                bodyCoordinates?.takeIf { it.isAttached }?.localToWindow(down.position)?.let { point ->
                    pointerAnchor = Rect(point.x - 2, point.y - 2, point.x + 2, point.y + 2)
                }
                noteTapHandled = false
                var moved = false
                var released = false
                var upTime = down.uptimeMillis
                do {
                    val event = awaitPointerEvent(PointerEventPass.Final)
                    val change = event.changes.firstOrNull { it.id == down.id } ?: break
                    if ((change.position - down.position).getDistance() > pointerConfiguration.touchSlop) moved = true
                    upTime = change.uptimeMillis
                    released = !change.pressed
                } while (!released)
                if (!raster && released && !moved && !noteTapHandled && upTime - down.uptimeMillis < pointerConfiguration.longPressTimeoutMillis) tapPage()
            }
        }
        val imageTapObserver = Modifier.pointerInput(book.id) {
            awaitEachGesture {
                awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                // Images wait for a possible double tap. Their own tap callback opens the
                // note or controls after that delay, so the body must not toggle early.
                noteTapHandled = true
            }
        }
        Box(Modifier.fillMaxSize().padding(top = ReaderBodyTopPadding, bottom = ReaderBodyBottomPadding).onSizeChanged { viewport = it }
            .onGloballyPositioned { bodyCoordinates = it }.testTag("reader_body").then(tapObserver)) {
            when {
                book.chapters.isEmpty() -> Text("这本书没有可阅读的章节", Modifier.align(Alignment.Center), color = muted)
                paginationError != null -> {
                    Column(Modifier.align(Alignment.Center).padding(24.dp).testTag("reader_loading"),
                        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(14.dp)) {
                        Text(paginationError.orEmpty(), color = muted, style = MaterialTheme.typography.bodyMedium)
                        TextButton(onClick = { closeReader() }) { Text("退出阅读") }
                    }
                }
                renderDocument == null || (!raster && (!conversionReady || chapterIndex !in renderDocument.readyChapters ||
                    !directScroll && chapterIndex !in paginatedChapters || textPages.isEmpty() || reflowing)) -> {
                    Box(Modifier.fillMaxSize().testTag("reader_loading")) {
                        ReaderLoadingSkeleton(background, foreground, settings.marginLeft, settings.marginRight,
                            settings.marginTop, settings.marginBottom, loadingMotion)
                    }
                }
                chapterPageCount == 0 -> Text("这一章没有可阅读的内容", Modifier.align(Alignment.Center), color = muted)
                settings.readingMode == ReadingMode.SCROLL -> {
                    // 032 全书滚动条要叠在列表之上，所以这里多一层 Box：滚动条必须是列表之后的兄弟节点。
                    Box(Modifier.fillMaxSize()) {
                    // Read-only text fields request their whole block/cursor on focus. Reading taps
                    // must keep the viewport; navigation still uses explicit scrollToItem/scrollBy.
                    CompositionLocalProvider(LocalBringIntoViewSpec provides
                        if (raster) LocalBringIntoViewSpec.current else ReaderScrollBringIntoViewSpec) {
                    LazyColumn(state = listState, modifier = Modifier.fillMaxSize().testTag("reader_scroll"),
                        flingBehavior = if (einkMode) ReaderEinkFlingBehavior else ScrollableDefaults.flingBehavior(),
                        contentPadding = readerContentPadding(settings)) {
                        renderChapters.forEachIndexed { sourceChapter, sourceChapterData ->
                        if (raster) itemsIndexed(sourceChapterData.pages, key = { index, _ -> "$sourceChapter:$index" }) { index, source ->
                            val color = annotations.lastOrNull { it.bookId == book.id && it.chapterIndex == sourceChapter && it.pageIndex == index && it.kind != AnnotationKind.BOOKMARK && it.color != null }?.color?.let(::Color)
                            ReaderImagePage(source, textWidth, false, foreground,
                                onTap = { tapImage(sourceChapter, index) }, onLongPress = { imageSelection(sourceChapter, index) }, markColor = color,
                                modifier = Modifier.testTag("reader_image_${sourceChapter}_$index"),
                                speechOffset = pdfSpeechOffset(sourceChapter, index), speechText = renderDocument.pageText.getOrNull(sourceChapter)?.getOrNull(index).orEmpty(),
                                einkMode = einkMode)
                        } else if (renderPages.getOrNull(sourceChapter).isNullOrEmpty()) item(key = "$sourceChapter:0") {
                            LaunchedEffect(renderStore, sourceChapter, renderGeneration) {
                                loadScrollChapter(sourceChapter, renderStore, renderGeneration)
                            }
                            Box(Modifier.fillMaxWidth().height(with(density) { viewport.height.toDp() }), contentAlignment = Alignment.Center) {
                                Text("正在读取 ${sourceChapterData.title}", color = muted, fontSize = 13.sp)
                            }
                        } else itemsIndexed(renderPages.getOrNull(sourceChapter).orEmpty(), key = { index, _ -> "$sourceChapter:$index" }) { index, page ->
                            if (readerPageSource(renderDocument, renderPages, sourceChapter, index) == null) {
                                LaunchedEffect(renderStore, sourceChapter, renderGeneration) {
                                    loadScrollChapter(sourceChapter, renderStore, renderGeneration)
                                }
                                // Preserve measured block heights while restoring an evicted chapter.
                                // Replacing a whole chapter with one row would move every later anchor.
                                val height = scrollBlockHeights[sourceChapter to index] ?: viewport.height
                                Box(Modifier.fillMaxWidth().height(with(density) { height.coerceAtLeast(1).toDp() }))
                            } else if (page.imageIndex >= 0) {
                                val image = sourceChapterData.inlineImages[page.imageIndex]
                                val color = annotations.lastOrNull { it.bookId == book.id && it.chapterIndex == sourceChapter && it.imagePath == image.path && it.characterOffset == page.start && it.kind != AnnotationKind.BOOKMARK }?.color?.let(::Color)
                                ReaderImagePage(PageSource(image.path), textWidth, false, foreground,
                                    onTap = { tapImage(sourceChapter, index, page.start, image.path) }, onLongPress = { inlineImageSelection(sourceChapter, index, page) }, markColor = color,
                                    modifier = Modifier.then(imageTapObserver).onSizeChanged { scrollBlockHeights[sourceChapter to index] = it.height }
                                        .testTag("reader_inline_image_${sourceChapter}_${page.imageIndex}"), description = "正文插图", einkMode = einkMode)
                            } else ReaderSelectableText(rememberReaderAnnotatedPage(renderDocument.text.getOrNull(sourceChapter).orEmpty(), page, book.id, sourceChapter, annotations, highlightQuery,
                                colors.primaryContainer, settings.nightMode, renderDocument.sourceStyles.getOrNull(sourceChapter), textStyle, spokenRange(sourceChapter),
                                renderChapters.getOrNull(sourceChapter)?.sourceFootnotes.orEmpty(), highlightMatch), textStyle, sourceChapter, index, page.start, selectionReset,
                                onAction = { selection, kind -> openSelection(selection, kind) },
                                onActionStyled = { selection, kind, color, style -> openSelection(selection, kind, color, style) },
                                modifier = Modifier.fillMaxWidth()
                                    .onSizeChanged { scrollBlockHeights[sourceChapter to index] = it.height }.padding(bottom =
                                    if (readerParagraphGapAfter(renderDocument.text.getOrNull(sourceChapter).orEmpty(), page.end))
                                        with(density) { (textStyle.fontSize.value * (renderDocument.sourceStyles.getOrNull(sourceChapter)
                                            ?.paragraphGapAfter(page.end, settings.paragraphSpacing) ?: settings.paragraphSpacing)).sp.toDp() } else 0.dp),
                                onTextLayout = { rememberLayout(sourceChapter, index, it, renderDocument, renderPages, renderGeneration, renderStore) },
                                onTextTap = { offset, anchor -> tapText(sourceChapter, offset, anchor) }, onEdit = if (editable) { selection -> openTxtEditor(selection) } else null,
                                onRole = onRoleSelection?.let { callback -> { passage -> selectionReset++; callback(passage.quote) } },
                                selectionMenuEnabled = selectedPassage == null && txtSelection == null && tappedNoteIds.isEmpty() && tappedSourceFootnote == null && panel == null,
                                paragraphSpacing = settings.paragraphSpacing, chineseConverter = chineseConverter,
                                sourceContext = renderDocument.text.getOrNull(sourceChapter),
                                onSelectionActive = { textSelectionChanged(sourceChapter, index, it) })
                        }
                        }
                    }
                    }
                    // 032 全书滚动条：列在列表之后，命中区重叠时由它在 Main pass 先拿事件。
                    // 竖向拖动被它 consume，LazyColumn 的 scrollable 看到已消费就不再滚；没超过
                    // touch slop 的点按它不 consume，照旧落到 reader_body 的 tapObserver 翻出控制栏
                    // （与改动前一致）。翻页/拖动翻页手势只在分页分支，与这里不重叠。
                    // 唯一让位：右缘 16dp 内起手的文本选择拖动会被它抢走 —— 正文默认有 24dp 右边距，
                    // 这一条基本落在留白上，代价小于给滚动条留一条永远点不到的死区。
                    AppScrollThumb(state = listState, modifier = Modifier.align(Alignment.CenterEnd),
                        marks = scrollMarks, activeMark = scrollMark, dragLabel = scrollThumbLabel)
                    }
                }
                else -> {
                    val latestDragStart by rememberUpdatedState { highlightQuery = ""; highlightMatch = null; manualDrag = true; pauseSpeechForNavigation() }
                    val latestPageTurn by rememberUpdatedState { direction: Int -> move(direction) }
                    // A swipe on the reading axis turns the page; only the axis can change the recognizer.
                    Box(Modifier.fillMaxSize().pointerInput(book.id, settings.readingMode, speech) {
                        readerPageDragGestures(settings.readingMode == ReadingMode.VERTICAL_PAGED,
                            onStart = { latestDragStart() }, onTurn = { latestPageTurn(it) }, onFinish = { manualDrag = false })
                    }) {
                        ReaderPageTurnFrame(ReaderPageLocation(chapterIndex, readerSpreadStart(pageIndex, dualPage)),
                            dualPage, pageCounts, settings.pageTurnStyle, settings.readingMode == ReadingMode.VERTICAL_PAGED,
                            einkMode, background, backgroundContent = {
                                backgroundImage?.let { bitmap ->
                                    Image(bitmap, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
                                    Box(Modifier.fillMaxSize().background(if (settings.nightMode) Color.Black.copy(alpha = .72f) else Color.White.copy(alpha = .72f)))
                                }
                            }) { sourceChapter, sourcePage, interactive ->
                        if (raster) renderChapters.getOrNull(sourceChapter)?.pages?.getOrNull(sourcePage)?.let { source ->
                            val color = annotations.lastOrNull { it.bookId == book.id && it.chapterIndex == sourceChapter && it.pageIndex == sourcePage && it.kind != AnnotationKind.BOOKMARK && it.color != null }?.color?.let(::Color)
                            ReaderImagePage(source, textWidth, true, foreground,
                                onTap = { if (interactive) tapImage(sourceChapter, sourcePage) },
                                onLongPress = { if (interactive) imageSelection(sourceChapter, sourcePage) }, markColor = color,
                                modifier = Modifier.padding(readerContentPadding(settings)).testTag("reader_image_${sourceChapter}_$sourcePage"),
                                speechOffset = pdfSpeechOffset(sourceChapter, sourcePage), speechText = renderDocument.pageText.getOrNull(sourceChapter)?.getOrNull(sourcePage).orEmpty(),
                                einkMode = einkMode)
                        } else {
                            val current = readerPageSource(renderDocument, renderPages, sourceChapter, sourcePage)
                            // Exit slots can outlive the document's bounded chapter window. Each
                            // slot retains only its own ready source until disposal/layout change.
                            var retained by remember(sourceChapter, sourcePage, renderGeneration, renderStore) {
                                mutableStateOf<ReaderPageSource?>(null)
                            }
                            if (current != null) SideEffect { retained = current }
                            val content = current ?: retained.takeIf { !interactive }
                            if (content == null) {
                                ReaderLoadingSkeleton(background, foreground, settings.marginLeft, settings.marginRight,
                                    settings.marginTop, settings.marginBottom, loadingMotion)
                            } else {
                            val page = content.page
                            val sourceText = content.text
                            if (page.imageIndex >= 0) {
                                val image = content.chapter.inlineImages[page.imageIndex]
                                val color = annotations.lastOrNull { it.bookId == book.id && it.chapterIndex == sourceChapter && it.imagePath == image.path && it.characterOffset == page.start && it.kind != AnnotationKind.BOOKMARK }?.color?.let(::Color)
                                ReaderImagePage(PageSource(image.path), textWidth, true, foreground,
                                    onTap = { if (interactive) tapImage(sourceChapter, sourcePage, page.start, image.path) },
                                    onLongPress = { if (interactive) inlineImageSelection(sourceChapter, sourcePage, page) }, markColor = color,
                                    modifier = Modifier.padding(readerContentPadding(settings)).then(imageTapObserver)
                                        .testTag("reader_inline_image_${sourceChapter}_${page.imageIndex}"), description = "正文插图", einkMode = einkMode)
                            } else ReaderSelectableText(rememberReaderAnnotatedPage(sourceText, page, book.id, sourceChapter, annotations, highlightQuery,
                                colors.primaryContainer, settings.nightMode, content.styles, textStyle, spokenRange(sourceChapter),
                                content.chapter.sourceFootnotes, highlightMatch), textStyle, sourceChapter, sourcePage, page.start, selectionReset,
                                onAction = { selection, kind -> if (interactive) openSelection(selection, kind) },
                                onActionStyled = { selection, kind, color, style -> if (interactive) openSelection(selection, kind, color, style) },
                                modifier = Modifier.fillMaxSize().padding(readerContentPadding(settings)),
                                onTextLayout = { if (interactive && current != null)
                                    rememberLayout(sourceChapter, sourcePage, it, renderDocument, renderPages, renderGeneration, renderStore) },
                                onTextTap = { offset, anchor -> if (interactive) tapText(sourceChapter, offset, anchor) },
                                onEdit = if (editable && interactive) { selection -> openTxtEditor(selection) } else null,
                                onRole = onRoleSelection?.let { callback -> { passage -> selectionReset++; callback(passage.quote) } },
                                selectionMenuEnabled = interactive && selectedPassage == null && txtSelection == null && tappedNoteIds.isEmpty() && tappedSourceFootnote == null && panel == null,
                                paragraphSpacing = settings.paragraphSpacing, chineseConverter = chineseConverter, sourceContext = sourceText,
                                onSelectionActive = { textSelectionChanged(sourceChapter, sourcePage, it) })
                            }
                        }
                        }
                    }
                }
            }
            // One frame of the old body covers the replacement document while its pages
            // and scroll position settle. The real reader stays mounted and lays out below it.
            txtEditFrame?.let { frame ->
                Image(frame, contentDescription = null, modifier = Modifier.matchParentSize(), contentScale = ContentScale.FillBounds)
            }
        }
        if (!chromeVisible) ReaderStatus(settings, chapterTitle, muted, currentBookmarks.isNotEmpty())
        if (!chromeVisible) Text("${(progress * 100).toInt()}%  ·  " + if (directScroll) scrollPageProgress!!.label else
            "本章 $visiblePageEnd / $chapterPageCount 页",
            modifier = Modifier.align(Alignment.BottomEnd).padding(end = 24.dp, bottom = 8.dp).testTag("reader_page_progress"), fontSize = 11.sp, color = muted)
        // 顶栏/底栏同进同出：用 AnimatedVisibility 做一次短淡入 + 边缘滑入，
        // 不再瞬间铺满。减弱动效下由 reducedOr 退化为 snap。
        val chromeMotion = LocalAppMotionEnabled.current && !LocalAppEinkMode.current
        val chromeEnter = if (chromeMotion) fadeIn(tween(MotionTokens.FilterFadeMs, easing = MotionTokens.EaseOutExpo)) +
            slideInVertically(tween(MotionTokens.SheetMs, easing = MotionTokens.EaseOutExpo)) { -it / 6 }
            else fadeIn(snap())
        val chromeExit = if (chromeMotion) fadeOut(tween(MotionTokens.ReducedMotionFadeMs)) +
            slideOutVertically(tween(MotionTokens.FilterFadeMs)) { -it / 8 }
            else fadeOut(snap())
        AnimatedVisibility(chromeVisible, enter = chromeEnter, exit = chromeExit,
            modifier = Modifier.align(Alignment.TopCenter)) {
            Surface(color = colors.surface.copy(alpha = 0.97f), contentColor = colors.onSurface,
                modifier = Modifier.fillMaxWidth()) {
                Row(Modifier.height(56.dp).padding(horizontal = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                    val actionSize = Modifier.size(if (showTextSave) 40.dp else 48.dp)
                    IconButton(onClick = { closeReader() }, modifier = actionSize) { SwordArrow(SwordDirection.Left, contentDescription = "返回书架") }
                    Text(book.title, Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.titleMedium)
                    QuickBookmarkAction(currentBookmarks.isNotEmpty(), ::toggleBookmark, actionSize)
                    if (editable) IconButton(onClick = {
                        openTxtEditor(ReaderSelectedPassage(chapterIndex, pageIndex, 0, currentText.length, currentText))
                    }, enabled = document != null && !reflowing && !restoring && !textEditBusy,
                        modifier = actionSize.semantics { contentDescription = "编辑当前章节" }) {
                        KubaiGlyphIcon(KubaiIcon.PEN, modifier = Modifier.size(22.dp))
                    }
                    IconButton(onClick = { onSettings(requestedSettings.copy(nightMode = !settings.nightMode)) },
                        modifier = actionSize.semantics { contentDescription = "切换夜间模式" }) {
                        KubaiGlyphIcon(if (settings.nightMode) KubaiIcon.SUN else KubaiIcon.MOON, modifier = Modifier.size(22.dp))
                    }
                    IconButton(onClick = { openPanel(ReaderPanel.SEARCH) },
                        modifier = actionSize.semantics { contentDescription = "全文搜索与替换" }) {
                        KubaiGlyphIcon(KubaiIcon.SEARCH, modifier = Modifier.size(22.dp))
                    }
                    if (showTextSave) ReaderDraftSaveAction(saveProgress, textEditBusy, onSaveText)
                }
            }
        }
        AnimatedVisibility(chromeVisible,
            enter = if (chromeMotion) fadeIn(tween(MotionTokens.FilterFadeMs, easing = MotionTokens.EaseOutExpo)) +
                slideInVertically(tween(MotionTokens.SheetMs, easing = MotionTokens.EaseOutExpo)) { it / 6 }
                else fadeIn(snap()),
            exit = if (chromeMotion) fadeOut(tween(MotionTokens.ReducedMotionFadeMs)) +
                slideOutVertically(tween(MotionTokens.FilterFadeMs)) { it / 8 }
                else fadeOut(snap()),
            modifier = Modifier.align(Alignment.BottomCenter)) {
            Surface(color = colors.surface.copy(alpha = 0.97f), contentColor = colors.onSurface,
                modifier = Modifier.fillMaxWidth().onSizeChanged { toolbarHeight = it.height }) {
                Column(Modifier.padding(horizontal = 20.dp, vertical = 8.dp)) {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text(progressTitle, fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f), color = colors.onSurfaceVariant)
                        val previewPercent = ((progressDraft ?: progress) * 100).toInt()
                        Text("$previewPercent% · " + if (directScroll) "第 ${chapterIndex + 1} / ${book.chapters.size} 章" else
                            "本章 $visiblePageEnd / $chapterPageCount 页", fontSize = 11.sp, color = colors.onSurfaceVariant)
                    }
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    IconButton(onClick = { jumpChapter(-1) }, enabled = chapterIndex > 0 && !reflowing && !restoring,
                        modifier = Modifier.semantics { contentDescription = "上一章" }) {
                        KubaiGlyphIcon(KubaiIcon.SKIP_BACK, modifier = Modifier.size(22.dp))
                    }
                    ReaderProgressSlider(progressDraft ?: if (!raster) progress else if (totalPages <= 1) 0f else (globalPage - 1).toFloat() / (totalPages - 1),
                        onValueChange = { highlightQuery = ""; highlightMatch = null; pauseSpeechForNavigation(); progressDraft = it }, onValueChangeFinished = {
                            progressDraft?.let(::seekProgress)
                            progressDraft = null
                        }, enabled = (!raster || totalPages > 1) && !reflowing && !restoring,
                        modifier = Modifier.weight(1f).height(56.dp).testTag("reader_progress").semantics { contentDescription = "全书阅读进度" })
                    IconButton(onClick = { jumpChapter(1) }, enabled = chapterIndex < book.chapters.lastIndex && !reflowing && !restoring,
                        modifier = Modifier.semantics { contentDescription = "下一章" }) {
                        KubaiGlyphIcon(KubaiIcon.SKIP_FORWARD, modifier = Modifier.size(22.dp))
                    }
                    }
                    // TODO(chrome 统一)：这里是旧版底栏 —— 5 个等权动作（目录 / 朗读 / 书签 / 界面设置 /
                    // 阅读设置），朗读时下面还再叠一条 5 控件悬浮栏（reader_speech_bar）。EngineReaderChrome
                    // 已收成「目录 / 朗读 / 书签 + 更多」，并把朗读的暂停·跟随·朗读设置·结束和两个设置
                    // 入口都收进那个菜单。同一个 app 现在有两套底栏，等这套旧底栏一起改造时对齐，本轮不动。
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        ReaderToolbarAction("目录", KubaiIcon.LAYOUT_LIST) { openPanel(ReaderPanel.CONTENTS) }
                        ReaderToolbarAction("朗读", KubaiIcon.HEADPHONES, tint = if (speechSessionActive) Color(0xFFE35858) else null) {
                            if (speechSessionActive) stopSpeech() else startSpeech()
                        }
                        ReaderToolbarAction("书签", KubaiIcon.BOOKMARK) { annotationKind = null; openPanel(ReaderPanel.ANNOTATIONS) }
                        ReaderToolbarAction("界面设置", KubaiIcon.SLIDERS, "界面") { openPanel(ReaderPanel.INTERFACE) }
                        ReaderToolbarAction("阅读设置", KubaiIcon.SETTINGS, "设置") { openPanel(ReaderPanel.SETTINGS) }
                    }
                }
            }
        }
        if (chromeVisible && speechSessionActive && selectedPassage == null && txtSelection == null) {
            Surface(shape = androidx.compose.foundation.shape.RoundedCornerShape(20.dp), color = colors.surfaceContainerHigh,
                contentColor = colors.onSurface,
                shadowElevation = 6.dp, modifier = Modifier.align(Alignment.BottomCenter).padding(horizontal = 12.dp)
                    .padding(bottom = if (panel == ReaderPanel.INTERFACE || panel == ReaderPanel.SETTINGS || panel == ReaderPanel.FONTS) settingsSheetHeight + 12.dp
                        else if (chromeVisible) with(density) { toolbarHeight.toDp() } + 12.dp else 36.dp)
                    .onSizeChanged { speechBarHeight = it.height }
                    .testTag("reader_speech_bar")) {
                Column(Modifier.padding(horizontal = 8.dp, vertical = 2.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        KubaiGlyphIcon(KubaiIcon.HEADPHONES, Color(0xFFE35858), Modifier.size(18.dp)
                            .semantics { contentDescription = "朗读开启" })
                        IconButton(onClick = { stepSpeech(-1) }, modifier = Modifier.semantics { contentDescription = "回退一段" }) {
                            KubaiGlyphIcon(KubaiIcon.ROTATE_CCW, modifier = Modifier.size(22.dp))
                        }
                        IconButton(onClick = { toggleSpeech() }, modifier = Modifier.semantics {
                            contentDescription = if (speaking) "暂停朗读" else "继续朗读"
                        }) {
                            KubaiGlyphIcon(if (speaking) KubaiIcon.PAUSE else KubaiIcon.PLAY, modifier = Modifier.size(22.dp))
                        }
                        IconButton(onClick = { stepSpeech(1) }, modifier = Modifier.semantics { contentDescription = "快进一段" }) {
                            KubaiGlyphIcon(KubaiIcon.ROTATE_CW, modifier = Modifier.size(22.dp))
                        }
                        FilterChip(settings.ttsFollowPage, { onSettings(requestedSettings.copy(ttsFollowPage = !settings.ttsFollowPage)) }, { Text("同步", fontSize = 11.sp) },
                            colors = FilterChipDefaults.filterChipColors(selectedLabelColor = Color(0xFFE35858), selectedContainerColor = Color(0xFFE35858).copy(alpha = .15f)))
                        IconButton(onClick = ::stopSpeech, modifier = Modifier.semantics { contentDescription = "关闭朗读" }) {
                            KubaiGlyphIcon(KubaiIcon.CLOSE, modifier = Modifier.size(22.dp))
                        }
                        IconButton(onClick = onSpeechSettings, modifier = Modifier.size(40.dp).testTag("reader_speech_settings")
                            .semantics { contentDescription = "朗读设置" }) {
                            KubaiGlyphIcon(KubaiIcon.SLIDERS, modifier = Modifier.size(22.dp))
                        }
                    }
                    Row(Modifier.fillMaxWidth().height(36.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text("语速", fontSize = 11.sp, modifier = Modifier.padding(horizontal = 6.dp))
                        Slider(speechSpeedDraft, { speechSpeedDraft = it }, Modifier.weight(1f).semantics { contentDescription = "悬浮栏朗读语速" },
                            valueRange = .5f..2f, steps = 14, onValueChangeFinished = {
                                if (speechSpeedDraft != settings.ttsSpeed) onSettings(requestedSettings.copy(ttsSpeed = speechSpeedDraft)) })
                        Text(String.format(Locale.getDefault(), "%.1f×", speechSpeedDraft), fontSize = 11.sp, modifier = Modifier.padding(end = 6.dp))
                    }
                }
            }
        }
        if (speechSessionActive && followPagePrompt && !settings.ttsFollowPage && selectedPassage == null && txtSelection == null) {
            Surface(shape = androidx.compose.foundation.shape.RoundedCornerShape(16.dp), color = colors.surfaceContainerHigh,
                contentColor = colors.onSurface, shadowElevation = 6.dp,
                modifier = Modifier.align(Alignment.BottomCenter).padding(horizontal = 12.dp)
                    .padding(bottom = if (chromeVisible) with(density) { (toolbarHeight + speechBarHeight).toDp() } + 24.dp else 36.dp)
                    .testTag("reader_speech_prompt")) {
                Row(Modifier.padding(horizontal = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text("从当前页面朗读？", Modifier.weight(1f), fontSize = 11.sp)
                    TextButton(onClick = { startSpeech() }) { Text("确认") }
                    TextButton(onClick = {
                        spokenLocation?.let { (segment, offset) ->
                            jump(segment.chapter, if (raster) segment.page else locatePage(segment.chapter, offset), offset, fromSpeech = true)
                        }
                        followPagePrompt = false
                    }) { Text("返回原位置") }
                }
            }
        }
        returnPosition?.takeIf { chromeVisible && !speechSessionActive && panel == null && selectedPassage == null }?.let { previous ->
            FilledTonalButton(onClick = {
                jump(previous.chapter, previous.page, previous.offset, previous.imagePath, previous.imageIndex)
                returnPosition = null
            }, enabled = !reflowing && !restoring,
                modifier = Modifier.align(Alignment.BottomCenter)
                    .padding(start = 16.dp, end = 16.dp, bottom = with(density) { toolbarHeight.toDp() } + 12.dp)
                    .widthIn(max = 360.dp).testTag("reader_jump_return"),
                contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp)) {
                SwordArrow(if (previous.forward) SwordDirection.Right else SwordDirection.Left,
                    contentDescription = if (previous.forward) "返回较后位置" else "返回较前位置", size = 18.dp)
                Text("返回 ${previous.title} · ${(previous.progress * 100).toInt()}%", modifier = Modifier.padding(start = 6.dp),
                    fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
        if (currentBookmarks.isNotEmpty()) {
            val ribbonColor = colors.primary
            Canvas(Modifier.align(Alignment.TopEnd).padding(end = if (chromeVisible) 6.dp else 24.dp, top = if (chromeVisible) 56.dp else 0.dp)
                .width(18.dp).height(28.dp).testTag("reader_bookmark_marker").semantics { contentDescription = "当前页书签" }) {
                val path = Path().apply { moveTo(0f, 0f); lineTo(size.width, 0f); lineTo(size.width, size.height);
                    lineTo(size.width / 2, size.height - 8.dp.toPx()); lineTo(0f, size.height); close() }
                drawPath(path, ribbonColor)
            }
        }
        // 书内设置面板：从底边升起（spec c），不再瞬间占掉下半屏。
        AnimatedVisibility(
            visible = panel == ReaderPanel.INTERFACE || panel == ReaderPanel.SETTINGS || panel == ReaderPanel.FONTS,
            enter = if (chromeMotion) slideInVertically(tween(MotionTokens.SheetMs, easing = MotionTokens.EaseOutExpo)) { it } +
                fadeIn(tween(MotionTokens.ReducedMotionFadeMs))
                else fadeIn(snap()),
            exit = if (chromeMotion) slideOutVertically(tween(MotionTokens.SheetMs, easing = MotionTokens.EaseOutExpo)) { it } +
                fadeOut(tween(MotionTokens.ReducedMotionFadeMs)) else fadeOut(snap()),
            modifier = Modifier.align(Alignment.BottomCenter)) {
            Surface(color = colors.surface, shadowElevation = 8.dp,
                shape = androidx.compose.foundation.shape.RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp),
                modifier = Modifier.fillMaxWidth().height(settingsSheetHeight).testTag("reader_settings_sheet")) {
                Column(Modifier.fillMaxSize()) {
                    Row(Modifier.fillMaxWidth().height(52.dp).padding(start = 20.dp, end = 8.dp),
                        verticalAlignment = Alignment.CenterVertically) {
                        Text(if (panel == ReaderPanel.SETTINGS) "阅读设置" else "界面设置",
                            Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
                        IconButton(onClick = { panel = null }, modifier = Modifier.semantics { contentDescription = "关闭设置面板" }) {
                            KubaiGlyphIcon(KubaiIcon.CLOSE, modifier = Modifier.size(22.dp))
                        }
                    }
                    Box(Modifier.weight(1f).fillMaxWidth()) {
                        if (panel != ReaderPanel.SETTINGS) ReaderCompactSettings(requestedSettings, raster, onSettings,
                            onImportFont, onImportBackground, onFonts = { panel = ReaderPanel.FONTS }, fontSelection = fontSelection)
                        else ReaderPreferencesPanel(requestedSettings, onSettings, {
                            // Reset keeps the active profile ID, so cancel its pending font before replacing appearance.
                            fontSelection.invalidate()
                            onResetDefaults()
                        },
                            sourceCssAvailable = !raster && book.format in setOf(BookFormat.EPUB, BookFormat.MOBI))
                    }
                }
            }
        }
        searchReturn?.takeIf { !chromeVisible && panel == null && selectedPassage == null && txtSelection == null }?.let { previous ->
            ReaderSearchReturnTag(settings.nightMode, previous.title, onReturn = {
                jump(previous.chapter, previous.page, previous.offset, previous.imagePath, previous.imageIndex)
                searchReturn = null
            }, onResults = { panel = ReaderPanel.SEARCH }, onDismiss = { searchReturn = null; highlightQuery = ""; highlightMatch = null },
                modifier = Modifier.align(Alignment.BottomCenter).padding(horizontal = 16.dp, vertical = 30.dp))
        }
        SnackbarHost(snackbar, Modifier.align(Alignment.BottomCenter))
    }
    }
    if (nativeTextSession != null) {
        nativeTextSession.bind(NativeTextReaderBindings(content = nativeReaderContent,
            navigate = { anchor -> jump(anchor.chapter, offset = anchor.offset) }, move = ::move,
            settings = requestedSettings, changeSettings = onSettings,
            selection = {
                (selectedPassage ?: txtSelection)?.takeIf { !it.raster }?.let { selected ->
                    nativeTextSession.anchor(selected.chapter, selected.start)?.let { ReaderSelection(selected.quote, it) }
                }
            }, decorations = { values ->
                if (values.any { decoration -> decoration.anchor !is ReaderAnchor.Text || nativeBaseAnnotations.none { it.id == decoration.id } }) {
                    throw ReaderEngineException(ReaderEngineException.Kind.UNRESOLVED_POSITION, "文本标注缺少原始范围，已有笔记已保留")
                }
                nativeDecorations = values
            }))
        nativeTextSession.Content(Modifier.fillMaxSize())
    } else nativeReaderContent(Modifier.fillMaxSize())
    LaunchedEffect(nativeTextSession, document != null) {
        if (document != null && nativeTextSession?.unresolvedInitialPosition == true)
            snackbar.showSnackbar("无法解释原文本位置，已保留原记录并按兼容位置打开")
    }

    if (speechError != null) AlertDialog(onDismissRequest = { speech.clearError() }, title = { Text("朗读失败") },
        text = { ReaderDialogAppearance(settings); Text(speechError.orEmpty()) }, confirmButton = { TextButton(onClick = { speech.clearError() }) { Text("知道了") } })
    selectedPassage?.let { selected ->
        fun clearSelection() { selectedPassage = null; selectionReset++ }
        ReaderSelectionEditor(settings, selected, editorKind, { editorKind = it }, noteDraft, { noteDraft = it }, markColor, { markColor = it },
            onSave = {
                onAddAnnotation(Annotation(bookId = book.id, chapterIndex = selected.chapter, pageIndex = selected.page,
                    characterOffset = selected.start, endOffset = selected.end, quote = selected.quote,
                    note = if (editorKind == AnnotationKind.NOTE) noteDraft.trim() else "", kind = editorKind, color = markColor,
                    imagePath = selected.imagePath, underlineStyle = underlineStyle,
                    readerAnchor = nativeTextSession?.anchor(selected.chapter, selected.start)?.encode()))
                clearSelection()
                scope.launch { snackbar.showSnackbar("已保存${when (editorKind) { AnnotationKind.NOTE -> "笔记"; AnnotationKind.UNDERLINE -> "划线"; else -> "彩色标记" }}") }
            }, onDismiss = ::clearSelection, underlineStyle = underlineStyle, onUnderlineStyle = { underlineStyle = it })
    }
    val tappedNotes = tappedNoteIds.mapNotNull { id -> annotations.firstOrNull { it.id == id } }
    LaunchedEffect(tappedNoteIds, tappedNotes) {
        if (tappedNoteIds.isNotEmpty() && tappedNotes.isEmpty()) tappedNoteIds = emptyList()
    }
    if (tappedNotes.isNotEmpty()) ReaderAnnotationPreview(settings, tappedNotes, annotationAnchor, onDeleteAnnotation) { tappedNoteIds = emptyList() }
    tappedSourceFootnote?.let { footnote -> ReaderSourceFootnotePreview(footnote, annotationAnchor) { tappedSourceFootnote = null } }
    txtSelection?.let { selected ->
        ReaderTxtEditor(settings, selected, localExample = importedBook.isDemo, onSave = { replacement ->
            val bounds = bodyCoordinates?.takeIf { it.isAttached }?.boundsInWindow()
            txtEditFrame = bounds?.let { withTimeoutOrNull(150) { captureAppFrame(view, it)?.asImageBitmap() } }
            try {
                val revision = onEditTxt(selected.chapter, selected.start, selected.end, selected.quote, replacement)
                if (revision == null) false
                else {
                    withTimeoutOrNull(8_000) {
                        snapshotFlow {
                            paginationError != null || (paintedTextRevision == revision && !reflowing && !restoring &&
                                preparedLayoutGeneration == layoutGeneration && restoredLayoutGeneration == layoutGeneration)
                        }.first { it }
                        withFrameNanos { }
                    }
                    chromeVisible = false
                    true
                }
            } finally { txtEditFrame = null }
        }, onDismiss = { txtSelection = null; selectionReset++ })
    }
    when (panel) {
        ReaderPanel.FONTS -> ReaderFontSettings(requestedSettings, onSettings, { panel = ReaderPanel.INTERFACE; onImportFont() }, { panel = ReaderPanel.INTERFACE }, fontSelection = fontSelection)
        ReaderPanel.SPACING -> ReaderSpacingSettings(requestedSettings, onSettings, { panel = null })
        ReaderPanel.CONTENTS -> {
            val speechStatus = rememberSpeechCacheStatus(importedBook, speechCacheConfig, speechCacheRevision, commonVoiceRoles)
            ReaderContentsPanel(book, chapterIndex, pageIndex, settings, { panel = null },
            onChapterRules = if (book.mode == LibraryMode.NOVEL) onChapterRules else null,
            onGenerateSpeech = onGenerateSpeech,
            speechGenerationBusy = speechGenerationBusy,
            cachedSpeechChapters = speechStatus.chapters, speechBookComplete = speechStatus.complete,
            otherCachedSpeechChapters = speechStatus.otherChapters,
            speechGeneration = speechGeneration, onCancelSpeech = onCancelSpeech,
            onHierarchyChange = { onSettings(requestedSettings.copy(hierarchicalContents = it)) }) { targetChapter, targetPage ->
            jumpFromContents(targetChapter, targetPage)
            }
        }
        ReaderPanel.SEARCH -> {
            val metadata = remember(book.id, book.contentVersion, book.chapters) {
                ReaderMetadata(book.title, book.author, book.chapters.mapIndexed { index, chapter ->
                    ReaderEntry(chapter.title, ReaderAnchor.Text(0, index, 0))
                })
            }
            fun applySearchEdit(match: ReaderSearchMatch, replacement: String) {
                scope.launch {
                    try {
                        val result = verifySearchEdit(context, book, match, searchState.submittedQuery, searchState.options, replacement)
                        onReplaceMatch?.invoke(result, match.text, replacement)
                    } catch (cancelled: CancellationException) { throw cancelled }
                    catch (failure: Exception) { snackbar.showSnackbar(failure.message ?: "修改失败，原文已保留") }
                }
            }
            val editable = book.mode == LibraryMode.NOVEL && !raster && !book.cloudOnly && onReplaceMatch != null
            ReaderSearchScreen(searchState, "${book.id}:${book.contentVersion}", chapterIndex, settings.nightMode,
                LocalAppMotionEnabled.current && !einkMode,
                search = { request ->
                    if (nativeTextSession != null) nativeTextSession.searchBatches(request).map { batch ->
                        batch.copy(matches = batch.matches.map(book::searchDisplayMatch))
                    }.flowOn(Dispatchers.IO) else searchReaderEntryBatches(metadata, request, { index ->
                        check(!raster) { "此格式没有可搜索的正文文字层" }
                        loadChapterContent(context, book, index).text
                    }) { index, start, _, _ -> ReaderAnchor.Text(0, index, start) }
                        .map { batch -> batch.copy(matches = batch.matches.map(book::searchDisplayMatch)) }.flowOn(Dispatchers.IO)
                }, onDismiss = { panel = null; onSearchClosed() }, onNavigate = { match ->
                    latestCommitPosition()
                    searchReturn = ReaderReturnPosition(chapterIndex, pageIndex, characterOffset, positionImagePath,
                        currentPageRange?.imageIndex?.takeIf { it >= 0 }, chapterTitle, progress, false)
                    val target = match.anchor as? ReaderAnchor.Text
                    if (target != null) {
                        jump(target.chapter, 0, target.offset)
                        highlightQuery = match.matchedText
                        highlightMatch = match
                        panel = null; chromeVisible = false
                    }
                }, onEdit = if (editable) ::applySearchEdit else null,
                onReplace = if (editable) ::applySearchEdit else null, busy = textEditBusy)
        }
        ReaderPanel.ANNOTATIONS -> {
            ReaderFixedHalfSheet(settings, title = "书签与笔记", onDismiss = { panel = null }) {
                ReaderAnnotationsPanel(book, raster, annotations, annotationKind, { annotationKind = it },
                    annotationQuery, { annotationQuery = it }, onJump = { item -> jump(item.chapterIndex, item.pageIndex, item.characterOffset, item.imagePath); panel = null }, onDelete = onDeleteAnnotation)
            }
        }
        ReaderPanel.INTERFACE, ReaderPanel.SETTINGS, null -> Unit
    }
}

@Composable
internal fun ReaderToolbarAction(description: String, icon: KubaiIcon, label: String = description,
    tint: Color? = null, onClick: () -> Unit) {
    // 图标用图标自带主色（双色），标签用正文墨色；tint 只在需要整体换色时传入。
    val interaction = rememberPressInteraction()
    val labelInk = tint ?: MaterialTheme.colorScheme.onSurfaceVariant
    Column(Modifier.width(48.dp).pressTint(interaction, 12.dp)
        .clickable(interactionSource = interaction, indication = null, onClick = onClick)
        .padding(vertical = 8.dp).semantics { contentDescription = description },
        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(4.dp)) {
        KubaiGlyphIcon(icon, tint, Modifier.size(22.dp), interaction = interaction)
        Text(label, fontSize = 10.sp, color = labelInk)
    }
}

@Composable
internal fun ReaderStatus(settings: ReaderSettings, chapterTitle: String, color: Color, hasBookmark: Boolean) {
    val context = LocalContext.current
    var time by remember { mutableStateOf(SimpleDateFormat("HH:mm", Locale.getDefault()).format(Date())) }
    var battery by remember { mutableIntStateOf(-1) }
    LaunchedEffect(settings.showTime) {
        while (settings.showTime) { time = SimpleDateFormat("HH:mm", Locale.getDefault()).format(Date()); delay(30_000) }
    }
    DisposableEffect(context, settings.showBattery) {
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(context: Context?, intent: Intent?) {
                val level = intent?.getIntExtra(BatteryManager.EXTRA_LEVEL, -1) ?: -1
                val scale = intent?.getIntExtra(BatteryManager.EXTRA_SCALE, 100) ?: 100
                battery = if (level >= 0 && scale > 0) level * 100 / scale else -1
            }
        }
        if (settings.showBattery) context.registerReceiver(receiver, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        onDispose { if (settings.showBattery) context.unregisterReceiver(receiver) }
    }
    Row(Modifier.fillMaxWidth().height(26.dp).padding(start = 24.dp, end = if (hasBookmark) 48.dp else 24.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(if (settings.showChapter) chapterTitle else "", Modifier.weight(1f), color = color, fontSize = 10.sp,
            maxLines = 1, overflow = TextOverflow.Ellipsis)
        if (settings.showTime) Text(time, color = color, fontSize = 10.sp, modifier = Modifier.padding(start = 10.dp))
        if (settings.showBattery && battery >= 0) Text("$battery%", color = color, fontSize = 10.sp, modifier = Modifier.padding(start = 10.dp))
    }
}

internal fun readerPageText(text: String, page: ReaderTextPage): String = text.substring(page.start, page.end).removeSuffix("\n")

@Composable
private fun rememberReaderAnnotatedPage(text: String, page: ReaderTextPage, bookId: String, chapter: Int,
    annotations: List<Annotation>, query: String, searchColor: Color, night: Boolean, sourceStyles: ReaderSourceStyles?,
    baseStyle: TextStyle, spoken: IntRange?, sourceFootnotes: List<SourceFootnote>, searchMatch: ReaderSearchMatch? = null): AnnotatedString =
    remember(text, page, bookId, chapter, annotations, query, searchColor, night, sourceStyles, baseStyle, spoken, sourceFootnotes, searchMatch) {
        readerAnnotatedPage(text, page, bookId, chapter, annotations, query, searchColor, night, sourceStyles, baseStyle, spoken, sourceFootnotes, searchMatch)
    }

private fun readerAnnotatedPage(text: String, page: ReaderTextPage, bookId: String, chapter: Int, annotations: List<Annotation>,
    query: String, searchColor: Color, night: Boolean, sourceStyles: ReaderSourceStyles?, baseStyle: TextStyle,
    spoken: IntRange? = null, sourceFootnotes: List<SourceFootnote> = emptyList(), searchMatch: ReaderSearchMatch? = null): AnnotatedString {
    val visible = readerPageText(text, page)
    val result = AnnotatedString.Builder(sourceStyles?.apply(text, page.start, page.end, baseStyle) ?: AnnotatedString(visible))
    if (searchMatch != null) {
        if (searchMatch.entryIndex == chapter) searchMatch.spans.forEach { span ->
            val start = (searchMatch.excerptStart + span.start - page.start).coerceIn(0, visible.length)
            val end = (searchMatch.excerptStart + span.endExclusive - page.start).coerceIn(0, visible.length)
            if (end > start) result.addStyle(SpanStyle(background = Color(0xFFF16F85).copy(alpha = if (night) .30f else .22f)), start, end)
        }
    } else readerSearchHighlight(visible, query, searchColor).spanStyles.forEach { result.addStyle(it.item, it.start, it.end) }
    sourceFootnotes.filter { it.imagePath == null }.forEach { item ->
        val start = (item.start - page.start).coerceIn(0, visible.length)
        val end = (item.end - page.start).coerceIn(0, visible.length)
        if (end > start) result.addStyle(SpanStyle(color = if (night) Color(0xFFA9C8F0) else Color(0xFF46638B),
            textDecoration = TextDecoration.Underline), start, end)
    }
    annotations.filter { it.bookId == bookId && it.chapterIndex == chapter && it.imagePath == null && it.kind != AnnotationKind.BOOKMARK }.forEach { item ->
        val range = readerAnnotationRange(text, item) ?: return@forEach
        val start = (range.first - page.start).coerceIn(0, visible.length)
        val end = (range.last + 1 - page.start).coerceIn(0, visible.length)
        if (end > start) {
            if (item.kind == AnnotationKind.UNDERLINE) result.addReaderUnderline(start, end, item.underlineStyle, Color.Unspecified)
            else result.addStyle(SpanStyle(background = Color(item.color ?: ReaderMarkColors.first().second).copy(alpha = if (night) 0.26f else 0.4f)), start, end)
        }
    }
    spoken?.let {
        val start = (it.first - page.start).coerceIn(0, visible.length)
        val end = (it.last + 1 - page.start).coerceIn(0, visible.length)
        if (end > start) result.addStyle(SpanStyle(background = Color(0xFFFFA66B).copy(alpha = if (night) .3f else .35f)), start, end)
    }
    return result.toAnnotatedString()
}
