package com.eyue.reader.engine

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import kotlinx.coroutines.flow.StateFlow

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
)
data class ReaderFontResource(val name: String, val path: String)

data class ReaderEntry(val title: String, val anchor: ReaderAnchor, val children: List<ReaderEntry> = emptyList())
data class ReaderSelection(val text: String, val anchor: ReaderAnchor)
data class ReaderDecoration(val id: String, val anchor: ReaderAnchor, val color: Int, val underline: Boolean = false)
data class ReaderSearchMatch(val text: String, val anchor: ReaderAnchor)
data class ReaderMetadata(val title: String, val author: String, val entries: List<ReaderEntry>, val fixedLayout: Boolean = false, val readingOrder: List<ReaderEntry> = entries)

interface ReaderSession : AutoCloseable {
    val metadata: ReaderMetadata
    val location: StateFlow<ReaderAnchor?>
    @Composable fun Content(modifier: Modifier)
    suspend fun navigate(anchor: ReaderAnchor)
    suspend fun next()
    suspend fun previous()
    fun applyStyle(style: ReaderStyle)
    suspend fun selection(): ReaderSelection?
    fun decorate(decorations: List<ReaderDecoration>)
    suspend fun search(query: String, limit: Int = 200): List<ReaderSearchMatch>
    /** Only the requested resource is read; this is the TTS/AI boundary. */
    suspend fun text(entry: Int): String
}

class ReaderEngineException(val kind: Kind, message: String, cause: Throwable? = null) : Exception(message, cause) {
    enum class Kind { PERMISSION, CORRUPT, UNSUPPORTED, DECODE, PASSWORD, UNRESOLVED_POSITION }
}
