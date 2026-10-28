@file:OptIn(androidx.pdf.ExperimentalPdfApi::class)

package com.eyue.reader.engine

import android.content.Context
import android.net.Uri
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.unit.IntSize
import androidx.pdf.*
import androidx.pdf.compose.PdfViewer
import androidx.pdf.compose.PdfViewerState
import androidx.pdf.selection.model.TextSelection
import androidx.pdf.content.PdfPageTextContent
import androidx.pdf.content.SelectionBoundary
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import java.io.File

object PdfEngine {
    suspend fun open(context: Context, source: File, initial: ReaderAnchor.Pdf? = null, password: String? = null): ReaderSession =
        PdfSessionFactory(SandboxedPdfLoader(context, Dispatchers.IO)).open(source, initial, password)
}

/** Loader injection also exercises ownership and password errors without pretending a fake PDF was rendered. */
internal class PdfSessionFactory(private val loader: PdfLoader) {
    suspend fun open(source: File, initial: ReaderAnchor.Pdf?, password: String?): ReaderSession {
        val document = try {
            acquireOwnedResource(Dispatchers.IO) { loader.openDocument(Uri.fromFile(source), password) }
        } catch (error: PdfPasswordException) {
            throw ReaderEngineException(ReaderEngineException.Kind.PASSWORD, "PDF 需要密码或密码不正确", error)
        } catch (error: SecurityException) {
            throw ReaderEngineException(ReaderEngineException.Kind.PERMISSION, "PDF 读取权限已失效，请重新选择原文件", error)
        }
        try {
            if (initial != null && initial.page !in 0 until document.pageCount)
                throw ReaderEngineException(ReaderEngineException.Kind.UNRESOLVED_POSITION, "原 PDF 页码超出当前文档，旧记录已保留")
            return PdfSession(document, initial)
        }
        catch (error: Throwable) { document.close(); throw error }
    }
}

private class PdfSession(private val document: PdfDocument, private val initial: ReaderAnchor.Pdf?) : ReaderSession {
    private val viewer = PdfViewerState()
    private var viewport by mutableStateOf(IntSize.Zero)
    private var restored by mutableStateOf(false)
    @Volatile private var closed = false
    private var decorations: List<ReaderDecoration> = emptyList()
    private val position = MutableStateFlow<ReaderAnchor?>(initial)
    override val location = position.asStateFlow()
    private val events = MutableSharedFlow<ReaderInteraction>(extraBufferCapacity = 8)
    override val interactions = events.asSharedFlow()
    private val pages = object : AbstractList<ReaderEntry>() {
        override val size = document.pageCount
        override fun get(index: Int): ReaderEntry {
            require(index in indices)
            return ReaderEntry("第 ${index + 1} 页", ReaderAnchor.Pdf(index))
        }
    }
    override val metadata = ReaderMetadata("", "", pages, fixedLayout = true)
    init { require(document.pageCount > 0) { "PDF 没有页面" } }

    @Composable override fun Content(modifier: Modifier) {
        val scope = rememberCoroutineScope()
        var pendingTap by remember { mutableStateOf<Job?>(null) }
        var lastTapTime by remember { mutableStateOf(0L) }
        PdfViewer(document, viewer, modifier.onSizeChanged { viewport = it }.pointerInput(Unit) {
            // Observe a completed single tap without consuming drag, pinch or text-selection input.
            awaitEachGesture {
                val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                pendingTap?.cancel()
                var tap = true
                var up = down
                do {
                    val event = awaitPointerEvent(PointerEventPass.Initial)
                    if (event.changes.size != 1) tap = false
                    event.changes.firstOrNull { it.id == down.id }?.let {
                        up = it
                        if ((it.position - down.position).getDistance() > viewConfiguration.touchSlop) tap = false
                    }
                } while (event.changes.any { it.pressed })
                if (tap && up.uptimeMillis - down.uptimeMillis < viewConfiguration.longPressTimeoutMillis) {
                    pendingTap?.cancel()
                    val doubleTap = up.uptimeMillis - lastTapTime <= viewConfiguration.doubleTapTimeoutMillis
                    lastTapTime = up.uptimeMillis
                    if (!doubleTap) {
                        val x = (up.position.x / size.width.coerceAtLeast(1)).coerceIn(0f, 1f)
                        val y = (up.position.y / size.height.coerceAtLeast(1)).coerceIn(0f, 1f)
                        pendingTap = scope.launch {
                            delay(viewConfiguration.doubleTapTimeoutMillis)
                            if (viewer.currentSelection == null) events.emit(ReaderInteraction.Tap(x, y))
                        }
                    }
                }
            }
        }, ocrProvider = null,
            appendContextMenuComponents = {
                item("eread-annotation", "高亮 / 批注", "为当前选区添加高亮或批注") {
                    (viewer.currentSelection as? TextSelection)?.let(::selectionFor)?.let {
                        events.tryEmit(ReaderInteraction.Selection(it))
                    }
                }
            },
            onUrlLinkClicked = { uri ->
                if (uri.scheme?.lowercase() in setOf("http", "https", "mailto"))
                    events.tryEmit(ReaderInteraction.ExternalLink(uri.toString()))
                else events.tryEmit(ReaderInteraction.Error("暂不支持打开此 PDF 外部链接：${uri.scheme}"))
                true
            },
            onFirstContentLoad = {
                scope.launch {
                    try {
                        if (!restored) {
                            initial?.let { navigate(it) }
                            restored = true
                        }
                        decorate(decorations)
                    } catch (cancelled: kotlinx.coroutines.CancellationException) { throw cancelled }
                      catch (error: Exception) { events.emit(ReaderInteraction.Error(error.message ?: "PDF 位置无法恢复，原记录已保留")) }
                }
            })
        LaunchedEffect(viewer) {
            snapshotFlow {
                if (!restored || viewer.visiblePagesCount == 0 || viewer.gestureState != PdfViewerState.GESTURE_STATE_IDLE) null
                else {
                    val center = viewer.visibleOffsetToPdfPoint(Offset(viewport.width / 2f, viewport.height / 2f))
                    if (center != null) ReaderAnchor.Pdf(center.pageNum, center.x, center.y, viewer.zoom)
                    else ReaderAnchor.Pdf(viewer.firstVisiblePage.coerceAtLeast(0), 0f, 0f, viewer.zoom)
                }
            }.collect { if (it != null) position.value = it }
        }
    }
    override suspend fun navigate(anchor: ReaderAnchor) {
        val target = anchor as? ReaderAnchor.Pdf
            ?: throw ReaderEngineException(ReaderEngineException.Kind.UNRESOLVED_POSITION, "此位置不能用于 PDF")
        if (target.page !in 0 until document.pageCount) throw ReaderEngineException(ReaderEngineException.Kind.UNRESOLVED_POSITION, "原 PDF 页码超出当前文档，旧记录已保留")
        viewer.zoomScroll { zoomTo(target.zoom) }
        if (target.x == 0f && target.y == 0f) viewer.scrollToPage(target.page)
        else viewer.scrollToPosition(PdfPoint(target.page, target.x, target.y))
    }
    override suspend fun seek(progression: Double) {
        require(progression.isFinite())
        navigate(ReaderAnchor.Pdf((progression.coerceIn(0.0, 1.0) * (document.pageCount - 1)).toInt(), zoom = viewer.zoom))
    }
    override suspend fun next() { viewer.scrollToPage((viewer.firstVisiblePage + 1).coerceAtMost(document.pageCount - 1)) }
    override suspend fun previous() { viewer.scrollToPage((viewer.firstVisiblePage - 1).coerceAtLeast(0)) }
    override fun applyStyle(style: ReaderStyle) { /* PDF page appearance belongs to the document. */ }
    override suspend fun selection(): ReaderSelection? = (viewer.currentSelection as? TextSelection)?.let(::selectionFor)
    private fun selectionFor(selected: TextSelection): ReaderSelection? {
        val rect = selected.bounds.firstOrNull() ?: return null
        return ReaderSelection(selected.text.toString(), ReaderAnchor.Pdf(rect.pageNum, rect.left, rect.top, viewer.zoom,
            selected.bounds.map { PageRectangle(it.pageNum, it.left, it.top, it.right, it.bottom) }))
    }
    override fun decorate(decorations: List<ReaderDecoration>) {
        this.decorations = decorations
        viewer.setHighlights(decorations.filterNot { it.underline }.flatMap { decoration ->
            (decoration.anchor as? ReaderAnchor.Pdf)?.rectangles.orEmpty().map {
                Highlight(PdfRect(it.page, it.left, it.top, it.right, it.bottom), decoration.color)
            }
        })
    }
    override suspend fun search(query: String, limit: Int): List<ReaderSearchMatch> =
        search(ReaderSearchRequest(query, limit = limit.coerceIn(1, 2000))).matches

    override fun searchBatches(request: ReaderSearchRequest): Flow<ReaderSearchBatch> = flow {
        check(!closed) { "阅读会话已关闭" }
        val zoom = viewer.zoom
        emitAll(searchReaderEntryBatches(metadata, request, { page ->
            check(!closed) { "阅读会话已关闭" }
            // Android's SelectionBoundary indexes this exact text stream; inserting separators
            // between content objects would shift every later range. No page text is retained.
            document.getPageContent(page)?.textContents?.joinToString("") { it.text }.orEmpty()
        }) { page, start, end, source ->
            currentCoroutineContext().ensureActive()
            check(!closed) { "阅读会话已关闭" }
            val selection = document.getSelectionBounds(page, SelectionBoundary(index = start), SelectionBoundary(index = end))
            val contents = selection?.selectedContents?.filterIsInstance<PdfPageTextContent>().orEmpty()
            // Some PDFs cannot map extracted text indexes back to glyphs. Keep a page anchor
            // unless the returned text and bounds identify this exact occurrence; never pass a
            // content object's broad rectangle off as an exact search-result rectangle.
            val exact = selection != null && selection.start.index == start && selection.stop.index == end &&
                contents.joinToString("") { it.text } == source.substring(start, end)
            val rectangles = if (exact) contents.flatMap { it.bounds }.map {
                PageRectangle(page, it.left, it.top, it.right, it.bottom)
            } else emptyList()
            val first = rectangles.firstOrNull()
            ReaderAnchor.Pdf(page, first?.let { (it.left + it.right) / 2 } ?: 0f,
                first?.let { (it.top + it.bottom) / 2 } ?: 0f, zoom, rectangles)
        })
    }.flowOn(Dispatchers.IO)
    override suspend fun text(entry: Int): String = withContext(Dispatchers.IO) {
        require(entry in 0 until document.pageCount)
        document.getPageContent(entry)?.textContents?.joinToString("\n") { it.text }.orEmpty()
    }
    override fun close() { if (!closed) { closed = true; document.close() } }
}
