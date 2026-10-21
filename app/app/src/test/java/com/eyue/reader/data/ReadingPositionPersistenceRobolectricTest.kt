package com.eyue.reader.data

import android.app.Application
import android.content.ContextWrapper
import android.os.Looper
import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.viewModelScope
import androidx.work.Configuration
import androidx.work.WorkManager
import com.eyue.reader.ReaderViewModel
import kotlinx.coroutines.Job
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows
import org.robolectric.annotation.Config
import org.robolectric.annotation.LooperMode
import java.io.File
import java.time.Duration
import java.util.UUID
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import org.json.JSONObject

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28], manifest = Config.NONE)
@LooperMode(LooperMode.Mode.PAUSED)
class ReadingPositionPersistenceRobolectricTest {
    private lateinit var root: File
    private lateinit var app: Application
    private lateinit var repository: LibraryRepository
    private lateinit var vm: ReaderViewModel
    private val viewModels = ViewModelStore()

    @Before fun setup() {
        val base = RuntimeEnvironment.getApplication()
        runCatching { WorkManager.getInstance(base) }.getOrElse {
            WorkManager.initialize(base, Configuration.Builder().build())
        }
        val prefix = "reading-position-${UUID.randomUUID()}-"
        root = File(base.cacheDir, prefix).apply { mkdirs() }
        val context = object : ContextWrapper(base) {
            override fun getFilesDir() = File(root, "files").apply { mkdirs() }
            override fun getCacheDir() = File(root, "cache").apply { mkdirs() }
            override fun getSharedPreferences(name: String, mode: Int) = base.getSharedPreferences(prefix + name, mode)
        }
        app = object : Application() { init { attachBaseContext(context) } }
        repository = LibraryRepository(app)
        val chapter = File(app.filesDir, "chapter.txt").apply { writeText("正文".repeat(200)) }
        repository.save(LibraryState(books = listOf(Book(id = "position-book", title = "阅读位置", format = BookFormat.TXT,
            mode = LibraryMode.NOVEL, contentVersion = 7,
            chapters = listOf(Chapter(id = "chapter", title = "第一章", textPath = chapter.absolutePath, characterCount = 400))))))
        vm = ReaderViewModel(app)
        viewModels.put("reader", vm)
        await { !vm.loading }
        vm.open(vm.state.books.single())
        await { repository.load().books.single().lastReadAt > 0 }
    }

    @After fun cleanup() {
        if (::vm.isInitialized) {
            val job = requireNotNull(vm.viewModelScope.coroutineContext[Job])
            viewModels.clear()
            await { job.isCompleted }
        }
        root.deleteRecursively()
    }

    @Test fun progressAndLifecycleFlushLeaveStructuralLibraryBytesUntouched() {
        val file = File(app.filesDir, "library.json")
        val original = file.readBytes()
        // mtime catches a full rewrite even if serialization happens to reproduce the same bytes.
        assertTrue(file.setLastModified(1_000L))
        repeat(40) { vm.progress(0, it, it * 3, it / 40f, imagePath = "image-$it") }
        vm.flush()
        await { LibraryRepository(app).load().books.single().characterOffset == 117 }
        assertArrayEquals("Reading position persistence must never serialize the structural library", original, file.readBytes())
        assertEquals("Reading flush must leave library.json untouched", 1_000L, file.lastModified())
        val saved = LibraryRepository(app).load().books.single()
        assertEquals(39, saved.pageIndex)
        assertEquals("image-39", saved.positionImagePath)
        assertEquals(.975f, saved.progress, 0f)
    }

    @Test fun staleStructuralSaveCannotRollBackAReadingPositionCommittedByAnotherRepository() {
        val stale = LibraryRepository(app).load()
        vm.progress(0, 4, 144, .36f, imagePath = "inline-image")
        vm.flush()
        await { repository.load().books.single().characterOffset == 144 }
        LibraryRepository(app).save(stale.copy(settings = stale.settings.copy(fontSize = 23f)))
        val restored = LibraryRepository(app).load()
        assertEquals(23f, restored.settings.fontSize, 0f)
        assertEquals("An older structural snapshot must not replace a committed sidecar position", 144, restored.books.single().characterOffset)
        assertEquals("inline-image", restored.books.single().positionImagePath)
    }

    @Test fun contentReplacementUsesItsMigratedPositionAndRejectsTheOldSidecar() {
        vm.progress(0, 4, 180, .45f, imagePath = "old-image")
        vm.flush()
        await { repository.load().books.single().characterOffset == 180 }
        val current = repository.load()
        val replacement = current.books.single().copy(contentVersion = 8, chapterIndex = 0, pageIndex = 0,
            characterOffset = 42, progress = .1f, positionImagePath = null)
        repository.save(current.copy(books = listOf(replacement)))
        assertEquals(replacement, LibraryRepository(app).load().books.single())
    }

    @Test fun lateProgressFromAnOlderReaderCannotOverwriteAContentReplacement() {
        val before = repository.load()
        val replacement = before.books.single().copy(contentVersion = 8, characterOffset = 42,
            chapters = listOf(before.books.single().chapters.single().copy(id = "replacement-chapter")))
        LibraryRepository(app).save(before.copy(books = listOf(replacement)))
        val parent = requireNotNull(vm.viewModelScope.coroutineContext[Job])
        val existing = parent.children.toSet()
        vm.progress(0, 9, 270, .67f)
        vm.flush()
        // The replacement intentionally keeps the same book id, so the old reader still emits callbacks.
        val persistence = parent.children.filterNot { it in existing }.toList()
        await { persistence.all { it.isCompleted } }
        assertEquals("Position writes from the previous content owner must be rejected", replacement,
            LibraryRepository(app).load().books.single())
    }

    @Test fun deletingThenReimportingTheSameBookIdDoesNotResurrectAnOldPosition() {
        vm.progress(0, 4, 180, .45f)
        vm.flush()
        await { repository.load().books.single().characterOffset == 180 }
        val before = repository.load()
        repository.save(before.copy(books = emptyList()))
        val reimported = before.books.single().copy(characterOffset = 0, pageIndex = 0, progress = 0f, lastReadAt = 0)
        repository.save(before.copy(books = listOf(reimported)))
        assertEquals(reimported, LibraryRepository(app).load().books.single())
    }

    @Test fun explicitHistoryResetSurvivesPositionOverlayAndRepositoryRestart() {
        vm.progress(0, 4, 180, .45f)
        vm.flush()
        await { repository.load().books.single().characterOffset == 180 }
        vm.clearHistory()
        vm.flush()
        await { repository.load().books.single().lastReadAt == 0L }
        assertEquals(180, LibraryRepository(app).load().books.single().characterOffset)
    }

    @Test fun explicitRestoreCanReplaceANewerAnchorWithoutChangingTheContentLayout() {
        vm.progress(0, 4, 180, .45f)
        vm.flush()
        await { repository.load().books.single().characterOffset == 180 }
        val observer = LibraryRepository(app)
        val before = observer.load()
        val restored = before.books.single().copy(characterOffset = 12, pageIndex = 1, progress = .03f,
            lastReadAt = 10L, positionImagePath = null)
        observer.save(before.copy(books = listOf(restored)), positionOverrides = setOf(restored.id))
        assertEquals(restored, LibraryRepository(app).load().books.single())
    }

    @Test fun staleSnapshotDoesNotGainPositionOwnershipFromAStructuralMergeOrLaterLoad() {
        val staleReader = LibraryRepository(app)
        val stale = staleReader.load()
        val restorer = LibraryRepository(app)
        val fresh = restorer.load()
        val restored = fresh.books.single().copy(characterOffset = 12, pageIndex = 1, progress = .03f, lastReadAt = 10L)
        restorer.save(fresh.copy(books = listOf(restored)), positionOverrides = setOf(restored.id))
        staleReader.save(stale.copy(settings = stale.settings.copy(fontSize = 23f)))
        val delayed = stale.books.single().copy(characterOffset = 999, lastReadAt = System.currentTimeMillis() + 1000)
        staleReader.saveReadingPositions(listOf(delayed), 0)
        assertEquals(restored, LibraryRepository(app).load().books.single())
        // Observing a fresh snapshot must not attach its ownership to a Book from a previous load.
        staleReader.load()
        staleReader.saveReadingPositions(listOf(delayed), 0)
        assertEquals(restored, LibraryRepository(app).load().books.single())
    }

    @Test fun interruptedAtomicPositionWriteRecoversTheLastCompleteAnchor() {
        vm.progress(0, 4, 180, .45f)
        vm.flush()
        await { repository.load().books.single().characterOffset == 180 }
        val file = File(app.filesDir, "reading-positions").listFiles().orEmpty().single {
            it.extension == "json" && it.name != "reading-time.json"
        }
        file.copyTo(File(file.path + ".bak"), overwrite = true)
        file.writeText("interrupted position write")
        assertEquals(180, LibraryRepository(app).load().books.single().characterOffset)
        assertFalse(File(file.path + ".bak").exists())
    }

    @Test fun legacyLibraryWithoutPositionOwnersKeepsItsAnchorAndAcceptsSidecarsWithoutMigrationWrites() {
        // Baseline version 13 libraries have no ownership catalogue or position sidecars.
        val file = File(app.filesDir, "library.json")
        val legacy = JSONObject(file.readText()).apply { remove("readingPositionOwners") }
        File(app.filesDir, "reading-positions").deleteRecursively()
        legacy.getJSONArray("books").getJSONObject(0)
            .put("characterOffset", 84).put("pageIndex", 2).put("progress", .21).put("lastReadAt", 100L)
        file.writeText(legacy.toString())
        val bytes = file.readBytes()
        val reader = LibraryRepository(app)
        val snapshot = reader.load()
        assertEquals(84, snapshot.books.single().characterOffset)
        reader.saveReadingPositions(listOf(snapshot.books.single().copy(characterOffset = 128,
            lastReadAt = 200L, progress = .32f)), readingSeconds = 5)
        assertEquals(128, LibraryRepository(app).load().books.single().characterOffset)
        assertArrayEquals("Legacy ownership must not require a full-library migration on reading", bytes, file.readBytes())
        val writer = LibraryRepository(app)
        writer.save(snapshot.copy(settings = snapshot.settings.copy(fontSize = 24f)))
        assertEquals(128, LibraryRepository(app).load().books.single().characterOffset)
        assertTrue(JSONObject(file.readText()).has("readingPositionOwners"))
    }

    @Test fun independentPositionWritersShareAtomicFilesWithoutRewritingStructuralData() {
        val file = File(app.filesDir, "library.json")
        val bytes = file.readBytes()
        val writers = List(4) { LibraryRepository(app) }
        val books = writers.map { it.load().books.single() }
        val clock = System.currentTimeMillis() + 1000
        val executor = Executors.newFixedThreadPool(4)
        try {
            val tasks = writers.mapIndexed { writer, instance -> executor.submit {
                var book = books[writer]
                repeat(20) { iteration ->
                    val marker = writer * 100 + iteration
                    instance.saveReadingPositions(listOf(book.copy(characterOffset = marker,
                        lastReadAt = clock + marker, progress = marker / 400f)), readingSeconds = marker.toLong())
                    book = instance.load().books.single()
                    assertTrue(book.characterOffset in 0..319)
                }
            } }
            tasks.forEach { it.get(20, TimeUnit.SECONDS) }
            val restored = LibraryRepository(app).load()
            assertEquals(319, restored.books.single().characterOffset)
            assertEquals(319L, restored.readingSeconds)
            assertArrayEquals(bytes, file.readBytes())
        } finally {
            executor.shutdownNow()
            assertTrue(executor.awaitTermination(5, TimeUnit.SECONDS))
        }
    }

    private fun await(condition: () -> Boolean) {
        val deadline = System.nanoTime() + 20_000_000_000L
        while (System.nanoTime() < deadline) {
            Shadows.shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(10))
            if (condition()) return
            Thread.sleep(5)
        }
        fail("Timed out waiting for reading position persistence")
    }
}
