package com.eyue.reader.data

import android.content.Context
import android.util.AtomicFile
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.security.MessageDigest
import org.json.JSONArray
import org.json.JSONObject

data class AiSpeechChapterCacheStatus(val currentChapters: Set<Int> = emptySet(), val otherChapters: Set<Int> = emptySet(),
    val complete: Boolean = false)

/** Completed audio is kept per book; no API credentials or readable text are stored in its filenames. */
class AiSpeechCache private constructor(private val context: Context, private val sourceAccess: AiSpeechChapterSourceAccess,
    private val indexNamespace: String) {
    constructor(context: Context) : this(context, AndroidAiSpeechChapterSourceAccess(context), context.filesDir.absolutePath)
    internal constructor(context: Context, sourceAccess: AiSpeechChapterSourceAccess) :
        this(context, sourceAccess, "${context.filesDir.absolutePath}:${System.identityHashCode(sourceAccess)}")
    private val root = File(context.filesDir, "ai-speech-cache")
    private fun directory(bookId: String) = File(root, digest(bookId.toByteArray(Charsets.UTF_8)))
    internal fun generation(bookId: String): Long = synchronized(lock) { generations[directory(bookId).absolutePath] ?: 0L }
    internal fun find(bookId: String, key: String, extension: String): File? = synchronized(lock) {
        File(directory(bookId), "$key.$extension").takeIf { it.isFile && it.length() > 0 }
    }
    internal fun remove(bookId: String, key: String, extension: String) = synchronized(lock) {
        File(directory(bookId), "$key.$extension").delete()
        Unit
    }
    internal fun commit(bookId: String, key: String, extension: String, temporary: File, generation: Long,
                        overwrite: Boolean = false): File? = synchronized(lock) {
        val directory = directory(bookId)
        if ((generations[directory.absolutePath] ?: 0L) != generation) return@synchronized null
        require(temporary.isFile && temporary.length() > 0) { "AI 语音没有返回音频" }
        require(directory.isDirectory || directory.mkdirs()) { "无法保存 AI 语音缓存" }
        val target = File(directory, "$key.$extension")
        if (!overwrite && target.isFile && target.length() > 0) { temporary.delete(); return@synchronized target }
        if (overwrite) {
            try { Files.move(temporary.toPath(), target.toPath(), StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING) }
            catch (error: IOException) { throw IOException("无法原子更新 AI 语音缓存，原音频已保留", error) }
        } else check(temporary.renameTo(target)) { "无法保存 AI 语音缓存" }
        target
    }
    fun bytes(bookId: String): Long = synchronized(lock) {
        directory(bookId).listFiles()?.sumOf { if (it.isFile) it.length() else 0L } ?: 0L
    }
    /** Inspect the current text and actual audio, so partial, edited or cleared chapters never get a badge. */
    suspend fun completedChapters(book: Book, config: AiSpeechConfig): Set<Int> = chapterCacheStatus(book, config).currentChapters

    /** Badges inspect recorded completion; raw audio without a manifest remains unconfirmed after a crash. */
    suspend fun chapterCacheStatus(book: Book, config: AiSpeechConfig?,
        commonRoles: List<BookVoiceRole>? = null): AiSpeechChapterCacheStatus = withContext(Dispatchers.IO) {
        if (book.mode != LibraryMode.NOVEL || book.cloudOnly || !directory(book.id).isDirectory) return@withContext AiSpeechChapterCacheStatus()
        val expectedGeneration = generation(book.id)
        val common = commonRoles ?: LibraryRepository(context).load().commonVoiceRoles
        val current = mutableSetOf<Int>()
        val other = mutableSetOf<Int>()
        val indices = book.chapters.indices.toSet()
        val active = currentCoroutineContext()
        val index = AiSpeechChapterStatusIndex.forBook(indexNamespace, book.id)
        val query = index.query(book, common, roleScope(book, true, common), sourceAccess) { active.ensureActive() }
        val manifests = synchronized(lock) { directory(book.id).listFiles()?.filter { it.name.startsWith("chapter-") && it.extension == "json" }.orEmpty() }
        val rows = manifests.mapNotNull { file ->
            active.ensureActive()
            synchronized(lock) { runCatching { JSONObject(AtomicFile(file).readFully().toString(Charsets.UTF_8)) }.getOrNull() }
        }.sortedBy { it.optInt("chapter", -1) }
        val configuration = config?.let(::configurationIdentity)
        for (row in rows) {
            active.ensureActive()
            val chapter = row.optInt("chapter", -1)
            if (chapter !in indices || row.optInt("version", -1) != book.contentVersion) continue
            val roleEnabled = row.optBoolean("rolePromptEnabled")
            if (row.optString("roles") != roleScope(book, roleEnabled, common)) continue
            try {
                val extension = row.optString("extension").takeIf { it in setOf("wav", "mp3") } ?: continue
                val keys = row.optJSONArray("keys") ?: continue
                if (keys.length() == 0 || !(0 until keys.length()).all { offset ->
                    val key = keys.getString(offset)
                    key.matches(Regex("[0-9a-f]{64}")) && find(book.id, key, extension) != null
                }) continue
                val recordedEvidence = rowEvidence(row, book)
                if (row.has("sources") && (recordedEvidence == null || !recordedEvidence.matchesChapter(book, chapter))) continue
                recordedEvidence?.let(query::acceptManifestEvidence)
                val evidence = query.evidence(chapter)
                if (row.optString("source") != evidence.sourceDigest) continue
                if (roleEnabled && row.optString("seed") != query.seedBefore(chapter).orEmpty()) continue
                if (row.optString("configuration") == configuration) current += chapter else other += chapter
            } catch (cancelled: kotlinx.coroutines.CancellationException) { throw cancelled }
              catch (_: IOException) { }
              catch (_: org.json.JSONException) { }
        }
        val complete = current.isNotEmpty() && indices.all { chapter ->
            active.ensureActive()
            chapter in current || try { !query.readable(chapter) }
                catch (cancelled: kotlinx.coroutines.CancellationException) { throw cancelled }
                catch (_: IOException) { false }
        }
        synchronized(lock) {
            active.ensureActive()
            if (generation(book.id) != expectedGeneration) AiSpeechChapterCacheStatus()
            else {
                query.publish()
                AiSpeechChapterCacheStatus(current, other - current, complete)
            }
        }
    }

    /** Live narration calls this after the final chunk. Partial chapters can never create a completion record. */
    suspend fun recordChapterCompletion(book: Book, config: AiSpeechConfig, chapterIndex: Int,
        commonRoles: List<BookVoiceRole>? = null): Boolean = withContext(Dispatchers.IO) {
        if (book.mode != LibraryMode.NOVEL || book.cloudOnly || chapterIndex !in book.chapters.indices) return@withContext false
        val expectedGeneration = generation(book.id)
        val common = commonRoles ?: if (config.rolePromptEnabled) LibraryRepository(context).load().commonVoiceRoles else emptyList()
        val seed = aiSpeechChapterSeeds(book, config, setOf(chapterIndex), common)[chapterIndex]
        val active = currentCoroutineContext()
        val snapshot = loadAiSpeechChapterSnapshot(context, book, chapterIndex, sourceAccess)
        val planned = if (config.rolePromptEnabled) AiSpeechRolePlanner(book.id, book.voiceRoles, common) { active.ensureActive() }
            .plan(snapshot.segments, seed) else com.eyue.reader.ui.aiSpeechChunks(snapshot.segments)
            .map { active.ensureActive(); PlannedAiSpeechChunk(it, "", null) }
        val keys = planned
            .map { key(config, it.chunk.text, it.roleInstructions) }.toList()
        recordPreparedChapterCompletion(book, config, chapterIndex, common,
            AiSpeechPreparedChapterCompletion(snapshot.evidence, seed, keys, true), expectedGeneration)
    }

    internal fun recordPreparedChapterCompletion(book: Book, config: AiSpeechConfig, chapterIndex: Int,
        commonRoles: List<BookVoiceRole>, prepared: AiSpeechPreparedChapterCompletion, expectedGeneration: Long): Boolean {
        if (book.mode != LibraryMode.NOVEL || book.cloudOnly || !prepared.completeChapter || prepared.keys.isEmpty() ||
            !prepared.evidence.matchesChapter(book, chapterIndex) || generation(book.id) != expectedGeneration) return false
        val evidence = prepared.evidence
        if (!evidence.hasCurrentStrongTokens(sourceAccess)) {
            val fresh = readAiSpeechChapterSnapshot(book, chapterIndex, sourceAccess)
            if (fresh.evidence.sourceDigest != evidence.sourceDigest) return false
        }
        val extension = if (config.protocol == SpeechApiProtocol.MIMO) "wav" else "mp3"
        val row = JSONObject().put("chapter", chapterIndex).put("chapterId", evidence.chapterId).put("version", book.contentVersion)
            .put("configuration", configurationIdentity(config)).put("source", evidence.sourceDigest)
            .put("sources", JSONArray(evidence.sources.map { source -> JSONObject().put("page", source.page).put("path", source.path)
                .put("token", source.strongToken ?: JSONObject.NULL) }))
            .put("rolePromptEnabled", config.rolePromptEnabled).put("roles", rolesDigest(book, config, commonRoles))
            .put("seed", prepared.seedRoleId.orEmpty()).put("extension", extension).put("keys", JSONArray(prepared.keys))
        return synchronized(lock) {
            if (generation(book.id) != expectedGeneration || prepared.keys.any { !it.matches(Regex("[0-9a-f]{64}")) || find(book.id, it, extension) == null }) return@synchronized false
            if (evidence.sources.any { it.strongToken != null && sourceAccess.strongToken(it.path) != it.strongToken }) return@synchronized false
            val directory = directory(book.id)
            if (!directory.isDirectory) return@synchronized false
            val identity = digest((row.getString("configuration") + ":" + book.contentVersion + ":" + row.getString("roles") + ":" + chapterIndex).toByteArray(Charsets.UTF_8))
            val file = AtomicFile(File(directory, "chapter-$identity.json"))
            val stream = file.startWrite()
            try { stream.write(row.toString().toByteArray(Charsets.UTF_8)); file.finishWrite(stream) }
            catch (error: Throwable) { file.failWrite(stream); throw error }
            AiSpeechChapterStatusIndex.forBook(indexNamespace, book.id).rememberCompletion(evidence)
            true
        }
    }

    internal fun recordPlannedChapterCompletion(book: Book, config: AiSpeechConfig, chapter: Int,
        commonRoles: List<BookVoiceRole>, seedRoleId: String?, keys: List<String>, expectedGeneration: Long): Boolean {
        val snapshot = readAiSpeechChapterSnapshot(book, chapter, sourceAccess)
        return recordPreparedChapterCompletion(book, config, chapter, commonRoles,
            AiSpeechPreparedChapterCompletion(snapshot.evidence, seedRoleId, keys, true), expectedGeneration)
    }
    /** In-flight requests that started before this clear cannot write their audio back. */
    fun clear(bookId: String) = synchronized(lock) {
        val directory = directory(bookId)
        generations[directory.absolutePath] = (generations[directory.absolutePath] ?: 0L) + 1L
        AiSpeechChapterStatusIndex.clearBook(indexNamespace, bookId)
        directory.listFiles()?.forEach { it.delete() }
        directory.delete()
        Unit
    }
    companion object {
        private val lock = Any()
        private val generations = mutableMapOf<String, Long>()
        private fun digest(bytes: ByteArray) = MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }
        internal fun rolesDigest(book: Book, config: AiSpeechConfig, commonRoles: List<BookVoiceRole> = emptyList()): String =
            roleScope(book, config.rolePromptEnabled, commonRoles)
        private fun roleScope(book: Book, enabled: Boolean, commonRoles: List<BookVoiceRole>): String = if (!enabled) "disabled" else
            digest(JSONObject().put("book", JSONArray(book.voiceRoles.map { it.toJson() }))
                .put("common", JSONArray(commonRoles.map { it.toJson() })).toString().toByteArray(Charsets.UTF_8))
        internal fun configurationIdentity(config: AiSpeechConfig): String = digest((key(config, "") + ":" + config.rolePromptEnabled).toByteArray(Charsets.UTF_8))
        private fun rowEvidence(row: JSONObject, book: Book): AiSpeechChapterEvidence? {
            val sources = row.optJSONArray("sources") ?: return null
            return runCatching {
                AiSpeechChapterEvidence(book.id, row.getInt("chapter"), row.getString("chapterId"), row.getInt("version"),
                    (0 until sources.length()).map { offset -> sources.getJSONObject(offset).let { source ->
                        AiSpeechChapterSourceEvidence(source.getInt("page"), source.getString("path"),
                            if (source.isNull("token")) null else source.getString("token"))
                    } }, row.getString("source"))
            }.getOrNull()
        }
        internal fun key(config: AiSpeechConfig, text: String, roleInstructions: String = ""): String = digest(
            (config.protocol.name + "\n" + config.endpoint + "\n").toByteArray(Charsets.UTF_8) + config.request(text, roleInstructions))
    }
}
