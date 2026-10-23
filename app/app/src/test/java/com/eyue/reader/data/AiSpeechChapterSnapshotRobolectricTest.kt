package com.eyue.reader.data

import com.eyue.reader.ui.ReaderSpeechSegment
import java.io.IOException
import java.security.MessageDigest
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28], manifest = Config.NONE)
class AiSpeechChapterSnapshotRobolectricTest {
    private val context get() = RuntimeEnvironment.getApplication()
    private fun book(chapter: Chapter) = Book(title = "Evidence", format = BookFormat.TXT,
        mode = LibraryMode.NOVEL, chapters = listOf(chapter))
    private class Sources(val text: Map<String, String>, var token: String? = "strong-v1") : AiSpeechChapterSourceAccess {
        val reads = mutableListOf<String>()
        var afterRead: () -> Unit = {}
        override fun readText(path: String): String { reads += path; afterRead(); return text.getValue(path) }
        override fun strongToken(path: String): String? = token
    }

    @Test fun fullChapterSnapshotBindsExistingDigestToOrderedPagePaths() = runBlocking {
        val book = book(Chapter(title = "PDF", pages = listOf(PageSource("image-a", textPath = "a"),
            PageSource("image-gap"), PageSource("image-b", textPath = "b"))))
        val sources = Sources(mapOf("a" to "First", "b" to "Second"))
        val result = runCatching { loadAiSpeechChapterSnapshot(context, book, 0, sources) }
        assertTrue("Snapshot must load complete chapter evidence: ${result.exceptionOrNull()}", result.isSuccess)
        val snapshot = result.getOrThrow()
        assertEquals(listOf(ReaderSpeechSegment(0, 0, 0, "First"), ReaderSpeechSegment(0, 2, 0, "Second")), snapshot.segments)
        assertEquals(listOf("a", "b"), sources.reads)
        assertEquals(listOf(AiSpeechChapterSourceEvidence(0, "a", "strong-v1"), AiSpeechChapterSourceEvidence(2, "b", "strong-v1")), snapshot.evidence.sources)
        val expectedDigest = MessageDigest.getInstance("SHA-256").digest("0:0:5:First2:0:6:Second".toByteArray())
            .joinToString("") { "%02x".format(it) }
        assertEquals(expectedDigest, snapshot.evidence.sourceDigest)
        assertEquals(book.id, snapshot.evidence.bookId)
        assertEquals(book.chapters[0].id, snapshot.evidence.chapterId)
        assertEquals(book.contentVersion, snapshot.evidence.contentVersion)
    }

    @Test fun unknownVersionIsExplicitRatherThanInventingATrustedTimestamp() = runBlocking {
        val sources = Sources(mapOf("chapter" to "Text"), token = null)
        val result = runCatching { loadAiSpeechChapterSnapshot(context, book(Chapter(title = "One", textPath = "chapter")), 0, sources) }
        assertTrue("Unknown source should be readable with untrusted evidence", result.isSuccess)
        assertNull(result.getOrThrow().evidence.sources.single().strongToken)
    }

    @Test fun changingSourceDuringReadCannotPublishEvidence() = runBlocking {
        val sources = Sources(mapOf("chapter" to "Old"))
        sources.afterRead = { sources.token = "strong-v2" }
        val result = runCatching { loadAiSpeechChapterSnapshot(context, book(Chapter(title = "One", textPath = "chapter")), 0, sources) }
        assertTrue("A changed source is an IO failure", result.exceptionOrNull() is IOException)
    }

    @Test fun readFailureRemainsAFailureInsteadOfAnEmptyChapter() = runBlocking {
        val access = object : AiSpeechChapterSourceAccess {
            override fun readText(path: String): String = throw IOException("missing")
            override fun strongToken(path: String): String? = null
        }
        val result = runCatching { loadAiSpeechChapterSnapshot(context, book(Chapter(title = "One", textPath = "missing")), 0, access) }
        assertTrue("Read failure must remain visible", result.exceptionOrNull() is IOException)
    }

    @Test fun cancellationIsNotConvertedToAReadFailure() = runBlocking {
        val access = object : AiSpeechChapterSourceAccess {
            override fun readText(path: String): String = throw CancellationException("stopped")
            override fun strongToken(path: String): String? = null
        }
        val result = runCatching { loadAiSpeechChapterSnapshot(context, book(Chapter(title = "One", textPath = "chapter")), 0, access) }
        assertTrue("Cancellation must propagate unchanged", result.exceptionOrNull() is CancellationException)
    }
}
