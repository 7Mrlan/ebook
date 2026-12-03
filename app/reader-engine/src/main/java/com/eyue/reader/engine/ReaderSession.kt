package com.eyue.reader.engine

import android.graphics.RectF
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emptyFlow

/** App-facing settings. Engine types remain private to their adapters. */
data class ReaderStyle(
    val fontSize: Double = 20.0,
    val lineHeight: Double = 1.6,
    val horizontalMargin: Double = 1.0,
    val fontFamily: String? = null,
    val scroll: Boolean = true,
    val dark: Boolean = false,
    val backgroundColor: Int = -1,
    val textColor: Int = -0xededee,
    val letterSpacing: Double = 0.0,
    val paragraphSpacing: Double = 1.0,
    val overridePublisherStyle: Boolean = false,
    val topMargin: Double = 0.0,
    val bottomMargin: Double = 0.0,
    val leftMargin: Double? = null,
    val rightMargin: Double? = null,
    val bold: Boolean = false,
    val chineseConversion: ReaderChineseConversion = ReaderChineseConversion.ORIGINAL,
    val backgroundImagePath: String? = null,
    val backgroundImageOpacity: Double = 1.0,
    val backgroundImageBlur: Double = 0.0,
    val pageAxis: ReaderPageAxis = ReaderPageAxis.HORIZONTAL,
    val animated: Boolean = false,
    val pageEffect: ReaderPageEffect = ReaderPageEffect.DIRECT,
    /** Fixed-layout pages default to fill-width; false keeps the whole page visible instead. */
    val fixedLayoutFitWidth: Boolean = true,
    /** Color ownership is independent of publisher typography/layout normalization. */
    val overridePublisherColors: Boolean = false,
    val legacyMobiBlockLayout: Boolean = false,
)
enum class ReaderPageAxis { HORIZONTAL, VERTICAL }
enum class ReaderPageEffect { DIRECT, PARALLAX, FOLD }
enum class ReaderSelectionAction { NOTE, HIGHLIGHT, UNDERLINE, EDIT, ROLE }
enum class ReaderChineseConversion { ORIGINAL, SIMPLIFIED, TRADITIONAL }
sealed interface ReaderInteraction {
    data class Tap(val xFraction: Float, val yFraction: Float) : ReaderInteraction
    /** A recognized manual gesture; fixed-layout pages supply a direction to navigate once. */
    data class Gesture(val forward: Boolean? = null) : ReaderInteraction
    data class Footnote(val html: String) : ReaderInteraction
    data class Image(val resource: String, val description: String = "") : ReaderInteraction
    data class ExternalLink(val url: String) : ReaderInteraction
    data class DecorationActivated(val id: String) : ReaderInteraction
    data class Selection(val selection: ReaderSelection, val action: ReaderSelectionAction = ReaderSelectionAction.NOTE) : ReaderInteraction
    /**
     * A live selection whose anchor has not been resolved yet. [rect] is already what the bubble
     * needs; [text] null (or a null [rect]) means the selection collapsed and the bubble must close.
     */
    data class SelectionPreview(val text: String?, val rect: RectF?) : ReaderInteraction
    /**
     * The debounced pass finished: [selection] now carries a real anchor. Emitted separately from
     * [Selection] because that one is an ActionMode action, which this reader no longer starts.
     */
    data class SelectionResolved(val selection: ReaderSelection) : ReaderInteraction
    data class Error(val message: String) : ReaderInteraction
}
/** A bundled font stays in the APK until that family is actually requested by a document. */
sealed interface ReaderFontSource {
    data class Bundled(val resourceId: Int, val revision: String) : ReaderFontSource
    data class LocalFile(val path: String) : ReaderFontSource
}

data class ReaderFontResource(val name: String, val source: ReaderFontSource)

data class ReaderEntry(val title: String, val anchor: ReaderAnchor, val children: List<ReaderEntry> = emptyList())
/**
 * [rect] is the selected line in WebView pixels, captured before the heavy anchor work, so the
 * selection bubble can paint immediately instead of waiting for CFI/document-text traversal.
 */
data class ReaderTextPreview(val href: String, val original: String, val replacement: String,
    val compactStart: Int, val compactLength: Int, val compactHash: Int, val compactHash2: Int,
    val mergeParagraphs: Boolean = false)
data class ReaderSelection(val text: String, val anchor: ReaderAnchor, val rect: RectF? = null)
/**
 * [underline] selects the 划线 presentation instead of 标记; [wave] only applies to the former.
 * The engine module cannot see the app's `UnderlineStyle` enum, so the style travels as a boolean.
 */
data class ReaderDecoration(val id: String, val anchor: ReaderAnchor, val color: Int,
    val underline: Boolean = false, val wave: Boolean = false)
data class ReaderSearchMatch(
    val text: String,
    val anchor: ReaderAnchor,
    val entryIndex: Int = 0,
    val entryTitle: String = "",
    val path: String = "",
    val sourceStart: Int = 0,
    val sourceEnd: Int = 0,
    val excerptStart: Int = 0,
    val matchedText: String = "",
    /** UTF-16 offsets relative to [text]; source offsets are retained separately for guarded edits. */
    val spans: List<ReaderSearchSpan> = emptyList(),
)
data class ReaderMetadata(val title: String, val author: String, val entries: List<ReaderEntry>, val fixedLayout: Boolean = false, val readingOrder: List<ReaderEntry> = entries)

interface ReaderSession : AutoCloseable {
    val metadata: ReaderMetadata
    val location: StateFlow<ReaderAnchor?>
    val rendering: StateFlow<ReaderRenderState>? get() = null
    val interactions: Flow<ReaderInteraction> get() = emptyFlow()
    suspend fun resource(resource: String): ByteArray? = null
    @Composable fun Content(modifier: Modifier)
    suspend fun navigate(anchor: ReaderAnchor)
    suspend fun next()
    suspend fun previous()
    suspend fun seek(progression: Double) {
        require(progression.isFinite())
        val entries = metadata.readingOrder
        if (entries.isNotEmpty()) navigate(entries[(progression.coerceIn(0.0, 1.0) * (entries.size - 1)).toInt()].anchor)
    }
    fun applyStyle(style: ReaderStyle)
    /**
     * Best-effort synchronous lookup of the reading-order entry at [progression], so the progress
     * slider can show which chapter a drag would land on BEFORE the user releases it. Null while
     * the position index is still building (or when the engine has no such index).
     */
    fun progressEntry(progression: Double): Int? = null
    /** Capture exact original text at a live CFI only on an explicit edit/bookmark action. */
    suspend fun sourceAnchor(anchor: ReaderAnchor): ReaderAnchor = anchor
    suspend fun captureEditPosition(): ReaderAnchor.Publication? = null
    suspend fun isIdle(): Boolean = rendering?.value?.phase == ReaderRenderState.Phase.READY
    fun configureSelectionActions(editable: Boolean, role: Boolean) {}
    suspend fun selection(): ReaderSelection?
    /** Drop the live text selection, e.g. after the reader's own sheet committed or was dismissed. */
    suspend fun clearSelection() {}
    fun decorate(decorations: List<ReaderDecoration>)
    /** Show a verified short edit in the mounted document while the durable revision is prepared. */
    suspend fun previewTextEdit(edit: ReaderTextPreview): Boolean = false
    suspend fun rollbackTextPreview() {}
    suspend fun search(query: String, limit: Int = 200): List<ReaderSearchMatch>
    suspend fun search(request: ReaderSearchRequest): ReaderSearchPage = collectReaderSearchPage(searchBatches(request))
    fun searchBatches(request: ReaderSearchRequest): Flow<ReaderSearchBatch>
    /** Only the requested resource is read; this is the TTS/AI boundary. */
    suspend fun text(entry: Int): String
}

class ReaderEngineException(val kind: Kind, message: String, cause: Throwable? = null) : Exception(message, cause) {
    enum class Kind { PERMISSION, CORRUPT, UNSUPPORTED, DECODE, PASSWORD, UNRESOLVED_POSITION }
}
