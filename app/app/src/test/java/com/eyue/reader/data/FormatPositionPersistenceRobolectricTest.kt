package com.eyue.reader.data

import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28], manifest = Config.NONE)
class FormatPositionPersistenceRobolectricTest {
    @Test fun catalogueAndAnnotationsPreserveOpaqueEnginePositions() {
        val repository = LibraryRepository(RuntimeEnvironment.getApplication())
        val anchor = """{"version":1,"kind":"publication","locator":{"href":"一.xhtml","locations":{"progression":0.48}}}"""
        val original = repository.writeBook(Book(title = "保留旧位置", format = BookFormat.EPUB,
            mode = LibraryMode.NOVEL, chapters = emptyList(), chapterIndex = 7, characterOffset = 95))
            .put("readerAnchor", anchor).put("sourceSha256", "a".repeat(64)).put("renditionPath", "/cached.epub")
        val restored = repository.writeBook(repository.readBook(original))
        assertEquals(anchor, restored.getString("readerAnchor"))
        assertEquals(7, restored.getInt("chapterIndex"))
        assertEquals(95, restored.getInt("characterOffset"))
        assertEquals("a".repeat(64), restored.getString("sourceSha256"))
        assertEquals("/cached.epub", restored.getString("renditionPath"))
        val note = repository.writeAnnotation(Annotation(bookId = "old", chapterIndex = 3, pageIndex = 4,
            quote = "原批注", characterOffset = 58)).put("readerAnchor", anchor)
        val written = repository.writeAnnotation(repository.readAnnotation(note))
        assertEquals(anchor, written.getString("readerAnchor"))
        assertEquals(58, written.getInt("characterOffset"))
    }
    @Test fun replacingRenditionRejectsPendingPositionFromOldSession() {
        val base = RuntimeEnvironment.getApplication()
        val root = java.io.File(base.cacheDir, "rendition-owner-${java.util.UUID.randomUUID()}").apply { mkdirs() }
        val context = object : android.content.ContextWrapper(base) {
            override fun getFilesDir() = java.io.File(root, "files").apply { mkdirs() }
        }
        try {
            val stale = LibraryRepository(context)
            val initial = Book(title = "位置所有权", format = BookFormat.MOBI, mode = LibraryMode.NOVEL,
                chapters = emptyList(), renditionPath = "/old.epub", readerAnchor = "old")
            stale.save(LibraryState(books = listOf(initial)))
            val old = stale.load().books.single()
            val fresh = LibraryRepository(context)
            val next = fresh.load().books.single().copy(renditionPath = "/new.epub", readerAnchor = "new")
            fresh.save(LibraryState(books = listOf(next)))
            stale.saveReadingPositions(listOf(old.copy(readerAnchor = "late-old", lastReadAt = 9_999_999)), 0)
            assertEquals("new", LibraryRepository(context).load().books.single().readerAnchor)
        } finally { root.deleteRecursively() }
    }

    @Test fun version1911OwnerStillLoadsItsMostRecentSidecarPosition() {
        val base = RuntimeEnvironment.getApplication()
        val root = java.io.File(base.cacheDir, "legacy-position-${java.util.UUID.randomUUID()}").apply { mkdirs() }
        val context = object : android.content.ContextWrapper(base) {
            override fun getFilesDir() = java.io.File(root, "files").apply { mkdirs() }
        }
        try {
            val repository = LibraryRepository(context)
            val book = Book(id = "legacy", title = "旧版位置", format = BookFormat.TXT, mode = LibraryMode.NOVEL,
                addedAt = 101, contentVersion = 7,
                chapters = listOf(Chapter(id = "ch", title = "一", textPath = "/book/ch.txt", characterCount = 1000)))
            // Captured 1.9.11 content-key protocol; the old sidecar can be newer than library.json.
            val owners = JSONObject().put(book.id, JSONObject().put("contentKey", "a85381d6bc0b04dd5e9444ae961d48720256870e9711bf2af0b9fa71394879bf").put("generation", "owner-1911"))
            java.io.File(context.filesDir, "library.json").writeText(JSONObject().put("version", 13)
                .put("books", org.json.JSONArray().put(repository.writeBook(book))).put("readingPositionOwners", owners).toString())
            ReadingPositionStore(context).write(book.id, "owner-1911", ReadingPosition(0, 2, 88, .4f, 1234, null))
            val restored = LibraryRepository(context).load().books.single()
            assertEquals(88, restored.characterOffset)
            assertEquals(2, restored.pageIndex)
        } finally { root.deleteRecursively() }
    }

}
