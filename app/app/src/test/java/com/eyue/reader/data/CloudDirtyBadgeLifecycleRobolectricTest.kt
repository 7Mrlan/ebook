package com.eyue.reader.data

import android.app.Application
import android.content.ContextWrapper
import android.os.Looper
import android.os.SystemClock
import androidx.compose.runtime.snapshots.Snapshot
import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.viewModelScope
import androidx.work.Configuration
import androidx.work.WorkManager
import com.eyue.reader.ReaderViewModel
import com.eyue.reader.data.cloud.CloudBackupService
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
import org.robolectric.annotation.Implementation
import org.robolectric.annotation.Implements
import org.robolectric.annotation.LooperMode
import java.io.File
import java.time.Duration
import java.util.UUID
import java.util.concurrent.TimeUnit
import kotlin.coroutines.Continuation

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28], manifest = Config.NONE, instrumentedPackages = ["com.eyue.reader.data.cloud"],
    shadows = [CloudDirtyBadgeLifecycleRobolectricTest.ConfigurationServiceShadow::class])
@LooperMode(LooperMode.Mode.PAUSED)
class CloudDirtyBadgeLifecycleRobolectricTest {
    private lateinit var root: File
    private lateinit var app: Application
    private lateinit var source: File
    private lateinit var repository: LibraryRepository
    private lateinit var history: CloudBackupHistory
    private lateinit var vm: ReaderViewModel
    private val store = ViewModelStore()
    private val bookId = "dirty-badge-local"
    private var cleanAt = 0L

    @Before fun setup() {
        ConfigurationServiceShadow.identity = ConfigurationServiceShadow.FIRST_ACCOUNT
        val base = RuntimeEnvironment.getApplication()
        runCatching { WorkManager.getInstance(base) }.getOrElse {
            WorkManager.initialize(base, Configuration.Builder().build())
        }
        val prefix = "cloud-dirty-badge-${UUID.randomUUID()}-"
        root = File(base.cacheDir, prefix).apply { mkdirs() }
        val isolated = object : ContextWrapper(base) {
            override fun getFilesDir() = File(root, "files").apply { mkdirs() }
            override fun getCacheDir() = File(root, "cache").apply { mkdirs() }
            override fun getSharedPreferences(name: String, mode: Int) = base.getSharedPreferences(prefix + name, mode)
        }
        app = object : Application() { init { attachBaseContext(isolated) } }
        app.getSharedPreferences("onboarding", 0).edit().putBoolean("demo_seeded", true).commit()
        repository = LibraryRepository(app)
        history = CloudBackupHistory(app)
        source = File(app.filesDir, "local-book.txt").apply { writeText("第一章\n本地私有正文。".repeat(50)) }
        val book = Book(id = bookId, title = "云备份状态", format = BookFormat.TXT, mode = LibraryMode.NOVEL,
            sourcePath = source.absolutePath, contentVersion = 7, cloudEnabled = true, cloudBackupAt = 100,
            chapters = listOf(Chapter(id = "chapter", title = "第一章", textPath = source.absolutePath,
                characterCount = source.readText().length)))
        val state = LibraryState(books = listOf(book), cloudIdentity = ConfigurationServiceShadow.FIRST_ACCOUNT)
        repository.save(state)
        history.record(ConfigurationServiceShadow.FIRST_ACCOUNT, bookId,
            cloudBackupFingerprint(repository, state, book), 100)
        vm = ReaderViewModel(app)
        store.put("reader", vm)
        await { !vm.loading && vm.cloudConfigured }

        // Observe both badge transitions so an initially empty default cannot masquerade as
        // a completed scan. All computation still runs through the real ViewModel collector.
        history.record(ConfigurationServiceShadow.FIRST_ACCOUNT, bookId, "older-uploaded-snapshot", 100)
        await { vm.cloudDirtyBookIds == setOf(bookId) }
        recordCurrentSnapshot()
        await { vm.cloudDirtyBookIds.isEmpty() }
        cleanAt = SystemClock.elapsedRealtime()
        assertNull(vm.message)
    }

    @After fun cleanup() {
        if (::vm.isInitialized) {
            val job = requireNotNull(vm.viewModelScope.coroutineContext[Job])
            store.clear()
            await { job.isCompleted }
        }
        ConfigurationServiceShadow.identity = ConfigurationServiceShadow.FIRST_ACCOUNT
        if (::root.isInitialized) {
            check(root.canonicalFile.parentFile == RuntimeEnvironment.getApplication().cacheDir.canonicalFile)
            root.deleteRecursively()
        }
    }

    @Test fun progressShowsDirtyAndSuccessfulHistoryRecordClearsTheBadgeWithoutRecreatingTheViewModel() {
        vm.open(vm.state.books.single())
        vm.progress(chapter = 0, page = 0, offset = 40, progress = .4f)
        await { vm.cloudDirtyBookIds == setOf(bookId) }
        assertEquals(40, vm.state.books.single().characterOffset)

        recordCurrentSnapshot()
        await { vm.cloudDirtyBookIds.isEmpty() }

        vm.progress(chapter = 0, page = 0, offset = 80, progress = .8f)
        await { vm.cloudDirtyBookIds == setOf(bookId) }
    }

    @Test fun returningToForegroundRevalidatesAChangedPrivateSourceBeforeTheObservationTtlExpires() {
        val state = vm.state
        val before = cloudBackupFingerprint(repository, state, state.books.single())
        source.appendText("\n其他应用或文件操作写入的新正文。")
        assertNotEquals(before, cloudBackupFingerprint(repository, state, state.books.single()))
        assertTrue("The foreground event must exercise force invalidation inside the TTL",
            SystemClock.elapsedRealtime() - cleanAt < 30_000)
        assertTrue(vm.cloudDirtyBookIds.isEmpty())

        vm.resumeSession()

        await { vm.cloudDirtyBookIds == setOf(bookId) }
        assertTrue("A 30-second expiry must not be what made this test pass",
            SystemClock.elapsedRealtime() - cleanAt < 30_000)
    }

    @Test fun changingTheConfiguredAccountClearsThePreviousAccountsDirtyBadge() {
        vm.open(vm.state.books.single())
        vm.progress(chapter = 0, page = 0, offset = 25, progress = .25f)
        await { vm.cloudDirtyBookIds == setOf(bookId) }
        val originalUploaded = requireNotNull(history.uploadedDigest(ConfigurationServiceShadow.FIRST_ACCOUNT, bookId))

        ConfigurationServiceShadow.identity = "second-account@example.invalid"
        vm.resumeSession()

        await { vm.state.cloudIdentity == ConfigurationServiceShadow.identity &&
            !vm.state.books.single().cloudEnabled && vm.cloudDirtyBookIds.isEmpty() }
        assertEquals(originalUploaded, history.uploadedDigest(ConfigurationServiceShadow.FIRST_ACCOUNT, bookId))
        assertNull(history.uploadedDigest(ConfigurationServiceShadow.identity, bookId))
        assertNull(vm.message)
    }

    private fun recordCurrentSnapshot() {
        val snapshot = vm.state
        history.record(ConfigurationServiceShadow.FIRST_ACCOUNT, bookId,
            cloudBackupFingerprint(repository, snapshot, snapshot.books.single()), 200)
    }

    private fun await(condition: () -> Boolean) {
        val deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(20)
        while (System.nanoTime() < deadline) {
            // A VM-only fixture has no Compose frame clock/GlobalSnapshotManager to publish
            // global writes. Looper advancement alone cannot notify snapshotFlow observers.
            Snapshot.sendApplyNotifications()
            Shadows.shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(10))
            if (condition()) return
            Thread.sleep(5)
        }
        fail(if (::vm.isInitialized) {
            "Timed out waiting for cloud badge lifecycle: message=${vm.message}, loading=${vm.loading}, " +
                "configured=${vm.cloudConfigured}, account=${vm.cloudAccount}, identity=${vm.state.cloudIdentity}, " +
                "dirty=${vm.cloudDirtyBookIds}, books=${vm.state.books.map { Triple(it.id, it.cloudEnabled, it.cloudOnly) }}, " +
                "uploaded=${history.uploadedDigest(ConfigurationServiceShadow.identity, bookId)}"
        } else "Timed out waiting for cloud badge lifecycle before ViewModel initialization")
    }

    /** Replace configuration only; state loading, history changes, scans and lifecycle remain real. */
    @Implements(value = CloudBackupService::class, isInAndroidSdk = false)
    class ConfigurationServiceShadow {
        @Implementation fun account(): String = identity
        @Implementation fun serverUrl(): String = "https://dav.example.invalid/"
        @Implementation fun identity(): String = identity

        @Suppress("UNUSED_PARAMETER")
        @Implementation fun catalogBookIds(expectedIdentity: String, continuation: Continuation<Set<String>>): Any = emptySet<String>()

        companion object {
            const val FIRST_ACCOUNT = "first-account@example.invalid"
            @Volatile var identity = FIRST_ACCOUNT
        }
    }
}
