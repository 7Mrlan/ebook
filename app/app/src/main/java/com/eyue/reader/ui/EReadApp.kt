@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
package com.eyue.reader.ui

import android.app.Activity
import android.Manifest
import android.os.Build
import android.content.pm.PackageManager
import androidx.core.content.ContextCompat
import android.content.ContextWrapper
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.BackHandler
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.MenuBook
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.sp
import androidx.core.view.WindowCompat
import com.eyue.reader.ReaderViewModel
import com.eyue.reader.data.*
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.withTimeoutOrNull

@Composable
fun EReadApp(vm: ReaderViewModel, volumeEvents: Flow<Int>) {
    val systemDark = isSystemInDarkTheme()
    SideEffect { vm.updateSystemTheme(systemDark) }
    val dark = vm.state.themeMode.isDark(systemDark)
    val motionEnabled = rememberAppMotionEnabled(vm.state.einkMode)
    val appearanceMotion = rememberAppThemeMotion(motionEnabled)
    val themeView = LocalView.current
    WarmReaderFont(vm.readerSettings)
    val changeNight: (ThemeMode) -> Unit = { value ->
        if (vm.state.themeMode != value) appearanceMotion.change(themeView, motionEnabled) { vm.setThemeMode(value) }
        else if (appearanceMotion.hasPendingChange) appearanceMotion.cancel()
    }
    val toggleNight = { changeNight(if (dark) ThemeMode.LIGHT else ThemeMode.DARK) }
    val changeReaderSettings: (ReaderSettings) -> Unit = remember(vm, appearanceMotion, motionEnabled) {
        { next ->
            if (next.nightMode != vm.state.settings.nightMode) {
                appearanceMotion.change(themeView, motionEnabled) { vm.settings(next) }
            } else vm.settings(next)
        }
    }
    EReadTheme(dark, vm.state.einkMode, motionEnabled) {
      androidx.compose.runtime.CompositionLocalProvider(
          LocalIconAppearance provides vm.state.iconAppearance) {
      AppThemeMotionHost(appearanceMotion) {
        val state = vm.state.withResolvedTheme(systemDark)
        val settings = vm.readerSettings.copy(nightMode = dark)
        val density = LocalDensity.current
        val context = LocalContext.current
        val direction = LocalLayoutDirection.current
        var safeViewport by remember { mutableStateOf(IntSize.Zero) }
        Box(Modifier.fillMaxSize().safeDrawingPadding().onSizeChanged { safeViewport = it })
        SideEffect {
            vm.setReaderViewport(readerBodyViewport(density, safeViewport),
                Density(density.density, density.fontScale), direction)
        }
        var tab by rememberSaveable { mutableIntStateOf(0) }
        // A destination change must never remain hidden behind the previous theme frame,
        // including semantic/keyboard actions and programmatic import/cloud navigation.
        LaunchedEffect(tab, vm.mode, vm.activeBookId) { appearanceMotion.finishForInteraction() }
        val tabStates = rememberSaveableStateHolder()
        val coverCache = remember { BookCoverBitmapCache() }
        var query by rememberSaveable { mutableStateOf("") }
        var showImport by remember { mutableStateOf(false) }
        var showNotes by remember { mutableStateOf(false) }
        var showChapterRules by remember { mutableStateOf(false) }
        var voiceRolesBookId by remember { mutableStateOf<String?>(null) }
        var commonVoiceRolesOpen by remember { mutableStateOf(false) }
        var selectedRoleText by remember { mutableStateOf<String?>(null) }
        var pendingNotificationTask by remember { mutableStateOf<(() -> Unit)?>(null) }
        val notificationPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
            val action = pendingNotificationTask; pendingNotificationTask = null
            if (!granted) vm.message = "通知权限未开启，转化进度可在目录查看"
            action?.invoke()
        }
        fun startNotifiedTask(action: () -> Unit) {
            if (Build.VERSION.SDK_INT >= 33 && ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
                pendingNotificationTask = action; notificationPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
            } else action()
        }
        val networkPermission = rememberLocalNetworkPermissionGate()
        val networkActions = rememberCoroutineScope()
        fun startNetworkTask(endpoint: String, action: () -> Unit) {
            networkActions.launch {
                try { networkPermission.ensureAccess(endpoint); action() }
                catch (cancelled: CancellationException) { throw cancelled }
                catch (denied: LocalNetworkPermissionException) { vm.message = denied.message }
            }
        }
        fun cloudTask(action: () -> Unit) = startNetworkTask(vm.cloudServerUrl, action)
        fun aiTask(action: () -> Unit) {
            val config = vm.aiSpeechConfig
            if (config == null) action() else startNetworkTask(config.endpoint, action)
        }
        fun generateSpeech(action: () -> Unit) = aiTask { startNotifiedTask(action) }
        val testAiConnection: suspend (AiSpeechConfig) -> String = { config ->
            networkPermission.ensureAccess(config.endpoint)
            vm.testAiSpeechConnection(config)
        }
        var selectedImportMode by rememberSaveable { mutableStateOf(vm.mode) }
        var selectedFontMode by rememberSaveable { mutableStateOf(vm.mode) }
        var selectedBackgroundMode by rememberSaveable { mutableStateOf(vm.mode) }
        fun cloudBook(target: Book) {
            if (!vm.cloudConfigured) {
                tab = 2
                vm.message = "请先在设置中配置 WebDAV 网盘"
            } else cloudTask {
                if (target.cloudOnly) vm.downloadCloudBook(target) else vm.uploadCloudBook(target)
            }
        }
        LaunchedEffect(vm.pendingImports.lastOrNull()?.id) {
            if (vm.activeBookId == null) vm.pendingImports.lastOrNull()?.let { tab = 1; vm.mode = it.mode }
        }
        val files = rememberLauncherForActivityResult(OpenBookDocuments()) {
            it.forEach { uri -> retainBookAccess(context, uri) }
            if (it.isNotEmpty()) vm.mode = selectedImportMode
            vm.importFiles(it, selectedImportMode)
        }
        val sourceWriteAccess = rememberLauncherForActivityResult(GrantBookWriteAccess()) { uri ->
            if (uri == null) vm.cancelSourceWrite() else {
                retainBookAccess(context, uri)
                vm.resumeSourceWrite(uri)
            }
        }
        var sourceWritePickerOpen by rememberSaveable { mutableStateOf(false) }
        LaunchedEffect(vm.pendingSourceWriteUri) {
            val uri = vm.pendingSourceWriteUri
            if (uri == null) sourceWritePickerOpen = false
            else if (!sourceWritePickerOpen) {
                sourceWritePickerOpen = true
                sourceWriteAccess.launch(uri)
            }
        }
        val folder = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { it?.let(vm::importFolder) }
        val font = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { it?.let { uri -> vm.importFont(uri, selectedFontMode) } }
        fun importFont() { selectedFontMode = vm.mode; font.launch(arrayOf("*/*")) }
        val backgroundImage = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) {
            it?.let { uri -> vm.importBackground(uri, selectedBackgroundMode) }
        }
        fun importBackground() { selectedBackgroundMode = vm.mode; backgroundImage.launch(arrayOf("image/*")) }
        val snack = remember { SnackbarHostState() }
        // 本地移除的提示带「撤销」动作：撤销窗口由 vm 自己计时（RemovalUndoWindowMs），
        // 这里只负责在还能撤销时把动作挂上去，点下去调 vm.undoRemoval()。
        // 撤销条和普通提示是两条互不打断的通道：
        //   · 普通提示以 vm.message 作 key，其余各处 `vm.message = …` 照旧，新提示随时顶掉上一条；
        //   · 撤销条只以 removalUndoToken 作 key——窗口期内别处写 vm.message 不会再取消这条协程，
        //     撤掉用户唯一能点的那颗「撤销」。普通提示通道把这句文案放行给这里，也不会重复弹一遍。
        // 开窗时 vm 先写 message、再自增 token，所以 token 一变就读得到本窗口的文案；抄进本地
        // state 之后，message 再被改写也不影响手上这一条。
        var undoNotice by remember { mutableStateOf<String?>(null) }
        LaunchedEffect(vm.removalUndoToken) {
            if (vm.removalUndoToken == 0) return@LaunchedEffect
            val notice = vm.message?.takeIf { vm.undoesRemoval(it) } ?: return@LaunchedEffect
            undoNotice = notice
            // 这句文案归撤销通道独占：从 message 上摘掉，普通提示通道就不会再弹一遍同样的字。
            if (vm.message == notice) vm.message = null
            val result = snack.showSnackbar(notice, actionLabel = "撤销", duration = SnackbarDuration.Long)
            // 点下去时窗口已经关了（超时、或被下一次移除顶掉）：文件已经删掉，得给个交代。
            if (result == SnackbarResult.ActionPerformed && !vm.undoRemoval()) vm.message = "已超过可撤销时间"
            if (undoNotice == notice) undoNotice = null
        }
        LaunchedEffect(vm.message) {
            val message = vm.message ?: return@LaunchedEffect
            // 撤销文案由 removalUndoToken 那条通道负责，这里放行：不显示，也不清空。
            if (vm.undoesRemoval(message)) return@LaunchedEffect
            if (vm.activeBookId != null) withTimeoutOrNull(1000) { snack.showSnackbar(message) }
            else snack.showSnackbar(message)
            if (vm.message == message) vm.message = null
        }
        val book = vm.activeReaderBook
        // 开书交接：点击后书架立即让位给阅读页，阅读页在内容真正画出来之前显示加载动画。
        // 原先的"封面飞升"覆盖层用的是书架缩略图（480×720），放大到全屏又糊又被圆角裁断，
        // 而且和加载动画抢同一块区域，观感杂乱。现在只保留加载动画这一条过渡。
        fun openFromLibrary(target: Book) {
            if (target.cloudOnly) { vm.open(target); return }
            if (vm.activeBookId == target.id) return
            vm.open(target)
        }
        val view = LocalView.current
        val activity = remember(view) {
            var context = view.context
            while (context is ContextWrapper && context !is Activity) context = context.baseContext
            context as? Activity
        }
        val window = activity?.window
        var leavingDraftIds by rememberSaveable { mutableStateOf<List<String>>(emptyList()) }
        var finishAfterDrafts by rememberSaveable { mutableStateOf(false) }
        fun finishLeaving() {
            leavingDraftIds = emptyList()
            if (finishAfterDrafts) activity?.finish() else vm.close()
        }
        fun saveBeforeLeaving(ids: List<String>) {
            if (ids.isEmpty()) finishLeaving()
            else vm.saveBookDraft(ids.first()) { saveBeforeLeaving(ids.drop(1)) }
        }
        fun closeReader() {
            val id = vm.activeBookId
            if (id != null && (vm.hasBookDraft(id) || id in vm.editingBookIds)) {
                finishAfterDrafts = false
                leavingDraftIds = listOf(id)
            } else vm.close()
        }
        BackHandler(enabled = book == null && (vm.unsavedBookIds.isNotEmpty() || vm.editingBookIds.isNotEmpty())) {
            finishAfterDrafts = true
            leavingDraftIds = (vm.unsavedBookIds + vm.editingBookIds).toList()
        }
        SideEffect {
            if (book == null && window != null) {
                WindowCompat.getInsetsController(window, view).apply {
                    isAppearanceLightStatusBars = !state.settings.nightMode
                    isAppearanceLightNavigationBars = !state.settings.nightMode
                }
            }
        }
        if (book != null) {
            var showSpeechSettings by remember(book.id) { mutableStateOf(false) }
            var resumeSearch by remember(book.id) { mutableStateOf<ReaderSearchDraft?>(null) }
            val modernPublication = book.format in setOf(BookFormat.EPUB, BookFormat.MOBI, BookFormat.PDF) && !book.hasTextEdits
            key(book.id, if (modernPublication) null else book.contentVersion, if (modernPublication) null else book.chapters) {
                val speechFactory: (android.content.Context) -> ReaderSpeechController = remember(state.speechEngine, vm.aiSpeechConfig, state.aiSpeechFallback,
                    if (state.speechEngine == SpeechEngine.AI && vm.aiSpeechConfig?.rolePromptEnabled == true) book.voiceRoles else null,
                    if (state.speechEngine == SpeechEngine.AI && vm.aiSpeechConfig?.rolePromptEnabled == true) state.commonVoiceRoles else null, networkPermission) {
                    { context: android.content.Context -> if (state.speechEngine == SpeechEngine.AI) AiReaderSpeech(context, bookId = book.id,
                        fallbackEnabled = state.aiSpeechFallback, rolesProvider = { book.voiceRoles }, commonRolesProvider = { state.commonVoiceRoles },
                        bookProvider = { book }, onCacheChanged = vm::notifyAiSpeechCacheChanged,
                        beforeNetwork = networkPermission::ensureAccess) else ReaderSpeech(context) }
                }
                // 书内设置与应用设置各有一份图标配色：阅读器内部单独提供，互不影响。
                CompositionLocalProvider(LocalReaderSpeechFactory provides speechFactory,
                    LocalIconAppearance provides settings.iconAppearance) {
                // 加载动画完全由阅读页自己守到首帧（onContentReady 默认空实现）；
                // 书架层在开书后已不再组合，不需要再向上层回报"内容就绪"。
                ReaderScreen(book, settings, vm.readerAnnotations(book.id),
                    onClose = ::closeReader,
                    onReaderAnchor = { if (vm.activeReaderBook?.contentVersion == book.contentVersion) vm.engineProgress(book.id, it) },
                    onSavePublication = { draftId -> vm.previewPublicationDraft(book.id, draftId) },
                    onPreviewPublicationBatch = { draftIds -> vm.previewPublicationBatch(book.id, draftIds) },
                    onReloadPublication = { sha, approximate, idle -> vm.reloadExternalPublication(book.id, book.contentVersion, sha, approximate, idle) },
                    onProgress = { chapter, page, offset, progress, imagePath -> vm.progress(chapter, page, offset, progress, book.id, imagePath) },
                    onSettings = changeReaderSettings,
                    onAddAnnotation = vm::annotate, onDeleteAnnotation = vm::deleteAnnotation,
                    onImportFont = ::importFont, volumeEvents = volumeEvents,
                    onEditTxt = vm::editTxt, onChapterRules = { showChapterRules = true }, onImportBackground = ::importBackground,
                    onReplaceMatch = { result, expected, replacement ->
                        val current = vm.activeReaderBook
                        // A callback queued by a disposed reader cannot authorize editing the next
                        // active book, even if both happen to contain the same quoted sentence.
                        if (current != null && current.id == book.id && current.contentVersion == book.contentVersion &&
                            current.sourcePath == book.sourcePath && current.sourceUri == book.sourceUri &&
                            current.renditionPath == book.renditionPath &&
                            current.chapters.map { it.id to it.textPath } == book.chapters.map { it.id to it.textPath }) {
                            resumeSearch = ReaderSearchDraft(result.query ?: expected, replacement, result.options)
                            vm.replaceBookMatch(result.chapter, result.offset, expected, replacement, result.changes)
                        }
                    }, onReplaceAll = { query, replacement ->
                        resumeSearch = ReaderSearchDraft(query, replacement)
                        vm.replaceAllBookMatches(query, replacement)
                    }, textEditBusy = vm.textEditBusy, resumeSearch = resumeSearch, onSearchClosed = { resumeSearch = null },
                    onSpeechSettings = { showSpeechSettings = true },
                    onGenerateSpeech = if (book.mode == LibraryMode.NOVEL && !book.cloudOnly) { chapters -> generateSpeech { vm.generateAiSpeech(book.id, chapters) } } else null,
                    speechGenerationBusy = vm.aiSpeechGenerations[book.id]?.running == true,
                    speechCacheConfig = vm.aiSpeechConfig, speechCacheRevision = vm.aiSpeechCacheRevision,
                    commonVoiceRoles = state.commonVoiceRoles,
                    onResetDefaults = { vm.resetReaderSettings(book.mode) }, speechGeneration = vm.aiSpeechGenerations[book.id],
                    onCancelSpeech = { vm.cancelAiSpeechGeneration(book.id) },
                    einkMode = state.einkMode, tabletDualPage = state.tabletDualPage,
                    hasUnsavedText = vm.hasBookDraft(book.id), saveProgress = vm.bookSaveProgress[book.id],
                    onSaveText = { vm.saveBookDraft(book.id) },
                    onRoleSelection = if (book.mode == LibraryMode.NOVEL) { text ->
                        selectedRoleText = text; voiceRolesBookId = book.id
                    } else null)
                }
            }
            if (showSpeechSettings) SpeechEngineDialog(state.speechEngine, vm.aiSpeechConfig, vm::setSpeechEngine,
                vm::saveAiSpeech, { showSpeechSettings = false }, profiles = vm.aiSpeechProfiles,
                onSelectProfile = vm::selectAiSpeechProfile, onSaveProfile = vm::saveAiSpeechProfile,
                onTestConnection = testAiConnection,
                fallbackEnabled = state.aiSpeechFallback, onFallbackEnabled = vm::setAiSpeechFallback,
                onBookRoles = { selectedRoleText = null; voiceRolesBookId = book.id; showSpeechSettings = false })
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.BottomCenter) {
                SnackbarHost(snack, Modifier.navigationBarsPadding().padding(12.dp))
            }
        }
        // 书架只在没有书打开时组合。开书后阅读页自己负责加载动画，书架不再留在下面，
        // 避免加载态与书架内容同时出现在画面上。
        if (book == null) {
            // 只有一套纸面：Scaffold 用纸色，玻璃只作为浮在纸面上的材质出现在
            // 导航条、顶栏按钮与卡片上，不再有第二套渐变背景皮肤。
            Box(Modifier.fillMaxSize()) {
            Scaffold(containerColor = Paper,
                snackbarHost = { SnackbarHost(snack) }, bottomBar = {
                AppNavigationBar(tab) { tab = it }
            }) { padding ->
                Box(Modifier.fillMaxSize().padding(padding).clipToBounds(), contentAlignment = Alignment.TopCenter) {
                    Column(Modifier.fillMaxSize().widthIn(max = 720.dp)) {
                        // 顶栏（模式切换 + 三个圆钮）只在阅读/书架出现。设置页没有这一行，
                        // 它的高度变化发生在下一页 alpha=0 的那一帧，用户看不到；
                        // 不再给高度做动画（布局动画本身就容易读成"抖"）。
                        val tabMotion = LocalAppMotionEnabled.current && !LocalAppEinkMode.current
                        // 底部 tab 切换仍不交叉淡化：交叉淡化要求旧页面在过渡期间继续活着，会破坏
                        // "隐藏页不持有弹窗/副作用"的不变量。改成两段式：旧页按 panelSwapOut 淡出 →
                        // 换页 → 新页按 panelSwapIn 淡入，并沿切换方向位移 8dp 落位（tab 索引变大
                        // 从右侧进、变小从左侧进），任意时刻只有一页在组合。
                        // shownTab 只比选中的 tab 慢一次退场，顶栏与页面 key 都跟着它走，这样
                        // 设置页那一行的高度变化依旧发生在 alpha=0 的那一帧。
                        var shownTab by remember { mutableStateOf(tab) }
                        // 1 = 到位，0 = 过渡端点；退场与入场共用它，规格分别是 panelSwapOut / panelSwapIn。
                        val tabProgress = remember { Animatable(1f) }
                        // 当前半程的位移方向（-1 向左 / +1 向右），静止时为 0 不再位移。
                        var tabShift by remember { mutableStateOf(0f) }
                        LaunchedEffect(tab) {
                            // 退场途中被点回原 tab（0→1→0、1→2→1）：此刻 tab == shownTab，下面是提前
                            // return，但动画已经停在半路（alpha < 1、还带着位移），不自己收回来页面就
                            // 永久停在半透明+偏移上。所以这里先把进度走回 1，位移随进度归零。
                            if (tab == shownTab) {
                                if (tabProgress.value != 1f) {
                                    // 位移方向保持退场那一侧，进度回到 1 时（1 - progress）= 0，位移自然归零。
                                    if (tabMotion) tabProgress.animateTo(1f, MotionTokens.panelSwapIn)
                                    else tabProgress.snapTo(1f)
                                }
                                tabShift = 0f
                                return@LaunchedEffect
                            }
                            if (!tabMotion) {
                                shownTab = tab
                                tabShift = 0f
                                tabProgress.snapTo(1f)
                                return@LaunchedEffect
                            }
                            val direction = if (tab > shownTab) 1f else -1f
                            // 旧页朝来向的反侧退场，然后新页从来向那一侧落位。
                            tabShift = -direction
                            tabProgress.animateTo(0f, MotionTokens.panelSwapOut)
                            shownTab = tab
                            tabShift = direction
                            tabProgress.snapTo(0f)
                            tabProgress.animateTo(1f, MotionTokens.panelSwapIn)
                            tabShift = 0f
                        }
                        if (shownTab != 2) ModeTabs(vm.mode, { vm.mode = it },
                            { showNotes = true }, { showImport = true },
                            importEnabled = !vm.loading, nightMode = dark, onToggleNight = toggleNight)
                        val tabShiftPx = with(LocalDensity.current) { 8.dp.toPx() }
                        // Descendant graphics layers (covers, press feedback, overscroll) may
                        // draw outside lazy-list bounds; this viewport owns the chrome boundary.
                        Box(Modifier.weight(1f).fillMaxWidth().clipToBounds().testTag("main_page_viewport")
                            .graphicsLayer {
                                alpha = tabProgress.value
                                translationX = tabShift * tabShiftPx * (1f - tabProgress.value)
                            }) {
                        if (vm.loading) {
                            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator(color = Olive) }
                        } else {
                            // 保持"当前选中的 tab 才保持组合"的既有不变量：隐藏页面不得持有弹窗、
                            // 缓存扫描或其他副作用。持久化的导航/列表状态单独保存。
                            // tab 0（阅读首页）与 tab 1（书架）的外层 key 都不含模式：模式切换的动画
                            // 由各自的 Crossfade 负责。若外层 key 含模式，SaveableStateProvider 会重建
                            // 整个子树，Crossfade 首帧 target==current 永不播放（详见书架分支内注释）。
                            val tabKey = if (shownTab == 2) "settings" else if (shownTab == 1) "library" else "home"
                            tabStates.SaveableStateProvider(tabKey) {
                                CompositionLocalProvider(LocalBookCoverCache provides coverCache) {
                                    when (shownTab) {
                                        0 -> Crossfade(targetState = vm.mode,
                                            animationSpec = reducedOr(MotionTokens.pill, LocalAppMotionEnabled.current && !LocalAppEinkMode.current),
                                            label = "home_mode_crossfade") { modeIt ->
                                            // 阅读首页同样按模式交叉过渡：小说/漫画切换时首书卡片与统计
                                            // 不是瞬换，而是旧内容淡出、新内容淡入，和书架的切换节奏一致。
                                            // saveable 作用域同样下沉到每个模式分支，切回时首页滚动位置不丢。
                                            tabStates.SaveableStateProvider("0:${modeIt.name}") {
                                                key(modeIt) {
                                                    ReadingHome(state.books.filter { it.mode == modeIt }, state.readingSeconds,
                                                        ::openFromLibrary, { tab = 1 }, { showImport = true },
                                                        onCloud = ::cloudBook, cloudBusy = vm.cloudBusy, cloudBookId = vm.cloudBookId,
                                                        cloudTaskLabel = vm.cloudTaskLabel, cloudFraction = vm.cloudFraction,
                                                        onCancelCloud = vm::cancelCloudUpload, cloudCanCancel = vm.cloudUploadCancellable,
                                                        cloudTransfers = vm.cloudTransfers, cloudDirtyBookIds = vm.cloudDirtyBookIds)
                                                }
                                            }
                                        }
                                        1 -> Crossfade(targetState = vm.mode,
                                            animationSpec = reducedOr(MotionTokens.pill, LocalAppMotionEnabled.current && !LocalAppEinkMode.current),
                                            label = "library_mode_crossfade") { modeIt ->
                                            // 注意：Crossfade 必须处于"模式不变、外层 key 不含模式"的作用域。AnimatedContent 家族
                                            // 不为主状态每个分支维护可保存状态（saveable state 由外层作用域统一保存），所以模式一到
                                            // 切换，若分支内不再套 SaveableStateProvider，旧模式的排序/过滤/网格/滚动状态就会被
                                            // 重置。这里把 saveable 作用域下沉到每个模式分支，模式离开组合时由 provider 暂存其
                                            // 保存状态，切回时恢复——既是 Crossfade 能播放动画的前提，也让旧的单份保存不丢失。
                                            // 按目标模式取数：每个 Book 都会保留在旧模式下已组合好的封面网格。
                                            val modeBooks = state.books.filter { it.mode == modeIt }
                                            val modePending = vm.pendingImport?.takeIf { it.mode == modeIt }
                                            val modeGroups = state.groups.filter { it.mode == modeIt }
                                            tabStates.SaveableStateProvider("1:${modeIt.name}") {
                                                key(modeIt) {
                                                Bookshelf(modeBooks, query, { query = it }, ::openFromLibrary, vm::deleteBook, { showImport = true },
                                                    modeGroups, vm::createGroup, vm::renameGroup,
                                                    vm::deleteGroup, vm::moveBookToGroup, pending = modePending,
                                                    onCloud = ::cloudBook, cloudBusy = vm.cloudBusy, cloudBookId = vm.cloudBookId,
                                                    cloudTaskLabel = vm.cloudTaskLabel, cloudFraction = vm.cloudFraction,
                                                    onCancelCloud = vm::cancelCloudUpload, onDeleteCloud = { target -> cloudTask { vm.deleteCloudBook(target) } },
                                                    cloudCanCancel = vm.cloudUploadCancellable, onClearAiSpeechCache = vm::clearAiSpeechCache, onCloudBatch = { books ->
                                                        if (!vm.cloudConfigured) { tab = 2; vm.message = "请先配置 WebDAV 网盘" } else cloudTask { vm.transferCloudBooks(books) }
                                                    }, onRestoreCloudBookInfo = {
                                                        if (!vm.cloudConfigured) { tab = 2; vm.message = "请先配置 WebDAV 网盘" }
                                                        else cloudTask { vm.restoreCloudBookInfo() }
                                                    }, onGenerateSpeech = { id -> generateSpeech { vm.generateAiSpeech(id) } },
                                                    onVoiceRoles = { id -> selectedRoleText = null; voiceRolesBookId = id },
                                                    onRemoveWithCloud = { target, cloud ->
                                                        if (cloud) cloudTask { vm.removeBook(target, true) } else vm.removeBook(target, false)
                                                    }, onClearSpeechWithCloud = { book, _ -> vm.clearAiSpeechCache(book) },
                                                    cloudConfigured = vm.cloudConfigured, meteredNetwork = vm.meteredNetwork,
                                                    speechCacheRevision = vm.aiSpeechCacheRevision, cloudTransfers = vm.cloudTransfers,
                                                    cloudDirtyBookIds = vm.cloudDirtyBookIds, pendingImports = vm.pendingImports.filter { it.mode == modeIt },
                                                    onRemoveBatch = { selected, cloud ->
                                                        if (cloud && selected.any { it.cloudEnabled || it.cloudOnly }) cloudTask { vm.removeBooks(selected, true) }
                                                        else vm.removeBooks(selected, cloud)
                                                    })
                                                }
                                            }
                                        }
                                        else -> SettingsScreen(state, { vm.settings(vm.readerSettings.copy(nightMode = it.nightMode)) }, vm::saveChapterRule,
                                            ::importFont, vm::clearHistory, cloudAccount = vm.cloudAccount,
                                            cloudServerUrl = vm.cloudServerUrl,
                                            cloudConfigured = vm.cloudConfigured, cloudBusy = vm.cloudBusy, cloudTaskLabel = vm.cloudTaskLabel,
                                            cloudFraction = vm.cloudFraction, onSaveCloudAccount = { account, password, server ->
                                                startNetworkTask(server) { vm.saveCloudAccount(account, password, server) }
                                            },
                                            onTestCloudConnection = { cloudTask { vm.testCloudConnection() } }, onCloudAutoBackup = { enabled ->
                                                if (enabled) cloudTask { vm.setCloudAutoBackup(true) } else vm.setCloudAutoBackup(false)
                                            },
                                            onRestoreCloudBookInfo = { cloudTask { vm.restoreCloudBookInfo() } }, onDisconnectCloud = vm::disconnectCloud,
                                            onCloudAutoBackupMetered = vm::setCloudAutoBackupMetered,
                                            aiSpeechConfig = vm.aiSpeechConfig, onSpeechEngine = vm::setSpeechEngine, onSaveAiSpeech = vm::saveAiSpeech,
                                            aiSpeechProfiles = vm.aiSpeechProfiles, onSelectAiSpeechProfile = vm::selectAiSpeechProfile,
                                            onSaveAiSpeechProfile = vm::saveAiSpeechProfile,
                                            onTestAiSpeechConnection = testAiConnection,
                                            onThemeMode = changeNight, onClearAiSpeechCaches = vm::clearAiSpeechCaches,
                                            onTestCloudDraftConnection = { account, password, server ->
                                                networkPermission.ensureAccess(server)
                                                vm.testCloudDraftConnection(account, password, server)
                                            },
                                            onAiSpeechFallback = vm::setAiSpeechFallback,
                                            onBookVoiceRoles = { id -> selectedRoleText = null; voiceRolesBookId = id },
                                            onCleanup = { kind, cloud ->
                                                if (cloud && kind != LibraryCleanupKind.AI_AUDIO) cloudTask { vm.cleanupLibrary(kind, true) }
                                                else vm.cleanupLibrary(kind, cloud)
                                            }, speechCacheRevision = vm.aiSpeechCacheRevision,
                                            meteredNetwork = vm.meteredNetwork, onCommonVoiceRoles = { commonVoiceRolesOpen = true },
                                            onEinkMode = vm::setEinkMode, onTabletDualPage = vm::setTabletDualPage,
                                            onIconAppearance = vm::setIconAppearance,
                                            onNavigate = appearanceMotion::finishForInteraction)
                                    }
                                }
                            }
                        }
                        }
                    }
                }
            }
            }
        }
        if (showImport) {
            ModalBottomSheet(onDismissRequest = { showImport = false }, containerColor = Paper) {
                // 级联进入（spec f，同 BookActionSheet）：标题 → 文件 → 文件夹 → 支持格式依次披露。
                Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp).padding(bottom = 28.dp)) {
                    StaggeredReveal(order = 0) {
                        Text("导入书籍", fontSize = 17.sp, fontWeight = FontWeight.SemiBold)
                        Text("同名文件会自动创建副本，不会覆盖原书", color = Muted, fontSize = 11.5.sp,
                            modifier = Modifier.padding(top = 4.dp, bottom = 18.dp))
                    }
                    StaggeredReveal(order = 1) {
                        // 主操作仍是主色实心按钮，但表面换成带边缘光与投影的玻璃，不再是平涂色块。
                        val filePress = remember { MutableInteractionSource() }
                        Row(Modifier.fillMaxWidth().height(56.dp).liquidGlass(16.dp, fill = Olive)
                            .glassPress(16.dp, filePress, scaleTo = .985f)
                            .clickable(interactionSource = filePress, indication = null) {
                                selectedImportMode = vm.mode; showImport = false; tab = 1
                                files.launch(arrayOf("*/*"))
                            }.padding(horizontal = 18.dp).testTag("import_from_files"),
                            verticalAlignment = Alignment.CenterVertically) {
                            KubaiGlyphIcon(KubaiIcon.FILE_TEXT, Color.White, Modifier.size(22.dp))
                            Text("从文件导入", fontSize = 15.sp, fontWeight = FontWeight.SemiBold, color = Color.White,
                                modifier = Modifier.weight(1f).padding(start = 12.dp))
                            RowChevron(Color.White.copy(alpha = .85f), Modifier.size(18.dp))
                        }
                    }
                    StaggeredReveal(order = 2) {
                        Column {
                            Spacer(Modifier.height(12.dp))
                            val folderPress = remember { MutableInteractionSource() }
                            Row(Modifier.fillMaxWidth().height(52.dp).liquidGlass(16.dp)
                                .glassPress(16.dp, folderPress, scaleTo = .985f)
                                .clickable(interactionSource = folderPress, indication = null) {
                                    showImport = false; tab = 1; vm.mode = LibraryMode.COMIC; folder.launch(null)
                                }.padding(horizontal = 18.dp).testTag("import_from_folder"),
                                verticalAlignment = Alignment.CenterVertically) {
                                KubaiGlyphIcon(KubaiIcon.FOLDER, modifier = Modifier.size(22.dp))
                                Text("从文件夹批量导入", fontSize = 14.5.sp, fontWeight = FontWeight.Medium,
                                    modifier = Modifier.weight(1f).padding(start = 12.dp))
                                Text("漫画", fontSize = 11.sp, color = Muted)
                                RowChevron(Muted, Modifier.size(16.dp))
                            }
                        }
                    }
                    StaggeredReveal(order = 3) {
                        Text("EPUB · TXT · MOBI · PDF · 图片", color = Muted, fontSize = 11.sp,
                            modifier = Modifier.padding(top = 14.dp))
                    }
                }
            }
        }
        if (showNotes) {
            NotebookDialog(state, onDismiss = { showNotes = false }, onDelete = vm::deleteAnnotation, onOpen = { annotation ->
                state.books.find { it.id == annotation.bookId }?.let { target ->
                    vm.open(target.copy(chapterIndex = annotation.chapterIndex, pageIndex = annotation.pageIndex,
                        characterOffset = annotation.characterOffset, positionImagePath = annotation.imagePath))
                }
                showNotes = false
            })
        }
        if (vm.pendingImportConflict != null) ImportBookConflictDialog(requireNotNull(vm.pendingImportConflict), vm::resolveImportConflict)
        else if (vm.pendingCloudManifestConflict != null) CloudManifestConflictDialog(requireNotNull(vm.pendingCloudManifestConflict), vm.cloudManifestConflictBusy, vm::cancelCloudManifestConflict, vm::confirmCloudManifestConflict)
        else if (vm.pendingCloudUpload != null) CloudRestoreDialog(vm.cloudUploadConflicts, vm.meteredNetwork, vm.cloudBusy,
            vm::cancelCloudUploadConflict, { selections, metered ->
                cloudTask { vm.resolveCloudUploadSelections(selections, metered) }
            }, uploading = true)
        else if (vm.pendingCloudRestore != null) CloudRestoreDialog(vm.cloudRestoreConflicts, vm.meteredNetwork, vm.cloudBusy,
            vm::cancelCloudRestore, { selections, metered ->
                cloudTask { vm.resolveCloudRestoreSelections(selections, metered) }
            })
        if (showChapterRules) {
            ChapterRulesDialog(state.settings.chapterRules, state.settings.activeChapterRuleId,
                onDismiss = { showChapterRules = false }, onSavePreset = vm::saveChapterRulePreset,
                onSelect = { showChapterRules = false; vm.selectChapterRule(it) }, onDelete = vm::deleteChapterRule)
        }
        state.books.firstOrNull { it.id == voiceRolesBookId }?.let { target ->
            BookVoiceRolesDialog(target, { vm.saveBookVoiceRoles(target.id, it) },
                { voiceRolesBookId = null; selectedRoleText = null }, selectedRoleText, saving = vm.savingBookVoiceRoles)
        }
        if (commonVoiceRolesOpen) BookVoiceRolesDialog(
            Book(id = "__common_roles__", title = "通用角色", format = BookFormat.TXT, mode = LibraryMode.NOVEL,
                chapters = emptyList(), voiceRoles = state.commonVoiceRoles), vm::saveCommonVoiceRoles,
            { commonVoiceRolesOpen = false }, saving = vm.savingBookVoiceRoles)
        if (vm.rebuildingContents) {
            AlertDialog(onDismissRequest = {}, confirmButton = {}, title = { Text("正在更新目录") },
                text = { Text("正在迁移阅读位置、书签和笔记") })
        }
        if (leavingDraftIds.isNotEmpty()) ReaderUnsavedChangesDialog(
            titles = leavingDraftIds.mapNotNull { id -> state.books.find { it.id == id }?.title },
            saving = leavingDraftIds.any { it in vm.editingBookIds || it in vm.bookSaveProgress },
            onSave = { saveBeforeLeaving(leavingDraftIds.filter(vm::hasBookDraft)) },
            onDiscard = { leavingDraftIds.forEach(vm::discardBookDraft); finishLeaving() },
            onCancel = { leavingDraftIds = emptyList() },
            preparing = leavingDraftIds.any { it in vm.editingBookIds && it !in vm.bookSaveProgress })
    }
    }
    }
}

@Composable internal fun ModeTabs(mode: LibraryMode, onMode: (LibraryMode) -> Unit, onNotes: () -> Unit,
    onImport: () -> Unit = {}, importEnabled: Boolean = true, nightMode: Boolean = false, onToggleNight: () -> Unit = {}) {
    Row(Modifier.padding(start = 20.dp, end = 12.dp, top = 6.dp).fillMaxWidth().height(52.dp).testTag("mode_tabs"),
        verticalAlignment = Alignment.CenterVertically) {
        LibraryModeSwitch(mode, onMode, Modifier.weight(1f))
        // 顶栏三枚图标按设计稿用 Canvas 绘制：月牙+星 / 实心书签 / 加号。
        // 三个按钮都换成液态玻璃（与底部导航同一材质），日夜切换时玻璃本身随主题换色，
        // 不是图标底突然从浅蓝翻成深蓝。
        GlassIconButton(onClick = onToggleNight, tag = "top_night_mode",
            description = if (nightMode) "切换到日间模式" else "切换到夜间模式") {
            // 日/夜图标做交叉淡化并轻微旋转，和玻璃换色、旧帧光圈一起构成一次连续过渡；
            // 减弱动效下 Crossfade 走 snap，只剩瞬时替换。
            Crossfade(nightMode, animationSpec = reducedOr(MotionTokens.expandSheet,
                LocalAppMotionEnabled.current && !LocalAppEinkMode.current), label = "night_glyph") { night ->
                NightModeGlyph(night, 24.dp)
            }
        }
        Spacer(Modifier.width(4.dp))
        GlassIconButton(onClick = onNotes, tag = "notebook_entry", description = "书签与笔记") {
            NotesGlyph(24.dp)
        }
        Spacer(Modifier.width(4.dp))
        GlassIconButton(onClick = onImport, tag = "top_import", description = "导入书籍", enabled = importEnabled) {
            ImportGlyph(importEnabled)
        }
    }
}

/** 顶栏玻璃圆钮：40dp 触控区、14dp 圆角，按下只加亮玻璃，不画灰色涟漪。 */
@Composable private fun GlassIconButton(onClick: () -> Unit, tag: String, description: String,
    enabled: Boolean = true, content: @Composable () -> Unit) {
    val interaction = remember { MutableInteractionSource() }
    Box(Modifier.size(40.dp).liquidGlass(14.dp)
        .glassPress(14.dp, interaction, scaleTo = .94f)
        .clickable(interactionSource = interaction, indication = null, enabled = enabled, onClick = onClick)
        .testTag(tag).semantics { contentDescription = description },
        contentAlignment = Alignment.Center) { content() }
}
