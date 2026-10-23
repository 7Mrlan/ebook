package com.eyue.reader.ui

import android.content.Context
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import com.eyue.reader.data.Book
import com.eyue.reader.data.ChineseConversion
import com.eyue.reader.data.ReaderBackground
import com.eyue.reader.data.ReaderSettings
import com.eyue.reader.data.ReadingMode
import com.eyue.reader.data.loadChapterContent
import com.eyue.reader.engine.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

internal data class NativeTextReaderBindings(
    val content: @Composable (Modifier) -> Unit,
    val navigate: (ReaderAnchor.Text) -> Unit,
    val move: (Int) -> Unit,
    val settings: ReaderSettings,
    val changeSettings: (ReaderSettings) -> Unit,
    val selection: () -> ReaderSelection?,
    val decorations: (List<ReaderDecoration>) -> Unit,
)

/** The session delegates rendering to the existing native Compose reader and never owns another UI. */
internal class NativeTextReaderSession(context: Context, private val book: Book) : ReaderSession {
    private val context = context.applicationContext
    private data class Index(val lengths: List<Int>, val starts: List<Long>, val metadata: ReaderMetadata)
    @Volatile private var index = makeIndex(book.chapters.map { it.characterCount })
    private val indexLock = Mutex()
    private var bindings: NativeTextReaderBindings? = null
    private var closed = false
    private val position = MutableStateFlow<ReaderAnchor?>(null)
    override val location = position.asStateFlow()
    override val metadata get() = index.metadata
    private val saved = book.readerAnchor?.let(ReaderAnchor::decode)
    val initialAnchor: ReaderAnchor.Text? = (saved as? ReaderAnchor.Text)?.takeIf { it.chapter in book.chapters.indices }
    var canPersist: Boolean = saved == null || initialAnchor != null
        private set
    val unresolvedInitialPosition get() = book.readerAnchor != null && !canPersist

    private fun makeIndex(lengths: List<Int>): Index {
        val starts = lengths.runningFold(0L) { total, length -> total + length.coerceAtLeast(0) }
        val entries = if (lengths.any { it < 0 }) emptyList() else book.chapters.mapIndexed { chapter, item ->
            ReaderEntry(item.title, ReaderAnchor.Text(starts[chapter], chapter, 0))
        }
        return Index(lengths.toList(), starts, ReaderMetadata(book.title, book.author, entries))
    }

    fun updateLengths(lengths: List<Int>) {
        if (closed || lengths.size != book.chapters.size || lengths.any { it < 0 }) return
        if (index.lengths != lengths) index = makeIndex(lengths)
        initialAnchor?.let { if (it.offset > lengths[it.chapter] || it.absoluteOffset != index.starts[it.chapter] + it.offset) canPersist = false }
    }

    /** Recomposition refreshes callbacks, while this owner and the Compose content slot stay stable. */
    fun bind(bindings: NativeTextReaderBindings) { check(!closed); this.bindings = bindings }

    fun anchor(chapter: Int, offset: Int): ReaderAnchor.Text? {
        val snapshot = index
        if (closed || snapshot.lengths.any { it < 0 } || chapter !in snapshot.lengths.indices) return null
        val local = offset.coerceIn(0, snapshot.lengths[chapter])
        return ReaderAnchor.Text(snapshot.starts[chapter] + local, chapter, local)
    }

    /** Only stable native layout/viewport commits may publish a replacement for a recognized record. */
    fun publish(chapter: Int, offset: Int): ReaderAnchor.Text? {
        if (!canPersist) return null
        return anchor(chapter, offset)?.also { position.value = it }
    }

    @Composable override fun Content(modifier: Modifier) {
        check(!closed)
        requireNotNull(bindings) { "Native text reader has not bound its Compose renderer" }.content(modifier)
    }

    override suspend fun navigate(anchor: ReaderAnchor) {
        val text = anchor as? ReaderAnchor.Text ?: throw ReaderEngineException(ReaderEngineException.Kind.UNRESOLVED_POSITION, "此位置不能用于 TXT，原记录已保留")
        ensureIndex()
        val exact = this.anchor(text.chapter, text.offset)
        if (exact != text) throw ReaderEngineException(ReaderEngineException.Kind.UNRESOLVED_POSITION, "文本定位与当前正文不一致，原记录已保留")
        withContext(Dispatchers.Main.immediate) { requireBinding().navigate(text) }
    }

    override suspend fun next() = withContext(Dispatchers.Main.immediate) { requireBinding().move(1) }
    override suspend fun previous() = withContext(Dispatchers.Main.immediate) { requireBinding().move(-1) }
    override suspend fun seek(progression: Double) {
        require(progression.isFinite())
        ensureIndex()
        val snapshot = index
        if (snapshot.lengths.isEmpty()) return
        val absolute = (snapshot.starts.last() * progression.coerceIn(0.0, 1.0)).toLong()
        val chapter = snapshot.starts.dropLast(1).indexOfLast { it <= absolute }.coerceAtLeast(0)
        navigate(requireNotNull(anchor(chapter, (absolute - snapshot.starts[chapter]).coerceAtMost(Int.MAX_VALUE.toLong()).toInt())))
    }

    override fun applyStyle(style: ReaderStyle) {
        val current = requireBinding()
        val settings = current.settings
        current.changeSettings(settings.copy(fontSize = style.fontSize.toFloat(), lineHeight = style.lineHeight.toFloat(),
            fontName = style.fontFamily ?: "跟随系统", bold = style.bold,
            letterSpacing = (style.letterSpacing * style.fontSize).toFloat(), paragraphSpacing = style.paragraphSpacing.toFloat(),
            marginLeft = (style.leftMargin ?: style.horizontalMargin * 24).toFloat(),
            marginRight = (style.rightMargin ?: style.horizontalMargin * 24).toFloat(),
            marginTop = style.topMargin.toFloat(), marginBottom = style.bottomMargin.toFloat(),
            nightMode = style.dark, readingMode = if (style.scroll) ReadingMode.SCROLL else settings.readingMode.takeUnless { it == ReadingMode.SCROLL } ?: ReadingMode.PAGED,
            chineseConversion = ChineseConversion.valueOf(style.chineseConversion.name),
            backgroundImagePath = style.backgroundImagePath,
            background = if (style.backgroundImagePath != null) ReaderBackground.IMAGE else settings.background,
            useSourceCss = !style.overridePublisherStyle))
    }

    override suspend fun selection(): ReaderSelection? = withContext(Dispatchers.Main.immediate) { requireBinding().selection() }
    override fun decorate(decorations: List<ReaderDecoration>) { requireBinding().decorations(decorations) }
    override suspend fun text(entry: Int): String {
        check(!closed)
        require(entry in book.chapters.indices)
        return loadChapterContent(context, book, entry).text
    }

    override suspend fun search(query: String, limit: Int): List<ReaderSearchMatch> = withContext(Dispatchers.IO) {
        if (query.isBlank()) return@withContext emptyList()
        ensureIndex()
        buildList {
            val maximum = limit.coerceIn(1, 2000)
            for (chapter in book.chapters.indices) {
                currentCoroutineContext().ensureActive()
                val text = text(chapter)
                var offset = text.indexOf(query, ignoreCase = true)
                while (offset >= 0 && size < maximum) {
                    currentCoroutineContext().ensureActive()
                    add(ReaderSearchMatch(text.substring((offset - 35).coerceAtLeast(0), (offset + query.length + 70).coerceAtMost(text.length)),
                        requireNotNull(anchor(chapter, offset))))
                    offset = text.indexOf(query, offset + query.length, ignoreCase = true)
                }
                if (size >= maximum) break
            }
        }
    }

    private suspend fun ensureIndex() {
        check(!closed)
        if (index.lengths.any { it < 0 }) indexLock.withLock {
            if (index.lengths.any { it < 0 }) updateLengths(readerChapterLengths(context, book))
        }
    }
    private fun requireBinding(): NativeTextReaderBindings { check(!closed); return requireNotNull(bindings) }
    override fun close() { closed = true; bindings = null; position.value = null }
}
