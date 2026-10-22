package com.eyue.reader.data.cloud

import android.content.Context
import android.content.ContextWrapper
import android.content.ContentProvider
import android.content.ContentValues
import android.content.pm.ProviderInfo
import android.database.Cursor
import android.graphics.Bitmap
import android.graphics.Color
import android.net.Uri
import android.os.ParcelFileDescriptor
import com.eyue.reader.data.*
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowContentResolver
import java.io.File
import java.io.IOException
import java.security.MessageDigest
import java.util.UUID

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28], manifest = Config.NONE)
class CloudResourceDigestRobolectricTest {
    private lateinit var root: File
    private lateinit var context: Context
    private lateinit var resources: CountingCloudResources
    private lateinit var transport: ResourceTestTransport
    private lateinit var credentials: ResourceTestCredentials
    private val versions = mutableMapOf<String, Int>()
    private val untrusted = mutableSetOf<String>()

    @Before fun setup() {
        root = File(RuntimeEnvironment.getApplication().cacheDir, "resource-${UUID.randomUUID()}").apply { mkdirs() }
        context = object : ContextWrapper(RuntimeEnvironment.getApplication()) {
            override fun getFilesDir() = File(root, "files").apply { mkdirs() }
            override fun getCacheDir() = File(root, "cache").apply { mkdirs() }
        }
        // Deterministic cache-policy evidence, deliberately separate from Android Os.stat tests.
        // Bytes still flow through openDocumentStream; this is not production token evidence.
        resources = CountingCloudResources(context) { source ->
            if (source in untrusted) null else File(source).let {
                "$source:${it.length()}:${it.lastModified()}:${versions[source] ?: 0}"
            }
        }
        transport = ResourceTestTransport()
        credentials = ResourceTestCredentials()
    }
    @After fun cleanup() { root.deleteRecursively() }
    private fun service() = CloudBackupService(context, credentials, { _, _ -> transport }, resources)
    private fun file(name: String, body: String = name.repeat(30)): File =
        File(context.filesDir, name).apply { writeText(body) }
    private fun comic(path: String) = Book(id = "comic", title = "漫画", mode = LibraryMode.COMIC,
        format = BookFormat.IMAGES, chapters = listOf(Chapter(title = "章", pages = listOf(PageSource(path, 0), PageSource(path, 1)))))
    private fun upload(book: Book, state: LibraryState = LibraryState(books = listOf(book))) = runBlocking { service().upload(state, book) }
    private fun mutate(file: File) {
        val mtime = file.lastModified()
        val bytes = file.readBytes().apply { this[0] = (this[0].toInt() xor 1).toByte() }
        file.writeBytes(bytes)
        check(file.setLastModified(mtime))
        versions[file.path] = (versions[file.path] ?: 0) + 1
    }

    @Test fun coldComicReadsUniquePdfOnceForInspectionAndOnceForZipWithoutIdentityReread() {
        val pdf = file("pages.pdf")
        upload(comic(pdf.path))
        assertEquals("inspect + ZIP, not a third identity pass", pdf.length() * 2, resources.bytes[pdf.path])
    }

    @Test fun warmRecordUploadAfterServiceRecreationReadsZeroResourceBytesAndKeepsArchive() {
        val pdf = file("pages.pdf")
        val original = comic(pdf.path)
        val first = upload(original)
        val uploads = transport.uploads
        resources.bytes.clear()
        val changed = original.copy(progress = .75f, lastReadAt = 123)
        val second = upload(changed, LibraryState(books = listOf(changed), readingSeconds = 55))
        assertEquals(first.revision, second.revision)
        assertEquals(first.parts, second.parts)
        assertEquals(first.archiveSha256, second.archiveSha256)
        assertEquals(uploads, transport.uploads)
        assertEquals(2, transport.manifestReads)
        assertEquals("trusted unchanged resource bodies", 0L, resources.bytes.values.sum())
        assertEquals(55L, second.readingSeconds)
    }

    @Test fun warmNovelIncludesEveryActualAssetAndCachesWholeTextIdentity() {
        val names = listOf("source.mobi", "chapter.txt", "inline.png", "footnote.png", "note.png", "position.png", "font.ttf", "background.png", "profile.ttf", "profile.png")
        val assets = names.associateWith { file(it) }
        fun path(name: String) = assets.getValue(name).path
        val book = Book(id = "novel", title = "小说", mode = LibraryMode.NOVEL, format = BookFormat.MOBI,
            sourcePath = path("source.mobi"), positionImagePath = path("position.png"),
            chapters = listOf(Chapter(title = "章", textPath = path("chapter.txt"),
                inlineImages = listOf(InlineImage(0, path("inline.png"))),
                sourceFootnotes = listOf(SourceFootnote(0, 1, "注", "注释", path("footnote.png"))))))
        val settings = ReaderSettings(fontPath = path("font.ttf"), fonts = listOf(ImportedFont("font", path("font.ttf"))),
            backgroundImagePath = path("background.png"), appearanceProfiles = listOf(ReaderThemeProfile(name = "profile",
                appearance = ReaderAppearance(fontPath = path("profile.ttf"), backgroundImagePath = path("profile.png")))))
        val note = Annotation(bookId = book.id, chapterIndex = 0, pageIndex = 0, imagePath = path("note.png"))
        val state = LibraryState(books = listOf(book), settings = settings, annotations = listOf(note))
        val first = upload(book, state)
        assertEquals(assets.values.map { it.path }.toSet(), resources.bytes.keys)
        assertEquals("raw inspect + text identity + ZIP", assets.getValue("chapter.txt").length() * 3,
            resources.bytes[path("chapter.txt")])
        resources.bytes.clear()
        val second = upload(book.copy(progress = .5f), state.copy(annotations = listOf(note.copy(note = "更新笔记"))))
        assertEquals(first.contentIdentity, second.contentIdentity)
        assertEquals(first.revision, second.revision)
        assertEquals(0L, resources.bytes.values.sum())
        var revision = second.revision
        for ((name, asset) in assets) {
            mutate(asset)
            resources.bytes.clear()
            val updated = upload(book, state)
            assertNotEquals("$name is part of the actual source graph", revision, updated.revision)
            assertEquals("$name must be re-inspected and written, text also keeps text-v1", asset.length() *
                (if (name == "chapter.txt") 3 else 2), resources.bytes[asset.path])
            revision = updated.revision
        }
    }

    @Test fun sameSizeSameMtimeMutationChangesDigestAndCreatesNewArchive() {
        val pdf = file("pages.pdf")
        val book = comic(pdf.path)
        val first = upload(book)
        val mtime = pdf.lastModified()
        val size = pdf.length()
        mutate(pdf)
        assertEquals(mtime, pdf.lastModified())
        assertEquals(size, pdf.length())
        resources.bytes.clear()
        val second = upload(book)
        assertNotEquals(first.revision, second.revision)
        assertNotEquals(first.contentIdentity, second.contentIdentity)
        assertTrue(resources.bytes.getValue(pdf.path) >= size * 2)
    }

    @Test fun unknownVersionIsAlwaysRereadEvenWhenSizeAndMtimeStayUnchanged() {
        val pdf = file("untrusted.pdf")
        untrusted += pdf.path
        val book = comic(pdf.path)
        val first = upload(book)
        resources.bytes.clear()
        assertEquals(first.revision, upload(book).revision)
        assertTrue(resources.bytes.getValue(pdf.path) >= pdf.length())
        mutate(pdf)
        assertNotEquals(first.revision, upload(book).revision)
    }

    @Test fun corruptedCacheFallsBackToReadingAndRebuildsWithoutBreakingMetadataOnly() {
        val pdf = file("pages.pdf")
        val book = comic(pdf.path)
        val first = upload(book)
        val caches = File(context.cacheDir, "cloud-resource-digests").walkTopDown().filter { it.isFile }.toList()
        assertTrue("persistent digest checkpoint should exist", caches.isNotEmpty())
        caches.forEach { it.writeBytes(byteArrayOf(1, 2, 3)) }
        resources.bytes.clear()
        assertEquals(first.revision, upload(book).revision)
        assertTrue(resources.bytes.getValue(pdf.path) >= pdf.length())
    }

    @Test fun remoteManifestIsStillReadAndMissingArchiveCannotUseLocalDigestAsRemoteProof() {
        val pdf = file("pages.pdf")
        val book = comic(pdf.path)
        val first = upload(book)
        transport.files.remove("books/${book.id}/manifest.json")
        val second = upload(book)
        assertNotEquals(first.revision, second.revision)
        assertEquals(2, transport.manifestReads)
    }

    @Test fun changedRemoteAssetDigestStillRequiresANewArchiveWithRealZipReads() {
        val pdf = file("pages.pdf")
        val book = comic(pdf.path)
        val first = upload(book)
        val path = "books/${book.id}/manifest.json"
        val json = JSONObject(transport.files.getValue(path).toString(Charsets.UTF_8))
        json.getJSONArray("assets").getJSONObject(0).put("sha256", "0".repeat(64))
        transport.files[path] = json.toString().toByteArray()
        resources.bytes.clear()
        assertNotEquals(first.revision, upload(book).revision)
        assertEquals("a hit skips inspect, never the actual ZIP bytes", pdf.length(), resources.bytes[pdf.path])
    }

    @Test fun changedRemoteBookContentStillRequiresANewArchive() {
        val pdf = file("pages.pdf")
        val book = comic(pdf.path)
        val first = upload(book)
        val path = "books/${book.id}/manifest.json"
        val json = JSONObject(transport.files.getValue(path).toString(Charsets.UTF_8))
        json.getJSONObject("book").put("contentVersion", book.contentVersion + 1)
        transport.files[path] = json.toString().toByteArray()
        resources.bytes.clear()
        assertNotEquals(first.revision, upload(book).revision)
        assertEquals(pdf.length(), resources.bytes[pdf.path])
    }

    @Test fun coverIsAlsoTrackedAndItsWarmHitDoesNotRequireResourceBodyReads() {
        val pdf = file("pages.pdf")
        val cover = File(context.filesDir, "cover.png")
        fun writeCover(color: Int) {
            val bitmap = Bitmap.createBitmap(4, 4, Bitmap.Config.ARGB_8888)
            try {
                bitmap.eraseColor(color)
                cover.outputStream().use { check(bitmap.compress(Bitmap.CompressFormat.PNG, 100, it)) }
            } finally { bitmap.recycle() }
            versions[cover.path] = (versions[cover.path] ?: 0) + 1
        }
        writeCover(Color.RED)
        val book = comic(pdf.path).copy(coverPath = cover.path)
        val first = upload(book)
        assertEquals(cover.length() * 2, resources.bytes[cover.path])
        resources.bytes.clear()
        assertEquals(first.revision, upload(book.copy(progress = .5f)).revision)
        assertEquals(0L, resources.bytes.values.sum())
        writeCover(Color.BLUE)
        assertNotEquals(first.revision, upload(book).revision)
    }

    @Test fun remoteNewRevisionIsPreservedWhenItsCurrentAssetsAndContentMatch() {
        val pdf = file("pages.pdf")
        val book = comic(pdf.path)
        upload(book)
        val path = "books/${book.id}/manifest.json"
        val json = JSONObject(requireNotNull(transport.files[path]).toString(Charsets.UTF_8)).put("revision", "other-device")
        val parts = json.getJSONArray("parts")
        for (index in 0 until parts.length()) parts.getJSONObject(index)
            .put("name", "other-device-${index.toString().padStart(4, '0')}.bin")
        transport.files[path] = json.toString().toByteArray()
        val second = upload(book.copy(progress = .25f))
        assertEquals("other-device", second.revision)
        assertEquals(2, transport.manifestReads)
    }

    @Test fun sourceMutationAfterInspectStillRejectsZipAndPreservesCommittedManifest() {
        val pdf = file("pages.pdf")
        val book = comic(pdf.path)
        upload(book)
        val path = "books/${book.id}/manifest.json"
        val committed = requireNotNull(transport.files[path]).copyOf()
        mutate(pdf)
        transport.beforeManifestRead = { mutate(pdf) }
        assertThrows(IllegalArgumentException::class.java) { upload(book) }
        assertArrayEquals(committed, transport.files[path])
    }

    @Test fun cancelledWarmUploadCannotPublishMetadata() {
        val pdf = file("pages.pdf")
        val book = comic(pdf.path)
        upload(book)
        val path = "books/${book.id}/manifest.json"
        val committed = requireNotNull(transport.files[path]).copyOf()
        assertThrows(CancellationException::class.java) {
            runBlocking { service().upload(LibraryState(books = listOf(book)), book) { throw CancellationException("paused") } }
        }
        assertArrayEquals(committed, transport.files[path])
    }

    @Test fun defaultAndroidAccessDoesNotTrustProviderOrExternalSources() {
        val default = AndroidCloudResourceAccess(context)
        val external = File(root, "external.pdf").apply { writeText("outside private roots") }
        assertNull(default.strongToken(external.path))
        assertNull(default.strongToken("content://unversioned.provider/book"))
    }

    @Test fun realProviderStreamsWithNoVersionAreRereadAndDetectSameSizeSameMtimeChanges() {
        val backing = file("provider.pdf")
        val authority = "digest-${UUID.randomUUID()}"
        val provider = object : ContentProvider() {
            override fun onCreate() = true
            override fun getType(uri: Uri) = "application/pdf"
            override fun query(uri: Uri, projection: Array<out String>?, selection: String?, selectionArgs: Array<out String>?, sortOrder: String?): Cursor? = null
            override fun openFile(uri: Uri, mode: String) = ParcelFileDescriptor.open(backing, ParcelFileDescriptor.MODE_READ_ONLY)
            override fun insert(uri: Uri, values: ContentValues?): Uri? = null
            override fun update(uri: Uri, values: ContentValues?, selection: String?, selectionArgs: Array<out String>?) = 0
            override fun delete(uri: Uri, selection: String?, selectionArgs: Array<out String>?) = 0
        }
        provider.attachInfo(context, ProviderInfo().apply { this.authority = authority; exported = true })
        ShadowContentResolver.registerProviderInternal(authority, provider)
        val uri = "content://$authority/book.pdf"
        resources = CountingCloudResources(context, AndroidCloudResourceAccess(context)::strongToken)
        val book = comic(uri)
        val first = upload(book)
        resources.bytes.clear()
        assertEquals(first.revision, upload(book).revision)
        assertEquals(backing.length(), resources.bytes[uri])
        mutate(backing)
        assertNotEquals(first.revision, upload(book).revision)
    }

    @Test fun defaultExternalFileIsRereadWithoutPersistingAnEmptyCheckpoint() {
        val pdf = File(root, "external.pdf").apply { writeText("external content bytes") }
        resources = CountingCloudResources(context, AndroidCloudResourceAccess(context)::strongToken)
        val book = comic(pdf.path)
        val first = upload(book)
        resources.bytes.clear()
        assertEquals(first.revision, upload(book).revision)
        assertEquals(pdf.length(), resources.bytes[pdf.path])
        assertFalse(File(context.cacheDir, "cloud-resource-digests").exists())
        mutate(pdf)
        assertNotEquals(first.revision, upload(book).revision)
    }

    @Test fun changingAccountCannotReuseAnotherAccountsCheckpoint() {
        val pdf = file("pages.pdf")
        val book = comic(pdf.path)
        upload(book)
        resources.bytes.clear()
        credentials.value = CloudCredentials("other-account", "password")
        upload(book)
        assertEquals(pdf.length(), resources.bytes[pdf.path])
        resources.bytes.clear()
        upload(book)
        assertEquals(0L, resources.bytes.values.sum())
    }

    @Test fun sourceChangeDuringInspectionRejectsSnapshotAndDoesNotPublishIt() {
        val pdf = file("pages.pdf")
        val book = comic(pdf.path)
        upload(book)
        val path = "books/${book.id}/manifest.json"
        val committed = transport.files.getValue(path).copyOf()
        mutate(pdf)
        var changed = false
        resources.onRead = { if (!changed) { changed = true; mutate(pdf) } }
        assertThrows(IllegalArgumentException::class.java) { upload(book) }
        assertArrayEquals(committed, transport.files[path])
        resources.onRead = {}
        assertNotNull(upload(book))
    }

    @Test fun warmTokenChangeAtManifestReadCannotPublishCachedIdentity() {
        val pdf = file("pages.pdf")
        val book = comic(pdf.path)
        upload(book)
        val path = "books/${book.id}/manifest.json"
        val committed = transport.files.getValue(path).copyOf()
        transport.beforeManifestRead = { mutate(pdf) }
        assertThrows(IllegalArgumentException::class.java) { upload(book) }
        assertArrayEquals(committed, transport.files[path])
    }

    @Test fun malformedButChecksummedCacheRowsAreMisses() {
        val pdf = file("pages.pdf")
        val book = comic(pdf.path)
        val first = upload(book)
        val cached = File(context.cacheDir, "cloud-resource-digests").walkTopDown().first { it.isFile }
        val transforms: List<(JSONObject) -> Unit> = listOf(
            { it.put("version", 999) },
            { it.getJSONArray("rows").getJSONObject(0).put("bytes", -1) },
            { it.getJSONArray("rows").getJSONObject(0).put("sha", "invalid") },
            { it.put("identityKey", "invalid") }
        )
        for (change in transforms) {
            val bytes = cached.readBytes()
            val payload = JSONObject(bytes.copyOf(bytes.size - 32).toString(Charsets.UTF_8))
            change(payload)
            val modified = payload.toString().toByteArray(Charsets.UTF_8)
            cached.writeBytes(modified + MessageDigest.getInstance("SHA-256").digest(modified))
            resources.bytes.clear()
            assertEquals(first.revision, upload(book).revision)
            assertEquals(pdf.length(), resources.bytes[pdf.path])
        }
    }

    @Test fun cacheWriteFailureDoesNotPreventVerifiedUpload() {
        File(context.cacheDir, "cloud-resource-digests").writeText("not a directory")
        val pdf = file("pages.pdf")
        val book = comic(pdf.path)
        val first = upload(book)
        resources.bytes.clear()
        assertEquals(first.revision, upload(book).revision)
        assertEquals(pdf.length(), resources.bytes[pdf.path])
    }

    @Test fun transientIdentityReadFailureDoesNotPersistNullUnderAnUnchangedTrustedKey() {
        val text = file("chapter.txt", "第一章\n读取短暂失败后仍应恢复正文指纹")
        val book = Book(id = "transient-identity", title = "正文", mode = LibraryMode.NOVEL, format = BookFormat.TXT,
            chapters = listOf(Chapter(title = "章", textPath = text.path)))
        var reads = 0
        resources.onRead = { source ->
            if (source == text.path && ++reads == 2) throw IOException("temporary identity stream failure")
        }
        // The identity remains optional: inspection and the ZIP can still complete successfully.
        assertNull(upload(book).contentIdentity)
        resources.onRead = {}
        resources.bytes.clear()
        val expected = cloudBookContentIdentity(context, book)
        assertNotNull(expected)
        assertEquals("the same trusted key must retry a failed optional identity read", expected, upload(book).contentIdentity)
        assertEquals("inspection is cached; only the recovered identity needs bytes", text.length(), resources.bytes[text.path])
    }

    @Test fun checksummedRowsWhoseCombinedBytesExceedArchiveLimitAreAnEntireCacheMiss() {
        val first = file("first.pdf")
        val second = file("second.pdf")
        val original = comic(first.path)
        val book = original.copy(chapters = original.chapters.map {
            it.copy(pages = it.pages + PageSource(second.path, 0))
        })
        val uploaded = upload(book)
        val cached = File(context.cacheDir, "cloud-resource-digests").walkTopDown().first { it.isFile }
        val bytes = cached.readBytes()
        val payload = JSONObject(bytes.copyOf(bytes.size - 32).toString(Charsets.UTF_8))
        val rows = payload.getJSONArray("rows")
        assertEquals(2, rows.length())
        for (index in 0 until rows.length()) rows.getJSONObject(index).put("bytes", CLOUD_ARCHIVE_LIMIT)
        val modified = payload.toString().toByteArray(Charsets.UTF_8)
        cached.writeBytes(modified + MessageDigest.getInstance("SHA-256").digest(modified))
        resources.bytes.clear()
        assertEquals("malformed cache accounting cannot stop an otherwise valid backup", uploaded.revision, upload(book).revision)
        assertEquals(first.length(), resources.bytes[first.path])
        assertEquals(second.length(), resources.bytes[second.path])
    }

    @Test fun reorderedSourcesAndFileUriAliasesReuseSourceDigestsWithoutReusingOldAssetSlots() {
        resources = CountingCloudResources(context) { source ->
            documentFile(source)?.canonicalFile?.let { "${it.path}:${it.length()}:${it.lastModified()}" }
        }
        val first = file("first.pdf")
        val second = file("second.pdf")
        val original = comic(first.path)
        val book = original.copy(chapters = original.chapters.map {
            it.copy(pages = listOf(PageSource(first.path, 0), PageSource(second.path, 0)))
        })
        val uploaded = upload(book)
        val reordered = book.copy(chapters = book.chapters.map {
            it.copy(pages = listOf(PageSource(second.path, 0), PageSource(Uri.fromFile(first).toString(), 0)))
        })
        resources.bytes.clear()
        val changed = upload(reordered)
        assertNotEquals(uploaded.revision, changed.revision)
        assertEquals(cloudBookContentIdentity(context, reordered), changed.contentIdentity)
        assertEquals("only ZIP needs first source bytes, despite its alias and new asset name", first.length(),
            resources.bytes[Uri.fromFile(first).toString()])
        assertEquals("only ZIP needs second source bytes, despite its new asset name", second.length(), resources.bytes[second.path])
    }

    @Test @Config(sdk = [26]) fun api26DoesNotInventNanosecondIdentity() {
        assertNull(AndroidCloudResourceAccess(context).strongToken(file("owned.pdf").path))
    }
}
