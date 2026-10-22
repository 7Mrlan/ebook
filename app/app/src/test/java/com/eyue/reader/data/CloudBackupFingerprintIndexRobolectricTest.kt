package com.eyue.reader.data

import java.io.File
import kotlinx.coroutines.CancellationException
import org.junit.After
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28], manifest = Config.NONE)
class CloudBackupFingerprintIndexRobolectricTest {
    private val repository = LibraryRepository(RuntimeEnvironment.getApplication())
    private val directory = File(RuntimeEnvironment.getApplication().cacheDir,
        "fingerprint-index-${java.util.UUID.randomUUID()}").apply { mkdirs() }
    private var now = 1_000L
    private val calls = mutableMapOf<String, Int>()
    private val inputs = mutableListOf<Pair<LibraryState, Book>>()

    @After fun cleanUp() { directory.deleteRecursively() }

    private fun book(id: String, mode: LibraryMode = LibraryMode.NOVEL): Book {
        val text = File(directory, "$id.txt").apply { writeText("正文 $id") }
        return Book(id = id, title = id, format = BookFormat.TXT, mode = mode,
            cloudEnabled = true, addedAt = 100,
            chapters = (0 until 32).map { Chapter(id = "$id-$it", title = "第 $it 章", textPath = text.path) })
    }

    private fun index(compute: ((LibraryState, Book, () -> Unit) -> String)? = null): CloudBackupFingerprintIndex =
        CloudBackupFingerprintIndex(repository, clock = { now }, compute = compute ?: { state, book, check ->
            check()
            calls[book.id] = calls.getOrDefault(book.id, 0) + 1
            inputs += state to book
            cloudBackupFingerprint(repository, state, book).also { check() }
        })

    private fun warm(index: CloudBackupFingerprintIndex, state: LibraryState, epoch: Long = 0): Map<String, String> {
        val candidate = index.scan(state, epoch)
        assertTrue(index.commit(candidate))
        return candidate.fingerprints
    }

    @Test fun oneBookProgressRecomputesOnlyThatBookWithTheRealFreshAlgorithm() {
        val a = book("progress-a")
        val b = book("progress-b")
        val state = LibraryState(books = listOf(a, b))
        val index = index()
        warm(index, state)
        val changed = state.copy(books = listOf(a.copy(characterOffset = 24, progress = .4f), b))
        val actual = warm(index, changed)
        assertEquals(cloudBackupFingerprint(repository, changed, changed.books.first()), actual[a.id])
        assertEquals(mapOf(a.id to 2, b.id to 1), calls)
    }

    @Test fun unrelatedTimesSkinAndHistoryObservationsDoNotRecomputeWithinTtl() {
        val a = book("unrelated")
        val state = LibraryState(books = listOf(a))
        val index = index()
        val original = warm(index, state)
        val changed = state.copy(readingSeconds = 999, appSkin = AppSkin.PIXEL,
            books = listOf(a.copy(lastReadAt = 900, cloudBackupAt = 800)))
        assertEquals(original, warm(index, changed))
        assertEquals(original, warm(index, changed))
        assertEquals(mapOf(a.id to 1), calls)
    }

    @Test fun annotationsRolesAndContentVersionInvalidateOnlyTheirOwningBook() {
        val a = book("records-a")
        val b = book("records-b")
        var state = LibraryState(books = listOf(a, b))
        val index = index()
        warm(index, state)
        state = state.copy(annotations = listOf(Annotation(id = "note", bookId = b.id,
            chapterIndex = 0, pageIndex = 0, note = "修改笔记")))
        warm(index, state)
        state = state.copy(books = listOf(a.copy(voiceRoles = listOf(
            BookVoiceRole(name = "角色", nameRegex = "角色", voice = "低沉"))), b))
        warm(index, state)
        state = state.copy(books = listOf(state.books.first(), b.copy(contentVersion = 2)))
        warm(index, state)
        assertEquals(mapOf(a.id to 2, b.id to 3), calls)
    }

    @Test fun selectedModeSettingsInvalidateOnlyBooksUsingThoseSettings() {
        val novel = book("settings-novel")
        val comic = book("settings-comic", LibraryMode.COMIC)
        var state = LibraryState(books = listOf(novel, comic))
        val index = index()
        warm(index, state)
        state = state.copy(settings = state.settings.copy(fontSize = 25f))
        warm(index, state)
        assertEquals(mapOf(novel.id to 2, comic.id to 1), calls)
        state = state.copy(comicSettings = state.comicSettings.copy(lineHeight = 2f))
        warm(index, state)
        assertEquals(mapOf(novel.id to 2, comic.id to 2), calls)
    }

    @Test fun renamingOneGroupInvalidatesOnlyItsMembers() {
        val group = ShelfGroup(id = "group", name = "原分组", mode = LibraryMode.NOVEL)
        val other = ShelfGroup(id = "other", name = "其他", mode = LibraryMode.NOVEL)
        val a = book("group-a").copy(groupId = group.id)
        val b = book("group-b").copy(groupId = other.id)
        val state = LibraryState(books = listOf(a, b), groups = listOf(group, other))
        val index = index()
        warm(index, state)
        warm(index, state.copy(groups = listOf(group.copy(name = "新分组"), other)))
        assertEquals(mapOf(a.id to 2, b.id to 1), calls)
    }

    @Test fun computationReceivesOnlyThisBooksSortedNotesAndExactGroupWithoutChangingFreshBytes() {
        val group = ShelfGroup(id = "scope-group", name = "分组", mode = LibraryMode.NOVEL)
        val a = book("scope-a").copy(groupId = group.id)
        val b = book("scope-b")
        val notes = listOf(Annotation(id = "z", bookId = a.id, chapterIndex = 0, pageIndex = 0),
            Annotation(id = "other", bookId = b.id, chapterIndex = 0, pageIndex = 0),
            Annotation(id = "a", bookId = a.id, chapterIndex = 1, pageIndex = 0))
        val state = LibraryState(books = listOf(a, b), annotations = notes, groups = listOf(group,
            ShelfGroup(id = "unused", name = "无关", mode = LibraryMode.COMIC)))
        val actual = warm(index(), state)
        inputs.forEach { (view, book) ->
            assertTrue(view.annotations.all { it.bookId == book.id })
            assertEquals(view.annotations.sortedBy { it.id }, view.annotations)
            assertEquals(state.groups.filter { it.id == book.groupId }, view.groups)
            assertEquals(cloudBackupFingerprint(repository, state, book), actual[book.id])
        }
    }

    @Test fun duplicateGroupIdsKeepTheFirstMatchAndEqualAnnotationIdsKeepTheirOriginalOrder() {
        val first = ShelfGroup(id = "duplicate", name = "第一个", mode = LibraryMode.NOVEL)
        val second = first.copy(name = "第二个")
        val a = book("duplicates").copy(groupId = first.id)
        val firstNote = Annotation(id = "same-id", bookId = a.id, chapterIndex = 0,
            pageIndex = 0, note = "先出现")
        val secondNote = firstNote.copy(note = "后出现")
        val state = LibraryState(books = listOf(a), groups = listOf(first, second),
            annotations = listOf(firstNote, secondNote))
        val index = index()
        val original = warm(index, state)
        assertEquals(cloudBackupFingerprint(repository, state, a), original[a.id])
        assertEquals(listOf(firstNote, secondNote), inputs.single().first.annotations)
        assertEquals(listOf(first), inputs.single().first.groups)
        assertEquals(original, warm(index, state.copy(groups = listOf(first, second.copy(name = "无关修改")))))
        assertEquals(1, calls[a.id])
        val reordered = state.copy(annotations = listOf(secondNote, firstNote))
        assertEquals(cloudBackupFingerprint(repository, reordered, a), warm(index, reordered)[a.id])
        assertEquals(2, calls[a.id])
    }

    @Test fun ttlRevalidatesExternalFileChangesOnTheNextObservationAndForceBypassesTtl() {
        val a = book("external")
        val state = LibraryState(books = listOf(a))
        val index = index()
        val original = warm(index, state)
        File(a.chapters.first().textPath!!).appendText(" 外部改动")
        now += 29_999
        assertEquals(original, warm(index, state))
        assertEquals(1, calls[a.id])
        now++
        val refreshed = warm(index, state)
        assertNotEquals(original[a.id], refreshed[a.id])
        assertEquals(cloudBackupFingerprint(repository, state, a), refreshed[a.id])
        assertEquals(2, calls[a.id])
        warm(index, state, epoch = 1)
        assertEquals(3, calls[a.id])
        warm(index, state, epoch = 1)
        assertEquals(3, calls[a.id])
    }

    @Test fun defaultComputePreservesFreshFingerprintAndCloudEligibility() {
        val a = book("default")
        val local = book("local").copy(cloudEnabled = false)
        val remote = book("remote").copy(cloudOnly = true)
        val state = LibraryState(books = listOf(a, local, remote))
        val actual = warm(CloudBackupFingerprintIndex(repository, clock = { now }), state)
        assertEquals(mapOf(a.id to cloudBackupFingerprint(repository, state, a)), actual)
    }

    @Test fun deletionAndCloudEligibilityRemoveEntriesSoReaddingRequiresFreshComputation() {
        val a = book("removed-a")
        val b = book("removed-b")
        val state = LibraryState(books = listOf(a, b))
        val index = index()
        warm(index, state)
        assertEquals(setOf(b.id), warm(index, state.copy(books = listOf(b))).keys)
        warm(index, state)
        assertEquals(mapOf(a.id to 2, b.id to 1), calls)
        warm(index, state.copy(books = listOf(a.copy(cloudEnabled = false), b)))
        warm(index, state)
        assertEquals(mapOf(a.id to 3, b.id to 1), calls)
    }

    @Test fun uncommittedCandidateCannotRefreshTtlOrReplaceTheCommittedDependencies() {
        val a = book("uncommitted")
        val state = LibraryState(books = listOf(a))
        val index = index()
        val original = warm(index, state)
        now += 20_000
        index.scan(state.copy(books = listOf(a.copy(characterOffset = 100))))
        assertEquals(original, warm(index, state))
        assertEquals(2, calls[a.id])
        now += 10_000
        warm(index, state)
        assertEquals(3, calls[a.id])
    }

    @Test fun olderCandidateCannotCommitAfterANewerCandidateWasCommitted() {
        val a = book("stale")
        val state = LibraryState(books = listOf(a))
        val index = index()
        warm(index, state)
        val old = index.scan(state.copy(books = listOf(a.copy(characterOffset = 10))))
        val latest = index.scan(state.copy(books = listOf(a.copy(characterOffset = 20))))
        assertTrue(index.commit(latest))
        assertFalse(index.commit(old))
        warm(index, state.copy(books = listOf(a.copy(characterOffset = 20))))
        assertEquals(3, calls[a.id])
    }

    @Test fun cancellationAfterFreshComputationDoesNotRefreshTheCommittedTtl() {
        val a = book("cancelled")
        val state = LibraryState(books = listOf(a))
        val index = index()
        warm(index, state)
        now += 20_000
        val before = calls.getValue(a.id)
        try {
            index.scan(state.copy(books = listOf(a.copy(characterOffset = 10))), check = {
                if (calls.getValue(a.id) > before) throw CancellationException("cancel scan")
            })
            fail("The scan must propagate cancellation")
        } catch (_: CancellationException) { }
        warm(index, state)
        assertEquals(before + 1, calls[a.id])
        now += 10_000
        warm(index, state)
        assertEquals(before + 2, calls[a.id])
    }

    @Test fun computationFailureCannotReplaceCommittedEntriesOrRenewTheirTtl() {
        val a = book("failed")
        val state = LibraryState(books = listOf(a))
        var failCompute = false
        var computed = 0
        val index = index { view, book, check ->
            check()
            computed++
            if (failCompute) throw IllegalStateException("failed fresh computation")
            cloudBackupFingerprint(repository, view, book)
        }
        val original = warm(index, state)
        now += 20_000
        failCompute = true
        try {
            index.scan(state.copy(books = listOf(a.copy(characterOffset = 10))))
            fail("The computation failure must propagate")
        } catch (_: IllegalStateException) { }
        failCompute = false
        assertEquals(original, warm(index, state))
        assertEquals(2, computed)
        now += 10_000
        warm(index, state)
        assertEquals(3, computed)
    }
}
