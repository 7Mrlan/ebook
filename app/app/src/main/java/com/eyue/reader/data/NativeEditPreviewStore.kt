package com.eyue.reader.data

import android.content.Context
import android.util.AtomicFile
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.security.MessageDigest

internal data class NativeEditPreviewRecord(
    val baseBook: Book,
    val previewBook: Book,
    val annotations: List<Annotation>,
    val directories: List<File>
)

/** Crash-safe, private TXT preview state. Loading it never writes the source document. */
internal class NativeEditPreviewStore(context: Context) {
    private val application = context.applicationContext
    private val repository = LibraryRepository(application)
    val recoveryIssues = mutableListOf<String>()
    private data class FileStamp(val path: String, val bytes: Long, val modified: Long)
    private data class HashGeneration(val bookId: String, val contentVersion: Int, val sourcePath: String)
    private class HashGroup(val entries: MutableMap<FileStamp, String> = mutableMapOf())
    // Only this process writes files in a fresh edit-UUID directory, then treats them as immutable.
    // Content edits produce a new source path/contentVersion; position and annotation snapshots
    // retain the same generation. Recovery deliberately bypasses this cache and hashes every file.
    // Four generations times 4096 entries is a bounded 16384-file cache, enough for long books;
    // oversized generations are hashed uncached rather than partially cached and repeatedly evicted.
    private val saveHashCache = object : LinkedHashMap<HashGeneration, HashGroup>(4, .75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<HashGeneration, HashGroup>?) = size > MAX_HASH_GROUPS
    }

    @Synchronized
    fun save(record: NativeEditPreviewRecord) {
        val bookId = safeBookId(record.baseBook.id)
        require(record.previewBook.id == bookId && record.baseBook.format == BookFormat.TXT &&
            record.previewBook.format == BookFormat.TXT && !record.baseBook.cloudOnly && !record.previewBook.cloudOnly &&
            record.previewBook.hasTextEdits && record.previewBook.contentVersion > record.baseBook.contentVersion &&
            record.previewBook.sourceSha256 == record.baseBook.sourceSha256 &&
            record.previewBook.sourceUri == record.baseBook.sourceUri) {
            "TXT 预览记录无效"
        }
        val directories = validateDirectories(bookId, record.directories)
        val source = requireOwnedFile(record.previewBook.sourcePath, directories, "TXT 原文预览文件不存在")
        val chapterPaths = record.previewBook.chapters.map { chapter ->
            requireOwnedFile(chapter.textPath, directories, "TXT 章节预览文件不存在")
        }
        val sourceGeneration = HashGeneration(bookId, record.previewBook.contentVersion, source.canonicalPath)
        val distinctContentFiles = (chapterPaths + source).map { it.canonicalPath }.distinct().size
        val cacheableGeneration = distinctContentFiles <= MAX_HASH_ENTRIES_PER_GROUP
        if (!cacheableGeneration) saveHashCache.remove(sourceGeneration)
        require(record.annotations.all { it.bookId == bookId }) { "TXT 预览批注书籍标识不匹配" }
        val json = JSONObject().put("version", VERSION).put("bookId", bookId)
            .put("baseBook", repository.writeBook(record.baseBook))
            .put("previewBook", repository.writeBook(record.previewBook))
            .put("annotations", JSONArray(record.annotations.map(repository::writeAnnotation)))
            .put("directories", JSONArray(directories.map(File::getCanonicalPath)))
            .put("sourceSha256", hashOwnedFile(source, sourceGeneration, cacheableGeneration))
            .put("chapterSha256", JSONArray(chapterPaths.map { JSONObject().put("path", it.canonicalPath)
                .put("sha256", hashOwnedFile(it, sourceGeneration, cacheableGeneration)) }))
        write(bookId, json.toString().toByteArray(Charsets.UTF_8))
    }

    /** Returns only drafts whose baseline still matches the persisted TXT book and whose files verify. */
    @Synchronized
    fun loadAll(library: LibraryState): Map<String, NativeEditPreviewRecord> {
        recoveryIssues.clear()
        val result = linkedMapOf<String, NativeEditPreviewRecord>()
        val books = library.books.associateBy { it.id }
        val eligibleBookIds = books.values.filter { it.format == BookFormat.TXT && !it.cloudOnly }.mapTo(mutableSetOf()) { it.id }
        books.values.forEach { current ->
            if (current.format == BookFormat.TXT && !current.cloudOnly) {
                load(current)?.let { result[current.id] = it }
            } else runCatching { delete(current.id) }
        }
        val root = File(application.filesDir, "books")
        root.listFiles()?.filter { it.isDirectory }?.forEach { directory ->
            val name = directory.name
            if (name !in books && name.matches(BOOK_ID)) runCatching { delete(name) }
        }
        saveHashCache.keys.removeAll { generation -> generation.bookId !in eligibleBookIds }
        return result
    }

    @Synchronized
    fun delete(bookId: String) {
        val id = safeBookId(bookId)
        atomic(id).delete()
        saveHashCache.keys.removeAll { it.bookId == id }
    }

    private fun load(current: Book): NativeEditPreviewRecord? {
        val id = current.id
        val atomic = atomic(id)
        if (!atomic.baseFile.exists() && !File(atomic.baseFile.path + ".bak").exists()) return null
        return try {
            val bytes = atomic.openRead().use { input ->
                val output = ByteArrayOutputStream()
                val buffer = ByteArray(32 * 1024)
                while (true) {
                    val count = input.read(buffer)
                    if (count < 0) break
                    require(output.size() + count <= MAX_BYTES) { "TXT 预览记录过大" }
                    output.write(buffer, 0, count)
                }
                output.toByteArray()
            }
            val json = JSONObject(bytes.toString(Charsets.UTF_8))
            require(json.getInt("version") == VERSION && json.getString("bookId") == id)
            val base = repository.readBook(json.getJSONObject("baseBook"))
            val preview = repository.readBook(json.getJSONObject("previewBook"))
            require(current.format == BookFormat.TXT && !current.cloudOnly &&
                base.id == current.id && base.format == BookFormat.TXT &&
                base.contentVersion == current.contentVersion && base.sourceSha256 == current.sourceSha256 &&
                base.sourcePath == current.sourcePath && base.sourceUri == current.sourceUri &&
                preview.id == current.id && preview.format == BookFormat.TXT && !preview.cloudOnly && preview.hasTextEdits &&
                preview.contentVersion > base.contentVersion && preview.sourceSha256 == base.sourceSha256 &&
                preview.sourceUri == base.sourceUri) { "TXT 预览基线已变化" }
            val dirs = validateDirectories(id, json.getJSONArray("directories").let { array ->
                (0 until array.length()).map { File(array.getString(it)) }
            })
            val source = requireOwnedFile(preview.sourcePath, dirs, "TXT 原文预览文件不存在")
            require(json.getString("sourceSha256") == hashFile(source)) { "TXT 原文预览文件校验失败" }
            val cachedHashes = json.getJSONArray("chapterSha256")
            require(cachedHashes.length() == preview.chapters.size) { "TXT 章节预览记录数量无效" }
            val chapterFiles = preview.chapters.map { chapter -> requireOwnedFile(chapter.textPath, dirs, "TXT 章节预览文件不存在") }
            chapterFiles.forEachIndexed { index, file ->
                val row = cachedHashes.getJSONObject(index)
                require(File(row.getString("path")).canonicalFile == file.canonicalFile &&
                    row.getString("sha256") == hashFile(file)) { "TXT 章节预览文件校验失败" }
            }
            val annotations = json.getJSONArray("annotations").let { array ->
                (0 until array.length()).map { repository.readAnnotation(array.getJSONObject(it)) }
            }
            require(annotations.all { it.bookId == id }) { "TXT 预览批注书籍标识不匹配" }
            NativeEditPreviewRecord(base, preview, annotations, dirs)
        } catch (error: Exception) {
            // A changed baseline or temporary IO failure is not permission to erase a user's draft.
            recoveryIssues += "${current.title}: ${error.message ?: "旧版草稿无法自动恢复"}"
            saveHashCache.keys.removeAll { it.bookId == id }
            null
        }
    }

    /** GC must preserve draft-owned directories even when a conflicting/corrupt record cannot be applied. */
    @Synchronized
    fun protectedDirectories(): List<File> = File(application.filesDir, "books").listFiles().orEmpty()
        .filter { it.isDirectory && it.name.matches(BOOK_ID) }.flatMap { root ->
            val record = atomic(root.name).baseFile
            if (!record.isFile && !File(record.path + ".bak").isFile) emptyList()
            else root.listFiles().orEmpty().filter { it.isDirectory && it.name.matches(EDIT_DIRECTORY) && it.canonicalFile.parentFile == root.canonicalFile }
        }

    private fun validateDirectories(bookId: String, values: List<File>): List<File> {
        require(values.isNotEmpty()) { "TXT 预览目录缺失" }
        val bookRoot = File(application.filesDir, "books/$bookId").canonicalFile
        val dirs = values.map { it.canonicalFile }.distinct()
        require(dirs.size == values.size && dirs.all { dir ->
            dir.parentFile == bookRoot && dir.name.matches(EDIT_DIRECTORY) && dir.isDirectory
        }) { "TXT 预览目录路径无效" }
        return dirs
    }

    private fun requireOwnedFile(path: String?, directories: List<File>, message: String): File {
        val file = path?.let { runCatching { File(it).canonicalFile }.getOrNull() } ?: throw IOException(message)
        require(file.isFile && directories.any { isChild(it, file) }) { message }
        return file
    }

    private fun write(bookId: String, bytes: ByteArray) {
        require(bytes.size <= MAX_BYTES) { "TXT 预览记录过大" }
        val file = atomic(bookId)
        file.baseFile.parentFile?.mkdirs()
        val output = file.startWrite()
        try {
            output.write(bytes)
            file.finishWrite(output)
        } catch (error: Throwable) {
            file.failWrite(output)
            throw error
        }
    }

    private fun atomic(bookId: String): AtomicFile = AtomicFile(File(application.filesDir,
        "books/${safeBookId(bookId)}/native-edit-preview.json"))

    private fun safeBookId(value: String): String {
        require(value.matches(BOOK_ID)) { "书籍标识无效" }
        return value
    }

    private fun isChild(parent: File, child: File): Boolean =
        child.path.startsWith(parent.path.trimEnd(File.separatorChar) + File.separator)

    private fun hashFile(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        val buffer = ByteArray(64 * 1024)
        file.inputStream().buffered().use { input ->
            while (true) {
                val count = input.read(buffer)
                if (count < 0) break
                digest.update(buffer, 0, count)
            }
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }

    private fun hashOwnedFile(file: File, generation: HashGeneration, cacheable: Boolean): String {
        val stamp = FileStamp(file.canonicalPath, file.length(), file.lastModified())
        if (!cacheable) return hashFile(file)
        saveHashCache[generation]?.entries?.get(stamp)?.let { return it }
        val digest = hashFile(file)
        // Do not cache if the owned file changed while it was being hashed.
        if (file.isFile && file.length() == stamp.bytes && file.lastModified() == stamp.modified) {
            val group = saveHashCache.getOrPut(generation) { HashGroup() }
            if (group.entries.size < MAX_HASH_ENTRIES_PER_GROUP || stamp in group.entries) group.entries[stamp] = digest
        }
        return digest
    }

    private companion object {
        private const val VERSION = 1
        private const val MAX_BYTES = 32 * 1024 * 1024
        private const val MAX_HASH_GROUPS = 4
        private const val MAX_HASH_ENTRIES_PER_GROUP = 4096
        private val BOOK_ID = Regex("[A-Za-z0-9_-]{1,128}")
        private val EDIT_DIRECTORY = Regex("edit-[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}")
    }
}
