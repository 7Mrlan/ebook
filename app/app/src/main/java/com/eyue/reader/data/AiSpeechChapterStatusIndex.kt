package com.eyue.reader.data

import com.eyue.reader.ui.aiSpeechChunks
import java.io.IOException

/** Only digests and role continuity survive a query; chapter text is owned by its short-lived query. */
internal class AiSpeechChapterStatusIndex {
    private data class Summary(val evidence: AiSpeechChapterEvidence, val readable: Boolean)
    private data class Seed(val roles: String, val evidence: AiSpeechChapterEvidence, val incoming: String?, val outgoing: String?)
    private var summaries = emptyMap<Int, Summary>()
    private var seeds = emptyMap<Int, Seed>()
    private var revision = 0L

    fun query(book: Book, common: List<BookVoiceRole>, roles: String, access: AiSpeechChapterSourceAccess,
        checkActive: () -> Unit): Query = synchronized(this) {
        Query(book, common, roles, access, checkActive)
    }

    fun rememberCompletion(evidence: AiSpeechChapterEvidence) = synchronized(this) {
        summaries = summaries + (evidence.chapterIndex to Summary(evidence, true))
        revision++
    }

    internal inner class Query internal constructor(
        private val book: Book,
        private val common: List<BookVoiceRole>,
        private val roles: String,
        private val access: AiSpeechChapterSourceAccess,
        private val checkActive: () -> Unit,
    ) {
        // query() constructs under the index lock; private checkpoint types stay inside the index.
        private val workingSummaries = summaries.toMutableMap()
        private val workingSeeds = seeds.toMutableMap()
        private val baseRevision = revision
        private val observed = mutableMapOf<Int, Summary>()
        private val snapshots = LinkedHashMap<Int, AiSpeechChapterSnapshot>(4, .75f, true)
        private var seedCursor = 0
        private var previousSeed: String? = null
        private val startSeeds = mutableMapOf<Int, String?>()

        fun acceptManifestEvidence(evidence: AiSpeechChapterEvidence) {
            if (evidence.chapterIndex !in observed && evidence.matchesChapter(book, evidence.chapterIndex) &&
                evidence.hasCurrentStrongTokens(access, checkActive)) {
                workingSummaries[evidence.chapterIndex] = Summary(evidence, true)
            }
        }

        fun evidence(index: Int): AiSpeechChapterEvidence = summary(index).evidence
        fun readable(index: Int): Boolean = summary(index).readable

        private fun snapshot(index: Int): AiSpeechChapterSnapshot {
            val result = snapshots.getOrPut(index) { readAiSpeechChapterSnapshot(book, index, access, checkActive) }
            while (snapshots.size > 2) snapshots.remove(snapshots.entries.first().key)
            return result
        }

        private fun summary(index: Int): Summary = observed.getOrPut(index) {
            checkActive()
            val old = workingSummaries[index]
            if (old != null && old.evidence.matchesChapter(book, index) && old.evidence.hasCurrentStrongTokens(access, checkActive)) old
            else snapshot(index).let { fresh ->
                Summary(fresh.evidence, aiSpeechChunks(fresh.segments).any()).also { workingSummaries[index] = it }
            }
        }

        fun seedBefore(index: Int): String? {
            while (seedCursor < index) {
                checkActive()
                val evidence = evidence(seedCursor)
                val old = workingSeeds[seedCursor]
                val next = if (old != null && old.roles == roles && old.evidence == evidence && old.incoming == previousSeed) old.outgoing
                else AiSpeechRolePlanner(book.id, book.voiceRoles, common, checkActive)
                    .seedRoleId(snapshot(seedCursor).segments, previousSeed)
                workingSeeds[seedCursor] = Seed(roles, evidence, previousSeed, next)
                startSeeds[seedCursor] = previousSeed
                previousSeed = next
                seedCursor++
            }
            return if (index == seedCursor) previousSeed else startSeeds[index]
        }

        fun publish() {
            checkActive()
            // A stat-only hit is trustworthy only while all evidence observed by this query still matches.
            for (summary in observed.values) for (source in summary.evidence.sources) {
                checkActive()
                if (source.strongToken != null && access.strongToken(source.path) != source.strongToken)
                    throw IOException("朗读正文已变化，请重试")
            }
            synchronized(this@AiSpeechChapterStatusIndex) {
                // A concurrent completion/query owns newer index state. This query can return its
                // validated result, but must not replace that newer owner's reusable checkpoint.
                if (revision == baseRevision) {
                    summaries = workingSummaries.filterKeys { it in book.chapters.indices }.toMap()
                    seeds = workingSeeds.filterKeys { it in book.chapters.indices }.toMap()
                    revision++
                }
            }
        }
    }

    companion object {
        // Cache at most a few open books. The registry owns no source text or planned chunks.
        private val books = LinkedHashMap<String, AiSpeechChapterStatusIndex>(16, .75f, true)
        fun forBook(namespace: String, bookId: String): AiSpeechChapterStatusIndex = synchronized(books) {
            val result = books.getOrPut("$namespace:$bookId") { AiSpeechChapterStatusIndex() }
            while (books.size > 8) books.remove(books.entries.first().key)
            result
        }
        fun clearBook(namespace: String, bookId: String) = synchronized(books) { books.remove("$namespace:$bookId"); Unit }
    }
}
