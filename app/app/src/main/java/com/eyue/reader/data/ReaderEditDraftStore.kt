package com.eyue.reader.data

import android.content.Context
import android.net.Uri
import android.util.AtomicFile
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.security.MessageDigest

/** Durable, bounded edit intents. The caller owns book-level coordination with saves and sync. */
internal class ReaderEditDraftStore(context: Context) {
    private val directory = File(context.filesDir, "reader-edit-drafts")

    fun load(bookId: String): List<ReaderEditDraft> = synchronized(bookLock(bookId)) {
        requireBookId(bookId)
        val file = atomicFile(bookId)
        if (!file.baseFile.exists() && !File(file.baseFile.path + ".bak").exists()) return@synchronized emptyList()
        val bytes = file.openRead().use { input ->
            val output = ByteArrayOutputStream()
            val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
            while (true) {
                val count = input.read(buffer)
                if (count < 0) break
                if (output.size() + count > MAX_BOOK_BYTES) throw IOException("编辑草稿文件超过大小限制")
                output.write(buffer, 0, count)
            }
            output.toByteArray()
        }
        val json = try { JSONObject(bytes.toString(Charsets.UTF_8)) }
        catch (error: Exception) { throw IOException("编辑草稿文件无法读取", error) }
        if (json.optInt("version") != VERSION || json.optString("bookId") != bookId) {
            throw IOException("编辑草稿文件版本或书籍标识无效")
        }
        val rows = json.optJSONArray("drafts") ?: throw IOException("编辑草稿列表缺失")
        if (rows.length() > MAX_DRAFTS_PER_BOOK) throw IOException("编辑草稿数量超过限制")
        val drafts = ArrayList<ReaderEditDraft>(rows.length())
        val ids = HashSet<String>()
        for (index in 0 until rows.length()) {
            val row = rows.optJSONObject(index) ?: throw IOException("编辑草稿记录无效")
            val draft = try { ReaderEditDraft.fromJson(bookId, row) }
            catch (error: Exception) { throw IOException("编辑草稿记录无效", error) }
            validate(draft)
            if (!ids.add(draft.id)) throw IOException("编辑草稿标识重复")
            drafts += draft
        }
        drafts
    }

    /** Replaces a draft with the same id, or appends it. A failed write leaves AtomicFile's old value. */
    fun save(draft: ReaderEditDraft) = synchronized(bookLock(draft.bookId)) {
        validate(draft)
        val drafts = load(draft.bookId).toMutableList()
        val index = drafts.indexOfFirst { it.id == draft.id }
        if (index >= 0) drafts[index] = draft else drafts += draft
        require(drafts.size <= MAX_DRAFTS_PER_BOOK) { "每本书最多保存 $MAX_DRAFTS_PER_BOOK 条编辑草稿" }
        write(draft.bookId, drafts)
    }

    /**
     * Validates and replaces a whole multi-resource edit batch in one AtomicFile write. Search
     * replacement must not leave a subset of resource drafts if the per-book cap is reached.
     */
    fun saveBatch(bookId: String, batch: List<ReaderEditDraft>) = synchronized(bookLock(bookId)) {
        requireBookId(bookId)
        require(batch.isNotEmpty() && batch.all { it.bookId == bookId }) { "批量编辑草稿书籍标识无效" }
        batch.forEach(::validate)
        require(batch.map { it.id }.distinct().size == batch.size) { "批量编辑草稿标识重复" }
        val drafts = load(bookId).toMutableList()
        batch.forEach { draft ->
            val index = drafts.indexOfFirst { it.id == draft.id }
            if (index >= 0) drafts[index] = draft else drafts += draft
        }
        require(drafts.size <= MAX_DRAFTS_PER_BOOK) { "每本书最多保存 $MAX_DRAFTS_PER_BOOK 条编辑草稿" }
        write(bookId, drafts)
    }

    /** Returns false when the id was not present. */
    fun delete(bookId: String, draftId: String): Boolean = synchronized(bookLock(bookId)) {
        requireBookId(bookId)
        requireDraftId(draftId)
        val drafts = load(bookId).toMutableList()
        if (!drafts.removeAll { it.id == draftId }) return@synchronized false
        if (drafts.isEmpty()) atomicFile(bookId).delete() else write(bookId, drafts)
        true
    }

    private fun write(bookId: String, drafts: List<ReaderEditDraft>) {
        check(directory.isDirectory || directory.mkdirs()) { "无法创建编辑草稿目录" }
        require(estimatedJsonBytes(bookId, drafts) <= MAX_BOOK_BYTES) {
            "每本书的编辑草稿总量不能超过 ${MAX_BOOK_BYTES / (1024 * 1024)} MiB"
        }
        val json = JSONObject().put("version", VERSION).put("bookId", bookId)
            .put("drafts", JSONArray(drafts.map(ReaderEditDraft::toJson)))
        val bytes = json.toString().toByteArray(Charsets.UTF_8)
        require(bytes.size <= MAX_BOOK_BYTES) { "每本书的编辑草稿总量不能超过 ${MAX_BOOK_BYTES / (1024 * 1024)} MiB" }
        val file = atomicFile(bookId)
        val output = file.startWrite()
        try {
            output.write(bytes)
            file.finishWrite(output)
        } catch (error: Exception) {
            file.failWrite(output)
            throw error
        }
    }

    private fun atomicFile(bookId: String) = AtomicFile(File(directory, fileName(bookId)))

    private fun bookLock(bookId: String): Any = BOOK_LOCKS[(fileName(bookId).hashCode() and Int.MAX_VALUE) % BOOK_LOCKS.size]

    /** Upper-bounds the final UTF-8 JSON size without materializing copies of large draft strings. */
    private fun estimatedJsonBytes(bookId: String, drafts: List<ReaderEditDraft>): Long {
        val emptyRows = JSONArray(drafts.map { draft ->
            JSONObject().put("id", "").put("baseSha256", "").put("contentVersion", 0L)
                .put("resourceHref", "").put("expectedText", "").put("replacementText", "")
                .put("anchorJson", "").put("createdAt", 0L)
        })
        val skeleton = JSONObject().put("version", VERSION).put("bookId", "").put("drafts", emptyRows)
        var total = skeleton.toString().length.toLong() + jsonStringPayloadBytes(bookId)
        drafts.forEach { draft ->
            total += jsonStringPayloadBytes(draft.id)
            total += jsonStringPayloadBytes(draft.baseSha256)
            total += jsonStringPayloadBytes(draft.resourceHref)
            total += jsonStringPayloadBytes(draft.expectedText)
            total += jsonStringPayloadBytes(draft.replacementText)
            total += jsonStringPayloadBytes(draft.anchorJson)
            total += draft.contentVersion.toString().length - 1L
            total += draft.createdAt.toString().length - 1L
        }
        return total
    }

    /** Byte count excluding the quotes already present in the empty-string JSON skeleton. */
    private fun jsonStringPayloadBytes(value: String): Long {
        var bytes = 0L
        var index = 0
        while (index < value.length) {
            val char = value[index]
            when {
                char == '"' || char == '\\' -> bytes += 2
                char == '\b' || char == '\t' || char == '\n' || char == '\u000c' || char == '\r' -> bytes += 2
                char.code <= 0x1f || char == '\u2028' || char == '\u2029' -> bytes += 6
                char.isHighSurrogate() && value.getOrNull(index + 1)?.isLowSurrogate() == true -> {
                    bytes += 4
                    index++
                }
                char.isSurrogate() -> bytes += 6
                char.code <= 0x7f -> bytes++
                char.code <= 0x7ff -> bytes += 2
                else -> bytes += 3
            }
            index++
        }
        return bytes
    }

    private fun fileName(bookId: String): String = MessageDigest.getInstance("SHA-256")
        .digest(bookId.toByteArray(Charsets.UTF_8)).joinToString("") { "%02x".format(it) } + ".json"

    private fun validate(draft: ReaderEditDraft) {
        requireBookId(draft.bookId)
        requireDraftId(draft.id)
        require(draft.baseSha256.matches(Regex("[0-9a-fA-F]{64}"))) { "基线 SHA-256 无效" }
        require(draft.contentVersion >= 0L) { "内容版本无效" }
        requireValidHref(draft.resourceHref)
        require(draft.expectedText.isNotEmpty()) { "原文范围不能为空" }
        require(jsonStringPayloadBytes(draft.expectedText) <= MAX_RESOURCE_TEXT_BYTES) { "单条草稿原文超过 10 MiB" }
        require(jsonStringPayloadBytes(draft.replacementText) <= MAX_RESOURCE_TEXT_BYTES) { "单条草稿修改文本超过 10 MiB" }
        require(jsonStringPayloadBytes(draft.anchorJson) <= MAX_ANCHOR_BYTES) { "定位信息超过大小限制" }
        val anchor = JSONObject(draft.anchorJson)
        require(anchor.length() > 0) { "定位信息不能为空" }
        require(draft.createdAt > 0L) { "草稿创建时间无效" }
    }

    private fun requireBookId(value: String) {
        require(value.isNotBlank() && value.length <= MAX_ID_LENGTH && value.none(Char::isISOControl)) { "书籍标识无效" }
    }

    private fun requireDraftId(value: String) {
        require(value.matches(Regex("[A-Za-z0-9_-]{1,80}"))) { "草稿标识无效" }
    }

    private fun requireValidHref(value: String) {
        require(value.isNotBlank() && value.length <= MAX_HREF_LENGTH && value.none(Char::isISOControl)) { "EPUB 资源路径无效" }
        val uri = Uri.parse(value)
        require(uri.scheme == null && uri.authority == null && uri.query == null && uri.fragment == null) { "EPUB 资源路径必须是相对资源路径" }
        val path = uri.path.orEmpty()
        require(path.isNotBlank() && !path.startsWith('/') && '\\' !in path) { "EPUB 资源路径无效" }
        require(path.split('/').all { it.isNotEmpty() && it != "." && it != ".." }) { "EPUB 资源路径越界" }
    }

    companion object {
        private const val VERSION = 1
        private const val MAX_ID_LENGTH = 512
        private const val MAX_HREF_LENGTH = 4096
        private const val MAX_ANCHOR_BYTES = 64 * 1024
        private const val MAX_RESOURCE_TEXT_BYTES = 10 * 1024 * 1024
        private const val MAX_DRAFTS_PER_BOOK = 500
        private const val MAX_BOOK_BYTES = 32 * 1024 * 1024
        // All store instances in this process use the same bounded striped locks. AtomicFile
        // protects crash recovery but does not serialize concurrent writers from distinct instances.
        private val BOOK_LOCKS = Array(64) { Any() }
    }
}

internal data class ReaderEditDraft(
    val id: String,
    val bookId: String,
    val baseSha256: String,
    val contentVersion: Long,
    val resourceHref: String,
    val expectedText: String,
    val replacementText: String,
    val anchorJson: String,
    val createdAt: Long
) {
    internal fun toJson() = JSONObject().put("id", id).put("baseSha256", baseSha256)
        .put("contentVersion", contentVersion).put("resourceHref", resourceHref)
        .put("expectedText", expectedText).put("replacementText", replacementText)
        .put("anchorJson", anchorJson).put("createdAt", createdAt)

    companion object {
        internal fun fromJson(bookId: String, json: JSONObject) = ReaderEditDraft(
            id = json.getString("id"), bookId = bookId, baseSha256 = json.getString("baseSha256"),
            contentVersion = json.getLong("contentVersion"), resourceHref = json.getString("resourceHref"),
            expectedText = json.getString("expectedText"), replacementText = json.getString("replacementText"),
            anchorJson = json.getString("anchorJson"), createdAt = json.getLong("createdAt")
        )
    }
}
