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
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.MenuBook
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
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
        LaunchedEffect(vm.message) {
            vm.message?.let { message ->
                if (vm.activeBookId != null) withTimeoutOrNull(1000) { snack.showSnackbar(message) }
                else snack.showSnackbar(message)
                if (vm.message == message) vm.message = null
            }
        }
        var recentOpenId by remember { mutableStateOf<String?>(null) }
        var libraryOpenGeneration by remember { mutableIntStateOf(0) }
        val book = vm.activeReaderBook
        var readinessGeneration by remember(book?.id) { mutableIntStateOf(libraryOpenGeneration) }
        // TXT and an explicitly selected recent publication prepare under the live library.
        // Capture recency at the click boundary: vm.open updates lastReadAt for every book.
        var nativePageReady by remember(book?.id) {
            mutableStateOf(book == null || book.format != BookFormat.TXT && book.id != recentOpenId)
        }
        fun openFromLibrary(target: Book) {
            if (target.cloudOnly) { vm.open(target); return }
            if (vm.activeBookId == target.id && !nativePageReady && readinessGeneration == libraryOpenGeneration) return
            libraryOpenGeneration++
            if (vm.activeBookId == target.id && !nativePageReady) {
                // A newer linked-source check may have failed while this live reader finished.
                // Re-selecting it reclaims presentation; it must not restart the ready session.
                readinessGeneration = libraryOpenGeneration
                return
            }
            val recent = state.books.filter { it.mode == target.mode && it.lastReadAt > 0 }.maxByOrNull { it.lastReadAt }
            recentOpenId = target.id.takeIf { it == recent?.id && target.format in setOf(BookFormat.EPUB, BookFormat.MOBI) }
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
                CompositionLocalProvider(LocalReaderSpeechFactory provides speechFactory) {
                val expectedReadiness = readinessGeneration
                val contentReady = remember(book.id, book.contentVersion, expectedReadiness) {
                    {
                        val active = vm.activeReaderBook
                        if (libraryOpenGeneration == expectedReadiness && active?.id == book.id &&
                            active.contentVersion == book.contentVersion) nativePageReady = true
                    }
                }
                ReaderScreen(book, settings, vm.readerAnnotations(book.id),
                    onClose = ::closeReader,
                    onContentReady = contentReady,
                    preparingBehindLibrary = !nativePageReady,
                    onReaderAnchor = { if (vm.activeReaderBook?.contentVersion == book.contentVersion) vm.engineProgress(book.id, it) },
                    onSavePublication = { draftId, sourceOverride -> vm.savePublicationDraft(book.id, draftId, sourceOverride) },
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
        if (book == null || !nativePageReady) {
            Scaffold(containerColor = Paper, snackbarHost = { SnackbarHost(snack) }, bottomBar = {
                AppNavigationBar(tab) { tab = it }
            }) { padding ->
                Box(Modifier.fillMaxSize().padding(padding).clipToBounds(), contentAlignment = Alignment.TopCenter) {
                    Column(Modifier.fillMaxSize().widthIn(max = 720.dp)) {
                        if (tab != 2) ModeTabs(vm.mode, { vm.mode = it }, { showNotes = true }, { showImport = true },
                            importEnabled = !vm.loading, nightMode = dark, onToggleNight = toggleNight)
                        // Descendant graphics layers (covers, press feedback, overscroll) may
                        // draw outside lazy-list bounds; this viewport owns the chrome boundary.
                        Box(Modifier.weight(1f).fillMaxWidth().clipToBounds().testTag("main_page_viewport")) {
                        if (vm.loading) {
                            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator(color = Olive) }
                        } else {
                            val pending = vm.pendingImport?.takeIf { it.mode == vm.mode }
                            val books = state.books.filter { it.mode == vm.mode }
                            // Keep only the selected tab composed: hidden pages must not keep dialogs,
                            // cache scans, or other effects alive. Save stable navigation/list state separately.
                            val tabKey = if (tab == 2) "settings" else "$tab:${vm.mode.name}"
                            tabStates.SaveableStateProvider(tabKey) {
                                CompositionLocalProvider(LocalBookCoverCache provides coverCache) {
                                    when (tab) {
                                        0 -> ReadingHome(books, state.readingSeconds, ::openFromLibrary, { tab = 1 }, { showImport = true },
                                            onCloud = ::cloudBook, cloudBusy = vm.cloudBusy, cloudBookId = vm.cloudBookId,
                                            cloudTaskLabel = vm.cloudTaskLabel, cloudFraction = vm.cloudFraction,
                                            onCancelCloud = vm::cancelCloudUpload, cloudCanCancel = vm.cloudUploadCancellable,
                                            cloudTransfers = vm.cloudTransfers, cloudDirtyBookIds = vm.cloudDirtyBookIds)
                                        1 -> key(vm.mode) {
                                            Bookshelf(books, query, { query = it }, ::openFromLibrary, vm::deleteBook, { showImport = true },
                                                state.groups.filter { it.mode == vm.mode }, vm::createGroup, vm::renameGroup,
                                                vm::deleteGroup, vm::moveBookToGroup, pending = pending,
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
                                                cloudDirtyBookIds = vm.cloudDirtyBookIds, pendingImports = vm.pendingImports.filter { it.mode == vm.mode },
                                                onRemoveBatch = { selected, cloud ->
                                                    if (cloud && selected.any { it.cloudEnabled || it.cloudOnly }) cloudTask { vm.removeBooks(selected, true) }
                                                    else vm.removeBooks(selected, cloud)
                                                })
                                        }
                                        else -> SettingsScreen(state, { vm.settings(vm.readerSettings.copy(nightMode = it.nightMode)) }, vm::saveChapterRule,
                                            ::importFont, vm::clearHistory, mode = LibraryMode.NOVEL, cloudAccount = vm.cloudAccount,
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
        if (showImport) {
            ModalBottomSheet(onDismissRequest = { showImport = false }, containerColor = Paper) {
                Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp).padding(bottom = 28.dp)) {
                    Text("导入书籍", fontSize = 17.sp, fontWeight = FontWeight.SemiBold)
                    Text("同名文件会自动创建副本，不会覆盖原书", color = Muted, fontSize = 11.5.sp,
                        modifier = Modifier.padding(top = 4.dp, bottom = 18.dp))
                    Row(Modifier.fillMaxWidth().height(56.dp).clip(appShape(16.dp))
                        .background(Olive).clickable {
                            selectedImportMode = vm.mode; showImport = false; tab = 1
                            files.launch(arrayOf("*/*"))
                        }.padding(horizontal = 18.dp).testTag("import_from_files"),
                        verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Outlined.Description, null, Modifier.size(22.dp), tint = Color.White)
                        Text("从文件导入", fontSize = 15.sp, fontWeight = FontWeight.SemiBold, color = Color.White,
                            modifier = Modifier.weight(1f).padding(start = 12.dp))
                        Icon(appIcon(AppIcon.CHEVRON), null, Modifier.size(18.dp), tint = Color.White.copy(alpha = .85f))
                    }
                    Spacer(Modifier.height(12.dp))
                    Row(Modifier.fillMaxWidth().height(52.dp).clip(appShape(16.dp))
                        .background(MaterialTheme.colorScheme.surface)
                        .border(1.dp, MaterialTheme.colorScheme.outlineVariant, appShape(16.dp))
                        .clickable {
                            showImport = false; tab = 1; vm.mode = LibraryMode.COMIC; folder.launch(null)
                        }.padding(horizontal = 18.dp).testTag("import_from_folder"),
                        verticalAlignment = Alignment.CenterVertically) {
                        Icon(appIcon(AppIcon.FOLDER), null, Modifier.size(22.dp), tint = Color(0xFFFFC24B))
                        Text("从文件夹批量导入", fontSize = 14.5.sp, fontWeight = FontWeight.Medium,
                            modifier = Modifier.weight(1f).padding(start = 12.dp))
                        Text("漫画", fontSize = 11.sp, color = Muted)
                        Icon(appIcon(AppIcon.CHEVRON), null, Modifier.size(16.dp), tint = Muted)
                    }
                    Text("EPUB · TXT · MOBI · PDF · 图片", color = Muted, fontSize = 11.sp,
                        modifier = Modifier.padding(top = 14.dp))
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

@Composable internal fun ModeTabs(mode: LibraryMode, onMode: (LibraryMode) -> Unit, onNotes: () -> Unit,
    onImport: () -> Unit = {}, importEnabled: Boolean = true, nightMode: Boolean = false, onToggleNight: () -> Unit = {}) {
    Row(Modifier.padding(start = 20.dp, end = 12.dp, top = 6.dp).fillMaxWidth().height(52.dp).testTag("mode_tabs"),
        verticalAlignment = Alignment.CenterVertically) {
        LibraryModeSwitch(mode, onMode, Modifier.weight(1f))
        // 顶栏三枚图标按设计稿用 Canvas 绘制：月牙+星 / 实心书签 / 浅蓝底加号
        IconButton(onClick = onToggleNight, modifier = Modifier.size(40.dp).testTag("top_night_mode")) {
            NightModeGlyph(nightMode, 24.dp, Modifier.semantics {
                contentDescription = if (nightMode) "切换到日间模式" else "切换到夜间模式" })
        }
        IconButton(onClick = onNotes, modifier = Modifier.size(40.dp).testTag("notebook_entry")) {
            NotesGlyph(24.dp, Modifier.semantics { contentDescription = "书签与笔记" })
        }
        IconButton(onClick = onImport, enabled = importEnabled, modifier = Modifier.size(40.dp).testTag("top_import")) {
            ImportGlyph(importEnabled, modifier = Modifier.semantics { contentDescription = "导入书籍" })
        }
    }
}
