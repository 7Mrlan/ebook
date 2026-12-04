package com.eyue.reader.ui

import android.app.Application
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Density
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.eyue.reader.data.*
import com.eyue.reader.data.Annotation
import com.eyue.reader.engine.*
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import org.json.JSONObject

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun EngineReaderScreen(book: Book, settings: ReaderSettings, annotations: List<Annotation>,
    onClose: () -> Unit, onAnchor: (String) -> Unit, onSettings: (ReaderSettings) -> Unit,
    onAddAnnotation: (Annotation) -> Unit, onDeleteAnnotation: (String) -> Unit,
    onImportFont: () -> Unit, onImportBackground: () -> Unit, onSpeechSettings: () -> Unit,
    volumeEvents: Flow<Int>, onResetDefaults: () -> Unit = {},
    onGenerateSpeech: ((Set<Int>) -> Unit)? = null, speechGenerationBusy: Boolean = false,
    speechCacheConfig: AiSpeechConfig? = null, speechCacheRevision: Int = 0,
    speechGeneration: AiSpeechBatchProgress? = null, onCancelSpeech: (() -> Unit)? = null,
    commonVoiceRoles: List<BookVoiceRole>? = null, onRoleSelection: ((String) -> Unit)? = null,
    einkMode: Boolean = false,
    onReplaceMatch: ((ReaderSearchResult, String, String) -> Unit)? = null,
    textEditBusy: Boolean = false, resumeSearch: ReaderSearchDraft? = null, onSearchClosed: () -> Unit = {},
    onContentReady: () -> Unit = {},
    onSavePublication: (suspend (String) -> Unit)? = null,
    onReloadPublication: (suspend (String, Boolean, suspend () -> Boolean) -> Unit)? = null,
    hasUnsavedText: Boolean = false, saveProgress: BookSaveProgress? = null, onSaveText: () -> Unit = {},
    onPreviewPublicationBatch: (suspend (List<String>) -> Unit)? = null,
) {
    ReaderWindowPolicy(settings)
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val colors = MaterialTheme.colorScheme
    val palette = readerPalette(settings.background, settings.nightMode, colors, einkMode, settings.blackText)
    val background = palette.background
    val foreground = palette.foreground
    val motion = LocalAppMotionEnabled.current && !einkMode
    val style = ReaderStyle(fontSize = settings.fontSize.toDouble(), lineHeight = settings.lineHeight.toDouble(),
        horizontalMargin = 0.0, leftMargin = settings.marginLeft.toDouble(), rightMargin = settings.marginRight.toDouble(),
        topMargin = settings.marginTop.toDouble(), bottomMargin = settings.marginBottom.toDouble(),
        fontFamily = if (settings.fontName == "跟随系统") null else settings.fontName,
        scroll = settings.readingMode == ReadingMode.SCROLL,
        pageAxis = if (settings.readingMode == ReadingMode.VERTICAL_PAGED) ReaderPageAxis.VERTICAL else ReaderPageAxis.HORIZONTAL,
        animated = motion && settings.readingMode != ReadingMode.SCROLL,
        pageEffect = ReaderPageEffect.valueOf(settings.pageTurnStyle.name),
        dark = settings.nightMode, backgroundColor = background.toArgb(), textColor = foreground.toArgb(),
        letterSpacing = settings.letterSpacing.toDouble() / settings.fontSize.coerceAtLeast(1f),
        paragraphSpacing = settings.paragraphSpacing.toDouble(), bold = settings.bold,
        chineseConversion = ReaderChineseConversion.valueOf(settings.chineseConversion.name),
        backgroundImagePath = settings.backgroundImagePath.takeIf {
            settings.background == ReaderBackground.IMAGE && !settings.nightMode && !einkMode
        },
        overridePublisherStyle = !settings.useSourceCss,
        overridePublisherColors = palette.overridePublisherColors,
        fixedLayoutFitWidth = settings.fixedLayoutFitWidth,
        legacyMobiBlockLayout = book.format == BookFormat.MOBI &&
            book.renditionPath?.substringAfterLast('/') == com.eyue.reader.mobi.MobiConverter.LEGACY_RENDITION_NAME)
    var panel by remember(book.id) { mutableStateOf<String?>(if (resumeSearch != null) "search" else null) }
    var chrome by remember(book.id) { mutableStateOf(false) }
    val latestOnAnchor by rememberUpdatedState(onAnchor)
    val latestSourceSha by rememberUpdatedState(book.sourceSha256)
    val latestAnnotations by rememberUpdatedState(annotations)
    val snack = remember { SnackbarHostState() }
    fun report(error: Throwable) { if (error !is CancellationException) scope.launch { snack.showSnackbar(error.message ?: "操作失败，数据已保留") } }
    fun operation(block: suspend () -> Unit) { scope.launch { try { block() } catch (error: Exception) { report(error) } } }
    var password by remember(book.id) { mutableStateOf<String?>(null) }
    var passwordDraft by remember(book.id) { mutableStateOf("") }
    var passwordNeeded by remember(book.id) { mutableStateOf(false) }
    var openFailed by remember(book.id) { mutableStateOf(false) }
    var openRevision by remember(book.id) { mutableIntStateOf(0) }
    val source = book.renditionPath ?: book.sourcePath ?: book.sourceUri.orEmpty()
    val fontCatalogueKey = readerWebFontCatalogue(settings)
    val identity = "${book.id}:${book.contentVersion}:$source:${fontCatalogueKey.hashCode()}:$openRevision"
    var sessionRef by remember(book.id) { mutableStateOf<ReaderSession?>(null) }
    var applyingPublicationEdit by remember(book.id) { mutableStateOf(false) }
    // A locally painted revision has no durable source identity until the replacement session opens.
    var previewedSession by remember(book.id) { mutableStateOf<ReaderSession?>(null) }
    val rendering = sessionRef?.rendering?.collectAsState()?.value
    var anchor by remember(book.id) { mutableStateOf<ReaderAnchor?>(null) }
    val fontSelection = rememberReaderFontSelection(settings, onSettings, book.id, prepareNative = false)
    val speechFactory = LocalReaderSpeechFactory.current
    val speech = remember(book.id, speechFactory) { speechFactory(context) }
    val narrator = remember(speech) { EngineReaderSpeechCoordinator(scope, speech) }
    val playing by narrator.playing.collectAsState()
    val speechActive by narrator.active.collectAsState()
    val paused by narrator.paused.collectAsState()
    val speechError by narrator.error.collectAsState()
    val audio = remember(book.id) { ReaderAudioSession(context, book.title) }
    fun stopSpeech() { narrator.stop(); audio.stop() }
    fun startSpeech() {
        val session = sessionRef ?: return
        audio.play { narrator.start(session, speed = settings.ttsSpeed, follow = settings.ttsFollowPage,
            coordinates = { book.compatibleCoordinates(session, it) }) }
    }
    fun pauseSpeech() {
        if (paused) audio.play { narrator.resume() } else narrator.pause()
    }
    SideEffect {
        audio.onPause = { narrator.pause() }
        audio.onPlay = { audio.play { narrator.resume() } }
        audio.onStop = ::stopSpeech
        audio.onError = { message -> scope.launch { snack.showSnackbar(message) } }
    }
    LaunchedEffect(playing, speechActive, settings.ttsSpeed) { audio.update(playing, speechActive, settings.ttsSpeed) }
    LaunchedEffect(settings.ttsSpeed, settings.ttsFollowPage) { narrator.setSpeed(settings.ttsSpeed); narrator.setFollow(settings.ttsFollowPage) }
    DisposableEffect(narrator) { onDispose { narrator.close(); speech.release(); audio.stop() } }
    LaunchedEffect(speechError) { speechError?.let { snack.showSnackbar(it); narrator.clearError() } }
    // Document-replacing transitions — slider seeks, font switches, cross-chapter turns — blank
    // the WebView's iframe for the length of a document load. The veil covers exactly that window
    // instead of showing dead paper; it lifts when the rendition reports the new live position.
    var navVeil by remember(book.id) { mutableStateOf(false) }
    var previewEntry by remember(book.id) { mutableStateOf<Int?>(null) }
    LaunchedEffect(settings.fontName, settings.chineseConversion) {
        if (sessionRef != null && sessionRef?.rendering == null && anchor != null) navVeil = true
    }
    // Hard stop: the veil exists to cover a document load, and no load outruns this. Without it a
    // wedged navigation (anchor never reporting) would leave the veil up forever.
    LaunchedEffect(navVeil) { if (navVeil && sessionRef?.rendering == null) { delay(12_000); navVeil = false } }
    fun turnPage(forward: Boolean) {
        operation {
            val session = sessionRef ?: return@operation
            // The opening layer owns the screen until the live page reports a position; a turn taken
            // while it is up would animate an image that the reader cannot see yet.
            if (anchor == null) return@operation
            if (chrome) { chrome = false; withFrameNanos { } }
            if (speechActive) narrator.pause()
            val state = session.rendering?.value
            if (state != null && state.phase != ReaderRenderState.Phase.READY &&
                !(state.phase == ReaderRenderState.Phase.UPDATING && state.operation in listOf("next", "previous"))) return@operation
            if (forward) session.next() else session.previous()
        }
    }
    val latestTurnPage by rememberUpdatedState(::turnPage)
    fun closeReader() {
        stopSpeech(); sessionRef?.takeUnless { it === previewedSession }?.location?.value?.let { onAnchor(it.encode()) }
        onClose()
    }
    val searchState = remember(book.id, book.contentVersion) { ReaderSearchUiState(resumeSearch?.query.orEmpty(), resumeSearch?.options ?: ReaderSearchOptions()) }
    var searchHit by remember(identity) { mutableStateOf<ReaderSearchMatch?>(null) }
    var searchOrigin by remember(identity) { mutableStateOf<ReaderAnchor?>(null) }
    var searchOriginLabel by remember(identity) { mutableStateOf("") }
    fun openPanel(value: String) { panel = value; chrome = false }
    BackHandler { when {
        panel != null -> { panel = null; onSearchClosed() }
        searchOrigin != null -> {
            val target = searchOrigin; searchOrigin = null; searchHit = null
            operation { target?.let { sessionRef?.navigate(it) } }
        }
        chrome -> chrome = false
        else -> closeReader()
    } }
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    DisposableEffect(lifecycle, identity) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_STOP) {
                sessionRef?.takeUnless { it === previewedSession }?.location?.value?.let { latestOnAnchor(it.encode()) }
            }
        }
        lifecycle.addObserver(observer)
        onDispose { lifecycle.removeObserver(observer) }
    }
    var unresolvedAnnotation by remember(book.id) { mutableStateOf<Annotation?>(null) }
    var annotationQuery by remember(book.id) { mutableStateOf("") }
    var annotationFilter by remember(book.id) { mutableStateOf<AnnotationKind?>(null) }
    var note by remember { mutableStateOf("") }
    var selected by remember { mutableStateOf<ReaderSelection?>(null) }
    var editingAnchor by remember(book.id) { mutableStateOf<ReaderAnchor.Publication?>(null) }
    var editingMatch by remember(book.id) { mutableStateOf<ReaderSearchMatch?>(null) }
    var editingReplacement by remember(book.id) { mutableStateOf<String?>(null) }
    val editablePublication = !applyingPublicationEdit && (previewedSession == null || sessionRef !== previewedSession) && book.format == BookFormat.EPUB && book.mode == LibraryMode.NOVEL && !book.cloudOnly &&
        sessionRef?.metadata?.fixedLayout == false && onSavePublication != null && book.sourceSha256 != null &&
        (sessionRef?.location?.value as? ReaderAnchor.Publication)?.originalSha256 == book.sourceSha256
    val latestEditablePublication by rememberUpdatedState(editablePublication)
    fun openEditor(target: ReaderAnchor.Publication, hit: ReaderSearchMatch? = null, replacement: String? = null) {
        if (applyingPublicationEdit || (previewedSession != null && sessionRef === previewedSession)) return
        stopSpeech()
        editingMatch = hit; editingReplacement = replacement
        operation {
            val session = sessionRef ?: return@operation
            val started = System.nanoTime()
            // The reading position and the tapped locator are different anchors, so they cannot share
            // a result — but each is resolved exactly once and both run concurrently. Resolving the
            // position three times serially (as this used to) tripled the ZIP+Jsoup cost.
            val position = session.location.value
            val (location, enriched) = coroutineScope {
                val reading = async { session.captureEditPosition() ?: position?.let { session.sourceAnchor(it) } }
                val tapped = async { session.sourceAnchor(target) }
                reading.await() to (tapped.await() as? ReaderAnchor.Publication ?: target)
            }
            location?.let { latestOnAnchor(it.encode()) }
            val locator = JSONObject(enriched.locator)
            location?.let { locator.put("editingReadingAnchor", JSONObject(it.encode())) }
            editingAnchor = ReaderAnchor.Publication(locator.toString(), enriched.originalSha256)
            android.util.Log.i("EreadPerf", "editorAnchor ${(System.nanoTime() - started) / 1_000_000}ms")
        }
    }
    var annotationKind by remember { mutableStateOf(AnnotationKind.HIGHLIGHT) }
    var markColor by remember { mutableLongStateOf(ReaderMarkColors.first().second) }
    // Selection sheet state. [selectionPreview] paints from the rect alone; [selectionAnchor] is the
    // resolved selection that saving/editing needs, and is null until the detail pass lands.
    var selectionPreview by remember(book.id) { mutableStateOf<ReaderSelectionRequest?>(null) }
    var selectionAnchor by remember(book.id) { mutableStateOf<ReaderSelection?>(null) }
    var selectionQuote by remember(book.id) { mutableStateOf<String?>(null) }
    // Tapping a platform-toolbar item makes Chromium collapse the selection first, so a blank
    // selectionLive lands right after the action and would close the sheet that action just opened.
    var selectionOpenedAt by remember(book.id) { mutableLongStateOf(0L) }
    var preview by remember(identity) { mutableStateOf<ReaderInteraction.Image?>(null) }
    var footnote by remember(identity) { mutableStateOf<String?>(null) }
    var externalLink by remember(identity) { mutableStateOf<String?>(null) }
    // Cache badges are only visible in the contents panel. Do not enumerate speech chapters
    // during book opening, where that IO competes with the live page and font preparation.
    val latestOpenEditor by rememberUpdatedState<(ReaderAnchor.Publication) -> Unit>({ openEditor(it) })
    val cache = if (panel == "contents") rememberSpeechCacheStatus(book, speechCacheConfig, speechCacheRevision, commonVoiceRoles)
        else ReaderSpeechCacheStatus()
    val session = sessionRef
    val entry = session?.entryIndex(anchor) ?: 0
    val progress = session?.progress(anchor) ?: book.progress
    val chapter = session?.metadata?.readingOrder?.getOrNull(entry)?.title.orEmpty()
    val progressOutline by key(session) {
        produceState<EngineReaderOutlineIndex?>(null, session, chrome) {
            // A closed toolbar has no progress preview. Do not materialize the TOC on the
            // opening/first-scroll path; build once on demand and retain only this session's labels.
            if (value != null || !chrome || session == null) return@produceState
            value = withContext(Dispatchers.Default) {
                val work = currentCoroutineContext()
                EngineReaderOutlineIndex.build(session.metadata.entries, session.metadata.readingOrder,
                    readingOrderIndex = { target -> (target as? ReaderAnchor.Publication)?.let(session::publicationEntryIndex) },
                    checkActive = { work.ensureActive() })
            }
        }
    }
    val progressChapter = progressOutline?.labelAtReadingOrder(entry) ?: chapter

    val pageLabel = if (book.format == BookFormat.PDF) "${entry + 1} / ${session?.metadata?.readingOrder?.size ?: 1} 页" else "第 ${entry + 1} 章"
    val currentBookmarks = annotations.filter { it.bookId == book.id && it.kind == AnnotationKind.BOOKMARK &&
        it.readerAnchor?.let(ReaderAnchor::decode)?.let { saved -> when {
            anchor is ReaderAnchor.Pdf && saved is ReaderAnchor.Pdf -> saved.page == (anchor as ReaderAnchor.Pdf).page
            anchor is ReaderAnchor.Publication && saved is ReaderAnchor.Publication -> saved.originalSha256 == book.sourceSha256 && saved.publicationHref() == anchor.publicationHref() &&
                kotlin.math.abs((session?.progress(saved) ?: -1f) - progress) < .0005f
            else -> saved == anchor
        } } == true }
    fun toggleBookmark() {
        if (previewedSession != null && sessionRef === previewedSession) return
        if (currentBookmarks.isNotEmpty()) currentBookmarks.forEach { onDeleteAnnotation(it.id) }
        else {
            val current = session ?: return
            val position = current.location.value ?: return
            operation {
                val captured = current.sourceAnchor(position)
                val (chapterIndex, pageIndex) = book.compatibleCoordinates(current, captured)
                onAddAnnotation(Annotation(bookId = book.id, chapterIndex = chapterIndex, pageIndex = pageIndex,
                    kind = AnnotationKind.BOOKMARK, readerAnchor = captured.encode()))
            }
        }
    }
    // Toolbar clicks can arrive before the prior chapter ACK. Accumulate their intent rather
    // than deriving every click from an older displayed entry; only the latest request clears it.
    var chapterIntent by remember(identity) { mutableStateOf<Int?>(null) }
    var navigationGeneration by remember(identity) { mutableIntStateOf(0) }
    fun navigateWith(keepChrome: Boolean = false, action: suspend (ReaderSession) -> Unit) {
        val generation = ++navigationGeneration
        if (!keepChrome) chapterIntent = null
        if (!keepChrome) chrome = false
        panel = null; previewEntry = null
        if (speechActive) narrator.pause()
        navVeil = true
        operation {
            val current = sessionRef ?: return@operation
            try {
                action(current)
                if (current.rendering == null) delay(400)
            } finally {
                if (sessionRef === current && generation == navigationGeneration) { chapterIntent = null; navVeil = false }
            }
        }
    }
    fun navigate(target: ReaderAnchor?, keepChrome: Boolean = false) {
        if (target == null) return
        navigateWith(keepChrome) { current ->
            val zoom = (current.location.value as? ReaderAnchor.Pdf)?.zoom
            current.navigate(if (target is ReaderAnchor.Pdf && zoom != null) target.copy(zoom = zoom) else target)
        }
    }
    fun stepChapter(direction: Int) {
        val current = sessionRef ?: return
        val target = (chapterIntent ?: current.entryIndex(current.location.value)) + direction
        val anchor = current.metadata.readingOrder.getOrNull(target)?.anchor ?: return
        chapterIntent = target
        navigate(anchor, keepChrome = true)
    }
    fun selectedPassage() { operation {
        // Route through the same sheet as the live selection so kind/colour/style behave identically.
        val chosen = sessionRef?.selection()
        if (chosen == null) snack.showSnackbar("长按正文选择内容后，可以标记、划线或写笔记")
        else {
            selectionQuote = chosen.text
            selectionAnchor = chosen
            selectionPreview = ReaderSelectionRequest(chosen.text, chosen.text,
                chosen.rect?.let { Rect(it.left, it.top, it.right, it.bottom) }, true)
        }
    } }
    var applyingSearchEdit by remember(book.id) { mutableStateOf(false) }
    fun applySearchChanges(matches: List<ReaderSearchMatch>, replacement: String, keywordOnly: Boolean) {
        val apply = onPreviewPublicationBatch ?: return
        val current = sessionRef ?: return
        if (applyingSearchEdit || textEditBusy || matches.isEmpty()) return
        operation {
            applyingSearchEdit = true
            try {
                val reading = current.location.value?.let { current.sourceAnchor(it) }
                val drafts = withContext(Dispatchers.IO) {
                    val source = prepareReaderSource(context, book)
                    val groups = matches.groupBy { hit ->
                        val locator = hit.anchor as? ReaderAnchor.Publication ?: error("此结果不是可编辑正文")
                        require(locator.originalSha256 == book.sourceSha256) { "搜索结果版本已变化，请重新搜索" }
                        locator.publicationHref()?.substringBefore('#') ?: error("搜索资源已失效")
                    }
                    require(groups.size <= 500) { "涉及资源过多，请缩小范围" }
                    groups.map { (href, hits) ->
                        val original = EpubTextEditor.read(source, href).text
                        val changes = hits.flatMap { hit ->
                            require(hit.excerptStart >= 0 && hit.excerptStart <= original.length - hit.text.length && original.startsWith(hit.text, hit.excerptStart)) {
                                "搜索片段已变化，请重新搜索"
                            }
                            if (keywordOnly) requireNotNull(readerKeywordReplacementPlan(hit, replacement)) { "关键词范围无效，请重新搜索" }.changes
                            else listOf(TextReplacement(hit.excerptStart, hit.excerptStart + hit.text.length, replacement))
                        }
                        val target = TextReplacementPlan(original, changes).text
                        val template = hits.first().anchor as ReaderAnchor.Publication
                        val locator = JSONObject(template.locator)
                        reading?.let { locator.put("editingReadingAnchor", JSONObject(it.encode())) }
                        ReaderEditDraft(java.util.UUID.randomUUID().toString(), book.id, requireNotNull(book.sourceSha256), book.contentVersion.toLong(),
                            href, original, target, ReaderAnchor.Publication(locator.toString(), template.originalSha256).encode(), System.currentTimeMillis())
                    }.also { pending -> ReaderEditDraftStore(context).saveBatch(book.id, pending) }
                }
                apply(drafts.map { it.id })
                panel = null; chrome = true; searchHit = null; searchOrigin = null
            } finally { applyingSearchEdit = false }
        }
    }
    val sourceReload = rememberReaderSourceReloadDetection(if (hasUnsavedText) book.copy(sourceUri = null) else book)
    val sourceChange = sourceReload.result as? ReaderSourceReloadCheck.Changed
    var reloadPrompt by remember(book.id) { mutableStateOf(false) }
    var reloadDismissedSha by remember(book.id) { mutableStateOf<String?>(null) }
    var reloadAttemptedSha by remember(book.id) { mutableStateOf<String?>(null) }
    var reloading by remember(book.id) { mutableStateOf(false) }
    val latestCanReload by rememberUpdatedState(editingAnchor == null && selected == null && !speechActive)
    val latestReaderUiIdle by rememberUpdatedState(panel == null && !chrome)
    fun applyExternalChange(approximate: Boolean) {
        val changed = sourceChange ?: return
        val reload = onReloadPublication ?: return
        val current = sessionRef ?: return
        operation {
            reloading = true
            try {
                reload(changed.actualSha256, approximate) {
                    latestCanReload && (approximate || latestReaderUiIdle) && sessionRef === current && current.isIdle()
                }
                reloadPrompt = false
            } catch (failure: Exception) {
                reloadPrompt = true
                throw failure
            } finally { reloading = false }
        }
    }
    LaunchedEffect(sourceChange?.actualSha256, sourceReload.policy, panel, chrome, selected, editingAnchor, speechActive, textEditBusy) {
        val changed = sourceChange ?: return@LaunchedEffect
        if (sourceReload.policy == ReaderSourceReloadPolicy.ASK && reloadDismissedSha != changed.actualSha256 && editingAnchor == null) reloadPrompt = true
        if (sourceReload.policy == ReaderSourceReloadPolicy.WHEN_IDLE && reloadAttemptedSha != changed.actualSha256 &&
            panel == null && !chrome && selected == null && editingAnchor == null && !speechActive && !textEditBusy) {
            delay(1500)
            if (sessionRef?.isIdle() == true) { reloadAttemptedSha = changed.actualSha256; applyExternalChange(false) }
        }
    }
    Surface(Modifier.fillMaxSize(), color = background) {
        Box(Modifier.fillMaxSize()) {
            Box(Modifier.fillMaxSize().testTag("reader_engine_body"), contentAlignment = Alignment.Center) {
                ReaderSessionHost(identity, style, { initialStyle ->
                    val saved = book.readerAnchor?.let(ReaderAnchor::decode)
                    if (saved is ReaderAnchor.Unknown ||
                        (book.format == BookFormat.PDF && saved != null && saved !is ReaderAnchor.Pdf) ||
                        (book.format != BookFormat.PDF && saved != null && saved !is ReaderAnchor.Publication)) {
                        throw ReaderEngineException(ReaderEngineException.Kind.UNRESOLVED_POSITION, "无法解释此格式的旧位置，原始记录已保留")
                    }
                    val local = prepareReaderRendition(context, book)
                    if (book.format == BookFormat.PDF) {
                        val initial = saved as? ReaderAnchor.Pdf
                            ?: if (book.contentVersion < 8) book.legacyPdfAnchor(book.chapterIndex, book.pageIndex) else null
                        PdfEngine.open(context, local, initial, password)
                    } else FoliateEngine.open(context.applicationContext as Application, local, saved as? ReaderAnchor.Publication,
                        initialStyle, book.sourceSha256, readerWebFonts(context, settings))
                }, beforeSwap = { old, next ->
                    if (old === previewedSession && book.sourceSha256 != null) {
                        val current = old.captureEditPosition()
                        val candidate = next.captureEditPosition()
                        if (current != null && candidate != null) {
                            val from = JSONObject(current.locator)
                            val to = JSONObject(candidate.locator)
                            val previousViewport = from.getJSONObject("editViewport")
                            val candidateViewport = to.getJSONObject("editViewport")
                            if (from.optString("href") != to.optString("href") ||
                                kotlin.math.abs(previousViewport.getDouble("offset") - candidateViewport.getDouble("offset")) > 1) {
                                // CFI offsets describe the old revision. The viewport anchor uses
                                // its stable spine href and section-relative pixel offset instead.
                                from.remove("cfi")
                                next.navigate(ReaderAnchor.Publication(from.toString(), book.sourceSha256))
                            }
                        }
                    }
                }, onFailure = {
                    if (it is ReaderEngineException && it.kind == ReaderEngineException.Kind.PASSWORD) passwordNeeded = true
                    else { openFailed = true; report(it) }
                },
                   placeholder = {
                       ReaderLoadingSkeleton(background, foreground, settings.marginLeft, settings.marginRight,
                           settings.marginTop, settings.marginBottom, motion)
                   }) { current ->
                    DisposableEffect(current) {
                        sessionRef = current
                        onDispose {
                            if (previewedSession === current) previewedSession = null
                            if (sessionRef === current) { narrator.stop(); sessionRef = null }
                        }
                    }
                    LaunchedEffect(current) {
                        current.location.collectLatest { position ->
                            if (position is ReaderAnchor.Publication && position.originalSha256 != latestSourceSha) return@collectLatest
                            anchor = position
                            if (position != null) {
                                if (navVeil && current.rendering == null) { delay(180); navVeil = false }
                                delay(120)
                                if (current !== previewedSession && editingAnchor == null) latestOnAnchor(position.encode())
                            }
                        }
                    }
                    LaunchedEffect(current) {
                        if (book.contentVersion < 8 && book.readerAnchor == null && book.lastReadAt > 0 && book.format != BookFormat.PDF) {
                            current.location.first { it != null }
                            val href = book.chapters.getOrNull(book.chapterIndex)?.publicationHref
                            val target = current.metadata.readingOrder.firstOrNull { it.anchor.publicationHref() == href }
                                ?: current.metadata.readingOrder.getOrNull(book.chapterIndex)
                            target?.let { current.navigate(it.anchor) }
                            snack.showSnackbar("旧位置和批注已保留，本次按章节恢复位置")
                        }
                    }
                    LaunchedEffect(current, annotations, searchHit) {
                        current.decorate(annotations.filter { it.bookId == book.id && it.kind != AnnotationKind.BOOKMARK }.mapNotNull { annotation ->
                            annotation.readerAnchor?.let { ReaderDecoration(annotation.id, ReaderAnchor.decode(it),
                                (annotation.color ?: ReaderMarkColors.first().second).toInt(),
                                annotation.kind == AnnotationKind.UNDERLINE,
                                annotation.underlineStyle == UnderlineStyle.WAVY) }
                        } + listOfNotNull(searchHit?.let { ReaderDecoration("reader-search-hit", it.anchor, 0x66F16F85) }))
                    }
                    LaunchedEffect(current, settings.volumePaging) {
                        if (settings.volumePaging) volumeEvents.collect { latestTurnPage(it > 0) }
                    }
                    val latestTap by rememberUpdatedState { _: ReaderInteraction.Tap ->
                        when {
                            // A tap on the page while the sheet is up means "dismiss it", not "open the
                            // toolbar". The popup itself consumes taps aimed at it. The time window
                            // covers the stray click that follows finishing the action mode.
                            selectionPreview != null -> {
                                if (System.currentTimeMillis() - selectionOpenedAt > 400) {
                                    scope.launch { sessionRef?.clearSelection() }
                                    selectionPreview = null; selectionAnchor = null; selectionQuote = null
                                }
                            }
                            panel != null -> { panel = null; chrome = false }
                            chrome -> chrome = false
                            else -> chrome = true
                        }
                    }
                    LaunchedEffect(current) { current.interactions.collect { interaction ->
                        when (interaction) {
                            is ReaderInteraction.Tap -> latestTap(interaction)
                            is ReaderInteraction.Gesture -> {
                                chrome = false
                                if (speechActive) narrator.pause()
                                interaction.forward?.let(::turnPage)
                            }
                            is ReaderInteraction.Error -> snack.showSnackbar(interaction.message)
                            // Rect-only payload: the sheet can paint before the anchor exists.
                            is ReaderInteraction.SelectionPreview -> {
                                if (current === previewedSession) return@collect
                                val liveText = interaction.text
                                val liveRect = interaction.rect
                                if (liveText.isNullOrBlank() || liveRect == null) {
                                    // Collapsing right after an action (see selectionOpenedAt) must
                                    // not dismiss the sheet that action opened.
                                    if (System.currentTimeMillis() - selectionOpenedAt > 400) selectionPreview = null
                                } else {
                                    // A new live selection invalidates whatever anchor the previous
                                    // one had; keeping it would let a stale anchor be committed.
                                    selectionAnchor = null
                                    selectionQuote = liveText
                                    selectionPreview = ReaderSelectionRequest(liveText, liveText,
                                        Rect(liveRect.left, liveRect.top, liveRect.right, liveRect.bottom), false)
                                }
                            }
                            is ReaderInteraction.SelectionResolved -> {
                                if (current === previewedSession) return@collect
                                val chosen = interaction.selection
                                chrome = false
                                val chosenPublication = chosen.anchor as? ReaderAnchor.Publication
                                if (chosenPublication != null && chosenPublication.originalSha256 != latestSourceSha) return@collect
                                // A resolution that outlives a dismissed sheet must not resurrect it.
                                // The live pass always precedes it, so a matching on-screen sheet is
                                // the expected state; anything else is a late straggler.
                                val onScreen = selectionPreview
                                if (onScreen == null || onScreen.text != chosen.text) return@collect
                                selectionQuote = chosen.text
                                selectionAnchor = chosen
                                // The debounced detail pass arrived: upgrade the already-visible sheet
                                // in place rather than replacing it, so it never blinks. The quote row
                                // was empty during the live pass and is filled in here.
                                selectionPreview = selectionPreview?.copy(quote = chosen.text, anchorReady = true)
                            }
                            // A tap in the platform toolbar (the reader owns its items). 标记/划线
                            // open the themed sheet so colour and underline style are still chosen,
                            // instead of silently reusing the previous colour.
                            is ReaderInteraction.Selection -> {
                                if (current === previewedSession) return@collect
                                chrome = false
                                val chosen = interaction.selection
                                val chosenPublication = chosen.anchor as? ReaderAnchor.Publication
                                if (chosenPublication != null && chosenPublication.originalSha256 != latestSourceSha) return@collect
                                selectionQuote = chosen.text
                                selectionAnchor = chosen
                                when (interaction.action) {
                                    ReaderSelectionAction.EDIT -> (chosen.anchor as? ReaderAnchor.Publication)?.let { if (latestEditablePublication) latestOpenEditor(it) }
                                    ReaderSelectionAction.ROLE -> onRoleSelection?.invoke(chosen.text)
                                    ReaderSelectionAction.NOTE -> { annotationKind = AnnotationKind.NOTE; selected = chosen }
                                    else -> {
                                        selectionOpenedAt = System.currentTimeMillis()
                                        selectionPreview = ReaderSelectionRequest(
                                            chosen.text, chosen.text,
                                            chosen.rect?.let { Rect(it.left, it.top, it.right, it.bottom) }, true)
                                    }
                                }
                            }
                            is ReaderInteraction.Image -> { preview = interaction; chrome = false }
                            is ReaderInteraction.Footnote -> { footnote = interaction.html; chrome = false }
                            is ReaderInteraction.ExternalLink -> {
                                val scheme = android.net.Uri.parse(interaction.url).scheme
                                if (scheme == "https" || scheme == "http" || scheme == "mailto") externalLink = interaction.url
                                else snack.showSnackbar("此链接类型暂不支持，原书链接已保留")
                            }
                            is ReaderInteraction.DecorationActivated -> {
                                val annotation = latestAnnotations.firstOrNull { it.id == interaction.id }
                                if (annotation != null) { note = annotation.note; openPanel("annotations") }
                            }
                        }
                    } }
                    SideEffect { current.configureSelectionActions(editablePublication, onRoleSelection != null) }
                }
                // The loading animation stays up until the live page truly exists: the session must
                // have reported a position AND had frames to paint it. Session-open alone is not
                // enough — between the navigator being created and the first layout, the rendition
                // is honest blank paper, and showing that reads as a frozen white screen. Unlike the
                // removed snapshot layer this cover is a real loading state: no bitmap, no disk IO,
                // no stale page. Touch navigation starts only after the live rendition is ready.
                var firstPainted by remember(book.id) { mutableStateOf(false) }
                val latestContentReady by rememberUpdatedState(onContentReady)
                LaunchedEffect(firstPainted, identity, onContentReady) {
                    // Errors release the library too, so retry/password/failure controls remain
                    // reachable. This signal never skips the rendition's READY/CFI paint gate.
                    if (firstPainted) latestContentReady()
                }
                LaunchedEffect(anchor != null, rendering?.phase, passwordNeeded, openFailed, identity) {
                    if (passwordNeeded || openFailed || rendering?.phase == ReaderRenderState.Phase.FAILED) {
                        // Error text and the password prompt belong under this layer; step aside.
                        firstPainted = true
                        return@LaunchedEffect
                    }
                    if (anchor == null) { firstPainted = false; return@LaunchedEffect }
                    if (rendering != null && rendering.phase != ReaderRenderState.Phase.READY) return@LaunchedEffect
                    withFrameNanos { }
                    if (rendering == null) {
                        withFrameNanos { }
                        delay(40)
                    }
                    if (!firstPainted) {
                        firstPainted = true
                        android.util.Log.i("EreadPerf", "reader reveal")
                    }

                }
                if (!firstPainted) {
                    ReaderLoadingSkeleton(background, foreground, settings.marginLeft, settings.marginRight,
                        settings.marginTop, settings.marginBottom, motion)
                }
            }
            if (!chrome && panel == null) {
                // EPUB text uses its own reader size rather than the system UI scale. Keep its
                // non-interactive HUD in that same scale, while menus/edit controls remain accessible.
                CompositionLocalProvider(LocalDensity provides Density(LocalDensity.current.density, 1f)) {
                ReaderStatus(settings, chapter, palette.secondary, currentBookmarks.isNotEmpty())
                Text("${(progress * 100).toInt()}%", Modifier.align(Alignment.BottomEnd).padding(end = 20.dp, bottom = 6.dp),
                    color = palette.secondary, style = MaterialTheme.typography.labelSmall)
                }
            }
            EngineReaderChrome(book.title, progressChapter, progress, pageLabel, chrome, settings, currentBookmarks.isNotEmpty(), speechActive, playing,
                ::closeReader, ::toggleBookmark, { onSettings(settings.copy(nightMode = !settings.nightMode)) }, { openPanel("search") },
                ::openPanel, { if (speechActive) pauseSpeech() else startSpeech() }, ::pauseSpeech, ::stopSpeech, onSpeechSettings,
                { stepChapter(-1) },
                { stepChapter(1) },
                { fraction -> navigateWith { it.seek(fraction.toDouble()) }
                }, onSettings,
                previewChapter = previewEntry?.let { progressOutline?.labelAtReadingOrder(it) ?: session?.metadata?.readingOrder?.getOrNull(it)?.title },
                previewLabel = previewEntry?.let { "第 ${it + 1} 章" },
                onPreview = { fraction -> previewEntry = sessionRef?.progressEntry(fraction.toDouble()) },
                hasUnsavedText = hasUnsavedText, saveProgress = saveProgress, onSaveText = onSaveText)
            ReaderNavVeil(if (rendering != null) rendering.phase == ReaderRenderState.Phase.UPDATING &&
                rendering.operation != "next" && rendering.operation != "previous" && !rendering.contentPreserved else navVeil, background, foreground)
            if (openFailed && sessionRef != null && rendering?.phase != ReaderRenderState.Phase.FAILED) {
                Surface(Modifier.align(Alignment.TopCenter).statusBarsPadding(), color = MaterialTheme.colorScheme.errorContainer) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("新版本未能打开，当前显示旧页面", Modifier.weight(1f).padding(12.dp))
                        TextButton(onClick = { openFailed = false; openRevision++ }) { Text("重试") }
                    }
                }
            }
            if (rendering?.phase == ReaderRenderState.Phase.FAILED) {
                Surface(Modifier.fillMaxSize(), color = background) {
                    Column(Modifier.fillMaxSize().padding(28.dp), verticalArrangement = Arrangement.Center,
                        horizontalAlignment = Alignment.CenterHorizontally) {
                        Text(rendering.message ?: "阅读引擎无法完成排版，原位置已保留", color = foreground)
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            TextButton(onClick = { openFailed = false; openRevision++ }) { Text("重试") }
                            TextButton(onClick = { onSettings(settings.copy(fontName = "跟随系统", fontPath = null)); openFailed = false; openRevision++ }) { Text("使用系统字体重试") }
                            TextButton(onClick = ::closeReader) { Text("返回书架") }
                        }
                    }
                }
            }
            searchOrigin?.takeIf { panel == null && !chrome }?.let { origin ->
                ReaderSearchReturnTag(settings.nightMode, searchOriginLabel, onReturn = {
                    searchOrigin = null; searchHit = null; navigate(origin)
                }, onResults = { openPanel("search") }, onDismiss = { searchOrigin = null; searchHit = null },
                    modifier = Modifier.align(Alignment.BottomCenter).navigationBarsPadding().padding(horizontal = 16.dp, vertical = 30.dp))
            }
            SnackbarHost(snack, Modifier.align(Alignment.BottomCenter).padding(bottom = if (chrome) 210.dp else 24.dp))
        }
    }
    if (panel == "search" && session != null) {
        ReaderSearchScreen(searchState, session, entry, settings.nightMode, motion,
            // Resolving each hit's chapter title walks the whole reading order; keeping that map
            // on the collector's main thread stalls every batch that lands while it runs.
            search = { request -> session.searchBatches(request)
                .map { batch -> batch.copy(matches = batch.matches.map(book::searchDisplayMatch)) }
                .flowOn(Dispatchers.IO) },
            onDismiss = { panel = null; onSearchClosed() }, onNavigate = { match ->
                val origin = session.location.value
                if (origin != null) {
                    searchOrigin = origin
                    searchOriginLabel = chapter.ifBlank { "阅读位置" }
                }
                searchHit = match; navigate(match.anchor)
            }, busy = textEditBusy || applyingSearchEdit,
            onEdit = if (editablePublication) { hit, replacement -> applySearchChanges(listOf(hit), replacement, false) } else null,
            onReplaceKeyword = if (editablePublication) { hit, replacement -> applySearchChanges(listOf(hit), replacement, true) } else null,
            onReplaceAllMatches = if (editablePublication) { batch, replacement ->
                if (batch.canReplaceAllMatches && batch.matchCount <= 500) applySearchChanges(batch.matches, replacement, true)
                else operation { snack.showSnackbar("搜索尚未完整完成，请缩小范围或完成搜索后替换") }
            } else null,
            editingUnavailableReason = if (editablePublication) null else if (book.format == BookFormat.PDF) "PDF 仅支持定位" else "此格式暂不支持正文编辑")
    }
    if (panel == "contents") ReaderFullscreenContents(settings, onClose = { panel = null }) {
        EngineReaderContents(session, entry, book, onGenerateSpeech, speechGenerationBusy,
            speechGeneration, onCancelSpeech, cache, { navigate(it) })
    }
    if (panel == "interface" || panel == "preferences" || panel == "annotations") ReaderFixedHalfSheet(settings,
        title = when (panel) { "interface" -> "界面设置"; "preferences" -> "阅读设置"; else -> "书签与笔记" },
        onDismiss = { panel = null }) {
        when (panel) {
            "interface" -> ReaderCompactSettings(settings, book.format == BookFormat.PDF || session?.metadata?.fixedLayout == true,
                onSettings, onImportFont, onImportBackground, { panel = "fonts" }, fontSelection,
                layoutControls = book.format != BookFormat.PDF && session?.metadata?.fixedLayout != true,
                backgroundImageAvailable = book.format != BookFormat.PDF,
                // 页边距/翻页方式对整页排版的书没有意义，但「铺满宽度 / 完整显示」只对它们有意义。
                fixedLayoutControls = book.format != BookFormat.PDF && session?.metadata?.fixedLayout == true)
            "preferences" -> ReaderPreferencesPanel(settings, onSettings, onResetDefaults,
                sourceCssAvailable = book.format != BookFormat.PDF && session?.metadata?.fixedLayout != true,
                extraContent = {
                    if (book.format == BookFormat.EPUB) {
                        ReaderSourceReloadPolicySettings()
                        ReaderSettingSection("原件操作") {
                            ReaderSettingAction("检查并重载外部原件", onClick = {
                                if (sourceChange != null) reloadPrompt = true else sourceReload.requestCheck()
                            }, description = if (reloading) "正在重载…" else null,
                                leading = KubaiIcon.ROTATE_CW)
                            when (val result = sourceReload.result) {
                                is ReaderSourceReloadCheck.Failed -> Text(result.message, Modifier.padding(start = 32.dp, top = 2.dp),
                                    color = MaterialTheme.colorScheme.error, fontSize = 11.5.sp)
                                ReaderSourceReloadCheck.Checking -> Text("正在检查原件", Modifier.padding(start = 32.dp, top = 2.dp),
                                    color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 11.5.sp)
                                ReaderSourceReloadCheck.Unchanged -> Text("原件没有变化", Modifier.padding(start = 32.dp, top = 2.dp),
                                    color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 11.5.sp)
                                else -> Unit
                            }
                            if (editablePublication) ReaderSettingAction("编辑当前章节原文", onClick = {
                                val current = sessionRef
                                if (current != null) {
                                    val target = current.metadata.readingOrder.getOrNull(
                                        current.entryIndex(current.location.value))?.anchor as? ReaderAnchor.Publication
                                    target?.let { openEditor(it) }
                                }
                            }, description = "只改当前章节的源文件，保存后重新排版", leading = KubaiIcon.PEN)
                        }
                    } else if (editablePublication) {
                        ReaderSettingSection("原件操作") {
                            ReaderSettingAction("编辑当前章节原文", onClick = {
                                val current = sessionRef
                                if (current != null) {
                                    val target = current.metadata.readingOrder.getOrNull(
                                        current.entryIndex(current.location.value))?.anchor as? ReaderAnchor.Publication
                                    target?.let { openEditor(it) }
                                }
                            }, description = "只改当前章节的源文件，保存后重新排版", leading = KubaiIcon.PEN)
                        }
                    }
                })
            "annotations" -> {
                Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp)) {
                    TextButton(onClick = { panel = null; selectedPassage() },
                        contentPadding = PaddingValues(horizontal = 4.dp)) { Text("标记当前选区") }
                }
                ReaderAnnotationsPanel(book, book.format == BookFormat.PDF, annotations, annotationFilter, { annotationFilter = it },
                    annotationQuery, { annotationQuery = it }, { annotation ->
                    val target = annotation.readerAnchor?.let(ReaderAnchor::decode)
                    when {
                        target is ReaderAnchor.Publication && target.originalSha256 != book.sourceSha256 &&
                            (target.originalSha256 != null || book.sourcePath?.contains("/revisions/") == true) -> { unresolvedAnnotation = annotation }
                        target is ReaderAnchor.Unknown -> operation { snack.showSnackbar("此记录来自其他版本，原始定位已保留") }
                        target != null -> navigate(target)
                        book.format == BookFormat.PDF -> navigate(book.legacyPdfAnchor(annotation.chapterIndex, annotation.pageIndex))
                        else -> operation {
                            val current = sessionRef ?: return@operation
                            val href = book.chapters.getOrNull(annotation.chapterIndex)?.publicationHref
                            val approximate = current.metadata.readingOrder.firstOrNull { it.anchor.publicationHref() == href }
                                ?: current.metadata.readingOrder.getOrNull(annotation.chapterIndex)
                            val match = annotation.quote.takeIf { it.isNotBlank() }?.let { quote ->
                                current.search(quote, 50).firstOrNull { href == null || it.anchor.publicationHref() == href }
                            }
                            navigate(match?.anchor ?: approximate?.anchor)
                            if (match == null) snack.showSnackbar("已打开原章节；旧批注和摘录仍完整保留")
                        }
                    }
                }, onDeleteAnnotation, modifier = Modifier.weight(1f))
            }
        }
    }
    if (panel == "fonts") ReaderFontSettings(settings, onSettings, onImportFont, { panel = "interface" }, fontSelection)
    // The 标记/划线 entry point of the platform toolbar opens this themed sheet, so the colour
    // palette and underline style live one tap away (see ReaderWebView for why the toolbar stays).
    selectionPreview?.takeIf { panel == null && editingAnchor == null && selected == null }?.let { request ->
        // Closing the sheet must also drop the WebView's live selection: Chromium keeps the handles
        // and the highlight up otherwise, which reads as "the sheet vanished but the text is stuck".
        fun close() {
            selectionPreview = null; selectionAnchor = null; selectionQuote = null
            scope.launch { sessionRef?.clearSelection() }
        }
        // Any action can land before the debounced anchor pass (120ms) finishes. Waiting briefly beats
        // dropping the tap on the floor — but it must never hang, so it gives up and says so.
        fun withAnchor(onReady: suspend (ReaderSelection) -> Unit) {
            scope.launch {
                val chosen = selectionAnchor ?: withTimeoutOrNull(1_500) {
                    while (selectionAnchor == null) delay(16)
                    selectionAnchor
                }
                if (chosen == null) { snack.showSnackbar("选区定位超时，请重新选择这段文字"); close() }
                else onReady(chosen)
            }
        }
        fun commit(kind: AnnotationKind, color: Long, style: UnderlineStyle = UnderlineStyle.STRAIGHT) {
            val current = sessionRef ?: run { close(); return }
            withAnchor { chosen ->
                val (chapterIndex, pageIndex) = book.compatibleCoordinates(current, chosen.anchor)
                onAddAnnotation(Annotation(bookId = book.id, chapterIndex = chapterIndex, pageIndex = pageIndex,
                    quote = chosen.text, kind = kind, color = color, underlineStyle = style,
                    readerAnchor = chosen.anchor.encode()))
                close()
            }
        }
        ReaderSelectionSheet(request, onDismiss = ::close,
            // Note editing hands the resolved anchor to the note dialog, so it must NOT run close() —
            // that would clear selectionAnchor before the dialog reads it.
            onNote = {
                withAnchor { chosen ->
                    annotationKind = AnnotationKind.NOTE; selected = chosen; selectionPreview = null
                }
            },
            onMark = { color -> markColor = color; commit(AnnotationKind.HIGHLIGHT, color) },
            onUnderline = { style, color -> markColor = color; commit(AnnotationKind.UNDERLINE, color, style) },
            onCopy = {
                withAnchor { chosen ->
                    val clipboard = context.getSystemService(android.content.ClipboardManager::class.java)
                    clipboard?.setPrimaryClip(android.content.ClipData.newPlainText("摘录", chosen.text))
                    snack.showSnackbar("已复制")
                    close()
                }
            },
            onEdit = if (editablePublication) {
                {
                    val current = sessionRef
                    val editable = latestEditablePublication
                    if (current != null && editable) withAnchor { chosen ->
                        (chosen.anchor as? ReaderAnchor.Publication)?.let(::openEditor); close()
                    } else close()
                }
            } else null,
            onRole = onRoleSelection?.let { role ->
                { withAnchor { chosen -> role(chosen.text); close() } }
            })
    }
    // Only the note body needs a dialog now: kind and colour are already decided in the sheet.
    selected?.let { selection ->
        AlertDialog(onDismissRequest = { selected = null }, title = { Text("写下想法") }, text = {
            Column {
                SelectionContainer { Text(selection.text.take(300)) }
                OutlinedTextField(note, { note = it }, label = { Text("笔记") },
                    modifier = Modifier.testTag("reader_note_input"))
            }
        }, confirmButton = { TextButton(onClick = {
            val current = sessionRef ?: return@TextButton
            val (chapterIndex, pageIndex) = book.compatibleCoordinates(current, selection.anchor)
            onAddAnnotation(Annotation(bookId = book.id, chapterIndex = chapterIndex, pageIndex = pageIndex,
                quote = selection.text, note = note, kind = AnnotationKind.NOTE,
                color = markColor, readerAnchor = selection.anchor.encode()))
            selected = null; note = ""
        }, enabled = note.isNotBlank()) { Text("保存") } },
            dismissButton = { TextButton(onClick = { selected = null; note = "" }) { Text("取消") } })
    }
    preview?.let { image -> session?.let { current -> EngineImagePreview(current, image) { preview = null } } }
    footnote?.let { html -> AlertDialog(onDismissRequest = { footnote = null }, title = { Text("注释") },
        text = { SelectionContainer { Text(android.text.Html.fromHtml(html, android.text.Html.FROM_HTML_MODE_COMPACT).toString()) } },
        confirmButton = { TextButton(onClick = { footnote = null }) { Text("返回正文") } }) }
    externalLink?.let { url -> AlertDialog(onDismissRequest = { externalLink = null }, title = { Text("打开外部链接") },
        text = { Text(url) }, confirmButton = { TextButton(onClick = {
            externalLink = null
            operation { context.startActivity(android.content.Intent(android.content.Intent.ACTION_VIEW, android.net.Uri.parse(url))) }
        }) { Text("用浏览器打开") } }, dismissButton = { TextButton(onClick = { externalLink = null }) { Text("取消") } }) }
    if (passwordNeeded) AlertDialog(onDismissRequest = { passwordNeeded = false }, title = { Text("PDF 文档密码") }, text = {
        OutlinedTextField(passwordDraft, { passwordDraft = it }, label = { Text("密码") }, visualTransformation = PasswordVisualTransformation(), singleLine = true)
    }, confirmButton = { TextButton(onClick = { password = passwordDraft; passwordDraft = ""; passwordNeeded = false; openRevision++ }) { Text("打开") } },
        dismissButton = { TextButton(onClick = { passwordDraft = ""; passwordNeeded = false }) { Text("取消") } })
    editingAnchor?.let { target -> onSavePublication?.let { save ->
        PublicationEditor(book, target, editingMatch, onSave = { id, edit ->
            val current = sessionRef
            applyingPublicationEdit = true
            var buildingInBackground = false
            try {
                previewedSession = current
                if (current != null && edit != null) {
                    buildingInBackground = current.previewTextEdit(edit)
                }
                if (buildingInBackground) {
                    scope.launch {
                        try { save(id) }
                        catch (cancelled: CancellationException) { throw cancelled }
                        catch (failure: Exception) {
                            runCatching { current?.rollbackTextPreview() }
                            if (previewedSession === current) previewedSession = null
                            report(failure)
                        } finally { applyingPublicationEdit = false }
                    }
                } else {
                    save(id)
                    // A complex edit may require a new document. Keep the dialog in place
                    // until the host mounts that revision or exposes its existing retry UI.
                    withTimeoutOrNull(32_000) {
                        snapshotFlow { openFailed || sessionRef != null && sessionRef !== current }.first { it }
                    }
                }
                editingAnchor = null; editingMatch = null; panel = null; chrome = false
                searchHit = null; searchOrigin = null
            } finally {
                if (!buildingInBackground) {
                    previewedSession = null
                    applyingPublicationEdit = false
                }
            }
        }, onDismiss = { editingAnchor = null; editingMatch = null },
            initialReplacement = editingReplacement, paper = background, ink = foreground)
    } }

    if (reloadPrompt && sourceChange != null && editingAnchor == null) AlertDialog(
        onDismissRequest = { if (!reloading) { reloadPrompt = false; reloadDismissedSha = sourceChange.actualSha256 } },
        title = { Text("发现外部原件已更新") },
        text = { Text("应用内当前版本仍可阅读。更新后保留未改章节的位置；当前章若有变化，将按原章节进度近似恢复。未确认的批注原记录保留。有编辑草稿时不会覆盖。") },
        confirmButton = { TextButton(onClick = { stopSpeech(); applyExternalChange(true) }, enabled = !reloading && !textEditBusy) { Text(if (reloading) "正在更新" else "更新阅读版本") } },
        dismissButton = { TextButton(onClick = { reloadPrompt = false; reloadDismissedSha = sourceChange.actualSha256 }, enabled = !reloading) { Text("稍后") } })

    unresolvedAnnotation?.let { pending ->
        val old = pending.readerAnchor?.let(ReaderAnchor::decode)
        val oldHref = old?.publicationHref()?.substringBefore('#')
        val chapterTarget = sessionRef?.metadata?.readingOrder?.firstOrNull { it.anchor.publicationHref()?.substringBefore('#') == oldHref }?.anchor
        AlertDialog(onDismissRequest = { unresolvedAnnotation = null }, title = { Text("这条记录的位置需要核对") },
            text = { Text("正文修改后无法确认原来的精确位置，原记录与摘录已保留。可以打开对应章节核对，系统不会把它自动挪到另一句相同文字。") },
            confirmButton = { TextButton(onClick = { unresolvedAnnotation = null; navigate(chapterTarget) }, enabled = chapterTarget != null) { Text("打开原章节") } },
            dismissButton = { TextButton(onClick = { unresolvedAnnotation = null }) { Text("保留记录") } })
    }

}
