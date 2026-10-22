package com.eyue.reader.data.cloud

import android.content.Context
import android.content.ContextWrapper
import android.system.Os
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SdkSuppress
import com.eyue.reader.data.Book
import com.eyue.reader.data.BookFormat
import com.eyue.reader.data.Chapter
import com.eyue.reader.data.LibraryMode
import com.eyue.reader.data.LibraryState
import com.eyue.reader.data.PageSource
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.util.UUID

/** Uses the actual Android stat implementation; Robolectric policy tokens cannot establish this. */
@RunWith(AndroidJUnit4::class)
@SdkSuppress(minSdkVersion = 27)
class CloudResourceDigestDeviceTest {
    private lateinit var root: File
    private lateinit var context: Context
    private lateinit var access: AndroidCloudResourceAccess
    private lateinit var counted: CountingCloudResources
    private lateinit var credentials: ResourceTestCredentials
    private lateinit var transport: ResourceTestTransport

    @Before fun setup() {
        val app = ApplicationProvider.getApplicationContext<Context>()
        root = File(app.cacheDir, "digest-device-${UUID.randomUUID()}").apply { mkdirs() }
        context = object : ContextWrapper(app) {
            override fun getFilesDir() = File(root, "files").apply { mkdirs() }
            override fun getCacheDir() = File(root, "cache").apply { mkdirs() }
        }
        access = AndroidCloudResourceAccess(context)
        counted = CountingCloudResources(context, access::strongToken)
        credentials = ResourceTestCredentials()
        transport = ResourceTestTransport()
    }
    @After fun cleanup() { root.deleteRecursively() }
    private fun source() = File(context.filesDir, "pages.pdf").apply {
        writeBytes(ByteArray(128 * 1024) { (it % 251).toByte() })
        check(setLastModified(1_700_000_000_000L))
    }
    private fun book(file: File) = Book(id = "device-book", title = "设备漫画", format = BookFormat.IMAGES,
        mode = LibraryMode.COMIC, chapters = listOf(Chapter(title = "章", pages = listOf(PageSource(file.path, 0), PageSource(file.path, 1)))))
    private fun upload(book: Book) = runBlocking {
        CloudBackupService(context, credentials, { _, _ -> transport }, counted).upload(LibraryState(books = listOf(book)), book)
    }

    @Test fun actualPrivateStatAllowsWarmRecordUploadWithZeroSourceBytes() {
        val source = source()
        assertNotNull("API 27+ private filesystem must provide the actual stat token", access.strongToken(source.path))
        val book = book(source)
        val first = upload(book)
        assertEquals(source.length() * 2, counted.bytes[source.path])
        counted.bytes.clear()
        val second = upload(book.copy(progress = .75f))
        assertEquals(first.revision, second.revision)
        assertEquals(first.archiveSha256, second.archiveSha256)
        assertEquals(0L, counted.bytes.values.sum())
    }

    @Test fun restoringExactMtimeAfterSameSizeWriteStillInvalidatesByActualCtime() {
        val source = source()
        val book = book(source)
        val first = upload(book)
        val before = Os.stat(source.path)
        val token = access.strongToken(source.path)
        val bytes = source.readBytes().apply { this[0] = (this[0].toInt() xor 1).toByte() }
        source.writeBytes(bytes)
        check(source.setLastModified(1_700_000_000_000L))
        val after = Os.stat(source.path)
        assertEquals(before.st_size, after.st_size)
        assertEquals(before.st_mtim.tv_sec, after.st_mtim.tv_sec)
        assertEquals(before.st_mtim.tv_nsec, after.st_mtim.tv_nsec)
        assertNotEquals(token, access.strongToken(source.path))
        counted.bytes.clear()
        val second = upload(book)
        assertNotEquals(first.revision, second.revision)
        assertNotEquals(first.contentIdentity, second.contentIdentity)
        assertEquals(source.length() * 2, counted.bytes[source.path])
    }

    @Test fun sameMtimeAtomicReplacementChangesActualInodeAndCannotReuseDigest() {
        val source = source()
        val book = book(source)
        val first = upload(book)
        val before = Os.stat(source.path)
        val replacement = File(context.filesDir, "replacement.pdf").apply {
            writeBytes(source.readBytes().apply { this[0] = (this[0].toInt() xor 1).toByte() })
            check(setLastModified(1_700_000_000_000L))
        }
        check(replacement.renameTo(source))
        val after = Os.stat(source.path)
        assertNotEquals(before.st_ino, after.st_ino)
        assertEquals(before.st_mtim.tv_sec, after.st_mtim.tv_sec)
        assertEquals(before.st_mtim.tv_nsec, after.st_mtim.tv_nsec)
        assertNotEquals(first.revision, upload(book).revision)
    }
}
