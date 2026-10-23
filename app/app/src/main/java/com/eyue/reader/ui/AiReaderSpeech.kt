package com.eyue.reader.ui

import android.content.Context
import android.media.MediaPlayer
import android.media.PlaybackParams
import com.eyue.reader.data.AiSpeechConfigStore
import com.eyue.reader.data.AiSpeechConfig
import com.eyue.reader.data.AiSpeechCache
import com.eyue.reader.data.AiSpeechClient
import com.eyue.reader.data.SpeechApiProtocol
import com.eyue.reader.data.retryAiSpeechSynthesis
import com.eyue.reader.data.BookVoiceRole
import com.eyue.reader.data.LibraryRepository
import com.eyue.reader.data.AiSpeechRolePlanner
import com.eyue.reader.data.PlannedAiSpeechChunk
import com.eyue.reader.data.Book
import com.eyue.reader.data.loadAiSpeechChapterSnapshot
import com.eyue.reader.data.AiSpeechPreparedChapterCompletion
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import okhttp3.OkHttpClient
import java.io.File
import java.io.IOException
import java.util.UUID
import kotlinx.coroutines.channels.Channel

internal data class AiSpeechChunk(val segment: ReaderSpeechSegment, val start: Int, val end: Int, val text: String)

internal fun aiSpeechChunks(source: List<ReaderSpeechSegment>): Sequence<AiSpeechChunk> = sequence {
    for (segment in source) {
        var offset = 0
        while (offset < segment.text.length) {
            val paragraphEnd = segment.text.indexOf('\n', offset).takeIf { it >= 0 } ?: segment.text.length
            var end = minOf(paragraphEnd, offset + 240)
            if (end > offset && Character.isHighSurrogate(segment.text[end - 1])) end--
            if (end <= offset) { offset++; continue }
            val text = segment.text.substring(offset, end)
            if (text.isNotBlank()) yield(AiSpeechChunk(segment, offset, end, text))
            offset = if (end == paragraphEnd) end + 1 else end
        }
    }
}

internal class AiReaderSpeech(private val context: Context, private val bookId: String? = null,
    private val configProvider: (() -> AiSpeechConfig?)? = null,
    client: OkHttpClient = AiSpeechClient.defaultClient(),
    private val fallbackEnabled: Boolean = false,
    fallbackFactory: (() -> ReaderSpeechController)? = null,
    private val rolesProvider: (() -> List<BookVoiceRole>)? = null,
    private val commonRolesProvider: (() -> List<BookVoiceRole>)? = null,
    private val bookProvider: (() -> Book?)? = null,
    private val onCacheChanged: () -> Unit = {},
    private val synthesize: (suspend (String, File) -> Unit)? = null) : ReaderSpeechController {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val playingState = MutableStateFlow(false)
    private val errorState = MutableStateFlow<String?>(null)
    override val playing = playingState.asStateFlow()
    override val error = errorState.asStateFlow()
    override val usesChapterSegments = true
    private var job: Job? = null
    private val speechClient = AiSpeechClient(client)
    private var player: MediaPlayer? = null
    private var audio: File? = null
    private var speed = 1f
    private var generation = 0
    private val pauseState = MutableStateFlow(false)
    private var paused: Boolean
        get() = pauseState.value
        set(value) { pauseState.value = value }
    private var prepared = false
    private var progressJob: Job? = null
    private var reportLocation: (() -> Unit)? = null
    private val cache = AiSpeechCache(context)
    // Start initialization before a request can fail, rather than when the replacement must speak.
    private val fallback = if (fallbackEnabled) fallbackFactory?.invoke() ?: ReaderSpeech(context) else null
    private var fallbackActive = false

    private suspend fun playFallback(chunk: AiSpeechChunk, token: Int, cause: Exception,
        onLocation: (ReaderSpeechSegment, Int) -> Unit) {
        val reader = fallback ?: throw cause
        try {
            pauseState.first { !it }
            currentCoroutineContext().ensureActive()
            fallbackActive = true
            val segment = chunk.segment
            reader.start(listOf(segment.copy(offset = segment.offset + chunk.start, text = chunk.text)), speed) { _, offset ->
                if (token == generation && !paused) onLocation(segment, offset)
            }
            val result = combine(reader.playing, reader.error, pauseState) { playing, error, paused -> Triple(playing, error, paused) }
                .first { (playing, error, paused) -> error != null || !paused && !playing }
            (result.second ?: reader.error.value)?.let { throw IOException("${cause.message}；系统语音替代失败：$it", cause) }
        } finally {
            if (token == generation) { fallbackActive = false; reader.stop() }
        }
    }

    override fun start(source: List<ReaderSpeechSegment>, speed: Float, onLocation: (ReaderSpeechSegment, Int) -> Unit) {
        val chapters = source.groupBy { it.chapter }
        val first = source.firstOrNull()
        val initial = ReaderSpeechChapter(first?.chapter ?: 0, first?.let { chapters[it.chapter] }.orEmpty())
        startSession(ReaderSpeechSource(initial.chapter, first?.page ?: 0, first?.offset ?: 0, initial) { index ->
            chapters[index]?.let { ReaderSpeechChapter(index, it) }
        }, speed, onLocation, legacy = true)
    }

    override fun start(source: ReaderSpeechSource, speed: Float, onLocation: (ReaderSpeechSegment, Int) -> Unit) =
        startSession(source, speed, onLocation, legacy = false)

    private data class QueuedChunk(val planned: PlannedAiSpeechChunk, val audio: Deferred<File>,
        val completion: AiSpeechPreparedChapterCompletion?, val cacheGeneration: Long?)

    private fun startSession(source: ReaderSpeechSource, speed: Float,
        onLocation: (ReaderSpeechSegment, Int) -> Unit, legacy: Boolean) {
        stop()
        this.speed = speed.coerceIn(.5f, 2f)
        val token = generation
        // Clear ends this session's right to publish cache data, including chapters not loaded yet.
        // A later chapter or a different task's identical audio must not renew that right.
        val cacheGeneration = bookId?.let(cache::generation)
        playingState.value = true
        errorState.value = null
        job = scope.launch {
            var temporary: File? = null
            val downloads = mutableSetOf<File>()
            try {
                val config = if (configProvider != null || synthesize == null) withContext(Dispatchers.IO) {
                    requireNotNull(configProvider?.invoke() ?: AiSpeechConfigStore(context).read()) { "请先在设置中配置 AI 语音接口" }
                } else null
                var initialChapter = requireNotNull(source.takeInitialChapter()) { "当前位置没有可朗读的文字" }
                val liveBook = bookProvider?.invoke() ?: if (bookId != null) withContext(Dispatchers.IO) {
                    LibraryRepository(context).load().books.find { it.id == bookId }
                } else null
                val roles = rolesProvider?.invoke() ?: liveBook?.voiceRoles.orEmpty()
                val commonRoles = commonRolesProvider?.invoke() ?: if (config?.rolePromptEnabled == true) withContext(Dispatchers.IO) {
                    LibraryRepository(context).load().commonVoiceRoles
                } else emptyList()
                val useRoles = config?.rolePromptEnabled == true
                val planningContext = currentCoroutineContext()
                val planner = if (useRoles) AiSpeechRolePlanner(bookId.orEmpty(), roles, commonRoles) { planningContext.ensureActive() } else null
                var seed: String? = null
                if (useRoles) withContext(Dispatchers.IO) {
                    // Only a fresh mid-book start needs its preceding dialogue context. Later chapters
                    // carry the planner's actual terminal state and never reopen completed chapters.
                    for (chapter in 0 until source.startChapter) {
                        ensureActive()
                        val preceding = if (legacy && liveBook != null) {
                            loadAiSpeechChapterSnapshot(context, liveBook, chapter).segments
                        } else source.loadChapter(chapter)?.segments
                            ?: throw IOException("无法读取朗读所需的前文章节")
                        seed = requireNotNull(planner).seedRoleId(preceding, seed)
                    }
                }
                val extension = if (config?.protocol == SpeechApiProtocol.MIMO) "wav" else "mp3"
                suspend fun prepareChunk(planned: PlannedAiSpeechChunk, cacheGeneration: Long?): File {
                        currentCoroutineContext().ensureActive()
                        val chunk = planned.chunk
                        val roleHint = planned.roleInstructions
                        val cacheKey = config?.let { AiSpeechCache.key(it, chunk.text, roleHint) }
                        val existing = if (bookId != null && cacheKey != null) withContext(Dispatchers.IO) { cache.find(bookId, cacheKey, extension) } else null
                        if (existing != null) return existing
                        val download = File(context.cacheDir, "speech-${UUID.randomUUID()}.$extension")
                        downloads += download
                        try {
                            if (synthesize != null) retryAiSpeechSynthesis { synthesize.invoke(chunk.text, download) }
                            else speechClient.synthesize(requireNotNull(config), chunk.text, download, roleHint)
                            currentCoroutineContext().ensureActive()
                            if (bookId != null && cacheKey != null && cacheGeneration != null) {
                                val saved = withContext(Dispatchers.IO) { cache.commit(bookId, cacheKey, extension, download, cacheGeneration) }
                                if (saved != null) { downloads -= download; return saved }
                            }
                            return download
                        } catch (error: Exception) {
                            download.delete(); downloads -= download
                            throw error
                        }
                }
                supervisorScope {
                    val chunks = Channel<QueuedChunk>(2)
                    val pendingByKey = mutableMapOf<String, Deferred<File>>()
                    val downloadsScope = this
                    val producer = launch {
                        try {
                            var chapter: ReaderSpeechChapter? = initialChapter
                            // The source has released its initial reference; this producer owns just
                            // the chapter currently being planned and a bounded window of chunks.
                            initialChapter = ReaderSpeechChapter(-1, emptyList())
                            while (chapter != null) {
                                ensureActive()
                                val input = chapter
                                val complete = if (input.evidence == null && liveBook != null &&
                                    input.chapter in liveBook.chapters.indices) withContext(Dispatchers.IO) {
                                    loadAiSpeechChapterSnapshot(context, liveBook, input.chapter).let {
                                        ReaderSpeechChapter(input.chapter, it.segments, it.evidence)
                                    }
                                } else input
                                val chapterSeed = seed
                                val spoken = if (legacy) input.segments else source.startingSegments(input)
                                val planned = withContext(Dispatchers.IO) {
                                    val full = if (useRoles) requireNotNull(planner).plan(complete.segments, chapterSeed) { seed = it }.toList()
                                        else aiSpeechChunks(complete.segments).map { PlannedAiSpeechChunk(it, "", null) }.toList()
                                    val sameSource = spoken.map { it.copy(roleContext = null) } ==
                                        complete.segments.map { it.copy(roleContext = null) }
                                    val playback = if (sameSource) full else if (useRoles) requireNotNull(planner).plan(spoken, chapterSeed).toList()
                                        else aiSpeechChunks(spoken).map { PlannedAiSpeechChunk(it, "", null) }.toList()
                                    val completion = if (config != null) complete.evidence?.let {
                                        AiSpeechPreparedChapterCompletion(it, chapterSeed,
                                            full.map { row -> AiSpeechCache.key(config, row.chunk.text, row.roleInstructions) }, true)
                                    } else null
                                    playback to completion
                                }
                                for ((index, plannedChunk) in planned.first.withIndex()) {
                                    ensureActive()
                                    pendingByKey.entries.removeAll { it.value.isCompleted }
                                    val key = if (bookId != null) config?.let {
                                        AiSpeechCache.key(it, plannedChunk.chunk.text, plannedChunk.roleInstructions)
                                    } else null
                                    val pending = if (key == null) downloadsScope.async(start = CoroutineStart.LAZY) {
                                        prepareChunk(plannedChunk, cacheGeneration)
                                    } else pendingByKey.getOrPut(key) { downloadsScope.async(start = CoroutineStart.LAZY) {
                                        prepareChunk(plannedChunk, cacheGeneration)
                                    } }
                                    chunks.send(QueuedChunk(plannedChunk, pending,
                                        planned.second.takeIf { index == planned.first.lastIndex }, cacheGeneration))
                                    pending.start()
                                }
                                chapter = withContext(Dispatchers.IO) { source.loadChapter(input.chapter + 1) }
                            }
                            chunks.close()
                        } catch (error: Throwable) {
                            chunks.close(error)
                        }
                    }
                    suspend fun recordCompletion(queued: QueuedChunk) {
                        val completion = queued.completion ?: return
                        if (liveBook != null && config != null && queued.cacheGeneration != null &&
                            withContext(Dispatchers.IO) { cache.recordPreparedChapterCompletion(liveBook, config,
                                completion.evidence.chapterIndex, commonRoles, completion, queued.cacheGeneration) }) onCacheChanged()
                    }
                    var spoke = false
                    for (queued in chunks) {
                        val planned = queued.planned
                        val pending = queued.audio
                        val chunk = planned.chunk
                        var failure: Exception? = null
                        val playbackFile = try { pending.await() }
                            catch (cancelled: CancellationException) { throw cancelled }
                            catch (error: Exception) {
                                if (!fallbackEnabled) throw error
                                failure = error
                                null
                            }
                        val cacheKey = config?.let { AiSpeechCache.key(it, chunk.text, planned.roleInstructions) }
                        ensureActive()
                        val segment = chunk.segment
                        val text = chunk.text
                        val offset = chunk.start
                        val end = chunk.end
                        if (playbackFile == null) {
                            playFallback(chunk, token, requireNotNull(failure), onLocation)
                            onLocation(segment, segment.offset + end)
                            spoke = true
                            recordCompletion(queued)
                            continue
                        }
                        temporary = playbackFile.takeIf { it in downloads }
                        audio = temporary
                        try { suspendCancellableCoroutine<Unit> { continuation ->
                            prepared = false
                            val current = MediaPlayer()
                            current.setAudioAttributes(readerAudioAttributes())
                            player = current
                            var lastReported = -1
                            val chunkOffset = offset
                            // Generic speech APIs return no word timings. Follow actual audio progress approximately.
                            val report = {
                                if (token == generation && player === current && prepared && !paused && current.isPlaying) {
                                    val duration = current.duration
                                    var relative = if (duration > 0) (current.currentPosition.toLong() * text.length / duration)
                                        .toInt().coerceIn(0, text.lastIndex) else 0
                                    if (relative > 0 && Character.isLowSurrogate(text[relative]) && Character.isHighSurrogate(text[relative - 1])) relative--
                                    if (relative > lastReported) {
                                        lastReported = relative
                                        onLocation(segment, segment.offset + chunkOffset + relative)
                                    }
                                }
                            }
                            reportLocation = report
                            current.setDataSource(playbackFile.absolutePath)
                            current.setOnPreparedListener {
                                if (token == generation && player === current && continuation.isActive) {
                                    prepared = true
                                    if (!paused) {
                                        it.playbackParams = PlaybackParams().setSpeed(this@AiReaderSpeech.speed)
                                        it.start(); report()
                                    }
                                    progressJob = scope.launch {
                                        while (isActive && token == generation && player === current) {
                                            delay(200)
                                            report()
                                        }
                                    }
                                }
                            }
                            current.setOnCompletionListener {
                                if (token == generation && player === current && continuation.isActive) continuation.resumeWith(Result.success(Unit))
                            }
                            current.setOnErrorListener { _, _, _ ->
                                if (token == generation && player === current && continuation.isActive) continuation.resumeWith(Result.failure(IOException("语音音频无法播放，请检查接口返回的格式")))
                                true
                            }
                            continuation.invokeOnCancellation { /* stop() releases the player on the main thread. */ }
                            current.prepareAsync()
                        } } catch (error: Exception) {
                            if (error !is CancellationException && bookId != null && cacheKey != null) withContext(Dispatchers.IO) {
                                cache.remove(bookId, cacheKey, extension)
                            }
                            throw error
                        }
                        progressJob?.cancel(); progressJob = null; reportLocation = null
                        player?.release(); player = null; prepared = false
                        temporary?.let { it.delete(); downloads -= it }; audio = null
                        temporary = null
                        onLocation(segment, segment.offset + end)
                        spoke = true
                        recordCompletion(queued)
                    }
                    producer.join()
                    require(spoke) { "当前位置没有可朗读的文字" }
                }
            } catch (cancelled: CancellationException) { throw cancelled }
              catch (error: Exception) { if (token == generation) errorState.value = error.message ?: "AI 朗读失败" }
            finally {
                source.close()
                temporary?.delete()
                downloads.forEach { it.delete() }
                if (token == generation) {
                    playingState.value = false
                    progressJob?.cancel(); progressJob = null; reportLocation = null
                    player?.release(); player = null
                    audio?.delete(); audio = null
                }
            }
        }
    }
    override fun setSpeed(speed: Float) {
        this.speed = speed.coerceIn(.5f, 2f)
        player?.takeIf { it.isPlaying }?.let { it.playbackParams = PlaybackParams().setSpeed(this.speed) }
        fallback?.setSpeed(this.speed)
    }
    override fun clearError() { errorState.value = null }
    override fun pause(): Boolean {
        if (job?.isActive != true) return false
        reportLocation?.invoke()
        paused = true
        if (prepared) player?.pause()
        if (fallbackActive) fallback?.pause()
        playingState.value = false
        return true
    }
    override fun resume(): Boolean {
        if (!paused || job?.isActive != true) return false
        if (fallbackActive) fallback?.resume()
        paused = false
        if (prepared) player?.let { it.playbackParams = PlaybackParams().setSpeed(speed); it.start(); reportLocation?.invoke() }
        playingState.value = true
        return true
    }
    override fun stop() {
        generation++
        progressJob?.cancel(); progressJob = null; reportLocation = null
        job?.cancel(); job = null
        fallback?.stop(); fallbackActive = false
        player?.release(); player = null
        prepared = false; paused = false
        audio?.delete(); audio = null
        playingState.value = false
    }
    override fun release() { stop(); fallback?.release(); scope.cancel() }
}
