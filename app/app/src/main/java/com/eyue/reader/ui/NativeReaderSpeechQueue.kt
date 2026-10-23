package com.eyue.reader.ui

import android.content.Context
import com.eyue.reader.data.Book
import com.eyue.reader.data.loadChapterContent
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException

/** Index-compatible with the old UI, without allocating or retaining a full-book payload list. */
internal fun nativeSpeechTextWindow(chapterCount: Int, previous: List<String>, chapter: Int, text: String? = null): List<String> {
    val retained = buildMap {
        for (index in (chapter - 1).coerceAtLeast(0)..(chapter + 1).coerceAtMost(chapterCount - 1)) {
            val value = if (index == chapter && text != null) text else previous.getOrNull(index).orEmpty()
            if (value.isNotEmpty()) put(index, value)
        }
    }
    return object : AbstractList<String>() {
        override val size = chapterCount.coerceAtLeast(0)
        override fun get(index: Int): String {
            require(index in 0 until size)
            return retained[index].orEmpty()
        }
    }
}

/** Only natural controller completion advances the chapter. Pausing never consumes another node. */
internal class NativeReaderSpeechQueue(parent: CoroutineScope, private val speech: ReaderSpeechController) : AutoCloseable {
    private val scope = CoroutineScope(parent.coroutineContext + SupervisorJob(parent.coroutineContext[Job]) + Dispatchers.Main.immediate)
    private val activeState = MutableStateFlow(false)
    private val pausedState = MutableStateFlow(false)
    private val loadingState = MutableStateFlow(false)
    val active = activeState.asStateFlow()
    val paused = pausedState.asStateFlow()
    val loading = loadingState.asStateFlow()
    private var generation = 0
    private var job: Job? = null
    private var controllerPaused = false

    fun start(context: Context, book: Book, raster: Boolean, startChapter: Int, startPage: Int, startOffset: Int,
        speed: () -> Float, onText: (Int, String) -> Unit, onLocation: (ReaderSpeechSegment, Int) -> Unit,
        onComplete: () -> Unit, onError: (Exception) -> Unit) {
        stop()
        val token = generation
        activeState.value = true
        speech.clearError()
        job = scope.launch {
            val continuity = ReaderSpeechContinuity()
            var spoke = false
            try {
                for (chapter in startChapter.coerceAtLeast(0) until book.chapters.size) {
                    val pages = if (raster) book.chapters[chapter].pages.indices else 0..0
                    for (page in pages) {
                        if (raster && chapter == startChapter && page < startPage) continue
                        pausedState.first { !it }
                        loadingState.value = true
                        val (text, offset, spoken) = withContext(Dispatchers.IO) {
                            val text = if (raster) book.chapters[chapter].pages[page].textPath?.let { File(it).readText() }.orEmpty()
                                else loadChapterContent(context, book, chapter).text
                            var offset = if (chapter == startChapter && (!raster || page == startPage))
                                startOffset.coerceIn(0, text.length) else 0
                            if (offset in 1 until text.length && text[offset].isLowSurrogate() && text[offset - 1].isHighSurrogate()) offset--
                            Triple(text, offset, text.substring(offset).takeIf { it.isNotBlank() })
                        }
                        currentCoroutineContext().ensureActive()
                        loadingState.value = false
                        if (!raster) onText(chapter, text)
                        if (spoken == null) continue
                        pausedState.first { !it }
                        val segment = ReaderSpeechSegment(chapter, page, offset, spoken,
                            roleContext = text.takeIf { speech.usesChapterSegments }, continuity = continuity)
                        val completed = MutableStateFlow(false)
                        speech.startWithCompletion(listOf(segment), speed(), { source, position ->
                            if (generation == token && !pausedState.value) onLocation(source, position)
                        }, { if (generation == token) completed.value = true })
                        combine(completed, speech.error) { done, error -> done to error }
                            .first { (done, error) -> done || error != null }.second?.let { throw IOException(it) }
                        currentCoroutineContext().ensureActive()
                        spoke = true
                    }
                }
                if (!spoke) throw IOException("当前位置及后续章节没有可朗读的文字。")
                if (generation == token) onComplete()
            } catch (cancelled: CancellationException) { throw cancelled }
              catch (error: Exception) { if (generation == token) onError(error) }
            finally {
                if (generation == token) {
                    activeState.value = false
                    loadingState.value = false
                    pausedState.value = false
                    controllerPaused = false
                    speech.stop()
                }
            }
        }
    }

    fun pause(): Boolean {
        if (!activeState.value) return false
        if (!pausedState.value) {
            pausedState.value = true
            controllerPaused = speech.pause()
        }
        return true
    }

    fun resume(): Boolean {
        if (!activeState.value || !pausedState.value) return false
        if (controllerPaused && !speech.resume()) return false
        controllerPaused = false
        pausedState.value = false
        return true
    }

    fun stop() {
        generation++
        job?.cancel(); job = null
        speech.stop()
        activeState.value = false
        pausedState.value = false
        loadingState.value = false
        controllerPaused = false
    }

    override fun close() { stop(); scope.cancel() }
}
