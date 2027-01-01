package com.eyue.reader

import android.app.Application
import android.net.Uri
import android.provider.OpenableColumns
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import androidx.work.WorkInfo
import com.eyue.reader.data.*
import com.eyue.reader.data.Annotation
import com.eyue.reader.data.cloud.CloudBackupService
import com.eyue.reader.ui.prepaginateBook
import com.eyue.reader.ui.readerLayoutSpec
import com.eyue.reader.ui.removeReaderPageCaches
import kotlinx.coroutines.async
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.Job
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.collectLatest
import java.io.File

class ReaderViewModel(application: Application) : AndroidViewModel(application) {
    private val repository = LibraryRepository(application)
    private val importer = DocumentImporter(application)
    private val aiSpeechStore = AiSpeechConfigStore(application)
    private val aiSpeechSubmissionJobs = mutableMapOf<String, Job>()
    private val aiSpeechCancellationJobs = mutableMapOf<String, Job>()
    private val aiSpeechTaskPreferences = application.getSharedPreferences("ai_speech_task", 0)
    private val aiSpeechObservedWorks = aiSpeechTaskPreferences.all.mapNotNull { (key, value) ->
        if (!key.startsWith("book:")) null else runCatching {
            key.removePrefix("book:") to java.util.UUID.fromString(value as String)
        }.getOrNull()
    }.toMap().toMutableMap()
    var aiSpeechCacheRevision by mutableStateOf(0)
        private set
    var savingBookVoiceRoles by mutableStateOf(false)
        private set
    var cleaningLibrary by mutableStateOf(false)
        private set
    private var systemDark = (application.resources.configuration.uiMode and
        android.content.res.Configuration.UI_MODE_NIGHT_MASK) == android.content.res.Configuration.UI_MODE_NIGHT_YES
    private var saveJob: Job? = null
    private var cloudJob: Job? = null
    private val cloudUploadJobs = mutableMapOf<String, Job>()
    private val cloudBookJobs = mutableMapOf<String, Job>()
    private var observedCloudUploads by mutableStateOf<Map<String, CloudTransferProgress>>(emptyMap())
    private var pendingCloudUploads by mutableStateOf<Map<String, CloudTransferProgress>>(emptyMap())
    private var cloudBookOperations by mutableStateOf<Map<String, CloudTransferProgress>>(emptyMap())
    private var cancellingCloudUploads by mutableStateOf<Set<String>>(emptySet())
    private val cloudUploadQueueMutex = Mutex()
    private var cloudGeneration = 0
    private var cloudMetadataJob: Job? = null
    private var cloudMetadataEpoch = 0
    private val cloudHistory = CloudBackupHistory(application)
    private val cloudFingerprintIndex = CloudBackupFingerprintIndex(repository)
    private var cloudFingerprintEpoch by mutableStateOf(0L)
    private var openJob: Job? = null
    private var sessionStarted = 0L
    private var foreground = false
    private val saveMutex = Mutex()
    private var structuralRevision = 0L
    private var savedStructuralRevision = 0L
    private var positionRevision = 0L
    private val pendingPositions = mutableMapOf<String, Long>()
    private val pendingPositionOverrides = mutableMapOf<String, Long>()
    private data class ImportRequest(val id: String, val uris: List<Uri>, val mode: LibraryMode,
        val folder: Boolean = false, val external: Boolean = false, val mimeType: String? = null, val requestId: String? = null)
    private val importRequests = Channel<ImportRequest>(Channel.UNLIMITED)
    private var activeImportId: String? = null
    private val externalRequestIds = mutableSetOf<String>()
    private var storageReady = false
    private data class ReaderViewport(val size: IntSize, val density: Density, val direction: LayoutDirection)
    private var readerViewport: ReaderViewport? = null
    private var preparingLayout = false
    var state by mutableStateOf(LibraryState())
        private set
    var loading by mutableStateOf(true)
        private set
    private var organizing by mutableStateOf(false)
    var editingBookIds by mutableStateOf<Set<String>>(emptySet())
        private set
    var importing: Boolean
        get() = organizing || editingBookIds.isNotEmpty()
        private set(value) { organizing = value }
    val textEditBusy: Boolean get() = organizing || activeBookId in editingBookIds
    private data class BookDraft(val baseBook: Book, val previewBook: Book,
        val annotations: List<Annotation>, val directories: List<File>)
    private var bookDrafts by mutableStateOf<Map<String, BookDraft>>(emptyMap())
    private val nativeEditPreviewStore by lazy { NativeEditPreviewStore(getApplication()) }
    private val nativeEditPreviewJobs = mutableMapOf<String, Job>()
    private val publicationPreviewStore by lazy { PublicationPreviewStore(getApplication()) }
    private val publicationPreviewJobs = mutableMapOf<String, Job>()
    val unsavedBookIds: Set<String> get() = bookDrafts.keys
    val activeReaderBook: Book? get() = activeBookId?.let { id ->
        bookDrafts[id]?.previewBook ?: state.books.find { it.id == id }
    }
    var bookSaveProgress by mutableStateOf<Map<String, BookSaveProgress>>(emptyMap())
        private set

    fun hasBookDraft(bookId: String): Boolean = bookId in bookDrafts
    fun readerAnnotations(bookId: String): List<Annotation> = bookDrafts[bookId]?.annotations
        ?: state.annotations.filter { it.bookId == bookId }
    var rebuildingContents by mutableStateOf(false)
        private set
    var importProgress by mutableStateOf<ImportProgress?>(null)
        private set
    var pendingImports by mutableStateOf<List<PendingImport>>(emptyList())
        private set
    val pendingImport: PendingImport? get() = pendingImports.firstOrNull()
    var pendingImportConflict by mutableStateOf<ImportBookConflict?>(null)
        private set
    private var importConflictAnswer: CompletableDeferred<Set<String>>? = null
    var message by mutableStateOf<String?>(null)
    var activeBookId by mutableStateOf<String?>(null)
        private set
    var mode by mutableStateOf(LibraryMode.NOVEL)
    var cloudAccount by mutableStateOf("")
        private set
    var cloudServerUrl by mutableStateOf(com.eyue.reader.data.cloud.DEFAULT_WEBDAV_SERVER)
        private set
    private var cloudIdentity by mutableStateOf<String?>(null)
    var cloudDirtyBookIds by mutableStateOf<Set<String>>(emptySet())
        private set
    var aiSpeechConfig by mutableStateOf<AiSpeechConfig?>(null)
        private set
    var aiSpeechProfiles by mutableStateOf<List<AiSpeechConfig>>(emptyList())
        private set
    var aiSpeechGenerations by mutableStateOf<Map<String, AiSpeechBatchProgress>>(emptyMap())
        private set
    val aiSpeechGeneration: AiSpeechBatchProgress? get() = aiSpeechGenerations[activeBookId]
        ?: aiSpeechGenerations.values.firstOrNull { it.running } ?: aiSpeechGenerations.values.lastOrNull()
    var pendingCloudRestore by mutableStateOf<List<com.eyue.reader.data.cloud.CloudBookInfo>?>(null)
        private set
    private var pendingRestoreMatches: Map<Pair<String, String>, CloudBookMatch> = emptyMap()
    val cloudRestoreConflicts: List<CloudRestoreConflict> get() = cloudRestoreConflicts(state, pendingCloudRestore.orEmpty(), pendingRestoreMatches)
    private var pendingRestoreIdentity: String? = null
    var pendingCloudUpload by mutableStateOf<List<com.eyue.reader.data.cloud.CloudBookInfo>?>(null)
        private set
    var pendingCloudManifestConflict by mutableStateOf<Book?>(null)
        private set
    var cloudManifestConflictBusy by mutableStateOf(false)
        private set
    private data class CloudManifestConflictSnapshot(val bookId: String, val account: String,
        val contentVersion: Int, val fingerprint: String)
    private var pendingCloudManifestConflictSnapshot: CloudManifestConflictSnapshot? = null
    private var checkingCloudManifestConflictBookIds by mutableStateOf<Set<String>>(emptySet())
    private var pendingUploadBookIds by mutableStateOf<Set<String>>(emptySet())
    private var pendingUploadMatches: Map<Pair<String, String>, CloudBookMatch> = emptyMap()
    private var pendingUploadIdentity: String? = null
    val cloudUploadConflicts: List<CloudRestoreConflict> get() =
        cloudUploadConflicts(state, pendingUploadBookIds, pendingCloudUpload.orEmpty(), pendingUploadMatches)
    val meteredNetwork: Boolean get() = (getApplication<Application>().getSystemService(android.content.Context.CONNECTIVITY_SERVICE)
        as android.net.ConnectivityManager).isActiveNetworkMetered
    var cloudConfigured by mutableStateOf(false)
        private set
    private var cloudOperationBusy by mutableStateOf(false)
    val cloudBusy: Boolean get() = cloudOperationBusy || cleaningLibrary
    val cloudTransfers: Map<String, CloudTransferProgress> get() = observedCloudUploads + pendingCloudUploads + cloudBookOperations +
        cancellingCloudUploads.associateWith { CloudTransferProgress("正在取消上传") }
    val cloudUploadCancellable: Boolean get() = cloudTransfers.values.any { it.cancellable }
    var cloudBookId by mutableStateOf<String?>(null)
        private set
    var cloudTaskLabel by mutableStateOf("")
        private set
    var cloudFraction by mutableStateOf<Float?>(null)
        private set
    val readerSettings: ReaderSettings get() = profileSettings(mode)

    private fun profileSettings(selectedMode: LibraryMode): ReaderSettings =
        if (selectedMode == LibraryMode.COMIC) state.comicSettings.copy(nightMode = state.settings.nightMode) else state.settings

    init {
        viewModelScope.launch {
            combine(snapshotFlow { Triple(state, cloudIdentity.takeIf { cloudConfigured }, cloudFingerprintEpoch) },
                cloudHistory.changes()) { snapshot, _ -> snapshot }
                .collectLatest { (snapshot, account, epoch) ->
                    delay(120)
                    val (candidate, dirty) = if (account == null) null to emptySet<String>() else withContext(Dispatchers.IO) {
                        val job = kotlinx.coroutines.currentCoroutineContext()
                        val scanned = cloudFingerprintIndex.scan(snapshot, epoch) { job.ensureActive() }
                        val ids = scanned.fingerprints.filter { (id, fingerprint) ->
                            job.ensureActive()
                            fingerprint != cloudHistory.uploadedDigest(account, id)
                        }.keys.toSet()
                        job.ensureActive()
                        scanned to ids
                    }
                    kotlinx.coroutines.currentCoroutineContext().ensureActive()
                    // A cancelled or superseded IO scan must not publish dirty badges or renew
                    // cached resource checks for a state/account that is no longer displayed.
                    if (state === snapshot && cloudIdentity.takeIf { cloudConfigured } == account &&
                        cloudFingerprintEpoch == epoch && (candidate == null || cloudFingerprintIndex.commit(candidate))) {
                        cloudDirtyBookIds = dirty
                    }
                }
        }
        viewModelScope.launch {
            while (loading) delay(100)
            if (!storageReady) return@launch
            val finished = mutableSetOf<java.util.UUID>()
            AiSpeechAutomation.observe(getApplication()).collect { works ->
                aiSpeechTaskPreferences.getString("work", null)?.let { legacy ->
                    works.firstOrNull { it.id.toString() == legacy }?.let { info ->
                        AiSpeechAutomation.bookId(info)?.let { rememberAiSpeechWork(it, info.id) }
                    }
                    aiSpeechTaskPreferences.edit().remove("work").apply()
                }
                val updates = mutableMapOf<String, AiSpeechBatchProgress>()
                works.groupBy { AiSpeechAutomation.bookId(it) }.forEach { (bookId, bookWorks) ->
                    if (bookId == null) return@forEach
                    val active = bookWorks.firstOrNull { it.state == WorkInfo.State.RUNNING }
                        ?: bookWorks.firstOrNull { !it.state.isFinished }
                    if (active == null && aiSpeechSubmissionJobs[bookId]?.isActive == true) return@forEach
                    val observed = active ?: bookWorks.firstOrNull { it.id == aiSpeechObservedWorks[bookId] }
                    if (active != null && aiSpeechObservedWorks[bookId] != active.id) rememberAiSpeechWork(bookId, active.id)
                    if (observed != null) {
                        val raw = AiSpeechAutomation.progress(getApplication(), observed) ?: return@forEach
                        val previous = aiSpeechGenerations[bookId]
                        val updated = if (raw.cancelled && raw.total == 0 && previous != null)
                            raw.copy(completed = previous.completed, total = previous.total, chapterIndex = previous.chapterIndex,
                                chapterTitle = previous.chapterTitle, chapterCompleted = previous.chapterCompleted, chapterTotal = previous.chapterTotal,
                                selectedChapters = previous.selectedChapters, completedChapters = previous.completedChapters,
                                chapterProgress = previous.chapterProgress) else raw
                        if (updated.completed != previous?.completed || updated.running != previous?.running) aiSpeechCacheRevision++
                        updates[bookId] = updated
                    }
                }
                aiSpeechGenerations = aiSpeechGenerations + updates
                works.filter { it.state.isFinished && finished.add(it.id) }.forEach {
                    aiSpeechCacheRevision++
                    if (it.id == aiSpeechObservedWorks[AiSpeechAutomation.bookId(it)] && it.state == WorkInfo.State.FAILED) {
                        message = it.outputData.getString(AiSpeechAutomation.KEY_ERROR) ?: "AI 语音转化失败，请重试"
                    }
                }
            }
        }
        viewModelScope.launch {
            val loaded = runCatching {
                val original = withContext(Dispatchers.IO) { StagedDocumentImport.recover(application)
                    val snapshot = repository.load()
                    val issues = SourceRevisionTransaction.recover(application, snapshot.books)
                    if (issues.isNotEmpty()) message = "有未完成的原件保存需要检查：${issues.first()}"
                    snapshot }
                var upgraded = importer.upgradeInlineBooks(original)
                if (upgraded != original) withContext(Dispatchers.IO) {
                    repository.save(upgraded)
                    val retained = upgraded.books.flatMap { book -> listOfNotNull(book.sourcePath, book.coverPath) +
                        book.chapters.flatMap { chapter -> listOfNotNull(chapter.textPath) + chapter.inlineImages.map { it.path } +
                            chapter.pages.flatMap { listOfNotNull(it.path, it.textPath) }
                        }
                    }.filterNot { it.startsWith("content:") }.map { File(it).canonicalPath }.toSet()
                    val owned = File(application.filesDir, "books").canonicalFile.toPath()
                    original.books.flatMap { it.chapters }.mapNotNull { it.textPath }.distinct().forEach { path ->
                        val file = File(path).canonicalFile
                        if (file.path !in retained && file.toPath().startsWith(owned)) file.delete()
                    }
                }
                val previews = withContext(Dispatchers.IO) { nativeEditPreviewStore.loadAll(upgraded).also {
                    if (nativeEditPreviewStore.recoveryIssues.isNotEmpty()) message = "有旧版 TXT 草稿未自动应用，原稿已保留：${nativeEditPreviewStore.recoveryIssues.first()}"
                } }
                val publicationPreviews = withContext(Dispatchers.IO) { publicationPreviewStore.loadAll(upgraded).also {
                    if (it.isNotEmpty()) message = "有未保存的出版物预览，已恢复到本地阅读"
                    else if (publicationPreviewStore.recoveryIssues.isNotEmpty()) message = "有出版物预览未能自动恢复，文件仍已保留：${publicationPreviewStore.recoveryIssues.first()}"
                } }
                if (publicationPreviewStore.completedSaves.isNotEmpty()) {
                    val completed = publicationPreviewStore.completedSaves.toMap()
                    val tailsToApply = completed.filterValues { it.applyTail }.mapValues { it.value.record }
                    val merged = upgraded.copy(
                        books = upgraded.books.map { current ->
                            val tail = tailsToApply[current.id]?.previewBook ?: return@map current
                            current.copy(chapterIndex = tail.chapterIndex, pageIndex = tail.pageIndex,
                                characterOffset = tail.characterOffset, progress = tail.progress,
                                lastReadAt = tail.lastReadAt, positionImagePath = tail.positionImagePath,
                                readerAnchor = tail.readerAnchor)
                        },
                        annotations = upgraded.annotations.filterNot { it.bookId in tailsToApply.keys } +
                            tailsToApply.values.flatMap { it.annotations }
                    )
                    val persistedTail = if (tailsToApply.isEmpty()) true else withContext(Dispatchers.IO) {
                        runCatching { repository.save(merged, tailsToApply.keys) }.isSuccess
                    }
                    upgraded = merged
                    if (persistedTail) withContext(Dispatchers.IO) {
                        completed.keys.forEach { bookId ->
                            val intentsRemoved = runCatching { clearPublicationEditIntents(bookId) }.isSuccess
                            if (intentsRemoved) runCatching { publicationPreviewStore.finishCompletedSave(bookId) }
                        }
                    } else message = "出版物原件已保存；最新阅读位置与批注仍保留，稍后重试"
                }
                withContext(Dispatchers.IO) { removeUnusedEditDirectories(upgraded, previews.values) }
                upgraded to (previews to publicationPreviews)
            }
            if (loaded.isFailure) {
                message = loaded.exceptionOrNull()?.message ?: "无法读取本地书架"
                loading = false
                return@launch
            }
            val (loadedBooks, previewRecords) = loaded.getOrThrow()
            val (previews, publicationPreviews) = previewRecords
            val originalState = loadedBooks.withResolvedTheme(systemDark)
            state = originalState.copy(settings = originalState.settings.ensureActiveAppearanceProfile(),
                comicSettings = originalState.comicSettings.ensureActiveAppearanceProfile())
            bookDrafts = previews.mapValues { (_, record) ->
                BookDraft(record.baseBook, record.previewBook, record.annotations, record.directories)
            } + publicationPreviews.mapValues { (_, record) ->
                BookDraft(record.baseBook, record.previewBook, record.annotations, record.directories)
            }
            message = (importer.lastImportErrors + importer.lastImportWarnings).takeIf { it.isNotEmpty() }
                ?.joinToString("\n") ?: message
            storageReady = true
            if (state != originalState) persistNow()
            val prefs = application.getSharedPreferences("onboarding", 0)
            if (!prefs.getBoolean("demo_seeded", false)) {
                if (state.books.isEmpty()) {
                    state = state.copy(books = repository.createDemoBooks())
                    persistNow()
                }
                prefs.edit().putBoolean("demo_seeded", true).apply()
            }
            loading = false
            refreshCloudConfiguration()
            runCatching { refreshAiSpeechConfiguration() }
                .onFailure { message = "AI 语音配置无法读取，请重新保存" }
        }
        viewModelScope.launch {
            while (loading) delay(100)
            if (!storageReady) return@launch
            val completed = mutableSetOf<java.util.UUID>()
            var first = true
            CloudBackupAutomation.uploads(getApplication()).collect { uploads ->
                observedCloudUploads = uploads.filterNot { it.state.isFinished }.mapNotNull { work ->
                    CloudBackupAutomation.bookId(work)?.let { id -> id to CloudTransferProgress(
                        work.progress.getString(CloudBackupAutomation.KEY_STAGE)
                            ?: if (work.runAttemptCount > 0) "网络中断，等待重试" else "等待联网上传",
                        work.progress.getFloat(CloudBackupAutomation.KEY_FRACTION, -1f).takeIf { it >= 0 }, true) }
                }.toMap()
                uploads.filter { it.state.isFinished && completed.add(it.id) }.forEach { upload ->
                    if (!first) {
                        val title = state.books.find { it.id == CloudBackupAutomation.bookId(upload) }?.title
                        if (title != null && upload.state == WorkInfo.State.FAILED) {
                            if (upload.outputData.getBoolean(CloudBackupAutomation.KEY_CONFLICT, false)) viewModelScope.launch {
                                while (cloudBusy) delay(100)
                                state.books.find { it.id == CloudBackupAutomation.bookId(upload) }?.let(::uploadCloudBook)
                            } else message = upload.outputData.getString(CloudBackupAutomation.KEY_ERROR) ?: "云端上传未完成，请稍后重试"
                        }
                    }
                }
                first = false
                val account = cloudIdentity.takeIf { cloudConfigured } ?: return@collect
                val merged = cloudBackupHistoryState(state) { cloudHistory.backupAt(account, it) }
                if (merged != state) { state = merged; persistNow() }
            }
        }
        viewModelScope.launch {
            for (request in importRequests) {
                while (loading || importing || rebuildingContents || cleaningLibrary || savingBookVoiceRoles) delay(100)
                if (!storageReady) {
                    pendingImports = pendingImports.filterNot { it.id == request.id }
                    message = "书架未能加载，无法导入文件"
                    continue
                }
                activeImportId = request.id
                importing = true
                pendingImports = pendingImports.map { if (it.id == request.id) it.copy(queued = false) else it }
                try {
                    processImport(request)
                } catch (error: Exception) {
                    if (error is CancellationException) throw error
                    message = error.message ?: "导入失败，请确认文件可读取"
                } finally {
                    importing = false
                    updateImportProgress(null)
                    pendingImports = pendingImports.filterNot { it.id == request.id }
                    activeImportId = null
                }
            }
        }
    }

    fun openExternalFiles(uris: List<Uri>, mimeType: String? = null, requestId: String? = null) {
        if (uris.isEmpty() || (requestId != null && !externalRequestIds.add(requestId))) return
        val extension = uris.first().lastPathSegment.orEmpty().substringAfterLast('.').lowercase()
        val selectedMode = when {
            mimeType?.startsWith("image/") == true -> LibraryMode.COMIC
            extension in setOf("mobi", "epub", "txt") || mimeType in setOf("application/x-mobipocket-ebook", "application/epub+zip", "text/plain") -> LibraryMode.NOVEL
            else -> mode
        }
        enqueueImport(uris, selectedMode, external = true, mimeType = mimeType, requestId = requestId)
    }

    fun setReaderViewport(size: IntSize, density: Density, direction: LayoutDirection) {
        if (size.width > 0 && size.height > 0) readerViewport = ReaderViewport(size, density, direction)
    }

    private fun updateImportProgress(progress: ImportProgress?) {
        importProgress = progress
        pendingImports = pendingImports.map { if (it.id == activeImportId) it.copy(progress = progress) else it }
    }

    private fun enqueueImport(uris: List<Uri>, selectedMode: LibraryMode, folder: Boolean = false,
                              external: Boolean = false, mimeType: String? = null, requestId: String? = null) {
        if (uris.isEmpty()) return
        val id = java.util.UUID.randomUUID().toString()
        val sources = uris.distinct()
        val title = if (sources.size == 1) sources.single().lastPathSegment?.substringAfterLast('/')
            ?.substringAfterLast(':')?.substringBeforeLast('.')?.ifBlank { null } ?: "正在读取文件"
            else "导入 ${sources.size} 个文件"
        pendingImports = pendingImports + PendingImport(title, selectedMode, id = id, queued = true, total = sources.size)
        if (importRequests.trySend(ImportRequest(id, sources, selectedMode, folder, external, mimeType, requestId)).isFailure)
            pendingImports = pendingImports.filterNot { it.id == id }
    }

    private suspend fun beginImport(uris: List<Uri>) {
        if (uris.size == 1) {
            val uri = uris.single()
            val title = withContext(Dispatchers.IO) {
                runCatching {
                    getApplication<Application>().contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cursor ->
                        if (cursor.moveToFirst()) cursor.getString(0) else null
                    }
                }.getOrNull() ?: uri.lastPathSegment?.substringAfterLast('/')?.substringAfterLast(':') ?: "正在读取文件"
            }
            pendingImports = pendingImports.map { if (it.id == activeImportId) it.copy(title = title.substringBeforeLast('.').ifBlank { title }) else it }
        }
    }

    private suspend fun processImport(request: ImportRequest) {
        val application = getApplication<Application>()
        val completedBookId = request.requestId?.let { requestId -> withContext(Dispatchers.IO) {
            val prefs = application.getSharedPreferences("external_open", 0)
            if (prefs.getString("request_id", null) == requestId) prefs.getString("book_id", null) else null
        } }
        state.books.find { it.id == completedBookId }?.let { open(it); return }
        beginImport(request.uris)
        // A fresh importer keeps errors, warnings and progress scoped to this batch, including during font/metadata work.
        val taskImporter = DocumentImporter(application)
        val progressJob = viewModelScope.launch(start = CoroutineStart.UNDISPATCHED) {
            taskImporter.progress.collect { if (activeImportId == request.id && !preparingLayout) updateImportProgress(it) }
        }
        val notices = mutableListOf<String>()
        var completed = 0
        suspend fun acceptBook(imported: Book) = withContext(Dispatchers.Main) {
            val incoming = if (imported.format == BookFormat.IMAGES) imported.copy(mode = LibraryMode.COMIC) else imported
            val book = acceptImportedBook(incoming, notices)
            completed++
            pendingImports = pendingImports.map { if (it.id == request.id) it.copy(mode = book?.mode ?: incoming.mode, completed = completed) else it }
            if (completed == 1 && book != null) {
                if (activeBookId == null && mode == request.mode) mode = book.mode
                if (request.external) {
                    request.requestId?.let { requestId -> withContext(Dispatchers.IO) {
                        application.getSharedPreferences("external_open", 0).edit()
                            .putString("request_id", requestId).putString("book_id", book.id).commit()
                    } }
                    open(book)
                }
            }
        }
        try {
            if (request.folder) acceptBook(taskImporter.importFolder(request.uris.single(), state.settings.chapterRule))
            else taskImporter.importFiles(request.uris, request.mode, state.settings.chapterRule, request.mimeType, ::acceptBook)
            notices += taskImporter.lastImportErrors + taskImporter.lastImportWarnings
            message = notices.takeIf { it.isNotEmpty() }?.joinToString("\n")
        } finally { progressJob.cancelAndJoin() }
    }

    fun resolveImportConflict(keepIds: Set<String>) {
        val conflict = pendingImportConflict ?: return
        val allowed = conflict.existing.map { it.id }.toSet() + conflict.incoming.id
        if (keepIds.isNotEmpty() && allowed.containsAll(keepIds)) importConflictAnswer?.complete(keepIds)
    }

    private suspend fun acceptImportedBook(incoming: Book, notices: MutableList<String>): Book? {
        try {
            val identified = withContext(Dispatchers.IO) {
                state.books.map { hydrateBookSourceIdentity(getApplication(), it) }
            }.filter { known -> state.books.any { it.id == known.id } }
            val same = identified.firstOrNull { !it.cloudOnly && cloudBookSourceMatch(it, incoming) == CloudBookMatch.SAME }
            if (same != null) return state.books.find { it.id == same.id }
            val candidates = importBookCandidates(identified, incoming)
            var selected = setOf(incoming.id)
            if (candidates.isNotEmpty()) {
                val answer = CompletableDeferred<Set<String>>()
                importConflictAnswer = answer
                pendingImportConflict = ImportBookConflict(incoming, candidates)
                selected = try { answer.await() } finally {
                    pendingImportConflict = null
                    importConflictAnswer = null
                }
            }
            val keepIncoming = incoming.id in selected
            val discardedIds = candidates.filterNot { it.id in selected }.map { it.id }
            require(discardedIds.none(::hasBookDraft)) { "同名书籍有未保存修改，请先保存或放弃后再重新导入" }
            if (!keepIncoming && discardedIds.isEmpty()) return state.books.firstOrNull { it.id in selected && !it.cloudOnly }
            if (keepIncoming) notices += prepareImportedBooks(listOf(incoming))
            for (id in discardedIds) {
                stopAiSpeechConversion(id)
                stopCloudUploadSubmission(id)
            }
            cloudOperationMutex.withBooks(discardedIds) {
                require(keepIncoming || state.books.any { it.id in selected }) { "所选书籍已变化，请重新导入" }
                // Commit the selected copies together before deleting any old private files.
                withContext(NonCancellable) {
                    val discarded = state.books.filter { it.id in discardedIds }
                    if (discarded.isNotEmpty()) cloudMetadataEpoch++
                    if (activeBookId in discardedIds) close()
                    saveJob?.cancel()
                    saveMutex.withLock {
                        val candidate = state.copy(books = state.books.filterNot { it.id in discardedIds } +
                            if (keepIncoming) listOf(incoming) else emptyList(),
                            annotations = state.annotations.filterNot { it.bookId in discardedIds })
                        val overrides = pendingPositionOverrides.keys.toSet()
                        // Publish only after the catalogue owns the resources. A failed AtomicFile write
                        // leaves both the visible shelf and old annotations intact for subsequent saves.
                        withContext(Dispatchers.IO) { repository.save(candidate, overrides) }
                        // Other books/settings may change during IO; merge only this import's affected IDs.
                        state = state.copy(books = state.books.filterNot { it.id in discardedIds || it.id == incoming.id } +
                            if (keepIncoming) listOf(incoming) else emptyList(),
                            annotations = state.annotations.filterNot { it.bookId in discardedIds })
                        structuralRevision++
                    }
                    persistNow()
                    withContext(Dispatchers.IO) { discarded.forEach { book ->
                        CloudBackupService(getApplication()).discardPendingUpload(book.id)
                        repository.removeBookFiles(book)
                        removeReaderPageCaches(getApplication(), book.id)
                        AiSpeechCache(getApplication()).clear(book.id)
                    } }
                }
            }
            return if (keepIncoming) incoming else state.books.firstOrNull { it.id in selected && !it.cloudOnly }
        } finally {
            if (state.books.none { it.id == incoming.id }) withContext(NonCancellable + Dispatchers.IO) {
                repository.removeBookFiles(incoming)
            }
        }
    }

    private suspend fun prepareImportedBooks(books: List<Book>): List<String> {
        val novels = books.filter { it.mode == LibraryMode.NOVEL && it.format == BookFormat.TXT &&
            profileSettings(it.mode).readingMode != ReadingMode.SCROLL }
        if (novels.isEmpty()) return emptyList()
        preparingLayout = true
        val notices = mutableListOf<String>()
        try {
            // A cold external open can finish parsing before the first screen measurement.
            repeat(10) { if (readerViewport == null) delay(100) }
            val viewport = readerViewport ?: return listOf("已导入，阅读区域尚未就绪，首次打开时完成排版")
            novels.forEachIndexed { index, book ->
                val settings = profileSettings(book.mode)
                updateImportProgress(ImportProgress("预排版", book.title, index, novels.size, 0f))
                try {
                    prepaginateBook(getApplication(), book, settings,
                        readerLayoutSpec(settings, viewport.density, viewport.direction, viewport.size)) { fraction ->
                        withContext(Dispatchers.Main) {
                            updateImportProgress(ImportProgress("预排版", book.title, index, novels.size, fraction))
                        }
                    }
                    updateImportProgress(ImportProgress("预排版", book.title, index + 1, novels.size, 1f))
                } catch (error: Exception) {
                    if (error is CancellationException) throw error
                    notices += "《${book.title}》已导入，但预排版失败：${error.message.orEmpty()}"
                }
            }
        } finally {
            preparingLayout = false
            updateImportProgress(null)
        }
        return notices
    }

    private fun changed(newState: LibraryState) {
        val previous = state
        val previousBooks = previous.books.associateBy { it.id }
        val positions = newState.books.filter { book -> previousBooks[book.id]?.let {
            ReadingPosition.from(it) != ReadingPosition.from(book)
        } == true }
        val structureChanged = newState.copy(books = previous.books, readingSeconds = previous.readingSeconds) != previous ||
            newState.books.size != previous.books.size || newState.books.indices.any { index ->
                val old = previous.books[index]
                val book = newState.books[index]
                ReadingPosition.from(old).applyTo(book) != old
            }
        // Clearing history or restoring an older anchor is an intentional replacement. Its owner
        // must advance with the structural transaction, so an older sidecar cannot resurrect it.
        val replacesPosition = positions.any { it.lastReadAt < previousBooks.getValue(it.id).lastReadAt }
        if (structureChanged || replacesPosition) {
            structuralRevision++
            positions.forEach { pendingPositionOverrides[it.id] = ++positionRevision }
        }
        positions.forEach { pendingPositions[it.id] = ++positionRevision }
        state = newState
        scheduleSave()
    }

    private fun scheduleSave() {
        saveJob?.cancel()
        saveJob = viewModelScope.launch {
            delay(350)
            persistNow(forceStructural = false)
        }
    }

    private fun referencedBookPaths(book: Book): List<String> = listOfNotNull(book.sourcePath, book.coverPath) +
        book.chapters.flatMap { chapter -> listOfNotNull(chapter.textPath, chapter.lazySourcePath) +
            chapter.inlineImages.map { it.path } + chapter.sourceFootnotes.mapNotNull { it.imagePath } +
            chapter.pages.flatMap { listOfNotNull(it.path, it.textPath) } }

    private fun removeUnusedEditDirectories(snapshot: LibraryState, previews: Collection<NativeEditPreviewRecord> = emptyList()) {
        val references = snapshot.books.associate { it.id to referencedBookPaths(it).toMutableList() }.toMutableMap()
        previews.forEach { preview -> references.getOrPut(preview.baseBook.id) { mutableListOf() }
            .addAll(preview.directories.map { it.path }) }
        (nativeEditPreviewStore.protectedDirectories() + publicationPreviewStore.protectedDirectories()).forEach { dir ->
            val parent = dir.parentFile
            val id = if (parent?.name == "revisions") parent.parentFile?.name else parent?.name
            if (id != null) references.getOrPut(id) { mutableListOf() }.add(dir.path)
        }
        File(getApplication<Application>().filesDir, "books").listFiles()?.filter { it.isDirectory }?.forEach { bookDirectory ->
            val retained = references[bookDirectory.name].orEmpty()
            bookDirectory.listFiles()?.filter { it.isDirectory && it.name.startsWith("edit-") }?.forEach { directory ->
                if (!revisionDirectoryIsReferenced(directory, retained)) directory.deleteRecursively()
            }
        }
    }

    private fun previewRecord(draft: BookDraft) = NativeEditPreviewRecord(
        draft.baseBook, draft.previewBook, draft.annotations, draft.directories)

    private fun scheduleNativeEditPreviewSave(bookId: String) {
        if (bookId in editingBookIds || bookId in bookSaveProgress) return
        val draft = bookDrafts[bookId] ?: return
        if (draft.baseBook.format != BookFormat.TXT) return
        nativeEditPreviewJobs.remove(bookId)?.cancel()
        val record = previewRecord(draft)
        val job = viewModelScope.launch(Dispatchers.IO) {
            try {
                delay(350)
                nativeEditPreviewStore.save(record)
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                withContext(Dispatchers.Main) {
                    if (bookId in bookDrafts) message = error.message ?: "TXT 预览记录暂未保存"
                }
            }
        }
        nativeEditPreviewJobs[bookId] = job
    }

    private fun schedulePublicationPreviewSave(bookId: String) {
        if (bookId in editingBookIds || bookId in bookSaveProgress) return
        val draft = bookDrafts[bookId] ?: return
        if (draft.baseBook.format != BookFormat.EPUB || draft.previewBook.hasTextEdits) return
        publicationPreviewJobs.remove(bookId)?.cancel()
        val record = PublicationPreviewRecord(draft.baseBook, draft.previewBook, draft.annotations, draft.directories)
        lateinit var job: Job
        job = viewModelScope.launch(Dispatchers.IO) {
            try {
                delay(350)
                publicationPreviewStore.save(record)
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                withContext(Dispatchers.Main) {
                    if (bookId in bookDrafts) message = error.message ?: "出版物预览记录暂未保存"
                }
            } finally {
                withContext(Dispatchers.Main) {
                    if (publicationPreviewJobs[bookId] === job) publicationPreviewJobs.remove(bookId)
                }
            }
        }
        publicationPreviewJobs[bookId] = job
    }

    override fun onCleared() {
        // PublicationPreviewStore owns these immutable revisions until explicit save/discard.
        // Only old non-publication text-edit scratch directories may be reclaimed here.
        val directories = bookDrafts.values.filter { it.baseBook.format != BookFormat.TXT && it.previewBook.hasTextEdits }
            .flatMap { it.directories }
        viewModelScope.coroutineContext[Job]?.invokeOnCompletion {
            val retained = state.books.flatMap(::referencedBookPaths)
            directories.filterNot { directory -> revisionDirectoryIsReferenced(directory, retained) }
                .forEach { it.deleteRecursively() }
        }
        // 页面销毁时没人还能点「撤销」：撤销窗口视为关闭，未提交的文件删除在后台做完，
        // 否则那些目录会永远留在 books/ 下没人认领。viewModelScope 已经取消，所以另起一个
        // 与界面无关的 IO 作用域；进程被系统直接杀掉时这一步不会执行，那部分目录会残留
        // 到用户清理应用数据为止（书目本身早已落盘移除，不会复活）。
        pendingRemoval?.let { pending ->
            pendingRemoval = null
            pending.commit.cancel()
            CoroutineScope(Dispatchers.IO).launch {
                // 同上：先把移除落盘，再删文件；这里的 scope 与已取消的 viewModelScope 无关。
                // 落盘失败就放弃删文件：宁可留下没人认领的孤儿目录，也不能出现
                // 「书目还在、文件没了」的空壳（见 [commitRemovalNow] 的同一条约束）。
                if (runCatching { persistNow() }.isFailure) return@launch
                pending.books.forEach { removed ->
                    runCatching { deleteLocalBookFiles(removed.book) }
                }
            }
        }
        super.onCleared()
    }

    private suspend fun persistNow(forceStructural: Boolean = true) {
        if (!storageReady) return
        saveMutex.withLock {
            val snapshot = state
            val structure = structuralRevision
            val positions = pendingPositions.toMap()
            val overrides = pendingPositionOverrides.toMap()
            val changedBooks = snapshot.books.filter { it.id in positions }
            withContext(Dispatchers.IO) {
                if (forceStructural || structure != savedStructuralRevision) repository.save(snapshot, overrides.keys)
                repository.saveReadingPositions(changedBooks, snapshot.readingSeconds)
            }
            savedStructuralRevision = structure
            // Main-thread state may advance while IO runs. Only acknowledge the captured versions;
            // callbacks arriving during an atomic write must remain pending for the next flush.
            positions.forEach { (id, revision) -> if (pendingPositions[id] == revision) pendingPositions.remove(id) }
            overrides.forEach { (id, revision) -> if (pendingPositionOverrides[id] == revision) pendingPositionOverrides.remove(id) }
            CloudBackupAutomation.changed(getApplication(), snapshot, cloudConfigured)
        }
    }

    fun flush() {
        val elapsed = if (sessionStarted > 0) (System.currentTimeMillis() - sessionStarted) / 1000 else 0
        if (sessionStarted > 0) sessionStarted = System.currentTimeMillis()
        if (elapsed > 0) state = state.copy(readingSeconds = state.readingSeconds + elapsed)
        saveJob?.cancel()
        viewModelScope.launch(start = CoroutineStart.UNDISPATCHED) {
            withContext(NonCancellable) { persistNow(forceStructural = false) }
        }
    }

    fun pauseSession() {
        foreground = false
        flush()
        sessionStarted = 0L
    }

    fun resumeSession() {
        foreground = true
        cloudFingerprintEpoch++
        if (activeBookId != null && sessionStarted == 0L) sessionStarted = System.currentTimeMillis()
        if (!loading) viewModelScope.launch { refreshCloudConfiguration() }
    }

    fun open(book: Book) {
        if (book.cloudOnly) { message = "请点击封面的云端图标，手动下载《${book.title}》后阅读"; return }
        android.util.Log.i("EreadPerf", "reader requested")
        openJob?.cancel()
        openJob = null
        if (!book.sourceLinked) {
            openAvailableBook(book)
            return
        }
        openJob = viewModelScope.launch {
            try {
                withContext(Dispatchers.IO) { requireBookSourceAvailable(getApplication(), book) }
                openJob = null
                openAvailableBook(book)
            } catch (error: Exception) {
                if (error is CancellationException) throw error
                message = error.message ?: "源文件无法读取，请重新选择"
            }
        }
    }

    private fun openAvailableBook(book: Book) {
        close()
        mode = book.mode
        activeBookId = book.id
        sessionStarted = if (foreground) System.currentTimeMillis() else 0L
        val pending = bookDrafts[book.id]
        if (pending != null) {
            bookDrafts = bookDrafts + (book.id to pending.copy(previewBook = pending.previewBook.copy(lastReadAt = System.currentTimeMillis())))
            if (pending.baseBook.format == BookFormat.TXT) scheduleNativeEditPreviewSave(book.id)
            else schedulePublicationPreviewSave(book.id)
        } else {
            changed(state.copy(books = state.books.map { if (it.id == book.id) book.copy(lastReadAt = System.currentTimeMillis()) else it }))
        }
    }

    fun close() {
        openJob?.cancel()
        openJob = null
        if (activeBookId != null) flush()
        activeBookId = null
        sessionStarted = 0L
    }

    fun progress(chapter: Int, page: Int, offset: Int, progress: Float, bookId: String? = activeBookId,
                 imagePath: String? = null) {
        val id = bookId ?: return
        if (id != activeBookId) return
        val fraction = progress.coerceIn(0f, 1f)
        fun unchanged(book: Book) = book.chapterIndex == chapter && book.pageIndex == page &&
            book.characterOffset == offset && book.progress == fraction && book.positionImagePath == imagePath
        fun positioned(book: Book) = book.copy(chapterIndex = chapter, pageIndex = page, characterOffset = offset,
            progress = fraction, lastReadAt = System.currentTimeMillis(), positionImagePath = imagePath)
        val draft = bookDrafts[id]
        if (draft != null) {
            if (!unchanged(draft.previewBook)) {
                bookDrafts = bookDrafts + (id to draft.copy(previewBook = positioned(draft.previewBook)))
                if (draft.baseBook.format == BookFormat.TXT) scheduleNativeEditPreviewSave(id)
                else schedulePublicationPreviewSave(id)
            }
        } else {
            val book = state.books.find { it.id == id } ?: return
            if (unchanged(book)) return
            state = state.copy(books = state.books.map { if (it.id == id) positioned(it) else it })
            pendingPositions[id] = ++positionRevision
            scheduleSave()
        }
    }

    fun engineProgress(bookId: String, anchor: String) {
        if (bookId != activeBookId) return
        val pending = bookDrafts[bookId]
        val book = pending?.previewBook ?: state.books.find { it.id == bookId } ?: return
        if (book.readerAnchor == anchor) return
        val decoded = com.eyue.reader.engine.ReaderAnchor.decode(anchor)
        if (decoded is com.eyue.reader.engine.ReaderAnchor.Unknown) return
        if (decoded is com.eyue.reader.engine.ReaderAnchor.Publication && decoded.originalSha256 != null &&
            book.sourceSha256 != null && decoded.originalSha256 != book.sourceSha256) return
        val position = readerCompatibilityPosition(book, decoded)
        if (pending != null) {
            bookDrafts = bookDrafts + (bookId to pending.copy(previewBook = book.copy(readerAnchor = anchor,
                chapterIndex = position.chapter, pageIndex = position.page, characterOffset = position.offset,
                progress = position.progress, lastReadAt = System.currentTimeMillis(), positionImagePath = null)))
            if (pending.baseBook.format == BookFormat.TXT) scheduleNativeEditPreviewSave(bookId)
            else schedulePublicationPreviewSave(bookId)
            return
        }
        // Precise anchors are authoritative; legacy fields remain synchronized for AI chapter
        // selection and older backup readers instead of staying frozen at the import position.
        state = state.copy(books = state.books.map { if (it.id == bookId) it.copy(readerAnchor = anchor,
            chapterIndex = position.chapter, pageIndex = position.page, characterOffset = position.offset,
            progress = position.progress, lastReadAt = System.currentTimeMillis(), positionImagePath = null) else it })
        pendingPositions[bookId] = ++positionRevision
        scheduleSave()
    }

    fun settings(settings: ReaderSettings) = applySettings(settings, mode)

    fun resetReaderSettings(selectedMode: LibraryMode = mode) {
        changed(state.resetReaderPreferences(selectedMode).withResolvedTheme(systemDark))
    }

    fun updateSystemTheme(dark: Boolean) {
        systemDark = dark
        val resolved = state.withResolvedTheme(dark)
        if (resolved != state) state = resolved
    }

    fun setThemeMode(theme: ThemeMode) {
        if (!storageReady) return
        changed(state.copy(themeMode = theme).withResolvedTheme(systemDark))
    }

    fun setEinkMode(enabled: Boolean) {
        if (storageReady) changed(state.copy(einkMode = enabled))
    }

    fun setTabletDualPage(enabled: Boolean) {
        if (storageReady) changed(state.copy(tabletDualPage = enabled))
    }

    fun setIconAppearance(appearance: IconAppearance) {
        if (storageReady) changed(state.copy(iconAppearance = appearance))
    }

    fun toggleNightMode() = setThemeMode(if (state.settings.nightMode) ThemeMode.LIGHT else ThemeMode.DARK)

    private fun applySettings(settings: ReaderSettings, selectedMode: LibraryMode) {
        val savedSettings = settings.autosaveAppearanceProfile()
        val theme = if (settings.nightMode == state.settings.nightMode) state.themeMode
            else if (settings.nightMode) ThemeMode.DARK else ThemeMode.LIGHT
        val updated = if (selectedMode == LibraryMode.COMIC) state.copy(comicSettings = savedSettings,
            settings = state.settings.copy(nightMode = settings.nightMode)) else state.copy(settings = savedSettings,
            comicSettings = state.comicSettings.copy(nightMode = settings.nightMode))
        changed(updated.copy(themeMode = theme).withResolvedTheme(systemDark))
    }
    fun annotate(annotation: Annotation) {
        val draft = bookDrafts[annotation.bookId]
        if (draft != null) {
            bookDrafts = bookDrafts + (annotation.bookId to draft.copy(annotations = draft.annotations.filterNot { it.id == annotation.id } + annotation))
            if (draft.baseBook.format == BookFormat.TXT) scheduleNativeEditPreviewSave(annotation.bookId)
            else schedulePublicationPreviewSave(annotation.bookId)
        }
        else changed(state.copy(annotations = state.annotations.filterNot { it.id == annotation.id } + annotation))
    }

    fun deleteAnnotation(id: String) {
        val draft = bookDrafts.values.find { pending -> pending.annotations.any { it.id == id } }
        if (draft != null) {
            bookDrafts = bookDrafts + (draft.baseBook.id to draft.copy(annotations = draft.annotations.filterNot { it.id == id }))
            if (draft.baseBook.format == BookFormat.TXT) scheduleNativeEditPreviewSave(draft.baseBook.id)
            else schedulePublicationPreviewSave(draft.baseBook.id)
        }
        else changed(state.copy(annotations = state.annotations.filterNot { it.id == id }))
    }

    fun createGroup(name: String) {
        val value = groupName(name, mode) ?: return
        changed(state.copy(groups = state.groups + ShelfGroup(value, mode)))
    }

    fun renameGroup(id: String, name: String) {
        val group = state.groups.find { it.id == id && it.mode == mode } ?: return
        val value = groupName(name, group.mode, id) ?: return
        changed(state.copy(groups = state.groups.map { if (it.id == id) it.copy(name = value) else it }))
    }

    private fun groupName(name: String, selectedMode: LibraryMode, exceptId: String? = null): String? {
        val value = name.trim()
        if (value.isEmpty()) { message = "请输入分组名称"; return null }
        if (state.groups.any { it.mode == selectedMode && it.id != exceptId && it.name == value }) {
            message = "该模式已有同名分组"; return null
        }
        return value
    }

    fun deleteGroup(id: String) {
        if (state.groups.none { it.id == id && it.mode == mode }) return
        changed(state.copy(groups = state.groups.filterNot { it.id == id },
            books = state.books.map { if (it.groupId == id) it.copy(groupId = null) else it }))
    }

    fun moveBookToGroup(bookId: String, groupId: String?) {
        val book = state.books.find { it.id == bookId } ?: return
        if (groupId != null && state.groups.none { it.id == groupId && it.mode == book.mode }) {
            message = "请选择该书所属模式的分组"; return
        }
        changed(state.copy(books = state.books.map { if (it.id == bookId) it.copy(groupId = groupId) else it }))
    }

    fun deleteBook(book: Book) = removeBook(book, false)

    fun removeBooks(books: List<Book>, removeCloud: Boolean) {
        val ids = books.map { it.id }.toSet()
        val selected = state.books.filter { it.id in ids }
        if (selected.isEmpty()) return
        if (selected.any { hasBookDraft(it.id) }) { message = "所选书籍有未保存修改，请先保存或放弃后再批量删除"; return }
        if (loading || rebuildingContents || cleaningLibrary || cloudBusy ||
            selected.any { it.id in editingBookIds || it.id in cloudTransfers }) {
            message = "所选书籍仍在处理中，请完成或取消后再批量删除"; return
        }
        if (removeCloud && selected.any { it.cloudEnabled || it.cloudOnly } && !cloudConfigured) { message = "请先配置 WebDAV 网盘"; return }
        // 整批移除必须作废在途的「还原书籍信息」任务（与 [removeBook] 一致）：下面两条路径都不在
        // 这里同步等待云端锁，不推进 epoch 的话，旧 epoch 的还原任务校验仍会通过，把刚删掉的
        // 书（含 cloudOnly 占位）按旧快照又并回 state.books。
        cloudMetadataEpoch++
        // 需要连带云端删除的书逐本走云路径（无撤销，见 [removeBookWithCloud]）；其余本地书合成
        // 一次移除，整批共用同一个撤销窗口。
        val cloudTargets = if (removeCloud) selected.filter { it.cloudEnabled || it.cloudOnly } else emptyList()
        val cloudIds = cloudTargets.map { it.id }.toSet()
        val localTargets = selected.filterNot { it.id in cloudIds }
        // 混合批量时撤销窗口只覆盖本地那部分（云删除不可回滚），提示文案要把两者都讲清楚。
        if (localTargets.isNotEmpty()) removeLocally(localTargets, cloudRemovedCount = cloudTargets.size)
        cloudTargets.forEach(::removeBookWithCloud)
    }

    fun removeBook(book: Book, removeCloud: Boolean) {
        if (hasBookDraft(book.id)) { message = "请先保存或放弃这本书的修改"; return }
        if (book.id in editingBookIds || book.id in cloudTransfers) { message = "请等待或取消这本书的当前操作后再移除"; return }
        // 以 state 里的当前副本为准：调用方持有的 Book 可能是旧快照，落盘和文件删除都按它走。
        val current = state.books.find { it.id == book.id } ?: return
        cloudMetadataEpoch++
        if (removeCloud) removeBookWithCloud(current) else removeLocally(listOf(current))
    }

    /**
     * 连同云端备份一起移除。远端删除不可回滚，所以这条路径不给撤销，本地文件也照旧立即删除
     * （[removeLocalBook] 不进撤销窗口）。
     */
    private fun removeBookWithCloud(book: Book) {
        // 云删除同样要作废在途的还原任务，免得它把刚删掉的书按旧快照并回书架。[removeBook] /
        // [removeBooks] 在进来之前已经自增过一次，这里再自增一次无害：epoch 只做相等比较，
        // 多推进一格只会让更多旧任务过期，不会放宽任何校验。
        cloudMetadataEpoch++
        val allowMetered = meteredNetwork
        cloudOperation(book.id, "移除《${book.title}》及云端备份", beforeLock = {
            stopAiSpeechConversion(book.id)
            stopCloudUploadSubmission(book.id)
        }) { service ->
            require(!meteredNetwork || allowMetered) { "网络已切换为计费网络，请重新确认" }
            service.deleteBook(service.identity()?.let { cloudHistory.cloudBookId(it, book.id) } ?: book.id)
            service.identity()?.let { account -> withContext(Dispatchers.IO) { cloudHistory.forget(account, book.id) } }
            removeLocalBook(book)
        }
    }

    /**
     * 本地移除的撤销快照。书与标注已经从 state 摘掉并落盘，真正的文件删除推迟到提交点：
     * 撤销窗口超时、下一次本地移除（单级撤销，先把上一份提交掉），以及 ViewModel 销毁
     * （[onCleared]）。云删除不进这个窗口。
     */
    private class PendingRemoval(val token: Int, val books: List<RemovedBook>,
        val annotations: List<Annotation>, val notice: String, val commit: Job)

    /**
     * 记录被摘掉的每本书原来在 state.books 里的下标，以及当时紧挨着它的左右邻居 id。
     * 撤销时优先按邻居定位——撤销窗口期间可能发生导入、排序，下标会整体漂移；
     * 邻居不在了（这段时间里也被移除过）才退回记录的原下标。
     */
    private class RemovedBook(val book: Book, val index: Int, val previousId: String?, val nextId: String?)

    private var pendingRemoval: PendingRemoval? = null

    /** 撤销窗口标识：每开一个新窗口自增，界面据此重启 snackbar 的「撤销」动作。 */
    var removalUndoToken by mutableStateOf(0)
        private set

    /**
     * 这条提示是否就是当前撤销窗口的那一条。界面只在为真时挂「撤销」动作——
     * 窗口期间别处照常 set message，那些提示不该白送一个能撤销删书的按钮。
     */
    fun undoesRemoval(notice: String): Boolean = pendingRemoval?.notice == notice

    /**
     * 本地移除立即生效：书与标注在调用线程上同步摘掉，书架格因此马上消失，animateItem 的
     * 离场效果能立刻播放——不再先挂一条「正在移除书籍」的进度遮罩再等 cloud 锁。
     * 取消在途任务、落盘与文件删除都在协程里补完；文件删除还要等撤销窗口关闭。
     */
    private fun removeLocally(books: List<Book>, cloudRemovedCount: Int = 0) {
        if (books.isEmpty()) return
        // 单级撤销：新窗口把上一份快照顶掉，旧快照立即提交（真正删文件）。
        // 提交放在新状态生效之后，提交里的 persistNow 写的才是最新书架。
        val previous = pendingRemoval
        pendingRemoval = null
        val ids = books.map { it.id }.toSet()
        val snapshot = books.map { book ->
            val index = state.books.indexOfFirst { it.id == book.id }
            RemovedBook(book, index.coerceAtLeast(0),
                previousId = if (index > 0) state.books[index - 1].id else null,
                nextId = if (index >= 0) state.books.getOrNull(index + 1)?.id else null)
        }
        val annotations = state.annotations.filter { it.bookId in ids }
        // 取消在途上传不需要挂起，能同步做的就在 state 变更之前做掉：书架还没变，
        // WorkManager 上的备份任务已经撤下，不会出现「书都没了还在传」的窗口。
        books.forEach { CloudBackupAutomation.cancelUpload(getApplication(), it.id) }
        openJob?.cancel()
        openJob = null
        if (activeBookId in ids) close()
        changed(state.copy(books = state.books.filterNot { it.id in ids },
            annotations = state.annotations.filterNot { it.bookId in ids }))
        val notice = removalNotice(books, cloudRemovedCount)
        val token = removalUndoToken + 1
        // 先登记快照再放行定时器：定时器只在窗口真的存在时才能提交它。
        val commit = viewModelScope.launch(start = CoroutineStart.LAZY) {
            delay(RemovalUndoWindowMs)
            commitExpiredRemoval(token)
        }
        // 先登记快照与 token，再发提示：界面一看到这条提示，undoesRemoval 就已经为真，
        // 不存在「提示里有撤销、快照还没设」的空窗。
        pendingRemoval = PendingRemoval(token, snapshot, annotations, notice, commit)
        removalUndoToken = token
        message = notice
        commit.start()
        previous?.let { old ->
            old.commit.cancel()
            commitRemovalNow(old)
        }
        viewModelScope.launch {
            try {
                // 断掉这本书在途的 AI 转化/云端提交任务——最先做，别排在云端锁后面；
                // 文件删除等到提交点，并继续持有同一本书的锁。
                books.forEach { book ->
                    stopAiSpeechConversion(book.id)
                    stopCloudUploadSubmission(book.id)
                }
                cloudOperationMutex.withBooks(ids.toList()) {
                    saveJob?.cancel()
                    persistNow()
                }
            }
            catch (error: CancellationException) { throw error }
            catch (error: Exception) { message = error.message ?: "移除书籍失败" }
        }
    }

    /**
     * 移除提示。混合批量（本地 + 云）里云那部分已经不可回滚地删掉了，提示必须说清楚，
     * 否则用户会以为「已移除 6 本书」等于全部可撤销。[undoesRemoval] 仍然认可这条提示：
     * 本地那部分确实还能撤销（文件还在撤销窗口里没删），文案也明确写了另一半不可撤销。
     */
    private fun removalNotice(books: List<Book>, cloudRemovedCount: Int): String {
        val removal = if (books.size == 1) "已移除《${books.first().title}》" else "已移除 ${books.size} 本书"
        return if (cloudRemovedCount == 0) removal
        else "$removal（另 $cloudRemovedCount 本已删云端备份，不可撤销）"
    }

    /**
     * 撤销最近一次本地移除：把书与标注放回 state，并取消待提交的文件删除。
     * 窗口已关闭（超时、被下一次移除提交、页面已销毁）时返回 false，此时什么也不做。
     */
    fun undoRemoval(): Boolean {
        val pending = pendingRemoval ?: return false
        pendingRemoval = null
        pending.commit.cancel()
        val books = state.books.toMutableList()
        pending.books.sortedBy { it.index }.forEach { removed ->
            if (books.none { it.id == removed.book.id }) {
                books.add(removalInsertIndex(removed, books), removed.book)
            }
        }
        // 同一本书在窗口里被重新导入过（id 相同）时不覆盖现有标注。
        val knownAnnotations = state.annotations.map { it.id }.toSet()
        changed(state.copy(books = books,
            annotations = state.annotations + pending.annotations.filterNot { it.id in knownAnnotations }))
        message = if (pending.books.size == 1) "已恢复《${pending.books.first().book.title}》"
            else "已恢复 ${pending.books.size} 本书"
        saveJob?.cancel()
        viewModelScope.launch {
            try { persistNow() }
            catch (error: CancellationException) { throw error }
            catch (error: Exception) { message = error.message ?: "撤销移除失败" }
        }
        return true
    }

    /**
     * 撤销时的插入位置：优先按快照里的左邻居（插到它后面），其次右邻居（插到它前面），
     * 两个邻居都找不到了（窗口期间它们也被移除过）才退回记录的原下标。
     * 按邻居定位才不会因为窗口内的导入、排序把下标推走而插错地方。
     */
    private fun removalInsertIndex(removed: RemovedBook, books: List<Book>): Int {
        removed.previousId?.let { id ->
            val at = books.indexOfFirst { it.id == id }
            if (at >= 0) return at + 1
        }
        removed.nextId?.let { id ->
            val at = books.indexOfFirst { it.id == id }
            if (at >= 0) return at
        }
        return removed.index.coerceIn(0, books.size)
    }

    /** 撤销窗口超时：只有窗口仍是自己那一个时才提交，免得被替换掉的旧定时器删掉新窗口的书。 */
    private fun commitExpiredRemoval(token: Int) {
        val pending = pendingRemoval ?: return
        if (pending.token != token) return
        pendingRemoval = null
        commitRemovalNow(pending)
    }

    /** 提交一份快照：把保留到现在的文件删除做掉（调用方负责先把 pendingRemoval 摘掉）。 */
    private fun commitRemovalNow(pending: PendingRemoval) {
        viewModelScope.launch {
            try {
                // 删文件的前提是「已移出书架」已经落盘：正常流程里前一次 persistNow 早就写完，
                // 这里兜住它被云锁或 WorkManager 取消拖住的极端情况，避免留下书目在而文件没了的空壳。
                persistNow()
                pending.books.forEach { removed ->
                    cloudOperationMutex.withBook(removed.book.id) {
                        withContext(Dispatchers.IO) { deleteLocalBookFiles(removed.book) }
                    }
                }
            }
            catch (error: CancellationException) { throw error }
            catch (error: Exception) { message = error.message ?: "移除书籍失败" }
        }
    }

    /** 真正的文件与缓存删除：只在撤销窗口关闭后执行，调用方负责持有该书的云端锁。 */
    private suspend fun deleteLocalBookFiles(book: Book) {
        CloudBackupService(getApplication()).discardPendingUpload(book.id)
        repository.removeBookFiles(book)
        removeReaderPageCaches(getApplication(), book.id)
        AiSpeechCache(getApplication()).clear(book.id)
    }

    private suspend fun removeLocalBook(book: Book) {
        CloudBackupAutomation.cancelUpload(getApplication(), book.id)
        openJob?.cancel()
        openJob = null
        if (activeBookId == book.id) close()
        state = state.copy(books = state.books.filterNot { it.id == book.id },
            annotations = state.annotations.filterNot { it.bookId == book.id })
        saveJob?.cancel()
        persistNow()
        withContext(Dispatchers.IO) { deleteLocalBookFiles(book) }
    }

    fun clearHistory() = changed(state.copy(books = state.books.map { it.copy(lastReadAt = 0) }))

    private suspend fun refreshCloudConfiguration() {
        try {
            val service = CloudBackupService(getApplication())
            val (account, server, identity) = withContext(Dispatchers.IO) {
                Triple(service.account(), service.serverUrl(), service.identity())
            }
            cloudAccount = account.orEmpty()
            cloudServerUrl = server ?: com.eyue.reader.data.cloud.DEFAULT_WEBDAV_SERVER
            if (cloudIdentity.takeIf { cloudConfigured } != identity.takeIf { account != null }) cloudFingerprintEpoch++
            cloudIdentity = identity
            cloudConfigured = account != null
            if (identity != null) {
                val before = state
                if (state.cloudIdentity != null && state.cloudIdentity != identity) {
                    val removed = state.books.filter { it.cloudOnly }.map { it.id }.toSet()
                    state = state.copy(books = state.books.filterNot { it.cloudOnly }.map {
                        it.copy(cloudEnabled = false, cloudBackupAt = 0)
                    }, annotations = state.annotations.filterNot { it.bookId in removed }, cloudIdentity = identity)
                } else state = state.copy(cloudIdentity = identity)
                val merged = cloudBackupHistoryState(state) { cloudHistory.backupAt(identity, it) }
                state = merged
                if (state != before) persistNow()
            }
            CloudBackupAutomation.configure(getApplication(), cloudConfigured && state.cloudAutoBackup, state.cloudAutoBackupMetered)
            val error = cloudHistory.error()
            if (error != null) { message = "自动备份未完成：$error"; cloudHistory.error(null) }
        } catch (error: CancellationException) { throw error }
          catch (error: Exception) {
            cloudConfigured = false
            CloudBackupAutomation.configure(getApplication(), false)
            message = error.message ?: "WebDAV 配置无法读取，请重新填写服务器、账户和密码"
        }
    }

    private fun cloudOperation(bookId: String? = null, label: String,
        allowImport: Boolean = false,
        beforeLock: suspend (CloudBackupService) -> Unit = {}, action: suspend (CloudBackupService) -> Unit) {
        if (cloudBusy) return
        if (bookId != null && cloudBookJobs.containsKey(bookId)) return
        if (!loading && !storageReady) { message = "书架未能加载，无法备份或还原，请先处理本地书架错误"; return }
        if (loading || rebuildingContents || importing && bookId == null && !allowImport) { message = "请等待当前文件整理完成"; return }
        if (bookId != null && state.books.none { it.id == bookId }) return
        if (bookId != null && hasBookDraft(bookId)) { message = "请先保存或放弃这本书的修改，再进行云端操作"; return }
        if (bookId != null && (bookId in editingBookIds || organizing && activeImportId == null && activeBookId == bookId)) {
            message = "请等待这本书编辑完成"; return
        }
        cloudMetadataEpoch++
        val requestedIdentity = cloudIdentity
        val generation = if (bookId == null) ++cloudGeneration else cloudGeneration
        if (bookId == null) {
            cloudOperationBusy = true
            cloudBookId = null
            cloudTaskLabel = label
            cloudFraction = null
        } else cloudBookOperations = cloudBookOperations + (bookId to CloudTransferProgress(label))
        val service = CloudBackupService(getApplication(), onProgress = { progress ->
            viewModelScope.launch {
                if (bookId != null && cloudBookJobs.containsKey(bookId)) {
                    cloudBookOperations = cloudBookOperations + (bookId to CloudTransferProgress(progress.stage, progress.fraction))
                } else if (cloudOperationBusy && cloudGeneration == generation) {
                    cloudTaskLabel = progress.stage
                    cloudFraction = progress.fraction
                }
            }
        })
        val job = viewModelScope.launch(start = CoroutineStart.LAZY) {
            try {
                beforeLock(service)
                if (bookId == null) cloudOperationMutex.withLock { action(service) }
                else cloudOperationMutex.withBooks(listOf(bookId, requestedIdentity?.let { cloudHistory.cloudBookId(it, bookId) } ?: bookId)) {
                    require(withContext(Dispatchers.IO) { service.identity() } == requestedIdentity) { "WebDAV 配置已更改，请重新操作这本书" }
                    action(service)
                }
            }
            catch (error: CancellationException) { throw error }
            catch (error: Exception) { message = error.message ?: "云端操作未完成，请稍后重试" }
            finally {
                if (bookId == null) {
                    cloudOperationBusy = false
                    cloudBookId = null
                    cloudTaskLabel = ""
                    cloudFraction = null
                    cloudJob = null
                } else {
                    cloudBookJobs.remove(bookId)
                    cloudBookOperations = cloudBookOperations - bookId
                }
            }
        }
        if (bookId == null) cloudJob = job else cloudBookJobs[bookId] = job
        job.start()
    }

    fun saveCloudAccount(account: String, password: String, serverUrl: String = cloudServerUrl) = cloudOperation(label = "保存 WebDAV 配置") { service ->
        val address = account.trim()
        require(address.isNotBlank()) { "请输入账户" }
        val normalizedServer = com.eyue.reader.data.cloud.normalizeWebDavServer(serverUrl)
        persistNow()
        withContext(Dispatchers.IO) {
            if (password.isBlank()) require(service.configured() && service.account() == address && service.serverUrl() == normalizedServer) {
                "更换服务器或账户时请填写密码"
            }
            else service.saveCredentials(address, password, normalizedServer)
        }
        refreshCloudConfiguration()
        persistNow()
        message = "WebDAV 配置已保存，可测试连接或点击书籍云图标上传"
    }

    fun disconnectCloud() = cloudOperation(label = "解除 WebDAV 连接") { service ->
        CloudBackupAutomation.cancelUploads(getApplication())
        withContext(Dispatchers.IO) { service.clearCredentials() }
        changed(state.copy(cloudAutoBackup = false))
        refreshCloudConfiguration()
        persistNow()
        message = "已解除连接，云端已有备份保留"
    }

    fun testCloudConnection() = cloudOperation(label = "测试 WebDAV 连接") { service ->
        service.testConnection()
        message = "WebDAV 连接成功"
    }

    suspend fun testCloudDraftConnection(account: String, password: String, server: String): String {
        val credentials = withContext(Dispatchers.IO) {
            com.eyue.reader.data.cloud.resolveCloudConnectionDraft(account, password, server,
                if (password.isBlank()) com.eyue.reader.data.cloud.EncryptedCloudCredentialStore(getApplication()).read() else null)
        }
        CloudBackupService(getApplication()).testConnection(credentials)
        return "WebDAV 连接成功"
    }

    fun setCloudAutoBackup(enabled: Boolean) {
        if (!storageReady) { message = "请先等待本地书架成功加载"; return }
        if (enabled && !cloudConfigured) { message = "请先配置 WebDAV 网盘"; return }
        changed(state.copy(cloudAutoBackup = enabled))
        CloudBackupAutomation.configure(getApplication(), enabled && cloudConfigured, state.cloudAutoBackupMetered)
    }

    fun setCloudAutoBackupMetered(enabled: Boolean) {
        if (!storageReady) return
        changed(state.copy(cloudAutoBackupMetered = enabled))
        CloudBackupAutomation.configure(getApplication(), state.cloudAutoBackup && cloudConfigured, enabled)
    }

    fun setSpeechEngine(engine: SpeechEngine) {
        if (engine == SpeechEngine.AI && aiSpeechConfig == null) { message = "请先配置 AI 语音接口"; return }
        changed(state.copy(speechEngine = engine))
    }

    fun saveAiSpeech(url: String, key: String, model: String, voice: String, instructions: String) {
        try {
            val previous = aiSpeechConfig
            saveAiSpeechProfile(AiSpeechConfig(url.trim(), key.trim(), model.trim(), voice.trim(), instructions.trim(),
                protocol = previous?.protocol ?: SpeechApiProtocol.OPENAI,
                name = previous?.name ?: "默认配置", id = previous?.id ?: java.util.UUID.randomUUID().toString(),
                rolePromptEnabled = previous?.rolePromptEnabled ?: false))
        } catch (error: IllegalArgumentException) { message = error.message ?: "AI 语音配置未保存" }
    }

    private suspend fun refreshAiSpeechConfiguration() {
        val (current, profiles) = withContext(Dispatchers.IO) { aiSpeechStore.read() to aiSpeechStore.profiles() }
        aiSpeechConfig = current
        aiSpeechProfiles = profiles
    }

    suspend fun testAiSpeechConnection(draft: AiSpeechConfig): String {
        val config = withContext(Dispatchers.IO) { aiSpeechStore.resolve(draft) }
        val target = File(getApplication<Application>().cacheDir,
            "ai-connection-${java.util.UUID.randomUUID()}.${if (config.protocol == SpeechApiProtocol.MIMO) "wav" else "mp3"}")
        try {
            val result = AiSpeechClient(context = getApplication()).test(config, target)
            return "已生成测试音频，耗时 ${java.lang.String.format(java.util.Locale.ROOT, "%.1f", result.elapsedMillis / 1000.0)} 秒（${(result.audioBytes + 1023) / 1024} KB）"
        } finally {
            withContext(NonCancellable + Dispatchers.IO) { target.delete() }
        }
    }

    fun saveAiSpeechProfile(config: AiSpeechConfig) {
        viewModelScope.launch {
            try {
                val previous = aiSpeechProfiles.firstOrNull { it.id == config.id }
                if (previous != null) withContext(Dispatchers.IO) {
                    val cache = AiSpeechCache(getApplication())
                    val snapshot = state
                    snapshot.books.filter { it.mode == LibraryMode.NOVEL && !it.cloudOnly && cache.bytes(it.id) > 0 }.forEach {
                        cache.chapterCacheStatus(it, previous, snapshot.commonVoiceRoles)
                    }
                }
                withContext(Dispatchers.IO) { aiSpeechStore.save(config) }
                refreshAiSpeechConfiguration()
                changed(state.copy(speechEngine = SpeechEngine.AI))
                message = "AI 语音配置已保存"
            } catch (error: CancellationException) { throw error }
              catch (error: Exception) { message = error.message ?: "AI 语音配置未保存" }
        }
    }

    fun selectAiSpeechProfile(id: String) {
        viewModelScope.launch {
            try {
                withContext(Dispatchers.IO) { aiSpeechStore.select(id) }
                refreshAiSpeechConfiguration()
                changed(state.copy(speechEngine = SpeechEngine.AI))
            } catch (error: CancellationException) { throw error }
              catch (error: Exception) { message = error.message ?: "AI 语音配置切换失败" }
        }
    }

    fun setAiSpeechFallback(enabled: Boolean) = changed(state.copy(aiSpeechFallback = enabled))

    private fun rememberAiSpeechWork(bookId: String, id: java.util.UUID?) {
        if (id == null) aiSpeechObservedWorks.remove(bookId) else aiSpeechObservedWorks[bookId] = id
        aiSpeechTaskPreferences.edit().putString("book:$bookId", id?.toString()).apply()
    }

    fun generateAiSpeech(bookId: String, chapters: Set<Int>? = null) {
        if (hasBookDraft(bookId)) { message = "请先保存这本书的修改，再生成 AI 语音"; return }
        if (aiSpeechSubmissionJobs[bookId]?.isActive == true || aiSpeechCancellationJobs[bookId]?.isActive == true ||
            aiSpeechGenerations[bookId]?.running == true) { message = "本书正在转化，请先完成或取消本书任务"; return }
        if (!storageReady || loading || importing || rebuildingContents || cleaningLibrary) { message = "请等待本地书架和文件整理完成"; return }
        val book = state.books.find { it.id == bookId } ?: return
        if (book.mode != LibraryMode.NOVEL) { message = "漫画无需转化 AI 语音"; return }
        if (book.cloudOnly) { message = "请先下载书籍正文"; return }
        val config = aiSpeechConfig
        if (config == null) { message = "请先配置 AI 语音接口"; return }
        aiSpeechGenerations = aiSpeechGenerations + (book.id to AiSpeechBatchProgress(book.id, book.title))
        val submission = viewModelScope.launch(start = CoroutineStart.LAZY) {
            try {
                persistNow()
                rememberAiSpeechWork(book.id, AiSpeechAutomation.enqueue(getApplication(), book, config, chapters))
            } catch (error: CancellationException) {
                aiSpeechGenerations[book.id]?.let { aiSpeechGenerations = aiSpeechGenerations + (book.id to it.copy(running = false, cancelled = true)) }
                throw error
            } catch (error: Exception) {
                aiSpeechGenerations[book.id]?.let { aiSpeechGenerations = aiSpeechGenerations + (book.id to it.copy(running = false,
                    error = error.message ?: "AI 语音转化失败")) }
            } finally {
                aiSpeechSubmissionJobs.remove(book.id)
            }
        }
        aiSpeechSubmissionJobs[book.id] = submission
        submission.start()
    }

    fun cancelAiSpeechGeneration(bookId: String) {
        if (aiSpeechCancellationJobs[bookId]?.isActive == true) return
        val submission = aiSpeechSubmissionJobs[bookId]
        submission?.cancel()
        val cancellation = viewModelScope.launch(start = CoroutineStart.LAZY) {
            try {
                submission?.join()
                AiSpeechAutomation.cancelAndAwait(getApplication(), bookId)
                aiSpeechGenerations[bookId]?.let { aiSpeechGenerations = aiSpeechGenerations + (bookId to it.copy(running = false, cancelled = true)) }
                aiSpeechCacheRevision++
            } finally { aiSpeechCancellationJobs.remove(bookId) }
        }
        aiSpeechCancellationJobs[bookId] = cancellation
        cancellation.start()
    }

    fun cancelAiSpeechGeneration() { aiSpeechGeneration?.bookId?.let(::cancelAiSpeechGeneration) }

    internal suspend fun stopAiSpeechConversion(bookId: String) {
        aiSpeechCancellationJobs[bookId]?.join()
        aiSpeechSubmissionJobs[bookId]?.cancelAndJoin()
        AiSpeechAutomation.cancelAndAwait(getApplication(), bookId)
    }

    internal suspend fun stopAllAiSpeechConversions() {
        aiSpeechCancellationJobs.values.toList().forEach { it.join() }
        val submissions = aiSpeechSubmissionJobs.values.toList()
        submissions.forEach { it.cancel() }
        submissions.forEach { it.join() }
        AiSpeechAutomation.cancelAllAndAwait(getApplication())
    }

    fun dismissAiSpeechGeneration() {
        aiSpeechGeneration?.takeIf { !it.running }?.let {
            aiSpeechGenerations = aiSpeechGenerations - it.bookId
            rememberAiSpeechWork(it.bookId, null)
        }
    }

    fun saveBookVoiceRoles(bookId: String, roles: List<BookVoiceRole>) {
        val book = state.books.find { it.id == bookId } ?: return
        if (book.mode != LibraryMode.NOVEL || importing || loading || savingBookVoiceRoles || cleaningLibrary) return
        if (roles.map { it.id }.distinct().size != roles.size) { message = "角色记录重复，请重试"; return }
        savingBookVoiceRoles = true
        viewModelScope.launch {
            try {
                stopAiSpeechConversion(bookId)
                changed(state.copy(books = state.books.map { if (it.id == bookId) it.copy(voiceRoles = roles) else it }))
                persistNow()
                aiSpeechCacheRevision++
                message = "角色音色已保存"
            } catch (error: CancellationException) { throw error }
              catch (error: Exception) { message = error.message ?: "角色音色保存失败" }
            finally { savingBookVoiceRoles = false }
        }
    }

    fun saveCommonVoiceRoles(roles: List<BookVoiceRole>) {
        if (loading || importing || savingBookVoiceRoles || cleaningLibrary) return
        savingBookVoiceRoles = true
        viewModelScope.launch {
            try {
                stopAllAiSpeechConversions()
                changed(state.copy(commonVoiceRoles = roles))
                persistNow()
                aiSpeechCacheRevision++
                message = "通用角色已保存"
            } catch (error: CancellationException) { throw error }
              catch (error: Exception) { message = error.message ?: "通用角色保存失败" }
            finally { savingBookVoiceRoles = false }
        }
    }

    fun clearAiSpeechCache(book: Book) {
        viewModelScope.launch {
            try {
                stopAiSpeechConversion(book.id)
                withContext(Dispatchers.IO) { AiSpeechCache(getApplication()).clear(book.id) }
                aiSpeechCacheRevision++
                message = "已清理《${book.title}》的 AI 语音缓存"
            } catch (error: CancellationException) { throw error }
              catch (error: Exception) { message = error.message ?: "AI 语音缓存清理失败" }
        }
    }

    fun notifyAiSpeechCacheChanged() { aiSpeechCacheRevision++ }

    fun clearAiSpeechCaches() {
        viewModelScope.launch {
            try {
                stopAllAiSpeechConversions()
                withContext(Dispatchers.IO) {
                    val cache = AiSpeechCache(getApplication())
                    state.books.forEach { cache.clear(it.id) }
                }
                aiSpeechCacheRevision++
                message = "AI 语音缓存已清理"
            } catch (error: CancellationException) { throw error }
              catch (error: Exception) { message = error.message ?: "AI 语音缓存清理失败" }
        }
    }

    fun cleanupLibrary(kind: LibraryCleanupKind, clearCloud: Boolean) {
        if (bookDrafts.isNotEmpty()) { message = "请先保存或放弃未保存的正文修改，再清理记录"; return }
        if (cleaningLibrary || loading || importing || savingBookVoiceRoles || cloudBusy) return
        if (clearCloud && !cloudConfigured) { message = "请先配置 WebDAV 网盘"; return }
        val allowMetered = meteredNetwork
        val ids = state.books.map { it.id }.toSet()
        cleaningLibrary = true
        cloudMetadataEpoch++
        viewModelScope.launch {
            try {
                if (kind == LibraryCleanupKind.ROLES || kind == LibraryCleanupKind.AI_AUDIO) ids.forEach { stopAiSpeechConversion(it) }
                val account = cloudIdentity
                ids.forEach { stopCloudUploadSubmission(it) }
                cloudOperationMutex.withLock {
                    if (clearCloud && kind != LibraryCleanupKind.AI_AUDIO) {
                        val service = CloudBackupService(getApplication())
                        require(service.identity() == account) { "网盘配置已更改，请重新确认清理" }
                        ids.forEach { id ->
                            require(!meteredNetwork || allowMetered) { "网络已切换为计费网络，请重新确认" }
                            service.clearBookRecords(cloudHistory.cloudBookId(requireNotNull(account), id), kind)
                        }
                    }
                    if (kind == LibraryCleanupKind.AI_AUDIO) withContext(Dispatchers.IO) {
                        val cache = AiSpeechCache(getApplication()); ids.forEach(cache::clear)
                    }
                    changed(cleanLibraryRecords(state, kind, ids))
                    saveJob?.cancel()
                    // Do not immediately upload the local-only cleanup as an automatic backup change.
                    if (account != null) withContext(Dispatchers.IO) {
                        state.books.filter { it.id in ids && it.cloudEnabled && !it.cloudOnly && !cloudHistory.automaticPaused(account, it.id) }.forEach {
                            val fingerprint = cloudBackupFingerprint(repository, state, it)
                            // Cleanup changes selected record fields; it is not a full upload of newer local progress.
                            cloudHistory.rememberAutomaticBaseline(account, it.id, fingerprint)
                        }
                    }
                    persistNow()
                }
                aiSpeechCacheRevision++
                message = if (clearCloud && kind != LibraryCleanupKind.AI_AUDIO) "本地及云端对应记录已清空" else "已完成本地清理"
            } catch (error: CancellationException) { throw error }
              catch (error: Exception) { message = error.message ?: "清理未完成，请重试" }
            finally { cleaningLibrary = false }
        }
    }

    fun uploadCloudBook(book: Book) {
        if (cloudBusy || !storageReady || loading || rebuildingContents || !cloudConfigured ||
            book.id in cloudTransfers || book.id in editingBookIds || hasBookDraft(book.id)) {
            uploadCloudBooks(listOf(book))
            return
        }
        val account = cloudIdentity ?: run { uploadCloudBooks(listOf(book)); return }
        if (book.id in checkingCloudManifestConflictBookIds) return
        if (state.books.none { it.id == book.id && !it.cloudOnly }) return
        checkingCloudManifestConflictBookIds = checkingCloudManifestConflictBookIds + book.id
        viewModelScope.launch {
            try {
                persistNow()
                val snapshot = state
                val currentBook = snapshot.books.find { it.id == book.id && !it.cloudOnly }
                    ?: error("本地书籍已变化，请重新上传")
                val service = CloudBackupService(getApplication())
                val (fingerprint, hasConflict, checkedIdentity) = withContext(Dispatchers.IO) {
                    val persisted = repository.load()
                    val durable = persisted.books.find { it.id == currentBook.id && !it.cloudOnly }
                        ?: error("本地书籍已变化，请重新上传")
                    val visibleFingerprint = cloudBackupFingerprint(repository, snapshot, currentBook)
                    val durableFingerprint = cloudBackupFingerprint(repository, persisted, durable)
                    require(visibleFingerprint == durableFingerprint && durable.contentVersion == currentBook.contentVersion) {
                        "本地书籍版本已变化，请重新上传"
                    }
                    Triple(visibleFingerprint, service.hasPendingManifestConflict(currentBook.id), service.identity())
                }
                require(cloudIdentity == account && checkedIdentity == account) { "WebDAV 配置已更改，请重新上传" }
                val latestState = state
                val latestBook = latestState.books.find { it.id == currentBook.id && !it.cloudOnly }
                    ?: error("本地书籍已变化，请重新上传")
                val latestFingerprint = withContext(Dispatchers.IO) {
                    cloudBackupFingerprint(repository, latestState, latestBook)
                }
                require(cloudIdentity == account && latestFingerprint == fingerprint) { "本地书籍已变化，请重新上传" }
                if (hasConflict) {
                    pendingCloudManifestConflictSnapshot = CloudManifestConflictSnapshot(
                        latestBook.id, account, latestBook.contentVersion, fingerprint)
                    pendingCloudManifestConflict = latestBook
                } else {
                    uploadCloudBooks(listOf(latestBook))
                }
            } catch (error: CancellationException) { throw error }
              catch (error: Exception) { message = error.message ?: "云端上传检查失败，请重试" }
            finally { checkingCloudManifestConflictBookIds = checkingCloudManifestConflictBookIds - book.id }
        }
    }

    fun cancelCloudManifestConflict() {
        if (cloudManifestConflictBusy) return
        pendingCloudManifestConflict = null
        pendingCloudManifestConflictSnapshot = null
    }

    fun confirmCloudManifestConflict() {
        if (cloudManifestConflictBusy) return
        val expected = pendingCloudManifestConflictSnapshot ?: return
        val visible = state
        val book = visible.books.find { it.id == expected.bookId && !it.cloudOnly }
        if (book == null || cloudIdentity != expected.account || book.id in editingBookIds || hasBookDraft(book.id)) {
            cancelCloudManifestConflict()
            message = "书籍或网盘配置已变化，请重新发起上传"
            return
        }
        cloudManifestConflictBusy = true
        viewModelScope.launch {
            try {
                cloudOperationMutex.withBook(expected.bookId) {
                    require(cloudIdentity == expected.account) { "WebDAV 配置已更改，请重新上传" }
                    val currentState = state
                    val currentBook = currentState.books.find { it.id == expected.bookId && !it.cloudOnly }
                        ?: error("本地书籍已变化，请重新上传")
                    require(currentBook.contentVersion == expected.contentVersion && currentBook.id !in editingBookIds &&
                        !hasBookDraft(currentBook.id)) { "本地书籍已变化，请重新发起确认" }
                    val currentFingerprint = withContext(Dispatchers.IO) {
                        cloudBackupFingerprint(repository, currentState, currentBook)
                    }
                    require(currentFingerprint == expected.fingerprint) { "本地书籍已变化，请重新发起确认" }
                    val service = CloudBackupService(getApplication())
                    withContext(Dispatchers.IO) {
                        require(service.identity() == expected.account) { "WebDAV 配置已更改，请重新上传" }
                        val durableState = repository.load()
                        val persistedBook = durableState.books.find { it.id == expected.bookId && !it.cloudOnly }
                            ?: error("本地书籍已变化，请重新上传")
                        require(persistedBook.contentVersion == expected.contentVersion) { "本地书籍版本已变化，请重新发起确认" }
                        require(cloudBackupFingerprint(repository, durableState, persistedBook) == expected.fingerprint) {
                            "本地书籍版本已变化，请重新发起确认"
                        }
                        require(service.hasPendingManifestConflict(expected.bookId)) { "云端冲突状态已变化，请重新检查后上传" }
                        service.discardPendingUpload(expected.bookId, expected.account)
                    }
                }
                val current = state.books.find { it.id == expected.bookId && !it.cloudOnly }
                    ?: error("本地书籍已变化，请重新上传")
                require(cloudIdentity == expected.account) { "WebDAV 配置已更改，请重新上传" }
                pendingCloudManifestConflict = null
                pendingCloudManifestConflictSnapshot = null
                uploadCloudBooks(listOf(current))
            } catch (error: CancellationException) { throw error }
              catch (error: Exception) { message = error.message ?: "云端冲突恢复失败，请重试" }
            finally { cloudManifestConflictBusy = false }
        }
    }

    fun transferCloudBooks(books: List<Book>) {
        if (loading || rebuildingContents || !storageReady || cloudBusy) { message = "请等待书架或当前云端操作完成"; return }
        if (!cloudConfigured) { message = "请先配置 WebDAV 网盘"; return }
        val ids = books.map { it.id }.toSet()
        val selected = state.books.filter { it.id in ids }
        val available = selected.filter { it.id !in cloudTransfers && it.id !in editingBookIds && !hasBookDraft(it.id) }
        if (available.size != selected.size) message = "已跳过处理中或有未保存修改的书籍，其余书籍继续传输"
        uploadCloudBooks(available.filterNot { it.cloudOnly })
        available.filter { it.cloudOnly }.forEach(::downloadCloudBook)
    }

    fun uploadCloudBooks(books: List<Book>) {
        if (books.any { hasBookDraft(it.id) }) message = "请先保存或放弃已编辑书籍的修改，再上传该书"
        if (books.isNotEmpty() && books.all { hasBookDraft(it.id) }) return
        if (cloudBusy) return
        if (!storageReady || loading || rebuildingContents) { message = "请等待本地书架和文件整理完成"; return }
        if (!cloudConfigured) { message = "请先配置 WebDAV 网盘"; return }
        val selected = books.mapNotNull { target -> state.books.find { it.id == target.id && !it.cloudOnly && it.id !in cloudTransfers &&
            it.id !in editingBookIds && !hasBookDraft(it.id) && !(organizing && activeImportId == null && it.id == activeBookId) } }.distinctBy { it.id }
        val account = cloudIdentity ?: return
        if (selected.isEmpty()) return
        selected.forEach { pendingCloudUploads = pendingCloudUploads + (it.id to CloudTransferProgress("检查同名云端书籍", cancellable = true)) }
        viewModelScope.launch {
            val submitted = mutableSetOf<String>()
            try {
                val service = CloudBackupService(getApplication())
                val available = service.list(account)
                val matches = service.restoreBookMatches(state, available)
                while (cloudBusy) delay(100)
                require(cloudIdentity == account) { "WebDAV 配置已变更，请重新上传" }
                selected.forEach { original ->
                    val book = state.books.find { it.id == original.id && !it.cloudOnly } ?: return@forEach
                    if (book.id !in pendingCloudUploads || book.id in cancellingCloudUploads) return@forEach
                    val conflicts = cloudUploadConflicts(state, setOf(book.id), available, matches)
                        .filterNot { it.remote.id == cloudHistory.cloudBookId(account, book.id) }
                    if (conflicts.isNotEmpty()) {
                        pendingUploadIdentity = account
                        pendingUploadBookIds = pendingUploadBookIds + book.id
                        pendingUploadMatches = pendingUploadMatches + matches
                        pendingCloudUpload = (pendingCloudUpload.orEmpty() + conflicts.mapNotNull { conflict ->
                            available.find { it.book.id == conflict.remote.id }
                        }).distinctBy { it.book.id }
                    } else {
                        val targetId = cloudUploadTargetId(book, available, matches, cloudHistory.cloudBookId(account, book.id))
                        withContext(Dispatchers.IO) { cloudHistory.linkBook(account, book.id, targetId) }
                        queueCloudUploads(listOf(book), account)
                        submitted += book.id
                    }
                }
            } catch (error: CancellationException) { throw error }
              catch (error: Exception) { message = error.message ?: "云端上传检查失败，请重试" }
            finally { pendingCloudUploads = pendingCloudUploads - (selected.map { it.id }.toSet() - submitted) }
        }
    }

    private fun queueCloudUploads(selected: List<Book>, account: String) {
        selected.forEach { book ->
            pendingCloudUploads = pendingCloudUploads + (book.id to CloudTransferProgress("准备上传《${book.title}》", cancellable = true))
            val job = viewModelScope.launch(start = CoroutineStart.LAZY) {
                try {
                    persistNow()
                    cloudUploadQueueMutex.withLock {
                        kotlinx.coroutines.currentCoroutineContext().ensureActive()
                        require(cloudIdentity == account) { "WebDAV 配置已变更，请重新上传" }
                        // Complete this book's DB submission before its cancellation removes the task.
                        withContext(NonCancellable) { CloudBackupAutomation.upload(getApplication(), book, account) }
                    }
                } catch (error: CancellationException) { throw error }
                  catch (error: Exception) { message = error.message ?: "云端上传任务无法创建，请稍后重试" }
                finally {
                    cloudUploadJobs.remove(book.id)
                    pendingCloudUploads = pendingCloudUploads - book.id
                }
            }
            cloudUploadJobs[book.id] = job
            job.start()
        }
    }

    fun cancelCloudUploadConflict() {
        pendingCloudUpload = null
        pendingUploadBookIds = emptySet()
        pendingUploadMatches = emptyMap()
        pendingUploadIdentity = null
    }

    fun resolveCloudUploadSelections(selections: Map<String, CloudRestoreSelection>, allowMetered: Boolean) {
        val incoming = pendingCloudUpload ?: return
        val account = pendingUploadIdentity ?: return
        val conflicts = cloudUploadConflicts
        if (conflicts.any { conflict -> conflict.locals.any { hasBookDraft(it.id) } }) {
            message = "同名书籍有未保存修改，请先保存或放弃后再确认云端操作"; return
        }
        val resolved = try { normalizedCloudRestoreSelections(conflicts, selections) }
            catch (error: IllegalArgumentException) { message = error.message; return }
        if (meteredNetwork && !allowMetered) { message = "当前为计费网络，请确认允许流量后更新云端"; return }
        cloudOperation(label = "处理上传的同名书籍", allowImport = true) { service ->
            require(service.identity() == account && pendingCloudUpload === incoming) { "网盘或待上传书籍已变化，请重新上传" }
            val retainedLocalIds = resolved.values.flatMap { it.keepLocalIds }.toSet()
            val retainedRemoteIds = resolved.filterValues { it.keepRemote }.keys
            val uploadedIds = mutableSetOf<String>()
            for (localId in retainedLocalIds) {
                require(!meteredNetwork || allowMetered) { "网络已切换为计费网络，请确认后继续上传" }
                val local = state.books.find { it.id == localId && !it.cloudOnly } ?: error("本地书籍已变化，请重新上传")
                val replace = conflicts.firstOrNull { conflict -> resolved.getValue(conflict.remote.id).let {
                    !it.keepRemote && it.keepLocalIds == setOf(local.id)
                } }?.remote?.id
                // Keeping both means the old cloud copy is read-only, including an old alias of this local book.
                val linked = cloudHistory.cloudBookId(account, local.id)
                val targetId = replace ?: linked.takeUnless { it in retainedRemoteIds } ?: local.id
                val snapshot = state
                val (uploadState, uploadBook) = cloudUploadSnapshot(snapshot, local, targetId)
                val result = service.upload(uploadState, uploadBook) {
                    require(!meteredNetwork || allowMetered) { "网络已切换为计费网络，请确认后继续上传" }
                }
                uploadedIds += targetId
                withContext(Dispatchers.IO) {
                    cloudHistory.linkBook(account, local.id, targetId)
                    cloudHistory.record(account, local.id, cloudBackupFingerprint(repository, snapshot, local), result.backupAt)
                    cloudHistory.approveCopies(account, local.id, retainedRemoteIds)
                }
                state = state.copy(books = state.books.map { if (it.id == local.id)
                    it.copy(cloudEnabled = true, cloudBackupAt = result.backupAt) else it })
            }
            // Upload every retained local copy successfully before discarding any previous backup.
            val discardedCloudIds = conflicts.filterNot { resolved.getValue(it.remote.id).keepRemote }.map { it.remote.id } +
                conflicts.flatMap { it.locals }.filterNot { it.id in retainedLocalIds }.map { cloudHistory.cloudBookId(account, it.id) }
            for (id in discardedCloudIds.distinct().filterNot { it in uploadedIds || it in retainedRemoteIds }) {
                require(!meteredNetwork || allowMetered) { "网络已切换为计费网络，请确认后继续处理" }
                service.deleteBook(id)
            }
            val restored = applyCloudUploadSelections(state, incoming, conflicts, resolved, pendingUploadMatches)
            val discarded = state.books.filter { local -> !local.cloudOnly && restored.books.none { it.id == local.id } }
            for (book in discarded) stopAiSpeechConversion(book.id)
            changed(restored)
            persistNow()
            withContext(Dispatchers.IO) { discarded.forEach { book ->
                cloudHistory.forget(account, book.id)
                repository.removeBookFiles(book)
                AiSpeechCache(getApplication()).clear(book.id)
            } }
            cancelCloudUploadConflict()
        }
    }

    fun cancelCloudUpload(book: Book) {
        if (cloudTransfers[book.id]?.cancellable != true || book.id in cancellingCloudUploads) return
        val account = cloudIdentity ?: return
        cancellingCloudUploads = cancellingCloudUploads + book.id
        pendingCloudUploads = pendingCloudUploads - book.id
        viewModelScope.launch {
            try {
                withContext(Dispatchers.IO) { cloudHistory.pauseAutomatic(account, book.id) }
                stopCloudUploadSubmission(book.id)
                withContext(Dispatchers.IO) {
                    cloudOperationMutex.withBook(book.id) { cloudHistory.pauseAutomatic(account, book.id) }
                }
                message = "已取消《${book.title}》的上传，已确认分块保留，再次点击云图标可继续"
            } catch (error: CancellationException) { throw error }
              catch (error: Exception) { message = error.message ?: "取消上传失败，请重试" }
            finally {
                cancellingCloudUploads = cancellingCloudUploads - book.id
            }
        }
    }

    private suspend fun stopCloudUploadSubmission(bookId: String) {
        CloudBackupAutomation.cancelSubmissionAndUpload(getApplication(), bookId, cloudUploadJobs[bookId], cloudUploadQueueMutex)
    }

    fun deleteCloudBook(book: Book) = cloudOperation(book.id, "删除《${book.title}》的云端文件", beforeLock = { service ->
        val account = withContext(Dispatchers.IO) { requireNotNull(service.identity()) { "请先配置 WebDAV 网盘" } }
        withContext(Dispatchers.IO) { cloudHistory.pauseAutomatic(account, book.id) }
        stopCloudUploadSubmission(book.id)
    }) { service ->
        val current = state.books.find { it.id == book.id && it.cloudEnabled } ?: return@cloudOperation
        val account = withContext(Dispatchers.IO) { requireNotNull(service.identity()) { "请先配置 WebDAV 网盘" } }
        service.deleteBook(cloudHistory.cloudBookId(account, current.id))
        withContext(Dispatchers.IO) { cloudHistory.forget(account, current.id) }
        if (current.cloudOnly) {
            state = state.copy(books = state.books.filterNot { it.id == current.id },
                annotations = state.annotations.filterNot { it.bookId == current.id })
        } else state = state.copy(books = state.books.map {
            if (it.id == current.id) it.copy(cloudEnabled = false, cloudBackupAt = 0) else it
        })
        saveJob?.cancel()
        persistNow()
        message = "《${book.title}》的云端文件已删除，本书自动备份已关闭"
    }

    fun restoreCloudBookInfo() {
        if (cloudMetadataJob?.isActive == true || cloudBusy) return
        if (loading || rebuildingContents || !storageReady) { message = "请等待本地书架和文件整理完成"; return }
        val account = cloudIdentity.takeIf { cloudConfigured } ?: run { message = "请先配置 WebDAV 网盘"; return }
        val epoch = cloudMetadataEpoch
        cloudMetadataJob = viewModelScope.launch {
            try {
                val service = CloudBackupService(getApplication())
                // Metadata reads deliberately use no transfer slot, even when all three uploads are busy.
                val info = service.list(account)
                val matches = service.restoreBookMatches(state, info)
                var needsDecision = false
                cloudOperationMutex.withCatalog(account) {
                    val existingIds = service.catalogBookIds(account)
                    require(cloudIdentity == account && cloudMetadataEpoch == epoch && !cloudBusy && !rebuildingContents) {
                        "书架或网盘配置已变化，请重新还原书籍信息"
                    }
                    val available = info.filter { it.book.id in existingIds }
                    if (cloudRestoreConflicts(state, available, matches).isNotEmpty()) {
                        pendingRestoreIdentity = account
                        pendingRestoreMatches = matches
                        pendingCloudRestore = available
                        needsDecision = true
                    } else {
                        // Merge the current state, preserving progress and notes changed during network reads.
                        rememberCloudMatches(account, available, matches)
                        // Cloud placeholders also carry positions. Register the update before
                        // structural persistence merges the last committed local anchor.
                        changed(resolveCloudRestoreInformation(state, available, emptyMap(), matches))
                    }
                }
                if (!needsDecision) {
                    persistNow()
                }
            } catch (error: CancellationException) { throw error }
              catch (error: Exception) { message = error.message ?: "还原云端书籍信息失败，请稍后重试" }
            finally { cloudMetadataJob = null }
        }
    }

    fun cancelCloudRestore() { pendingCloudRestore = null; pendingRestoreIdentity = null; pendingRestoreMatches = emptyMap() }

    private suspend fun rememberCloudMatches(account: String, incoming: List<com.eyue.reader.data.cloud.CloudBookInfo>,
        matches: Map<Pair<String, String>, CloudBookMatch>) {
        val linked = state.books.filterNot { it.cloudOnly }.mapNotNull { local ->
            incoming.firstOrNull { it.book.id == local.id || cloudRestoreBookMatch(local, it.book, matches) == CloudBookMatch.SAME }
                ?.let { local.id to it }
        }.toMap()
        withContext(Dispatchers.IO) { linked.forEach { (id, info) -> cloudHistory.linkBook(account, id, info.book.id) } }
        state = state.copy(books = state.books.map { local -> linked[local.id]?.let {
            local.copy(cloudEnabled = true, cloudBackupAt = maxOf(local.cloudBackupAt, it.backupAt))
        } ?: local })
    }

    fun resolveCloudRestore(choices: Map<String, CloudRestoreChoice>, allowMetered: Boolean) {
        val selections = cloudRestoreConflicts.associate { conflict -> conflict.remote.id to when (choices[conflict.remote.id] ?: CloudRestoreChoice.BOTH) {
            CloudRestoreChoice.LOCAL -> CloudRestoreSelection(conflict.locals.map { it.id }.toSet(), false)
            CloudRestoreChoice.CLOUD -> CloudRestoreSelection(conflict.locals.filter { it.id != conflict.local.id }.map { it.id }.toSet(), true)
            CloudRestoreChoice.BOTH -> CloudRestoreSelection(conflict.locals.map { it.id }.toSet(), true)
        } }
        resolveCloudRestoreSelections(selections, allowMetered)
    }

    fun resolveCloudRestoreSelections(selections: Map<String, CloudRestoreSelection>, allowMetered: Boolean) {
        val info = pendingCloudRestore ?: return
        val conflicts = cloudRestoreConflicts
        if (conflicts.any { conflict -> conflict.locals.any { hasBookDraft(it.id) } }) {
            message = "同名书籍有未保存修改，请先保存或放弃后再确认云端操作"; return
        }
        val resolved = try { cloudRestoreSelectionsForState(state, info, selections, pendingRestoreMatches) }
            catch (error: IllegalArgumentException) { message = error.message; return }
        val updatesCloud = resolved.values.any { it.keepLocalIds.size + (if (it.keepRemote) 1 else 0) == 1 }
        val keepAll = !updatesCloud && conflicts.all { conflict ->
            resolved[conflict.remote.id]?.let { it.keepRemote && it.keepLocalIds.containsAll(conflict.locals.map { local -> local.id }) } == true
        }
        if (keepAll) {
            restoreKeepingAllCloudBooks(info)
            return
        }
        if (updatesCloud && meteredNetwork && !allowMetered) { message = "当前为计费网络，请确认允许流量后更新云端"; return }
        val confirmedBookIds = state.books.map { it.id }.toSet()
        cloudOperation(label = "处理同名书籍并更新备份", allowImport = true) { service ->
            require(service.identity() == pendingRestoreIdentity) { "网盘配置已更改，请重新还原书籍信息" }
            val retainedRemoteIds = resolved.filterValues { it.keepRemote }.keys
            val uploadedTargets = mutableMapOf<String, String>()
            for (conflict in conflicts) {
                val selection = resolved.getValue(conflict.remote.id)
                val count = selection.keepLocalIds.size + if (selection.keepRemote) 1 else 0
                if (count != 1) continue
                require(!meteredNetwork || allowMetered) {
                    "网络已切换为计费网络，请确认后继续还原"
                }
                if (!selection.keepRemote) {
                        val local = state.books.find { it.id == selection.keepLocalIds.single() && !it.cloudOnly }
                            ?: error("本地书籍已变化，请重新还原书籍信息")
                        val snapshot = state
                        val targetId = uploadedTargets[local.id] ?: conflict.remote.id
                        val (uploadState, uploadBook) = cloudUploadSnapshot(snapshot, local, targetId)
                        val result = service.upload(uploadState, uploadBook) {
                            require(!meteredNetwork || allowMetered) { "网络已切换为计费网络，请确认后继续上传" }
                        }
                        uploadedTargets[local.id] = targetId
                        if (conflict.remote.id != targetId && conflict.remote.id !in retainedRemoteIds)
                            service.deleteBook(conflict.remote.id)
                        val identity = requireNotNull(service.identity())
                        withContext(Dispatchers.IO) {
                            cloudHistory.linkBook(identity, local.id, targetId)
                            cloudHistory.record(identity, local.id, cloudBackupFingerprint(repository, snapshot, local), result.backupAt)
                            if (conflict.remote.id != targetId) cloudHistory.forget(identity, conflict.remote.id)
                        }
                        state = state.copy(books = state.books.map { if (it.id == local.id) it.copy(cloudEnabled = true, cloudBackupAt = result.backupAt) else it })
                }
                for (candidate in conflict.locals.filterNot { it.id in selection.keepLocalIds }) {
                        val local = state.books.find { it.id == candidate.id } ?: continue
                        withContext(Dispatchers.IO) { cloudHistory.pauseAutomatic(requireNotNull(service.identity()), local.id) }
                        val cloudId = cloudHistory.cloudBookId(requireNotNull(service.identity()), local.id)
                        if (cloudId !in retainedRemoteIds && cloudId !in uploadedTargets.values) service.deleteBook(cloudId)
                        withContext(Dispatchers.IO) { cloudHistory.forget(requireNotNull(service.identity()), local.id) }
                }
            }
            val restored = resolveCloudRestoreSelectionsInformation(state, info, resolved, pendingRestoreMatches,
                protectedLocalIds = state.books.map { it.id }.toSet() - confirmedBookIds)
            val discarded = state.books.filter { local -> !local.cloudOnly && restored.books.none { it.id == local.id } }
            for (book in discarded) stopAiSpeechConversion(book.id)
            changed(restored)
            persistNow()
            withContext(Dispatchers.IO) { discarded.forEach { book ->
                repository.removeBookFiles(book)
                AiSpeechCache(getApplication()).clear(book.id)
            } }
            cancelCloudRestore()
        }
    }

    /** Keeping every copy changes only shelf metadata, so it must not queue behind book transfers. */
    private fun restoreKeepingAllCloudBooks(info: List<com.eyue.reader.data.cloud.CloudBookInfo>) {
        if (cloudMetadataJob?.isActive == true || cloudBusy || rebuildingContents) return
        val account = pendingRestoreIdentity ?: return
        val epoch = cloudMetadataEpoch
        cloudMetadataJob = viewModelScope.launch {
            try {
                val service = CloudBackupService(getApplication())
                var applied = false
                cloudOperationMutex.withCatalog(account) {
                    val ids = service.catalogBookIds(account)
                    if (pendingCloudRestore !== info) return@withCatalog
                    require(cloudIdentity == account && cloudMetadataEpoch == epoch && !cloudBusy && !rebuildingContents) {
                        "书架或网盘配置已变化，请重新还原书籍信息"
                    }
                    val available = info.filter { it.book.id in ids }
                    // Rebuild from the latest shelf: a newly imported local copy must also be kept.
                    val selections = cloudRestoreConflicts(state, available, pendingRestoreMatches).associate { conflict ->
                        conflict.remote.id to CloudRestoreSelection(conflict.locals.map { it.id }.toSet(), true)
                    }
                    rememberCloudMatches(account, available, pendingRestoreMatches)
                    changed(resolveCloudRestoreSelectionsInformation(state, available, selections, pendingRestoreMatches))
                    cancelCloudRestore()
                    applied = true
                }
                if (applied) {
                    persistNow()
                }
            } catch (error: CancellationException) { throw error }
              catch (error: Exception) { message = error.message ?: "还原云端书籍信息失败，请稍后重试" }
            finally { cloudMetadataJob = null }
        }
    }

    fun downloadCloudBook(book: Book) = cloudOperation(book.id, "准备下载《${book.title}》") { service ->
        if (state.books.none { it.id == book.id && it.cloudOnly }) return@cloudOperation
        val restored = service.download(book.id)
        if (state.books.none { it.id == book.id }) {
            withContext(Dispatchers.IO) { repository.removeBookFiles(restored.book) }
            return@cloudOperation
        }
        val downloaded = mergeCloudDownloadedBook(state, restored)
        changed(downloaded.copy(settings = downloaded.settings.ensureActiveAppearanceProfile(),
            comicSettings = downloaded.comicSettings.ensureActiveAppearanceProfile()))
        persistNow()
        val account = withContext(Dispatchers.IO) { service.identity() }
        val snapshot = state
        val downloadedBook = snapshot.books.first { it.id == book.id }
        if (account != null) withContext(Dispatchers.IO) {
            cloudHistory.record(account, book.id, cloudBackupFingerprint(repository, snapshot, downloadedBook), restored.backupAt)
        }
    }

    fun importFiles(uris: List<Uri>, selectedMode: LibraryMode) {
        enqueueImport(uris, selectedMode)
    }

    fun importFolder(uri: Uri) {
        enqueueImport(listOf(uri), LibraryMode.COMIC, folder = true)
    }

    fun importBackground(uri: Uri, selectedMode: LibraryMode = mode) {
        viewModelScope.launch {
            try {
                val path = importReaderBackground(getApplication(), uri)
                applySettings(profileSettings(selectedMode).copy(background = ReaderBackground.IMAGE,
                    backgroundImagePath = path, nightMode = false), selectedMode)
                message = "已应用自定义背景"
            } catch (error: CancellationException) { throw error }
              catch (error: Exception) { message = error.message ?: "背景图片导入失败" }
        }
    }

    fun importFont(uri: Uri, selectedMode: LibraryMode = mode) {
        viewModelScope.launch {
            while (loading || importing || rebuildingContents || cleaningLibrary || savingBookVoiceRoles) delay(100)
            if (!storageReady) { message = "书架未能加载，无法导入字体"; return@launch }
            importing = true
            try {
                runCatching { importer.importFont(uri) }.onSuccess { font ->
                    val settings = profileSettings(selectedMode)
                    applySettings(settings.copy(fontName = font.name, fontPath = font.path,
                        fonts = settings.fonts.filterNot { it.name == font.name } + font), selectedMode)
                    message = "已应用字体「${font.name}」"
                }.onFailure { if (it is CancellationException) throw it; message = it.message ?: "字体导入失败，请选择 TTF 或 OTF 字体" }
            } finally { importing = false }
        }
    }

    fun saveChapterRule(rule: String) = saveChapterRulePreset(
        state.settings.chapterRules.find { it.id == state.settings.activeChapterRuleId }?.copy(pattern = rule)
            ?: ChapterRulePreset(name = "自定义规则", pattern = rule))

    fun saveChapterRulePreset(preset: ChapterRulePreset) {
        if (importing || loading) return
        runCatching {
            require(preset.name.isNotBlank()) { "请输入规则名称" }
            TextParser.validateRule(preset.pattern)
        }.onFailure { message = it.message; return }
        if (preset.id == "default" && preset.pattern != DEFAULT_CHAPTER_RULE) {
            message = "默认规则保留不变，请另存为新规则"; return
        }
        val presets = state.settings.chapterRules.toMutableList()
        val index = presets.indexOfFirst { it.id == preset.id }
        if (index >= 0) presets[index] = preset.copy(name = preset.name.trim()) else presets += preset.copy(name = preset.name.trim())
        val settings = state.settings.copy(chapterRules = presets)
        if (preset.id == settings.activeChapterRuleId && preset.pattern != settings.chapterRule)
            applyChapterRule(settings.copy(chapterRule = preset.pattern))
        else changed(state.copy(settings = settings))
    }

    fun selectChapterRule(id: String) {
        if (importing || loading) return
        val preset = state.settings.chapterRules.find { it.id == id } ?: return
        val settings = state.settings.copy(activeChapterRuleId = id, chapterRule = preset.pattern)
        if (preset.pattern == state.settings.chapterRule) changed(state.copy(settings = settings)) else applyChapterRule(settings)
    }

    fun deleteChapterRule(id: String) {
        if (importing || loading) return
        if (id == "default" || id == state.settings.activeChapterRuleId) { message = "请保留默认规则，并先切换使用的规则再删除"; return }
        changed(state.copy(settings = state.settings.copy(chapterRules = state.settings.chapterRules.filterNot { it.id == id })))
    }

    private fun applyChapterRule(settings: ReaderSettings) {
        if (bookDrafts.isNotEmpty()) { message = "请先保存或放弃未保存的正文修改，再更新目录"; return }
        val rule = settings.chapterRule
        if (cloudBusy || cloudTransfers.isNotEmpty()) { message = "请等待云端上传或还原完成后再更新目录"; return }
        if (importing) return
        viewModelScope.launch {
            runCatching { TextParser.validateRule(rule) }.onSuccess {
                importing = true
                rebuildingContents = true
                try {
                    val updated = state.books.toMutableList()
                    var annotations = state.annotations
                    var failures = 0
                    updated.indices.forEach { i ->
                        if (!updated[i].cloudOnly && updated[i].mode == LibraryMode.NOVEL && updated[i].format in setOf(BookFormat.TXT, BookFormat.MOBI)) {
                            val oldBook = updated[i]
                            runCatching {
                                stopAiSpeechConversion(oldBook.id)
                                val newBook = importer.rebuildChapters(oldBook, rule)
                                val migrated = withContext(Dispatchers.IO) {
                                    val oldText = oldBook.chapters.map { chapter -> chapter.textPath?.let { File(it).readText() }.orEmpty() }
                                    val newText = newBook.chapters.map { chapter -> chapter.textPath?.let { File(it).readText() }.orEmpty() }
                                    val chapterStarts = newText.runningFold(0) { offset, text -> offset + text.length }.dropLast(1)
                                    val images = newBook.chapters.flatMapIndexed { chapter, content ->
                                        content.inlineImages.map { chapter to it }
                                    }.groupBy { it.second.path }
                                    annotations.map { annotation ->
                                        if (annotation.bookId != oldBook.id) annotation else {
                                            val position = TextParser.relocatePosition(oldText, newText,
                                                annotation.chapterIndex, annotation.characterOffset, annotation.quote)
                                            val mappedOffset = chapterStarts[position.first] + position.second
                                            val image = annotation.imagePath?.let { images[it] }?.minByOrNull { (chapter, image) ->
                                                kotlin.math.abs(chapterStarts[chapter].toLong() + image.offset - mappedOffset)
                                            }
                                            if (image != null) annotation.copy(chapterIndex = image.first, pageIndex = 0,
                                                characterOffset = image.second.offset, endOffset = image.second.offset)
                                            else relocateTextAnnotation(annotation, oldText, newText, position)
                                        }
                                    }
                                }
                                newBook to migrated
                            }.onSuccess { (newBook, migrated) -> updated[i] = newBook; annotations = migrated }
                                .onFailure { if (it is CancellationException) throw it; failures++ }
                        }
                    }
                    changed(state.copy(books = updated, annotations = annotations, settings = state.settings.copy(
                        chapterRule = rule, chapterRules = settings.chapterRules, activeChapterRuleId = settings.activeChapterRuleId)))
                    message = if (failures == 0) "目录规则已保存，TXT / MOBI 目录已重新生成" else "规则已保存；有 $failures 本未能重新生成目录"
                } finally {
                    importing = false
                    rebuildingContents = false
                }
            }.onFailure { if (it is CancellationException) throw it; message = "规则无效：${it.message}" }
        }
    }

    private val publicationDraftStore by lazy { ReaderEditDraftStore(getApplication()) }

    /** Apply one editor change to a durable private EPUB revision; the original remains read only. */
    suspend fun previewPublicationDraft(bookId: String, draftId: String) =
        previewPublicationBatch(bookId, listOf(draftId))

    /** Apply up to 500 resource edits in one private EPUB rewrite and one preview generation. */
    suspend fun previewPublicationBatch(bookId: String, draftIds: List<String>) = viewModelScope.async {
        require(bookId !in editingBookIds && bookId !in cloudTransfers && !organizing) { "请等待当前操作完成" }
        require(draftIds.isNotEmpty() && draftIds.size <= 500 && draftIds.distinct().size == draftIds.size) {
            "一次最多应用 500 个不同资源的修改"
        }
        editingBookIds = editingBookIds + bookId
        bookSaveProgress = bookSaveProgress + (bookId to BookSaveProgress("生成本地预览", 0f))
        var candidateDirectory: File? = null
        var retained = false
        var candidateReferenced = false
        try {
            publicationPreviewJobs.remove(bookId)?.cancelAndJoin()
            stopAiSpeechConversion(bookId)
            cloudOperationMutex.withBook(bookId) {
                val persisted = state.books.firstOrNull { it.id == bookId } ?: error("图书已移除")
                require(persisted.format == BookFormat.EPUB && !persisted.cloudOnly) { "此格式暂不支持出版物编辑" }
                val previous = bookDrafts[bookId]
                require(previous == null || previous.baseBook.contentVersion == persisted.contentVersion &&
                    previous.baseBook.sourceSha256 == persisted.sourceSha256 &&
                    previous.baseBook.sourcePath == persisted.sourcePath && previous.baseBook.sourceUri == persisted.sourceUri) {
                    "正文基线已变化，预览保留待核对"
                }
                val starting = previous?.previewBook ?: persisted
                val drafts = withContext(Dispatchers.IO) {
                    val byId = publicationDraftStore.load(bookId).associateBy { it.id }
                    draftIds.map { byId[it] ?: error("编辑草稿已不存在") }
                }
                require(drafts.all { it.contentVersion == starting.contentVersion.toLong() &&
                    it.baseSha256.equals(starting.sourceSha256, ignoreCase = true) }) {
                    "正文版本已变化，草稿保留，请核对后重新编辑"
                }
                val byHref = drafts.associateBy { it.resourceHref }
                require(byHref.size == drafts.size) { "同一 EPUB 资源有多份草稿，请合并后再应用" }
                val batchBytes = drafts.sumOf { utf8ByteCount(it.expectedText) + utf8ByteCount(it.replacementText) }
                require(batchBytes <= MAX_PUBLICATION_BATCH_BYTES) { "本次正文修改超过 64 MiB 上限" }
                val changesByHref = drafts.associate { draft ->
                    val range = org.json.JSONObject(draft.anchorJson).optJSONObject("editorRange")?.let {
                        com.eyue.reader.engine.PublicationTextPatch.EditRange(it.optInt("start", -1), it.optInt("end", -1))
                    }
                    draft.resourceHref to com.eyue.reader.engine.EpubTextEditor.Change(draft.expectedText, draft.replacementText, range)
                }
                val work = kotlinx.coroutines.currentCoroutineContext()
                val (candidate, sha) = withContext(Dispatchers.IO) {
                    val source = prepareReaderSource(getApplication(), starting)
                    require(hashFileSha256(source, work).equals(starting.sourceSha256, ignoreCase = true)) {
                        "预览基线文件已变化，草稿保留"
                    }
                    val revisionRoot = File(getApplication<Application>().filesDir, "books/$bookId/revisions")
                    require(revisionRoot.isDirectory || revisionRoot.mkdirs()) { "无法创建出版物预览目录" }
                    val folder = File(revisionRoot, java.util.UUID.randomUUID().toString())
                    check(folder.mkdirs()) { "无法准备出版物预览目录" }
                    // A process death before AtomicFile saves the preview record can leave this
                    // private UUID directory orphaned; do not scan/delete revisions speculatively here.
                    candidateDirectory = folder
                    val candidate = File(folder, "source.epub")
                    com.eyue.reader.engine.EpubTextEditor.prepareMany(source, candidate, changesByHref) { work.ensureActive() }
                    candidate to hashFileSha256(candidate, work)
                }
                val prepared = drafts.associate { draft ->
                    val change = changesByHref.getValue(draft.resourceHref)
                    val changes = com.eyue.reader.engine.PublicationTextPatch.changes(change.expected, change.target, change.selection)
                    draft.resourceHref to (draft to (changes to PublicationEditMigration.fingerprint(draft.replacementText)))
                }
                val capturedReaderAnchors = drafts.mapNotNull { draft ->
                    runCatching { org.json.JSONObject(draft.anchorJson).optJSONObject("editingReadingAnchor")?.toString() }
                        .getOrNull()
                }.distinct()
                val capturedReaderAnchor = capturedReaderAnchors.singleOrNull()
                suspend fun mappedPreview(owner: BookDraft): Pair<BookDraft, Boolean> {
                    require(owner.baseBook.contentVersion == persisted.contentVersion &&
                        owner.baseBook.sourceSha256 == persisted.sourceSha256 &&
                        owner.baseBook.sourcePath == persisted.sourcePath && owner.baseBook.sourceUri == persisted.sourceUri &&
                        owner.previewBook.sourcePath == starting.sourcePath &&
                        owner.previewBook.sourceSha256 == starting.sourceSha256 &&
                        owner.previewBook.contentVersion == starting.contentVersion) {
                        "预览期间正文版本已变化，草稿保留"
                    }
                    val (updated, annotations, approximate) = withContext(Dispatchers.Default) {
                        val currentReaderAnchor = owner.previewBook.readerAnchor
                        val previousReaderAnchor = capturedReaderAnchor?.takeIf { captured ->
                            val capturedAnchor = com.eyue.reader.engine.ReaderAnchor.decode(captured)
                                as? com.eyue.reader.engine.ReaderAnchor.Publication
                            val currentAnchor = currentReaderAnchor?.let(com.eyue.reader.engine.ReaderAnchor::decode)
                                as? com.eyue.reader.engine.ReaderAnchor.Publication
                            if (capturedAnchor == null || currentAnchor == null ||
                                !capturedAnchor.originalSha256.equals(currentAnchor.originalSha256, ignoreCase = true)) false
                            else {
                                val capturedLocator = org.json.JSONObject(capturedAnchor.locator)
                                val currentLocator = org.json.JSONObject(currentAnchor.locator)
                                capturedLocator.optString("href").substringBefore('#') ==
                                    currentLocator.optString("href").substringBefore('#') &&
                                    capturedLocator.optString("cfi") == currentLocator.optString("cfi")
                            }
                        } ?: currentReaderAnchor ?: capturedReaderAnchor
                        fun migrate(raw: String?): String? {
                            val anchor = raw?.let(com.eyue.reader.engine.ReaderAnchor::decode)
                                as? com.eyue.reader.engine.ReaderAnchor.Publication ?: return raw
                            val locator = org.json.JSONObject(anchor.locator)
                            val href = locator.optString("href").substringBefore('#')
                            val target = prepared[href]
                            if (target != null && anchor.originalSha256.equals(target.first.baseSha256, ignoreCase = true)) {
                                val draft = target.first
                                val (changes, fingerprint) = target.second
                                return PublicationEditMigration.migrate(raw, href, draft.expectedText, draft.replacementText,
                                    sha, draft.baseSha256, changes, fingerprint)
                            }
                            if (anchor.originalSha256.equals(starting.sourceSha256, ignoreCase = true))
                                return com.eyue.reader.engine.ReaderAnchor.Publication(locator.toString(), sha).encode()
                            return raw
                        }
                        var activeAnchor = migrate(previousReaderAnchor)
                        var approximate = false
                        val current = previousReaderAnchor?.let(com.eyue.reader.engine.ReaderAnchor::decode)
                            as? com.eyue.reader.engine.ReaderAnchor.Publication
                        val currentHref = current?.let { org.json.JSONObject(it.locator).optString("href").substringBefore('#') }
                        val currentDraft = currentHref?.let(prepared::get)?.first
                        if (currentDraft != null && current?.originalSha256.equals(currentDraft.baseSha256, ignoreCase = true)) {
                            val (changes, fingerprint) = prepared.getValue(currentHref).second
                            val mapped = PublicationEditMigration.reading(previousReaderAnchor, currentHref,
                                currentDraft.expectedText, currentDraft.replacementText, sha, currentDraft.baseSha256,
                                changes, fingerprint)
                            activeAnchor = mapped.first
                            approximate = mapped.second
                            if (approximate) withContext(Dispatchers.IO) {
                                File(candidate.parentFile, "origin-anchor.json").writeText(previousReaderAnchor.orEmpty())
                            }
                        }
                        val updated = owner.previewBook.copy(sourcePath = candidate.absolutePath,
                            sourceUri = owner.baseBook.sourceUri, sourceLinked = false,
                            sourceSha256 = sha, sourceFileBytes = candidate.length(), renditionPath = null,
                            contentVersion = owner.previewBook.contentVersion + 1, hasTextEdits = false, readerAnchor = activeAnchor,
                            chapters = owner.previewBook.chapters.map { chapter ->
                                val changedResource = chapter.publicationHref?.substringBefore('#')?.let(byHref::get)
                                if (changedResource != null)
                                    chapter.copy(textPath = null, lazySourcePath = null,
                                        characterCount = changedResource.replacementText.length)
                                else chapter
                            })
                        Triple(updated, owner.annotations.map { it.copy(readerAnchor = migrate(it.readerAnchor)) }, approximate)
                    }
                    val dirs = (owner.directories + requireNotNull(candidateDirectory)).distinctBy { it.canonicalPath }
                    return BookDraft(owner.baseBook, updated, annotations, dirs) to approximate
                }
                fun liveOwner(): BookDraft {
                    val livePersisted = state.books.firstOrNull { it.id == bookId } ?: error("书籍已移除")
                    require(livePersisted.contentVersion == persisted.contentVersion &&
                        livePersisted.sourceSha256 == persisted.sourceSha256 &&
                        livePersisted.sourcePath == persisted.sourcePath && livePersisted.sourceUri == persisted.sourceUri) {
                        "预览期间正文版本已变化，草稿保留"
                    }
                    val draft = bookDrafts[bookId]
                    if (draft != null) return draft
                    val livePreview = starting.copy(chapterIndex = livePersisted.chapterIndex,
                        pageIndex = livePersisted.pageIndex, characterOffset = livePersisted.characterOffset,
                        progress = livePersisted.progress, lastReadAt = livePersisted.lastReadAt,
                        positionImagePath = livePersisted.positionImagePath, readerAnchor = livePersisted.readerAnchor)
                    return BookDraft(persisted, livePreview, state.annotations.filter { it.bookId == bookId }, emptyList())
                }
                var owner = liveOwner()
                var next: BookDraft
                var approximate: Boolean
                while (true) {
                    val mapped = mappedPreview(owner)
                    next = mapped.first
                    approximate = mapped.second
                    withContext(Dispatchers.IO) {
                        publicationPreviewStore.save(PublicationPreviewRecord(next.baseBook, next.previewBook,
                            next.annotations, next.directories))
                        // Register durable ownership before returning across a cancellation boundary.
                        candidateReferenced = true
                    }
                    val latestOwner = liveOwner()
                    require(latestOwner.baseBook.contentVersion == persisted.contentVersion &&
                        latestOwner.baseBook.sourceSha256 == persisted.sourceSha256 &&
                        latestOwner.previewBook.sourcePath == starting.sourcePath &&
                        latestOwner.previewBook.sourceSha256 == starting.sourceSha256 &&
                        latestOwner.previewBook.contentVersion == starting.contentVersion) {
                        "预览期间正文版本已变化，草稿保留"
                    }
                    if (latestOwner == owner) {
                        // Main-thread callbacks cannot interleave between this comparison and publish.
                        bookDrafts = bookDrafts + (bookId to next)
                        break
                    }
                    owner = latestOwner
                }
                retained = true
                val intentsCleared = runCatching {
                    withContext(Dispatchers.IO) { drafts.forEach { publicationDraftStore.delete(bookId, it.id) } }
                }.isSuccess
                message = when {
                    !intentsCleared -> "预览已生成；编辑草稿清理稍后重试"
                    approximate -> "修改已应用到本地预览；原件尚未保存，阅读位置按原章节恢复"
                    else -> "修改已应用到本地预览；原件尚未保存"
                }
            }
        } finally {
            if (!retained && !candidateReferenced) withContext(NonCancellable + Dispatchers.IO) { candidateDirectory?.deleteRecursively() }
            editingBookIds = editingBookIds - bookId
            bookSaveProgress = bookSaveProgress - bookId
        }
    }.await()

    /** Explicit Save action: write the current preview to the linked source, then commit the library. */
    suspend fun savePublicationPreview(bookId: String, sourceOverride: String? = null) = viewModelScope.async {
        require(bookId !in editingBookIds && bookId !in cloudTransfers && !organizing) { "请等待当前操作完成" }
        val initial = bookDrafts[bookId] ?: error("没有待保存的出版物预览")
        require(initial.baseBook.format == BookFormat.EPUB && !initial.previewBook.hasTextEdits) { "没有有效的出版物预览" }
        editingBookIds = editingBookIds + bookId
        bookSaveProgress = bookSaveProgress + (bookId to BookSaveProgress("准备保存出版物原件", 0f))
        var transaction: SourceRevisionTransaction? = null
        var committed = false
        var libraryCommitStarted = false
        try {
            publicationPreviewJobs.remove(bookId)?.cancelAndJoin()
            stopAiSpeechConversion(bookId)
            cloudOperationMutex.withBook(bookId) {
                val persisted = state.books.firstOrNull { it.id == bookId } ?: error("图书已移除")
                require(persisted.contentVersion == initial.baseBook.contentVersion &&
                    persisted.sourceSha256 == initial.baseBook.sourceSha256 &&
                    persisted.sourcePath == initial.baseBook.sourcePath && persisted.sourceUri == initial.baseBook.sourceUri) {
                    "原件版本已变化，预览保留待核对"
                }
                val work = kotlinx.coroutines.currentCoroutineContext()
                val (candidate, source) = withContext(Dispatchers.IO) {
                    val preview = initial.previewBook.sourcePath?.let(::File) ?: error("出版物预览文件缺失")
                    require(preview.isFile && hashFileSha256(preview, work).equals(initial.previewBook.sourceSha256, ignoreCase = true)) {
                        "出版物预览文件校验失败，预览仍保留"
                    }
                    val oldPrivate = prepareReaderSource(getApplication(), initial.baseBook)
                    require(hashFileSha256(oldPrivate, work).equals(initial.baseBook.sourceSha256, ignoreCase = true)) {
                        "原件基线已变化，预览保留待核对"
                    }
                    val source = sourceOverride ?: initial.baseBook.sourceUri
                    transaction = SourceRevisionTransaction.prepare(getApplication(), bookId, source, oldPrivate,
                        preview, initial.previewBook.sourceSha256 ?: error("预览 SHA 缺失"))
                    preview to source
                }
                withContext(NonCancellable) {
                    bookSaveProgress = bookSaveProgress + (bookId to BookSaveProgress("写回原件并保存阅读记录", .72f))
                    withContext(Dispatchers.IO) { transaction!!.commitExternal() }
                    var owner = bookDrafts[bookId] ?: error("出版物预览已放弃")
                    require(owner.previewBook.sourcePath == candidate.absolutePath &&
                        owner.previewBook.sourceSha256.equals(initial.previewBook.sourceSha256, ignoreCase = true) &&
                        owner.previewBook.contentVersion == initial.previewBook.contentVersion) {
                        "出版物预览已变化，请重新保存"
                    }
                    val committedPreview = owner.previewBook.copy(sourceUri = source ?: owner.baseBook.sourceUri,
                        sourceLinked = false, renditionPath = null, hasTextEdits = false)
                    saveJob?.cancel()
                    libraryCommitStarted = true
                    var finalBook: Book? = null
                    var finalAnnotations: List<Annotation>? = null
                    while (true) {
                        val ownerBook = owner.previewBook
                        require(ownerBook.sourcePath == candidate.absolutePath &&
                            ownerBook.sourceSha256.equals(initial.previewBook.sourceSha256, ignoreCase = true) &&
                            ownerBook.contentVersion == initial.previewBook.contentVersion) {
                            "出版物预览正文已变化，候选仍保留"
                        }
                        val merged = committedPreview.copy(chapterIndex = ownerBook.chapterIndex, pageIndex = ownerBook.pageIndex,
                            characterOffset = ownerBook.characterOffset, progress = ownerBook.progress,
                            lastReadAt = ownerBook.lastReadAt, positionImagePath = ownerBook.positionImagePath,
                            readerAnchor = ownerBook.readerAnchor)
                        val persistedBook = state.books.firstOrNull { it.id == bookId } ?: error("书籍已移除")
                        val persistedAnnotations = state.annotations.filter { it.bookId == bookId }
                        val baseDigest = publicationPreviewStore.commitDigest(persistedBook, persistedAnnotations)
                        val targetDigest = publicationPreviewStore.commitDigest(merged, owner.annotations)
                        // Keep a durable tail snapshot before each catalogue write. If the process
                        // stops after the source is committed, startup can merge this same-source tail.
                        withContext(Dispatchers.IO) {
                            publicationPreviewStore.save(PublicationPreviewRecord(owner.baseBook, ownerBook,
                                owner.annotations, owner.directories, baseDigest, targetDigest))
                        }
                        try {
                            persistPublicationLibrarySnapshot(merged, owner.annotations)
                        } catch (error: Exception) {
                            val disk = withContext(Dispatchers.IO) { runCatching {
                                repository.load().let { snapshot ->
                                    val diskBook = snapshot.books.firstOrNull { it.id == bookId }
                                    val diskAnnotations = snapshot.annotations.filter { it.bookId == bookId }
                                    diskBook to diskAnnotations
                                }
                            }.getOrNull() }
                            val diskBook = disk?.first
                            val diskAnnotations = disk?.second
                            if (diskBook != null && diskAnnotations != null && diskBook.sourcePath == candidate.absolutePath &&
                                diskBook.sourceSha256.equals(merged.sourceSha256, ignoreCase = true) &&
                                diskBook == merged && diskAnnotations == owner.annotations) {
                                // AtomicFile may have committed before a later cleanup/error surfaced.
                            } else {
                                if (disk?.first?.sourcePath != candidate.absolutePath) libraryCommitStarted = false
                                throw error
                            }
                        }
                        val latestOwner = bookDrafts[bookId] ?: error("出版物预览已放弃，已保存源版本保留")
                        require(latestOwner.previewBook.sourcePath == candidate.absolutePath &&
                            latestOwner.previewBook.sourceSha256.equals(initial.previewBook.sourceSha256, ignoreCase = true) &&
                            latestOwner.previewBook.contentVersion == initial.previewBook.contentVersion) {
                            "保存期间预览正文版本已变化，已保存源版本保留"
                        }
                        if (latestOwner == owner) {
                            finalBook = merged
                            finalAnnotations = owner.annotations
                            break
                        }
                        owner = latestOwner
                    }
                    val savedBook = requireNotNull(finalBook)
                    val savedAnnotations = requireNotNull(finalAnnotations)
                    bookDrafts = bookDrafts - bookId
                    publishPublicationState(savedBook, savedAnnotations)
                    committed = true
                    withContext(NonCancellable + Dispatchers.IO) {
                        runCatching { transaction?.finish() }.onFailure { message = "原件已保存，事务清理将在下次启动继续" }
                        val intentsCleared = runCatching { clearPublicationEditIntents(bookId) }.isSuccess
                        val previewDeleted = intentsCleared && runCatching { publicationPreviewStore.delete(bookId) }.isSuccess
                        if (previewDeleted) {
                            runCatching { removeReaderPageCaches(getApplication(), bookId) }
                                .onFailure { message = "原件已保存，阅读缓存清理稍后继续" }
                            cleanupPreviewDirectories(initial.directories, savedBook)
                        } else message = "原件已保存，预览记录仍在保护其版本文件"
                    }
                }
                message = if (state.cloudAutoBackup) "出版物原件已保存，将按同步设置上传" else "出版物原件已保存"
            }
        } finally {
            if (!committed && !libraryCommitStarted) withContext(NonCancellable + Dispatchers.IO) {
                runCatching { transaction?.rollback() }
            }
            editingBookIds = editingBookIds - bookId
            bookSaveProgress = bookSaveProgress - bookId
        }
    }.await()

    private suspend fun clearPublicationEditIntents(bookId: String) {
        publicationDraftStore.load(bookId).map { it.id }.forEach { publicationDraftStore.delete(bookId, it) }
    }

    private fun cleanupPreviewDirectories(directories: List<File>, retainedBook: Book) {
        val references = referencedBookPaths(retainedBook)
        directories.filterNot { directory -> revisionDirectoryIsReferenced(directory, references) }
            .forEach { it.deleteRecursively() }
    }

    private suspend fun hashFileSha256(file: File, work: kotlin.coroutines.CoroutineContext): String = withContext(Dispatchers.IO) {
        val digest = java.security.MessageDigest.getInstance("SHA-256")
        val buffer = ByteArray(64 * 1024)
        file.inputStream().buffered().use { input ->
            while (true) {
                work.ensureActive()
                val count = input.read(buffer)
                if (count < 0) break
                digest.update(buffer, 0, count)
            }
        }
        digest.digest().joinToString("") { "%02x".format(it) }
    }

    /** Commit the revision and its mapped records together; old position sidecars have a different owner. */
    private suspend fun commitPublicationLibrary(updated: Book, annotations: List<Annotation>) {
        saveMutex.withLock {
            val snapshot = state.copy(books = state.books.map { if (it.id == updated.id) updated else it },
                annotations = state.annotations.filterNot { it.bookId == updated.id } + annotations)
            withContext(Dispatchers.IO) { repository.save(snapshot, setOf(updated.id)) }
            publishPublicationState(updated, annotations)
        }
    }

    /** Persist an in-flight publication commit without scheduling cloud work until its reader tail is stable. */
    private suspend fun persistPublicationLibrarySnapshot(updated: Book, annotations: List<Annotation>) {
        saveMutex.withLock {
            val snapshot = state.copy(books = state.books.map { if (it.id == updated.id) updated else it },
                annotations = state.annotations.filterNot { it.bookId == updated.id } + annotations)
            withContext(Dispatchers.IO) { repository.save(snapshot, setOf(updated.id)) }
            state = snapshot
            structuralRevision++
            pendingPositions.remove(updated.id)
            pendingPositionOverrides.remove(updated.id)
        }
    }

    private fun publishPublicationState(updated: Book, annotations: List<Annotation>) {
        state = state.copy(books = state.books.map { if (it.id == updated.id) updated else it },
            annotations = state.annotations.filterNot { it.bookId == updated.id } + annotations)
        structuralRevision++
        pendingPositions.remove(updated.id)
        pendingPositionOverrides.remove(updated.id)
        scheduleSave()
        runCatching { CloudBackupAutomation.contentChanged(getApplication(), state, cloudConfigured) }
            .onFailure { message = "本地已保存，同步任务尚未启动，请稍后重试" }
    }

    suspend fun reloadExternalPublication(bookId: String, expectedVersion: Int, expectedExternalSha: String, allowApproximate: Boolean,
        canApply: suspend () -> Boolean) =
        viewModelScope.async {
            require(bookId !in editingBookIds && bookId !in cloudTransfers && !hasBookDraft(bookId) && !organizing) { "请先完成当前编辑或同步" }
            editingBookIds = editingBookIds + bookId
            var candidate: File? = null
            var committed = false
            try {
                cloudOperationMutex.withBook(bookId) {
                    val original = state.books.first { it.id == bookId }
                    require(original.contentVersion == expectedVersion) { "阅读版本已变化，请重新检查原件" }
                    require(withContext(Dispatchers.IO) { publicationDraftStore.load(bookId).isEmpty() }) { "有未保存的正文草稿，请先保存或丢弃" }
                    val annotations = state.annotations.filter { it.bookId == bookId }
                    val prepared = ExternalPublicationReload.prepare(getApplication(), original, expectedExternalSha, allowApproximate,
                        annotations.mapNotNull { it.readerAnchor })
                    candidate = File(requireNotNull(prepared.updatedBook.sourcePath)).parentFile
                    require(state.books.first { it.id == bookId }.contentVersion == expectedVersion) { "准备期间正文版本已变化" }
                    require(canApply()) { "正在操作阅读页面，新版本尚未应用，请稍后重试" }
                    withContext(NonCancellable) {
                        val migratedAnnotations = annotations.map { it.copy(readerAnchor = prepared.migrateAnnotationAnchor(it.readerAnchor)) }
                        try { commitPublicationLibrary(prepared.updatedBook, migratedAnnotations) }
                        catch (error: Exception) {
                            val onDisk = withContext(Dispatchers.IO) { runCatching { repository.load().books.first { it.id == bookId }.sourcePath == prepared.updatedBook.sourcePath }.getOrNull() }
                            // An unknown disk state keeps the candidate for the next open, never deletes a possible committed source.
                            if (onDisk != false) committed = true
                            if (onDisk == true) publishPublicationState(prepared.updatedBook, migratedAnnotations)
                            else throw error
                        }
                        committed = true
                    }
                    message = if (prepared.approximatePosition) "原件已重载，按原章节进度恢复；旧精确位置已保留" else "原件已重载"
                }
            } finally {
                if (!committed) withContext(NonCancellable + Dispatchers.IO) { candidate?.deleteRecursively() }
                editingBookIds = editingBookIds - bookId
            }
        }.await()

    private data class PendingSourceSave(val bookId: String, val onSaved: () -> Unit)
    private var pendingSourceSave: PendingSourceSave? = null
    var pendingSourceWriteUri by mutableStateOf<String?>(null)
        private set

    fun cancelSourceWrite() { pendingSourceWriteUri = null; pendingSourceSave = null }

    fun resumeSourceWrite(uri: Uri) {
        val pending = pendingSourceSave ?: return
        val draft = bookDrafts[pending.bookId] ?: return cancelSourceWrite()
        cancelSourceWrite()
        if (pending.bookId in editingBookIds || pending.bookId in cloudTransfers) {
            message = "请等待这本书的当前操作完成后再保存"; return
        }
        editingBookIds = editingBookIds + pending.bookId
        viewModelScope.launch {
            try {
                withContext(Dispatchers.IO) {
                    require(EbookSourceWriteback.sameDocument(getApplication(), EbookSourceWriteback.source(draft.baseBook), uri.toString())) {
                        "请选择刚才编辑的同一本原文件，修改尚未保存"
                    }
                    EbookSourceWriteback.requireWritable(getApplication(), uri.toString())
                }
                editingBookIds = editingBookIds - pending.bookId
                saveBookDraft(pending.bookId, pending.onSaved, uri.toString())
            } catch (error: Exception) {
                editingBookIds = editingBookIds - pending.bookId
                if (error is CancellationException) throw error
                message = error.message ?: "无法获得原文件写入权限，修改尚未保存"
            }
        }
    }

    suspend fun editTxt(chapter: Int, start: Int, end: Int, expected: String, replacement: String): Int? {
        val before = activeReaderBook ?: return null
        val edit = editBookText(chapter, start, end, replacement, expectedText = expected) ?: return null
        edit.join()
        return activeReaderBook?.takeIf { it.id == before.id && it.contentVersion > before.contentVersion }?.contentVersion
    }

    internal fun replaceBookMatch(chapter: Int, start: Int, expectedText: String, replacement: String,
        changes: List<TextReplacement> = emptyList()) {
        if (expectedText.isEmpty()) return
        editBookText(chapter, start, start + expectedText.length, replacement, expectedText = expectedText,
            requestedChanges = changes.toList())
    }

    fun replaceAllBookMatches(query: String, replacement: String) {
        if (query.trim().isEmpty()) return
        editBookText(0, 0, 0, replacement, findAll = query.trim())
    }

    private fun editBookText(chapter: Int, start: Int, end: Int, replacement: String,
        expectedText: String? = null, findAll: String? = null, requestedChanges: List<TextReplacement> = emptyList()): Job? {
        val book = activeReaderBook?.takeIf { it.mode == LibraryMode.NOVEL &&
            it.format in setOf(BookFormat.TXT, BookFormat.EPUB, BookFormat.MOBI) && !it.cloudOnly } ?: return null
        if (organizing || cloudBusy || book.id in editingBookIds || book.id in cloudTransfers) {
            message = "请等待当前整理或本书云端操作完成后再编辑"; return null
        }
        val hasExistingDraft = book.id in bookDrafts
        val chapterRule = state.settings.chapterRule
        editingBookIds = editingBookIds + book.id
        return viewModelScope.launch {
            var directory: File? = null
            var retained = false
            var replacementCount = 0
            try {
                stopAiSpeechConversion(book.id)
                nativeEditPreviewJobs.remove(book.id)?.cancelAndJoin()
                cloudOperationMutex.withBook(book.id) {
                    val (updated, relocate) = withContext<Pair<Book, (Annotation) -> Annotation>>(Dispatchers.IO) {
                        val folder = File(getApplication<Application>().filesDir, "books/${book.id}/edit-${java.util.UUID.randomUUID()}")
                        check(folder.mkdirs()) { "无法准备修改后的正文" }
                        directory = folder
                        fun changesFor(original: String): List<TextReplacement> {
                            if (requestedChanges.isEmpty()) return listOf(TextReplacement(start, end, replacement))
                            // Search owns the whole expected excerpt, but only changed spans own
                            // position/style relocation. Validate both contracts under the book lock.
                            require(expectedText != null && start >= 0 && end <= original.length &&
                                requestedChanges.all { it.start >= start && it.end <= end }) {
                                "搜索修改范围已失效，请重新搜索"
                            }
                            val excerpt = TextReplacementPlan(original.substring(start, end), requestedChanges.map {
                                it.copy(start = it.start - start, end = it.end - start)
                            })
                            require(excerpt.text == replacement.replace("\r\n", "\n").replace('\r', '\n')) {
                                "搜索修改内容与匹配范围不一致，请重新搜索"
                            }
                            return requestedChanges
                        }
                        if (book.format == BookFormat.TXT) {
                            val texts = book.chapters.map { File(requireNotNull(it.textPath)).readText() }
                            if (expectedText != null) require(texts.getOrNull(chapter)?.let {
                                start >= 0 && end <= it.length && it.substring(start, end) == expectedText
                            } == true) { "搜索结果已变化，请重新搜索后替换" }
                            val changesByChapter = if (findAll == null) mapOf(chapter to changesFor(
                                texts.getOrNull(chapter) ?: error("编辑位置无效，请重新打开文本"))) else {
                                val replacements = texts.mapIndexed { index, text ->
                                    index to literalTextReplacements(text, findAll, replacement)
                                }.filter { it.second.isNotEmpty() }.toMap()
                                replacementCount = replacements.values.sumOf { it.size }
                                require(replacementCount > 0) { "没有找到可替换的文字，请重新搜索" }
                                replacements
                            }
                            val edit = TxtEdit(texts, changesByChapter, chapterRule)
                            val sourceBytes = if (hasExistingDraft) {
                                val previewSource = File(requireNotNull(book.sourcePath) { "TXT 预览源文件缺失，无法继续编辑" })
                                require(previewSource.isFile) { "TXT 预览源文件已丢失，无法继续编辑" }
                                previewSource.readBytes()
                            } else {
                                val source = book.sourcePath ?: book.sourceUri
                                if (source != null) openDocumentStream(getApplication(), source).use { it.readBytes() }
                                else texts.joinToString("\n\n").toByteArray(Charsets.UTF_8)
                            }
                            val sourceEdit = TxtSourceEdit.apply(sourceBytes, texts, changesByChapter, chapterRule)
                            require(edit.chapters.map { it.title to it.text } == sourceEdit.chapters.map { it.title to it.text }) {
                                "TXT 原文目录与预览章节不一致，请重新打开文本后编辑"
                            }
                            val source = File(folder, "source.txt").apply { writeBytes(sourceEdit.sourceBytes) }
                            val chapters = sourceEdit.chapters.mapIndexed { index, parsed ->
                                Chapter(title = parsed.title, textPath = File(folder, "chapter-$index.txt").apply { writeText(parsed.text) }.absolutePath,
                                    inlineImages = parsed.inlineImages, sourceStyles = parsed.sourceStyles,
                                    characterCount = parsed.text.length, tocParentTitle = parsed.tocParentTitle,
                                    sourceFootnotes = parsed.sourceFootnotes, sourceCssStyles = parsed.sourceCssStyles)
                            }
                            val position = edit.position(book.chapterIndex, book.characterOffset)
                            val progress = (edit.chapters.take(position.first).sumOf { it.text.length }.toFloat() + position.second) /
                                edit.chapters.sumOf { it.text.length }.coerceAtLeast(1)
                            book.copy(chapters = chapters, chapterIndex = position.first, characterOffset = position.second, pageIndex = 0,
                                progress = progress.coerceIn(0f, 1f), sourcePath = source.absolutePath,
                                contentVersion = book.contentVersion + 1, hasTextEdits = true,
                                readerAnchor = edit.anchor(book.readerAnchor)) to edit::annotation
                        } else if (findAll != null) {
                            prepareEbookReplacement(book, folder, findAll, replacement).also { replacementCount = it.count }
                                .let { it.book to it.annotation }
                        } else {
                            require(chapter in book.chapters.indices) { "编辑位置无效，请重新打开文本" }
                            val prepared = loadChapterContent(getApplication(), book, chapter)
                            if (expectedText != null) require(start >= 0 && end <= prepared.text.length &&
                                prepared.text.substring(start, end) == expectedText) { "搜索结果已变化，请重新搜索后替换" }
                            val edit = EbookTextEdit(chapter, prepared.text, changesFor(prepared.text))
                            val textFile = File(folder, "chapter-$chapter.txt").apply { writeText(edit.text) }
                            val updatedChapter = edit.chapter(prepared.chapter, textFile.absolutePath)
                            val lengths = book.chapters.map { content -> content.characterCount.takeIf { it >= 0 }
                                ?: File(requireNotNull(content.textPath)).readText().length }
                            edit.book(book, updatedChapter, lengths) to edit::annotation
                        }
                    }
                    val previous = bookDrafts[book.id]
                    val annotations = previous?.annotations ?: state.annotations.filter { it.bookId == book.id }
                    val nextDraft = BookDraft(previous?.baseBook ?: book, updated,
                        annotations.map(relocate), previous?.directories.orEmpty() + requireNotNull(directory))
                    nativeEditPreviewJobs.remove(book.id)?.cancelAndJoin()
                    if (nextDraft.baseBook.format == BookFormat.TXT) {
                        withContext(Dispatchers.IO) { nativeEditPreviewStore.save(previewRecord(nextDraft)) }
                    }
                    bookDrafts = bookDrafts + (book.id to nextDraft)
                    retained = true
                    if (findAll != null) message = "已预览替换 $replacementCount 处文字，请点击右上角保存"
                }
            } catch (error: CancellationException) { throw error }
              catch (error: Exception) { message = error.message ?: "正文预览修改失败" }
            finally {
                try {
                    if (!retained) withContext(NonCancellable + Dispatchers.IO) { directory?.deleteRecursively() }
                } finally {
                    editingBookIds = editingBookIds - book.id
                    if (!retained) scheduleNativeEditPreviewSave(book.id)
                }
            }
        }
    }

    fun discardBookDraft(bookId: String) {
        if (bookId in editingBookIds) return
        val draft = bookDrafts[bookId]
        bookDrafts = bookDrafts - bookId
        if (pendingSourceSave?.bookId == bookId) cancelSourceWrite()
        val nativePending = nativeEditPreviewJobs.remove(bookId)
        val publicationPending = publicationPreviewJobs.remove(bookId)
        val pending = nativePending ?: publicationPending
        pending?.cancel()
        viewModelScope.launch(Dispatchers.IO) {
            try {
                nativePending?.join()
                publicationPending?.join()
                if (draft?.baseBook?.format == BookFormat.TXT) nativeEditPreviewStore.delete(bookId)
                if (draft != null && draft.baseBook.format == BookFormat.EPUB && !draft.previewBook.hasTextEdits) {
                    publicationPreviewStore.delete(bookId)
                    clearPublicationEditIntents(bookId)
                }
                draft?.directories?.forEach { it.deleteRecursively() }
            } catch (error: Exception) {
                withContext(Dispatchers.Main) { message = error.message ?: "预览已关闭，缓存清理未完成" }
            }
        }
    }

    fun saveBookDraft(bookId: String, onSaved: () -> Unit = {}) = saveBookDraft(bookId, onSaved, null)

    private fun saveBookDraft(bookId: String, onSaved: () -> Unit, sourceOverride: String?) {
        val draft = bookDrafts[bookId] ?: return onSaved()
        if (organizing || cloudBusy || bookId in editingBookIds || bookId in cloudTransfers) {
            message = "请等待当前整理或本书操作完成后再保存"; return
        }
        if (draft.baseBook.format == BookFormat.TXT) {
            saveNativeTxtDraft(bookId, onSaved, sourceOverride)
            return
        }
        if (draft.baseBook.format == BookFormat.EPUB && !draft.previewBook.hasTextEdits) {
            viewModelScope.launch {
                try {
                    publicationPreviewJobs.remove(bookId)?.cancelAndJoin()
                    savePublicationPreview(bookId, sourceOverride)
                    onSaved()
                } catch (error: CancellationException) {
                    throw error
                } catch (error: SourceWritePermissionRequiredException) {
                    pendingSourceSave = PendingSourceSave(bookId, onSaved)
                    pendingSourceWriteUri = error.source
                    message = error.message
                } catch (error: Exception) {
                    message = error.message ?: "出版物原件保存失败，预览修改仍保留"
                }
            }
            return
        }
        editingBookIds = editingBookIds + bookId
        bookSaveProgress = bookSaveProgress + (bookId to BookSaveProgress("准备保存", 0f))
        viewModelScope.launch {
            var transaction: EbookSourceWriteback? = null
            var transactionDirectory: File? = null
            var saved = false
            val progress: (String, Float) -> Unit = { stage, fraction ->
                viewModelScope.launch {
                    if (bookId in bookSaveProgress) {
                        val previous = bookSaveProgress.getValue(bookId).fraction ?: 0f
                        bookSaveProgress = bookSaveProgress + (bookId to BookSaveProgress(stage, maxOf(previous, fraction.coerceIn(0f, 1f))))
                    }
                }
            }
            try {
                nativeEditPreviewJobs.remove(bookId)?.cancelAndJoin()
                stopAiSpeechConversion(bookId)
                cloudOperationMutex.withBook(bookId) {
                    try {
                        val original = state.books.find { it.id == bookId } ?: error("书籍已移除，无法保存")
                        require(original.contentVersion == draft.baseBook.contentVersion) { "书籍正文已变化，请放弃预览后重新编辑" }
                        val sourceBook = if (sourceOverride == null) draft.baseBook else draft.baseBook.copy(
                            sourceUri = sourceOverride, sourcePath = draft.baseBook.sourcePath, sourceLinked = true)
                        withContext(Dispatchers.IO) {
                            val editWork = kotlinx.coroutines.currentCoroutineContext()
                            val directory = File(getApplication<Application>().filesDir, "books/$bookId/save-${java.util.UUID.randomUUID()}")
                            check(directory.mkdirs()) { "无法准备原文件保存" }
                            transactionDirectory = directory
                            // Seeded examples have no external source; their generated TXT becomes the private source.
                            if (sourceBook.sourceUri != null || sourceBook.sourcePath != null) {
                                transaction = EbookSourceWriteback.prepare(getApplication(), sourceBook, draft.previewBook, directory,
                                    onProgress = { stage, fraction -> progress(stage, fraction * 0.85f) }) { editWork.ensureActive() }
                                withContext(NonCancellable) {
                                    transaction!!.commit { stage, fraction -> progress(stage, 0.85f + fraction * 0.1f) }
                                }
                            } else require(sourceBook.format == BookFormat.TXT) { "原文件不存在，请重新选择" }
                        }
                        val latest = bookDrafts.getValue(bookId)
                        val preview = latest.previewBook
                        val committedSourcePath = sourceBook.sourcePath ?: preview.sourcePath
                        val committedSourceSha = withContext(Dispatchers.IO) {
                            val sourceFile = File(requireNotNull(committedSourcePath) { "修改后的 TXT 私有原件不存在" })
                            val sha = EbookSourceWriteback.sha256(sourceFile)
                            transaction?.let { require(sha == it.sourceSha256) { "已保存原件与内部副本校验不一致" } }
                            sha
                        }
                        val committed = original.copy(chapters = preview.chapters, chapterIndex = preview.chapterIndex,
                            pageIndex = preview.pageIndex, characterOffset = preview.characterOffset, progress = preview.progress,
                            lastReadAt = preview.lastReadAt, positionImagePath = preview.positionImagePath,
                            contentVersion = preview.contentVersion, hasTextEdits = true,
                            sourcePath = committedSourcePath, sourceSha256 = committedSourceSha,
                            sourceFileBytes = File(requireNotNull(committedSourcePath)).length(),
                            sourceUri = sourceBook.sourceUri, sourceLinked = sourceBook.sourceLinked)
                        val updated = withContext(Dispatchers.IO) { hydrateBookSourceIdentity(getApplication(), committed) }
                        progress("保存阅读记录", 0.97f)
                        saveJob?.cancel()
                        val previous = state
                        state = state.copy(books = state.books.map { if (it.id == bookId) updated else it },
                            annotations = state.annotations.filterNot { it.bookId == bookId } + latest.annotations)
                        try { withContext(NonCancellable) { persistNow() } } catch (error: Exception) {
                            state = state.copy(books = state.books.map { if (it.id == bookId) original else it },
                                annotations = state.annotations.filterNot { it.bookId == bookId } + previous.annotations.filter { it.bookId == bookId })
                            throw error
                        }
                        saved = true
                        val completedDraft = bookDrafts.getValue(bookId)
                        bookDrafts = bookDrafts - bookId
                        if (completedDraft != latest) {
                            val position = completedDraft.previewBook
                            changed(state.copy(books = state.books.map { current -> if (current.id == bookId)
                                current.copy(chapterIndex = position.chapterIndex, pageIndex = position.pageIndex,
                                    characterOffset = position.characterOffset, progress = position.progress,
                                    lastReadAt = position.lastReadAt, positionImagePath = position.positionImagePath) else current },
                                annotations = state.annotations.filterNot { it.bookId == bookId } + completedDraft.annotations))
                        }
                        if (pendingSourceSave?.bookId == bookId) cancelSourceWrite()
                        progress("保存完成", 1f)
                        withContext(NonCancellable + Dispatchers.IO) {
                            runCatching { transaction?.finish() }
                                .onFailure { message = "原件已保存，临时备份清理未完成" }
                            runCatching { nativeEditPreviewStore.delete(bookId) }
                                .onFailure { message = "原件已保存，预览记录将在下次启动清理" }
                            removeReaderPageCaches(getApplication(), bookId)
                            cleanupPreviewDirectories(latest.directories, updated)
                        }
                    } finally {
                        withContext(NonCancellable + Dispatchers.IO) {
                            if (!saved) try { transaction?.rollback() }
                                catch (error: Exception) { message = error.message ?: "原文件恢复失败" }
                            if (transaction?.recoveryRequired != true) transactionDirectory?.deleteRecursively()
                        }
                    }
                }
            } catch (error: CancellationException) { throw error }
              catch (error: SourceWritePermissionRequiredException) {
                  pendingSourceSave = PendingSourceSave(bookId, onSaved)
                  pendingSourceWriteUri = error.source
                  message = error.message
              }
              catch (error: Exception) { message = error.message ?: "正文保存失败，预览修改仍保留" }
            finally {
                bookSaveProgress = bookSaveProgress - bookId
                editingBookIds = editingBookIds - bookId
                if (!saved) scheduleNativeEditPreviewSave(bookId)
            }
            if (saved) onSaved()
        }
    }
    /** Persist TXT edits as a new private revision and let the source journal recover a process crash. */
    private fun saveNativeTxtDraft(bookId: String, onSaved: () -> Unit, sourceOverride: String?) {
        val initial = bookDrafts[bookId] ?: return onSaved()
        if (organizing || cloudBusy || bookId in editingBookIds || bookId in cloudTransfers) {
            message = "请等待当前整理或本书云端操作完成后再保存"; return
        }
        editingBookIds = editingBookIds + bookId
        bookSaveProgress = bookSaveProgress + (bookId to BookSaveProgress("准备保存 TXT 原件", 0f))
        viewModelScope.launch {
            var transaction: SourceRevisionTransaction? = null
            var candidateDirectory: File? = null
            var saved = false
            var libraryCommitStarted = false
            val report: (String, Float) -> Unit = { stage, fraction ->
                viewModelScope.launch {
                    if (bookId in bookSaveProgress) {
                        val previous = bookSaveProgress.getValue(bookId).fraction ?: 0f
                        bookSaveProgress = bookSaveProgress + (bookId to
                            BookSaveProgress(stage, maxOf(previous, fraction.coerceIn(0f, 1f))))
                    }
                }
            }
            try {
                nativeEditPreviewJobs.remove(bookId)?.cancelAndJoin()
                stopAiSpeechConversion(bookId)
                cloudOperationMutex.withBook(bookId) {
                    val original = state.books.firstOrNull { it.id == bookId } ?: error("书籍已移除，无法保存")
                    require(original.format == BookFormat.TXT && !original.cloudOnly &&
                        original.contentVersion == initial.baseBook.contentVersion &&
                        original.sourceSha256 == initial.baseBook.sourceSha256) {
                        "书籍正文已变化，请放弃预览后重新编辑"
                    }
                    val work = kotlinx.coroutines.currentCoroutineContext()
                    val externalSource = sourceOverride ?: initial.baseBook.sourceUri
                    val (candidate, sha) = withContext(Dispatchers.IO) {
                        val root = File(getApplication<Application>().filesDir, "books/$bookId").canonicalFile
                        require(root.isDirectory) { "TXT 私有目录不存在，无法保存" }
                        val oldPrivate = initial.baseBook.sourcePath?.let { path ->
                            val file = File(path).canonicalFile
                            require(file.isFile && isChildPath(root, file) &&
                                !isChildPath(File(root, "source-transactions"), file)) {
                                "原私有 TXT 不在书籍目录内，无法安全保存"
                            }
                            file
                        }
                        require(externalSource == null || oldPrivate != null) {
                            "缺少 TXT 原件私有基线，无法安全更新外部原件"
                        }
                        if (oldPrivate != null && initial.baseBook.sourceSha256 != null)
                            require(EbookSourceWriteback.sha256(oldPrivate).equals(initial.baseBook.sourceSha256, ignoreCase = true)) { "TXT 私有基线已变化，草稿保留" }
                        val revisionRoot = File(root, "revisions").canonicalFile
                        require(revisionRoot.parentFile == root)
                        val directory = File(revisionRoot, java.util.UUID.randomUUID().toString()).canonicalFile
                        require(directory.parentFile == revisionRoot && directory.mkdirs()) { "无法准备 TXT 新版本" }
                        candidateDirectory = directory
                        val candidate = File(directory, "source.txt")
                        val previewPath = requireNotNull(bookDrafts[bookId]?.previewBook?.sourcePath) {
                            "TXT 预览原件不存在，无法保存"
                        }
                        val preview = File(previewPath)
                        require(preview.isFile) { "TXT 预览原件不存在，无法保存" }
                        val digest = java.security.MessageDigest.getInstance("SHA-256")
                        val buffer = ByteArray(64 * 1024)
                        preview.inputStream().use { input -> candidate.outputStream().use { output ->
                            while (true) {
                                work.ensureActive()
                                val count = input.read(buffer)
                                if (count < 0) break
                                output.write(buffer, 0, count)
                                digest.update(buffer, 0, count)
                            }
                            output.flush()
                        } }
                        val copiedSha = digest.digest().joinToString("") { "%02x".format(it) }
                        val candidateSha = EbookSourceWriteback.sha256(candidate)
                        require(copiedSha == candidateSha) { "TXT 新版本复制校验失败" }
                        work.ensureActive()
                        if (oldPrivate != null) {
                            transaction = SourceRevisionTransaction.prepare(getApplication(), bookId, externalSource,
                                oldPrivate, candidate, candidateSha)
                        }
                        candidate to candidateSha
                    }
                    val current = state.books.firstOrNull { it.id == bookId } ?: error("书籍已移除，无法保存")
                    require(current.contentVersion == initial.baseBook.contentVersion &&
                        current.sourceSha256 == initial.baseBook.sourceSha256) { "保存期间 TXT 版本已变化" }
                    withContext(NonCancellable) {
                        bookSaveProgress = bookSaveProgress + (bookId to BookSaveProgress("更新 TXT 原件", .75f))
                        transaction?.let { withContext(Dispatchers.IO) { it.commitExternal() } }
                        val latest = bookDrafts[bookId] ?: error("TXT 预览已放弃，无法保存")
                        val updated = latest.previewBook.copy(sourcePath = candidate.absolutePath,
                            sourceUri = externalSource ?: latest.baseBook.sourceUri, sourceLinked = false,
                            sourceSha256 = sha, sourceFileBytes = candidate.length(), renditionPath = null,
                            hasTextEdits = true)
                        saveJob?.cancel()
                        libraryCommitStarted = true
                        try {
                            commitPublicationLibrary(updated, latest.annotations)
                        } catch (error: Exception) {
                            val diskCommitted = withContext(Dispatchers.IO) {
                                runCatching {
                                    repository.load().books.firstOrNull { it.id == bookId }?.let { diskBook ->
                                        diskBook.sourcePath == candidate.absolutePath &&
                                            diskBook.sourceSha256.equals(sha, ignoreCase = true)
                                    }
                                }.getOrNull()
                            }
                            if (diskCommitted == false) libraryCommitStarted = false
                            if (diskCommitted != true) throw error
                            publishPublicationState(updated, latest.annotations)
                        }
                        saved = true
                        val completed = bookDrafts[bookId]
                        bookDrafts = bookDrafts - bookId
                        if (completed != null && completed != latest) {
                            val position = completed.previewBook
                            changed(state.copy(books = state.books.map { currentBook -> if (currentBook.id == bookId)
                                currentBook.copy(chapterIndex = position.chapterIndex, pageIndex = position.pageIndex,
                                    characterOffset = position.characterOffset, progress = position.progress,
                                    lastReadAt = position.lastReadAt, positionImagePath = position.positionImagePath) else currentBook },
                                annotations = state.annotations.filterNot { it.bookId == bookId } + completed.annotations))
                        }
                        if (pendingSourceSave?.bookId == bookId) cancelSourceWrite()
                        withContext(NonCancellable + Dispatchers.IO) {
                            runCatching { transaction?.finish() }
                                .onFailure { message = "TXT 已保存，源事务清理将在下次启动继续" }
                            runCatching { nativeEditPreviewStore.delete(bookId) }
                                .onFailure { message = "TXT 已保存，预览记录将在下次启动清理" }
                            removeReaderPageCaches(getApplication(), bookId)
                            cleanupPreviewDirectories(completed?.directories.orEmpty(), state.books.firstOrNull { it.id == bookId } ?: updated)
                        }
                    }
                }
                message = if (state.cloudAutoBackup) "TXT 原件已保存，将按同步设置上传" else "TXT 原件已保存"
            } catch (error: CancellationException) { throw error }
              catch (error: SourceWritePermissionRequiredException) {
                  pendingSourceSave = PendingSourceSave(bookId, onSaved)
                  pendingSourceWriteUri = error.source
                  message = error.message
              }
              catch (error: Exception) { message = error.message ?: "TXT 原件保存失败，预览修改仍保留" }
            finally {
                try {
                    if (!saved && !libraryCommitStarted) withContext(NonCancellable + Dispatchers.IO) {
                        var rollbackFailed = false
                        try { transaction?.rollback() }
                        catch (error: Exception) {
                            rollbackFailed = true
                            message = error.message ?: "TXT 外部原件恢复失败"
                        }
                        if (!rollbackFailed) candidateDirectory?.deleteRecursively()
                    }
                } finally {
                    bookSaveProgress = bookSaveProgress - bookId
                    editingBookIds = editingBookIds - bookId
                    if (!saved) scheduleNativeEditPreviewSave(bookId)
                }
            }
            if (saved) onSaved()
        }
    }

    private fun isChildPath(parent: File, child: File): Boolean {
        val prefix = parent.canonicalPath.trimEnd(File.separatorChar) + File.separator
        return child.canonicalPath.startsWith(prefix)
    }

    private data class PreparedBookReplacement(val book: Book, val count: Int, val annotation: (Annotation) -> Annotation)

    private suspend fun prepareEbookReplacement(book: Book, folder: File, query: String, replacement: String): PreparedBookReplacement {
        val edits = mutableMapOf<Int, EbookTextEdit>()
        var count = 0
        val lengths = mutableListOf<Int>()
        val chapters = book.chapters.mapIndexed { index, chapter ->
            kotlinx.coroutines.currentCoroutineContext().ensureActive()
            val text = File(requireNotNull(chapter.textPath)).readText()
            val replacements = literalTextReplacements(text, query, replacement)
            if (replacements.isEmpty()) { lengths += text.length; chapter }
            else {
                val prepared = loadChapterContent(getApplication(), book, index)
                val edit = EbookTextEdit(index, prepared.text, replacements)
                edits[index] = edit
                count += replacements.size
                lengths += edit.text.length
                val file = File(folder, "chapter-$index.txt").apply { writeText(edit.text) }
                edit.chapter(prepared.chapter, file.absolutePath)
            }
        }
        require(count > 0) { "没有找到可替换的文字，请重新搜索" }
        val position = edits[book.chapterIndex]?.position(book.chapterIndex, book.characterOffset)
            ?: (book.chapterIndex to book.characterOffset)
        val progress = (lengths.take(position.first).sum().toFloat() + position.second) / lengths.sum().coerceAtLeast(1)
        return PreparedBookReplacement(book.copy(chapters = chapters, chapterIndex = position.first,
            characterOffset = position.second, pageIndex = 0, progress = progress.coerceIn(0f, 1f),
            contentVersion = book.contentVersion + 1, hasTextEdits = true), count) { annotation ->
            edits[annotation.chapterIndex]?.annotation(annotation) ?: annotation
        }
    }
}

private const val MAX_PUBLICATION_BATCH_BYTES = 64L * 1024 * 1024

/**
 * 本地移除的撤销窗口。比 snackbar 的 SnackbarDuration.Long（约 10 秒，开启无障碍超时会更长）
 * 留出余量，保证「撤销」按钮在可见期间的每一次点击都还在窗口内；窗口关闭后提交真正的文件删除。
 */
private const val RemovalUndoWindowMs = 15_000L

/** Count strict UTF-8 payload bytes without allocating a copy of large edit drafts. */
private fun utf8ByteCount(value: String): Long {
    var bytes = 0L
    var index = 0
    while (index < value.length) {
        val char = value[index]
        when {
            char.isHighSurrogate() -> {
                require(value.getOrNull(index + 1)?.isLowSurrogate() == true) { "修改文本包含无效 Unicode 字符" }
                bytes += 4
                index++
            }
            char.isLowSurrogate() -> error("修改文本包含无效 Unicode 字符")
            char.code <= 0x7f -> bytes++
            char.code <= 0x7ff -> bytes += 2
            else -> bytes += 3
        }
        index++
    }
    return bytes
}
