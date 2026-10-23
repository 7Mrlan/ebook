package com.eyue.reader.data

import java.io.File
import java.security.MessageDigest
import java.util.UUID
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import com.eyue.reader.ui.aiSpeechChunks

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28], manifest = Config.NONE)
class AiSpeechIncrementalStatusRobolectricTest {
    private val context get() = RuntimeEnvironment.getApplication()
    private val config = AiSpeechConfig("https://example.org/v1", "key", "tts", "voice")
    private fun evidence(book: Book, text: String): AiSpeechChapterEvidence {
        val digest = MessageDigest.getInstance("SHA-256").digest("0:0:${text.length}:$text".toByteArray())
            .joinToString("") { "%02x".format(it) }
        return AiSpeechChapterEvidence(book.id, 0, book.chapters[0].id, book.contentVersion,
            listOf(AiSpeechChapterSourceEvidence(0, book.chapters[0].textPath!!, null)), digest)
    }
    private fun audio(cache: AiSpeechCache, book: Book, key: String) {
        val temporary = File.createTempFile("incremental-audio", ".mp3", context.cacheDir).apply { writeBytes(byteArrayOf(1)) }
        try { checkNotNull(cache.commit(book.id, key, "mp3", temporary, cache.generation(book.id))) }
        finally { temporary.delete() }
    }
    private class Sources(private val trusted: Boolean = true) : AiSpeechChapterSourceAccess {
        val text = mutableMapOf<String, String>()
        val versions = mutableMapOf<String, Int>()
        val reads = mutableListOf<String>()
        var afterRead: () -> Unit = {}
        fun set(path: String, value: String) { text[path] = value; versions[path] = (versions[path] ?: 0) + 1 }
        override fun readText(path: String): String { reads += path; afterRead(); return text.getValue(path) }
        override fun strongToken(path: String): String? = if (trusted) "$path:${versions.getValue(path)}" else null
    }
    private fun fakeBook(sources: Sources, count: Int): Book = Book(title = "Counted", format = BookFormat.TXT,
        mode = LibraryMode.NOVEL, chapters = (0 until count).map { chapter ->
            val path = "${UUID.randomUUID()}/$chapter"
            sources.set(path, "Chapter $chapter")
            Chapter(title = "Chapter $chapter", textPath = path)
        })
    private suspend fun prepare(book: Book, chapter: Int, sources: Sources, roleSeed: String? = null,
        speechConfig: AiSpeechConfig = config): AiSpeechPreparedChapterCompletion {
        val snapshot = loadAiSpeechChapterSnapshot(context, book, chapter, sources)
        val keys = if (speechConfig.rolePromptEnabled) AiSpeechRolePlanner(book.id, book.voiceRoles)
            .plan(snapshot.segments, roleSeed).map { AiSpeechCache.key(speechConfig, it.chunk.text, it.roleInstructions) }.toList()
        else aiSpeechChunks(snapshot.segments).map { AiSpeechCache.key(speechConfig, it.text) }.toList()
        return AiSpeechPreparedChapterCompletion(snapshot.evidence, roleSeed, keys, true)
    }

    @Test fun unchangedStatusQueryDoesNotRewriteCompletionManifest() = runBlocking {
        val text = File.createTempFile("incremental-source", ".txt", context.cacheDir).apply { writeText("Text") }
        val book = Book(title = "Unchanged", format = BookFormat.TXT, mode = LibraryMode.NOVEL,
            chapters = listOf(Chapter(title = "One", textPath = text.path)))
        val cache = AiSpeechCache(context)
        try {
            audio(cache, book, AiSpeechCache.key(config, "Text"))
            assertTrue(cache.recordChapterCompletion(book, config, 0, emptyList()))
            val hash = MessageDigest.getInstance("SHA-256").digest(book.id.toByteArray()).joinToString("") { "%02x".format(it) }
            val manifest = File(context.filesDir, "ai-speech-cache/$hash").listFiles()!!.single { it.extension == "json" }
            assertTrue(manifest.setLastModified(1_000L))
            assertEquals(setOf(0), cache.chapterCacheStatus(book, config, emptyList()).currentChapters)
            assertEquals("A status query must not rewrite completion facts", 1_000L, manifest.lastModified())
        } finally { cache.clear(book.id); text.delete() }
    }

    @Test fun oldSnapshotKeysCannotBeRecordedAgainstNewSameVersionText() {
        val text = File.createTempFile("incremental-stale", ".txt", context.cacheDir).apply { writeText("Old") }
        val book = Book(title = "Stale", format = BookFormat.TXT, mode = LibraryMode.NOVEL,
            chapters = listOf(Chapter(title = "One", textPath = text.path)))
        val cache = AiSpeechCache(context)
        try {
            val key = AiSpeechCache.key(config, "Old")
            audio(cache, book, key)
            val prepared = AiSpeechPreparedChapterCompletion(evidence(book, "Old"), null, listOf(key), completeChapter = true)
            text.writeText("New")
            assertFalse("Old keys cannot be relabeled with the current source digest",
                cache.recordPreparedChapterCompletion(book, config, 0, emptyList(), prepared, cache.generation(book.id)))
        } finally { cache.clear(book.id); text.delete() }
    }

    @Test fun suffixOnlyPreparationNeverRecordsAFullChapter() {
        val text = File.createTempFile("incremental-partial", ".txt", context.cacheDir).apply { writeText("Text") }
        val book = Book(id = UUID.randomUUID().toString(), title = "Partial", format = BookFormat.TXT,
            mode = LibraryMode.NOVEL, chapters = listOf(Chapter(title = "One", textPath = text.path)))
        val cache = AiSpeechCache(context)
        try {
            val key = AiSpeechCache.key(config, "Text")
            audio(cache, book, key)
            val prepared = AiSpeechPreparedChapterCompletion(evidence(book, "Text"), null, listOf(key), completeChapter = false)
            assertFalse("Only complete chapter preparation can establish completion",
                cache.recordPreparedChapterCompletion(book, config, 0, emptyList(), prepared, cache.generation(book.id)))
        } finally { cache.clear(book.id); text.delete() }
    }

    @Test fun trustedWarmStatusDoesNotReadTextOrRewriteAnyManifestAndStillChecksDeletedAudio() = runBlocking {
        val sources = Sources()
        val book = fakeBook(sources, 6)
        val cache = AiSpeechCache(context, sources)
        try {
            for (chapter in book.chapters.indices) {
                val prepared = prepare(book, chapter, sources)
                prepared.keys.forEach { audio(cache, book, it) }
                assertTrue(cache.recordPreparedChapterCompletion(book, config, chapter, emptyList(), prepared, cache.generation(book.id)))
            }
            val hash = MessageDigest.getInstance("SHA-256").digest(book.id.toByteArray()).joinToString("") { "%02x".format(it) }
            val manifests = File(context.filesDir, "ai-speech-cache/$hash").listFiles()!!.filter { it.extension == "json" }
            manifests.forEach { assertTrue(it.setLastModified(1_000L)) }
            sources.reads.clear()
            val warm = cache.chapterCacheStatus(book, config, emptyList())
            assertEquals(book.chapters.indices.toSet(), warm.currentChapters)
            assertTrue(warm.complete)
            assertTrue("No text is retained to replan: a warm query must use only chapter evidence", sources.reads.isEmpty())
            assertTrue(manifests.all { it.lastModified() == 1_000L })
            val deletedKey = AiSpeechCache.key(config, sources.text.getValue(book.chapters.last().textPath!!))
            cache.remove(book.id, deletedKey, "mp3")
            assertEquals(book.chapters.indices.toList().dropLast(1).toSet(), cache.chapterCacheStatus(book, config, emptyList()).currentChapters)
            assertFalse(cache.chapterCacheStatus(book, config, emptyList()).complete)
            assertTrue(sources.reads.isEmpty())
        } finally { cache.clear(book.id) }
    }

    @Test fun changedPrefixInvalidatesSuccessorSeedEvenWhenItsTextAndContentVersionAreUnchanged() = runBlocking {
        val sources = Sources()
        val original = fakeBook(sources, 2)
        val book = original.copy(voiceRoles = listOf(BookVoiceRole("张三", "张三", "男声", id = "zhang"),
            BookVoiceRole("李四", "李四", "男声", id = "li")))
        sources.set(book.chapters[0].textPath!!, "张三说：“你好。”")
        sources.set(book.chapters[1].textPath!!, "“继续。”")
        val enabled = AiSpeechConfig.fromJson(config.toJson().put("rolePromptEnabled", true))
        val cache = AiSpeechCache(context, sources)
        try {
            for (chapter in book.chapters.indices) {
                val prepared = prepare(book, chapter, sources, if (chapter == 0) null else "zhang", enabled)
                prepared.keys.forEach { audio(cache, book, it) }
                assertTrue(cache.recordPreparedChapterCompletion(book, enabled, chapter, emptyList(), prepared, cache.generation(book.id)))
            }
            assertEquals(setOf(0, 1), cache.chapterCacheStatus(book, enabled, emptyList()).currentChapters)
            sources.reads.clear()
            assertEquals(setOf(0, 1), cache.chapterCacheStatus(book, enabled, emptyList()).currentChapters)
            assertTrue("Warm role continuity must reuse seed evidence without a source/plan pass", sources.reads.isEmpty())
            sources.set(book.chapters[0].textPath!!, "李四说：“你好。”")
            assertEquals(emptySet<Int>(), cache.chapterCacheStatus(book, enabled, emptyList()).currentChapters)
            assertTrue(sources.reads.contains(book.chapters[0].textPath))
        } finally { cache.clear(book.id) }
    }

    @Test fun preparedCompletionWithUnknownVersionsReadsEachTargetOnceWithoutScanningItsPrefix() = runBlocking {
        val sources = Sources(trusted = false)
        val book = fakeBook(sources, 12)
        val cache = AiSpeechCache(context, sources)
        try {
            val prepared = book.chapters.indices.map { prepare(book, it, sources) }
            prepared.flatMap { it.keys }.forEach { audio(cache, book, it) }
            sources.reads.clear()
            prepared.forEachIndexed { chapter, completion ->
                assertTrue(cache.recordPreparedChapterCompletion(book, config, chapter, emptyList(), completion, cache.generation(book.id)))
            }
            assertEquals(book.chapters.map { it.textPath }, sources.reads)
            sources.reads.clear()
            assertEquals(book.chapters.indices.toSet(), cache.chapterCacheStatus(book, config, emptyList()).currentChapters)
            assertEquals("Unknown sources are freshly validated once per chapter", book.chapters.map { it.textPath }, sources.reads)
        } finally { cache.clear(book.id) }
    }

    @Test fun clearingDuringUnknownSourceValidationCannotPublishOldPreparedCompletion() = runBlocking {
        val sources = Sources(trusted = false)
        val book = fakeBook(sources, 1)
        val cache = AiSpeechCache(context, sources)
        try {
            val prepared = prepare(book, 0, sources)
            prepared.keys.forEach { audio(cache, book, it) }
            val generation = cache.generation(book.id)
            sources.afterRead = { cache.clear(book.id) }
            assertFalse(cache.recordPreparedChapterCompletion(book, config, 0, emptyList(), prepared, generation))
            assertEquals(0L, cache.bytes(book.id))
            assertEquals(AiSpeechChapterCacheStatus(), cache.chapterCacheStatus(book, config, emptyList()))
        } finally { cache.clear(book.id) }
    }

    @Test fun rawAudioWithoutCompletionRecordDoesNotTriggerDiscoveryPlanning() = runBlocking {
        val sources = Sources()
        val book = fakeBook(sources, 3)
        val cache = AiSpeechCache(context, sources)
        try {
            audio(cache, book, AiSpeechCache.key(config, sources.text.getValue(book.chapters[0].textPath!!)))
            sources.reads.clear()
            assertEquals(AiSpeechChapterCacheStatus(), cache.chapterCacheStatus(book, config, emptyList()))
            assertTrue("A crash before completion cannot turn a badge query into a generator", sources.reads.isEmpty())
        } finally { cache.clear(book.id) }
    }
}
