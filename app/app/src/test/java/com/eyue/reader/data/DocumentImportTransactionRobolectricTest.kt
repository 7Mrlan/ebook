package com.eyue.reader.data

import android.content.ContextWrapper
import android.net.Uri
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.io.File
import java.util.UUID

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28], manifest = Config.NONE)
class DocumentImportTransactionRobolectricTest {
    private lateinit var root: File
    private lateinit var context: ContextWrapper
    @Before fun setup() {
        val app = RuntimeEnvironment.getApplication()
        root = File(app.cacheDir, "import-transaction-${UUID.randomUUID()}").apply { mkdirs() }
        context = object : ContextWrapper(app) {
            override fun getFilesDir() = File(root, "files").apply { mkdirs() }
            override fun getCacheDir() = File(root, "cache").apply { mkdirs() }
        }
    }
    @After fun cleanup() { root.deleteRecursively() }
    private fun source(name: String) = File(root, name).apply { writeText("第一章 测试\n中文正文。") }

    @Test fun originalIsOwnedOfflineAndSeparatedFromParsedChapters() = runBlocking {
        val input = source("original.txt")
        val book = DocumentImporter(context).importFiles(listOf(Uri.fromFile(input)), LibraryMode.NOVEL, DEFAULT_CHAPTER_RULE).single()
        assertNotNull("Original TXT must survive revoked or temporary SAF grants", book.sourcePath)
        val original = File(requireNotNull(book.sourcePath))
        assertTrue(original.isFile)
        assertNotEquals(input.canonicalFile, original.canonicalFile)
        assertArrayEquals(input.readBytes(), original.readBytes())
        assertTrue(book.chapters.all { it.textPath != original.absolutePath })
        input.delete()
        assertTrue(original.isFile)
    }

    @Test fun sameBytesWithDifferentNamesAreImportedOnce() = runBlocking {
        val first = source("first.txt")
        val second = source("second.txt")
        val saved = mutableListOf<Book>()
        val importer = DocumentImporter(context)
        importer.importFiles(listOf(Uri.fromFile(first), Uri.fromFile(second)), LibraryMode.NOVEL, DEFAULT_CHAPTER_RULE) {
            saved += it
            LibraryRepository(context).save(LibraryState(books = saved.toList()))
        }
        assertEquals(1, saved.size)
        assertEquals(1, File(context.filesDir, "books").listFiles()!!.size)
    }

    @Test fun failedShelfCommitRemovesUnownedResources() = runBlocking {
        val input = source("failure.txt")
        runCatching {
            DocumentImporter(context).importFiles(listOf(Uri.fromFile(input)), LibraryMode.NOVEL, DEFAULT_CHAPTER_RULE) {
                throw IllegalStateException("simulated catalogue failure")
            }
        }
        assertTrue(LibraryRepository(context).load().books.isEmpty())
        assertTrue(File(context.filesDir, "books").listFiles().orEmpty().isEmpty())
    }
    @Test fun ambiguousFailureAfterCatalogueCommitDefersCleanupToRecovery() = runBlocking {
        val input = source("committed.txt")
        var committed: Book? = null
        val positions = File(context.filesDir, "reading-positions").apply { mkdirs() }
        runCatching {
            DocumentImporter(context).importFiles(listOf(Uri.fromFile(input)), LibraryMode.NOVEL, DEFAULT_CHAPTER_RULE) { book ->
                committed = book
                LibraryRepository(context).save(LibraryState(books = listOf(book)))
                val hash = java.security.MessageDigest.getInstance("SHA-256").digest(book.id.toByteArray())
                    .joinToString("") { "%02x".format(it) }
                File(positions, "$hash.json").writeText("{invalid-sidecar")
                throw IllegalStateException("failure after durable catalogue commit")
            }
        }
        val book = requireNotNull(committed)
        assertTrue("Uncertain commit must keep the original for recovery", File(requireNotNull(book.sourcePath)).isFile)
        positions.deleteRecursively()
        StagedDocumentImport.recover(context)
        assertTrue(File(requireNotNull(book.sourcePath)).isFile)
        assertFalse(File(context.filesDir, "books/${book.id}/.importing").exists())
    }

}
