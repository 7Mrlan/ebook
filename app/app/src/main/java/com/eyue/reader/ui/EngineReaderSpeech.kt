package com.eyue.reader.ui

import android.net.Uri
import com.eyue.reader.engine.ReaderAnchor
import com.eyue.reader.engine.ReaderSession
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.IOException

/**
 * Owns one reader's live narration. Only one reading-order resource is retained at a time;
 * changing a font never changes its text offsets, role context, or audio-cache chunk boundaries.
 * Caller supplies the reader lifecycle scope and closes this owner before closing its session.
 */
internal class EngineReaderSpeechCoordinator(
    parentScope: CoroutineScope,
    private val speech: ReaderSpeechController,
) : AutoCloseable {
    private val scope = CoroutineScope(parentScope.coroutineContext + SupervisorJob(parentScope.coroutineContext[Job]) + Dispatchers.Main.immediate)
    private val activeState = MutableStateFlow(false)
    private val pausedState = MutableStateFlow(false)
    private val loadingState = MutableStateFlow(false)
    private val errorState = MutableStateFlow<String?>(null)
    val active = activeState.asStateFlow()
    val paused = pausedState.asStateFlow()
    val loading = loadingState.asStateFlow()
    val error = errorState.asStateFlow()
    val playing = speech.playing
    private var job: Job? = null
    private var generation = 0
    private var speed = 1f
    private var follow = false
    private var controllerPaused = false
    private var closed = false

    fun start(
        session: ReaderSession,
        anchor: ReaderAnchor? = session.location.value,
        speed: Float = 1f,
        follow: Boolean = false,
        onLocation: (ReaderAnchor) -> Unit = {},
        onComplete: () -> Unit = {},
        coordinates: ((ReaderAnchor) -> Pair<Int, Int>)? = null,
    ) {
        if (closed) return
        stop()
        val token = generation
        this.speed = speed.coerceIn(.5f, 2f)
        this.follow = follow
        activeState.value = true
        errorState.value = null
        speech.clearError()
        job = scope.launch {
            try {
                val entries = session.metadata.readingOrder
                require(entries.isNotEmpty()) { "这本书没有可朗读的章节。" }
                val first = engineSpeechEntryIndex(session, anchor)
                val continuity = ReaderSpeechContinuity()
                // One pending follow target prevents word-timing callbacks from queuing navigation.
                val targets = MutableSharedFlow<ReaderAnchor>(extraBufferCapacity = 1, onBufferOverflow = BufferOverflow.DROP_OLDEST)
                val navigation = launch(start = CoroutineStart.UNDISPATCHED) {
                    targets.collect { target ->
                        if (this@EngineReaderSpeechCoordinator.follow && !pausedState.value) {
                            try { session.navigate(target) }
                            catch (cancelled: CancellationException) { throw cancelled }
                            catch (error: Exception) {
                                this@EngineReaderSpeechCoordinator.follow = false
                                errorState.value = "朗读位置跟随失败：${error.message ?: "无法定位正文"}"
                            }
                        }
                        delay(220)
                    }
                }
                try {
                    var spoke = false
                    for (entry in first until entries.size) {
                        currentCoroutineContext().ensureActive()
                        pausedState.first { !it }
                        loadingState.value = true
                        val (text, offset, spoken) = withContext(Dispatchers.IO) {
                            val content = session.text(entry)
                            val start = if (entry == first) engineSpeechTextOffset(anchor, content) else 0
                            Triple(content, start, content.substring(start).takeIf { it.isNotBlank() })
                        }
                        currentCoroutineContext().ensureActive()
                        loadingState.value = false
                        if (spoken == null) continue
                        pausedState.first { !it }
                        val entryAnchor = entries[entry].anchor
                        val (chapter, page) = coordinates?.invoke(entryAnchor) ?: if (entryAnchor is ReaderAnchor.Pdf) 0 to entryAnchor.page else entry to 0
                        val segment = ReaderSpeechSegment(chapter, page, offset, spoken,
                            roleContext = text.takeIf { speech.usesChapterSegments }, continuity = continuity,
                            completesChapter = entryAnchor !is ReaderAnchor.Pdf || entry == entries.lastIndex)
                        val base = when (val resource = entries[entry].anchor) {
                            is ReaderAnchor.Publication -> ReaderAnchor.Publication(resource.locator,
                                resource.originalSha256 ?: (anchor as? ReaderAnchor.Publication)?.originalSha256
                                    ?: (session.location.value as? ReaderAnchor.Publication)?.originalSha256)
                            is ReaderAnchor.Pdf -> resource.copy(zoom = (session.location.value as? ReaderAnchor.Pdf)?.zoom
                                ?: (anchor as? ReaderAnchor.Pdf)?.zoom ?: resource.zoom)
                            else -> resource
                        }
                        val completed = MutableStateFlow(false)
                        var lastFollowOffset = -1
                        speech.startWithCompletion(listOf(segment), this@EngineReaderSpeechCoordinator.speed, { _, character ->
                            if (generation == token && !pausedState.value) {
                                val position = engineSpeechAnchor(base, text, character)
                                onLocation(position)
                                // Follow sentence-sized steps; never repeatedly re-layout for each word.
                                if (this@EngineReaderSpeechCoordinator.follow &&
                                    (lastFollowOffset < 0 || position !is ReaderAnchor.Pdf && character - lastFollowOffset >= 200)) {
                                    lastFollowOffset = character
                                    targets.tryEmit(position)
                                }
                            }
                        }, { if (token == generation) completed.value = true })
                        combine(completed, speech.error) { done, error -> done to error }
                            .first { (done, error) -> done || error != null }
                            .second?.let { throw IOException(it) }
                        currentCoroutineContext().ensureActive()
                        spoke = true
                    }
                    if (!spoke) throw IOException("当前位置及后续章节没有可朗读的文字。图片和扫描 PDF 需要先识别文字。")
                    if (token == generation) onComplete()
                } finally {
                    navigation.cancel()
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                if (token == generation) errorState.value = error.message ?: "朗读失败。"
            } finally {
                if (token == generation) {
                    activeState.value = false
                    pausedState.value = false
                    loadingState.value = false
                    controllerPaused = false
                    speech.stop()
                }
            }
        }
    }

    fun setSpeed(speed: Float) {
        this.speed = speed.coerceIn(.5f, 2f)
        speech.setSpeed(this.speed)
    }

    fun setFollow(follow: Boolean) { this.follow = follow }

    fun pause(): Boolean {
        if (!activeState.value || pausedState.value) return pausedState.value
        // Mark the stream first: playing=false during pause must never mean chapter completion.
        pausedState.value = true
        if (speech.playing.value) {
            if (!speech.pause()) {
                pausedState.value = false
                return false
            }
            controllerPaused = true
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

    fun clearError() { errorState.value = null; speech.clearError() }

    fun stop() {
        generation++
        job?.cancel()
        job = null
        speech.stop()
        controllerPaused = false
        activeState.value = false
        pausedState.value = false
        loadingState.value = false
    }

    override fun close() {
        if (closed) return
        closed = true
        stop()
        scope.cancel()
        // The caller owns speech and its MediaSession; disposing a reading stream never releases them.
    }
}

internal fun engineSpeechEntryIndex(session: ReaderSession, anchor: ReaderAnchor?): Int {
    val entries = session.metadata.readingOrder
    val index = when (anchor) {
        is ReaderAnchor.Pdf -> anchor.page
        is ReaderAnchor.Text -> anchor.chapter
        is ReaderAnchor.Publication -> {
            val href = speechHref(JSONObject(anchor.locator).getString("href"))
            entries.indexOfFirst { entry ->
                (entry.anchor as? ReaderAnchor.Publication)?.let { speechHref(JSONObject(it.locator).getString("href")) == href } == true
            }
        }
        else -> 0
    }
    if (index !in entries.indices) throw IOException("当前阅读位置无法匹配章节，请先从目录选择位置后再朗读。")
    return index
}

private fun speechHref(href: String): String = Uri.decode(href.substringBefore('#'))

/** Text quotes resolve precisely when present; progression is a fallback for old locators. */
internal fun engineSpeechTextOffset(anchor: ReaderAnchor?, text: String): Int {
    val offset = when (anchor) {
        is ReaderAnchor.Text -> anchor.offset
        is ReaderAnchor.Publication -> {
            val locator = JSONObject(anchor.locator)
            val quote = locator.optJSONObject("text")
            val highlight = quote?.optString("highlight").orEmpty()
            val before = quote?.optString("before").orEmpty()
            val after = quote?.optString("after").orEmpty()
            val context = before + highlight + after
            val contextOffset = context.takeIf { it.isNotEmpty() }?.let { text.indexOf(it).takeIf { found -> found >= 0 } }
            contextOffset?.plus(before.length)
                ?: highlight.takeIf { it.isNotBlank() }?.let { text.indexOf(it).takeIf { found -> found >= 0 } }
                ?: (locator.optJSONObject("locations")?.optDouble("progression", 0.0)
                    ?.takeIf { it.isFinite() }?.coerceIn(0.0, 1.0)?.times(text.length)?.toInt() ?: 0)
        }
        else -> 0
    }.coerceIn(0, text.length)
    return if (offset in 1 until text.length && text[offset].isLowSurrogate() && text[offset - 1].isHighSurrogate()) offset - 1 else offset
}

/** Keeps each format's native identity; text quotes let Readium locate spoken content after reflow. */
internal fun engineSpeechAnchor(base: ReaderAnchor, text: String, rawOffset: Int): ReaderAnchor {
    fun boundary(value: Int): Int {
        val position = value.coerceIn(0, text.length)
        return if (position in 1 until text.length && text[position].isLowSurrogate() && text[position - 1].isHighSurrogate()) position - 1 else position
    }
    val offset = boundary(rawOffset)
    return when (base) {
        is ReaderAnchor.Publication -> {
            val json = JSONObject(base.locator)
            val locations = (json.optJSONObject("locations") ?: JSONObject()).apply {
                put("progression", if (text.isEmpty()) 0.0 else offset.toDouble() / text.length)
                remove("position")
                remove("totalProgression")
                put("fragments", org.json.JSONArray())
            }
            json.put("locations", locations)
            if (offset < text.length) json.put("text", JSONObject()
                .put("before", text.substring(boundary(offset - 48), offset))
                .put("highlight", text.substring(offset, boundary(offset + 32)))
                .put("after", text.substring(boundary(offset + 32), boundary(offset + 80))))
            else json.remove("text")
            ReaderAnchor.Publication(json.toString(), base.originalSha256)
        }
        is ReaderAnchor.Text -> base.copy(absoluteOffset = (base.absoluteOffset - base.offset).coerceAtLeast(0) + offset, offset = offset)
        is ReaderAnchor.Pdf -> base.copy(rectangles = emptyList())
        is ReaderAnchor.Unknown -> base
    }
}
