package com.eyue.reader.ui

import android.app.Application
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.compose.ui.unit.dp
import com.eyue.reader.data.*
import com.eyue.reader.data.Annotation
import com.eyue.reader.engine.*
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.collectLatest
import org.json.JSONObject
import java.io.File

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun EngineReaderScreen(book: Book, settings: ReaderSettings, annotations: List<Annotation>,
    onClose: () -> Unit, onAnchor: (String) -> Unit, onSettings: (ReaderSettings) -> Unit,
    onAddAnnotation: (Annotation) -> Unit, onDeleteAnnotation: (String) -> Unit,
    onImportFont: () -> Unit, onImportBackground: () -> Unit, onSpeechSettings: () -> Unit,
    volumeEvents: Flow<Int>) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val colors = MaterialTheme.colorScheme
    val style = ReaderStyle(fontSize = settings.fontSize.toDouble(), lineHeight = settings.lineHeight.toDouble(),
        horizontalMargin = (settings.marginLeft + settings.marginRight) / 48.0,
        fontFamily = settings.fontName, scroll = settings.readingMode == ReadingMode.SCROLL,
        dark = settings.nightMode, backgroundColor = colors.background.toArgb(), textColor = colors.onBackground.toArgb(),
        letterSpacing = settings.letterSpacing.toDouble() / settings.fontSize.coerceAtLeast(1f),
        paragraphSpacing = settings.paragraphSpacing.toDouble() / settings.fontSize.coerceAtLeast(1f),
        overridePublisherStyle = !settings.useSourceCss)
    var panel by remember(book.id) { mutableStateOf<String?>(null) }
    val latestOnAnchor by rememberUpdatedState(onAnchor)
    val snack = remember { SnackbarHostState() }
    fun report(error: Throwable) { if (error !is CancellationException) scope.launch { snack.showSnackbar(error.message ?: "操作失败，数据已保留") } }
    fun operation(block: suspend () -> Unit) { scope.launch { try { block() } catch (error: Exception) { report(error) } } }
    val source = book.renditionPath ?: book.sourcePath ?: book.sourceUri.orEmpty()
    var password by remember(book.id) { mutableStateOf<String?>(null) }
    var passwordDraft by remember(book.id) { mutableStateOf("") }
    var passwordNeeded by remember(book.id) { mutableStateOf(false) }
    var openRevision by remember(book.id) { mutableIntStateOf(0) }
    val fontCatalogueKey = settings.fonts.map { it.name to it.path } + settings.appearanceProfiles.map { it.appearance.fontName to it.appearance.fontPath }
    val identity = "${book.id}:${book.contentVersion}:$source:${fontCatalogueKey.hashCode()}:$openRevision"
    var sessionRef by remember(identity) { mutableStateOf<ReaderSession?>(null) }
    fun closeReader() { sessionRef?.location?.value?.let { onAnchor(it.encode()) }; onClose() }
    BackHandler { if (panel != null) panel = null else closeReader() }
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    DisposableEffect(lifecycle, identity) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_STOP) sessionRef?.location?.value?.let { latestOnAnchor(it.encode()) }
        }
        lifecycle.addObserver(observer)
        onDispose { lifecycle.removeObserver(observer) }
    }
    var query by remember(book.id) { mutableStateOf("") }
    var results by remember(book.id) { mutableStateOf<List<ReaderSearchMatch>>(emptyList()) }
    var searching by remember { mutableStateOf(false) }
    var note by remember { mutableStateOf("") }
    var selected by remember { mutableStateOf<ReaderSelection?>(null) }
    var annotationKind by remember { mutableStateOf(AnnotationKind.HIGHLIGHT) }
    val speechFactory = LocalReaderSpeechFactory.current
    val speech = remember(book.id, speechFactory) { speechFactory(context) }
    val playing by speech.playing.collectAsState()
    val speechError by speech.error.collectAsState()
    var speechJob by remember { mutableStateOf<Job?>(null) }
    val audio = remember(book.id) { ReaderAudioSession(context, book.title) }
    SideEffect {
        audio.onPause = { speech.pause() }
        audio.onPlay = { speech.resume() }
        audio.onStop = { speechJob?.cancel(); speech.stop() }
        audio.onError = { message -> scope.launch { snack.showSnackbar(message) } }
    }
    LaunchedEffect(playing, settings.ttsSpeed) { audio.update(playing, playing, settings.ttsSpeed) }
    DisposableEffect(speech) { onDispose { speechJob?.cancel(); speech.release(); audio.stop() } }
    LaunchedEffect(speechError) { speechError?.let { snack.showSnackbar(it); speech.clearError() } }
    LaunchedEffect(query, sessionRef) {
        val session = sessionRef ?: return@LaunchedEffect
        results = emptyList()
        if (query.isBlank()) return@LaunchedEffect
        delay(250)
        searching = true
        try { results = session.search(query) } catch (error: Exception) { report(error) }
        finally { searching = false }
    }
    Surface(Modifier.fillMaxSize(), color = colors.background) {
        Column(Modifier.fillMaxSize().safeDrawingPadding()) {
            Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), verticalAlignment = Alignment.CenterVertically) {
                TextButton(onClick = ::closeReader) { Text("返回") }
                Text(book.title, maxLines = 1, modifier = Modifier.widthIn(max = 180.dp))
                TextButton(onClick = { panel = "contents" }) { Text("目录") }
                TextButton(onClick = { panel = "settings" }) { Text("界面") }
                TextButton(onClick = { panel = "search" }) { Text("搜索") }
                TextButton(onClick = { panel = "annotations" }) { Text("笔记") }
            }
            if (book.contentVersion < 8 && book.readerAnchor == null && book.lastReadAt > 0) {
                Text("旧位置与批注已保留。当前按原章节近似恢复；新的精确位置将单独保存。",
                    style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(horizontal = 16.dp))
            }
            Box(Modifier.weight(1f).fillMaxWidth().testTag("reader_engine_body"), contentAlignment = Alignment.Center) {
                ReaderSessionHost(identity, style, { initialStyle ->
                    val local = withContext(Dispatchers.IO) {
                        documentFile(source)?.takeIf { it.isFile } ?: run {
                            // Legacy SAF sources are copied once; an engine outlives a temporary descriptor's scope.
                            val destination = File(context.filesDir, "books/${book.id}/engine/source.${book.format.name.lowercase()}")
                            if (!destination.isFile) {
                                destination.parentFile!!.mkdirs()
                                val pending = File(destination.path + ".part")
                                try {
                                    openDocumentStream(context, source).use { input -> pending.outputStream().use { output ->
                                        val buffer = ByteArray(64 * 1024)
                                        while (true) { currentCoroutineContext().ensureActive(); val count = input.read(buffer); if (count < 0) break; output.write(buffer, 0, count) }
                                        output.fd.sync()
                                    } }
                                    check(pending.renameTo(destination))
                                } finally { pending.delete() }
                            }
                            destination
                        }
                    }
                    val savedAnchor = book.readerAnchor?.let(ReaderAnchor::decode)
                    if (savedAnchor is ReaderAnchor.Unknown ||
                        (book.format == BookFormat.PDF && savedAnchor != null && savedAnchor !is ReaderAnchor.Pdf) ||
                        (book.format != BookFormat.PDF && savedAnchor != null && savedAnchor !is ReaderAnchor.Publication)) {
                        throw ReaderEngineException(ReaderEngineException.Kind.UNRESOLVED_POSITION, "无法解释此格式的旧位置，原始记录已保留")
                    }
                    if (book.format == BookFormat.PDF) {
                        val initial = savedAnchor as? ReaderAnchor.Pdf
                            ?: if (book.contentVersion < 8) ReaderAnchor.Pdf(book.pageIndex.coerceAtLeast(0)) else null
                        PdfEngine.open(context, local, initial, password)
                    } else {
                        val rendition = if (book.format == BookFormat.MOBI && book.renditionPath == null) withContext(Dispatchers.IO) {
                            val converted = File(context.filesDir, "books/${book.id}/engine/publication-libmobi-0.12.epub")
                            if (!converted.isFile) {
                                val job = currentCoroutineContext()
                                com.eyue.reader.mobi.MobiConverter.convert(local, converted) { job.ensureActive() }
                            }
                            converted
                        } else local
                        val initial = savedAnchor as? ReaderAnchor.Publication
                        ReadiumEngine.open(context.applicationContext as Application, rendition, initial, initialStyle,
                            book.sourceSha256, readerWebFonts(context, settings))
                    }
                }, onFailure = { if (it is ReaderEngineException && it.kind == ReaderEngineException.Kind.PASSWORD) passwordNeeded = true }) { session ->
                    SideEffect { sessionRef = session }
                    LaunchedEffect(session) {
                        session.location.collectLatest { anchor ->
                            if (anchor != null) { delay(120); latestOnAnchor(anchor.encode()) }
                        }
                    }
                    LaunchedEffect(session) {
                        if (book.contentVersion < 8 && book.readerAnchor == null && book.lastReadAt > 0) {
                            session.metadata.readingOrder.getOrNull(book.chapterIndex)?.let { entry ->
                                // Await the first WebView layout before sending a legacy chapter navigation command.
                                session.location.first { it != null }
                                session.navigate(entry.anchor)
                            }
                        }
                    }
                    LaunchedEffect(session, annotations) {
                        session.decorate(annotations.filter { it.kind != AnnotationKind.BOOKMARK }.mapNotNull { annotation ->
                            annotation.readerAnchor?.let { ReaderDecoration(annotation.id, ReaderAnchor.decode(it),
                                (annotation.color ?: 0xffffd54fL).toInt(), annotation.kind == AnnotationKind.UNDERLINE) }
                        })
                    }
                    LaunchedEffect(session, settings.volumePaging) {
                        if (settings.volumePaging) volumeEvents.collect { if (it > 0) session.next() else session.previous() }
                    }
                    session.Content(Modifier.fillMaxSize())
                }
            }
            Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), verticalAlignment = Alignment.CenterVertically) {
                TextButton(onClick = { operation { sessionRef?.previous() } }) { Text("上一页") }
                TextButton(onClick = { operation { sessionRef?.next() } }) { Text("下一页") }
                TextButton(onClick = {
                    sessionRef?.location?.value?.let { anchor -> onAddAnnotation(Annotation(bookId = book.id,
                        chapterIndex = book.chapterIndex, pageIndex = book.pageIndex, kind = AnnotationKind.BOOKMARK, readerAnchor = anchor.encode())) }
                }) { Text("书签") }
                TextButton(onClick = { operation { selected = sessionRef?.selection(); if (selected == null) snack.showSnackbar("请先长按正文选择内容") } }) { Text("标记选区") }
                TextButton(onClick = {
                    if (playing) { speechJob?.cancel(); speech.stop() }
                    else {
                        speechJob?.cancel()
                        speechJob = scope.launch {
                            try {
                                val session = sessionRef ?: return@launch
                                val position = session.location.value
                                val index = if (position is ReaderAnchor.Pdf) position.page else {
                                    val href = (position as? ReaderAnchor.Publication)?.locator?.let(::JSONObject)?.optString("href")
                                    session.metadata.readingOrder.indexOfFirst {
                                        (it.anchor as? ReaderAnchor.Publication)?.locator?.let(::JSONObject)?.optString("href") == href
                                    }.coerceAtLeast(0)
                                }
                                val text = session.text(index)
                                if (text.isBlank()) { snack.showSnackbar("本节没有可朗读文字"); return@launch }
                                audio.play { speech.start(listOf(ReaderSpeechSegment(index, 0, 0, text)), settings.ttsSpeed) { _, _ -> } }
                            } catch (error: Exception) { report(error) }
                        }
                    }
                }) { Text(if (playing) "停止朗读" else "朗读") }
                TextButton(onClick = onSpeechSettings) { Text("语音设置") }
            }
            SnackbarHost(snack)
        }
    }
    if (panel != null) ModalBottomSheet(onDismissRequest = { panel = null }) {
        when (panel) {
            "settings" -> ReaderCompactSettings(settings, book.format == BookFormat.PDF, onSettings, onImportFont, onImportBackground)
            "contents" -> {
                fun flatten(entries: List<ReaderEntry>): List<ReaderEntry> = entries.flatMap { listOf(it) + flatten(it.children) }
                LazyColumn(Modifier.fillMaxWidth().heightIn(max = 500.dp)) {
                    items(flatten(sessionRef?.metadata?.entries.orEmpty())) { entry ->
                        TextButton(onClick = { panel = null; operation { sessionRef?.navigate(entry.anchor) } }) { Text(entry.title.ifBlank { "正文" }) }
                    }
                }
            }
            "search" -> {
                OutlinedTextField(query, { query = it }, label = { Text("搜索正文") }, modifier = Modifier.fillMaxWidth().padding(16.dp))
                if (searching) LinearProgressIndicator(Modifier.fillMaxWidth())
                LazyColumn(Modifier.fillMaxWidth().heightIn(max = 400.dp)) {
                    items(results) { match -> TextButton(onClick = { panel = null; operation { sessionRef?.navigate(match.anchor) } }) { Text(match.text) } }
                }
            }
            "annotations" -> ReaderAnnotationsPanel(book, book.format == BookFormat.PDF, annotations, null, {}, "", {}, { annotation ->
                val anchor = annotation.readerAnchor?.let(ReaderAnchor::decode)
                if (anchor != null) { panel = null; operation { sessionRef?.navigate(anchor) } }
                else operation { snack.showSnackbar("此旧批注保留原章节和摘录，尚无精确出版物定位：${annotation.quote}") }
            }, onDeleteAnnotation)
        }
        Spacer(Modifier.height(24.dp))
    }
    selected?.let { selection ->
        AlertDialog(onDismissRequest = { selected = null }, title = { Text("摘录与批注") }, text = {
            Column {
                Text(selection.text.take(300))
                Row {
                    TextButton(onClick = { annotationKind = AnnotationKind.HIGHLIGHT }) { Text("高亮") }
                    if (book.format != BookFormat.PDF) TextButton(onClick = { annotationKind = AnnotationKind.UNDERLINE }) { Text("划线") }
                    TextButton(onClick = { annotationKind = AnnotationKind.NOTE }) { Text("笔记") }
                }
                if (annotationKind == AnnotationKind.NOTE) OutlinedTextField(note, { note = it }, label = { Text("笔记") })
            }
        }, confirmButton = { TextButton(onClick = {
            onAddAnnotation(Annotation(bookId = book.id, chapterIndex = book.chapterIndex, pageIndex = book.pageIndex,
                quote = selection.text, note = note, kind = annotationKind, color = 0xffffd54fL, readerAnchor = selection.anchor.encode()))
            selected = null; note = ""
        }) { Text("保存") } }, dismissButton = { TextButton(onClick = { selected = null }) { Text("取消") } })
    }
    if (passwordNeeded) AlertDialog(onDismissRequest = { passwordNeeded = false },
        title = { Text("PDF 文档密码") }, text = {
            OutlinedTextField(passwordDraft, { passwordDraft = it }, label = { Text("密码") },
                visualTransformation = PasswordVisualTransformation(), singleLine = true)
        }, confirmButton = { TextButton(onClick = {
            password = passwordDraft; passwordDraft = ""; passwordNeeded = false; openRevision++
        }) { Text("打开") } }, dismissButton = { TextButton(onClick = { passwordDraft = ""; passwordNeeded = false }) { Text("取消") } })

}
