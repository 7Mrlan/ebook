package com.eyue.reader.data.cloud

import android.content.Context
import android.util.AtomicFile
import com.eyue.reader.data.Book
import com.eyue.reader.data.BookFormat
import com.eyue.reader.data.LibraryMode
import com.eyue.reader.data.documentFile
import kotlinx.coroutines.CancellationException
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.security.MessageDigest

private const val DIGEST_CACHE_LIMIT = 16 * 1024 * 1024

/** One upload owns this snapshot under the existing book lock. It never describes remote state. */
internal class ResourceDigestCache(context: Context, bookId: String, account: String,
    private val resources: CloudResourceAccess) {
    private data class Row(val token: String, val bytes: Long, val sha: String)
    private val file = AtomicFile(File(context.cacheDir,
        "cloud-resource-digests/${hash(account)}_${hash(bookId)}.bin"))
    private val previous = linkedMapOf<String, Row>()
    private val current = linkedMapOf<String, Row>()
    private val observed = linkedMapOf<String, Pair<String, String>>()
    private val hashes = mutableMapOf<String, String>()
    private var previousIdentityKey: String? = null
    private var previousIdentity: String? = null
    private var identityKey: String? = null
    private var identity: String? = null

    init { read() }

    fun inspect(assets: List<CloudAsset>, sources: Map<String, String>, check: () -> Unit): List<CloudAssetRecord> {
        val tokens = sources.mapValues { (_, source) -> observe(source, check) }
        val reusable = sources.mapNotNull { (name, source) ->
            val token = tokens[name]
            previous[sourceId(source)]?.takeIf { token != null && it.token == token }?.let {
                name to CloudAssetRecord(name, it.bytes, it.sha)
            }
        }.toMap()
        val records = CloudArchive.inspect(assets, check, reusable)
        verify(check)
        records.forEach { record ->
            val source = requireNotNull(sources[record.name])
            val key = sourceId(source)
            hashes[key] = record.sha256
            tokens[record.name]?.let { current[key] = Row(it, record.bytes, record.sha256) }
        }
        return records
    }

    fun contentIdentity(context: Context, book: Book, check: () -> Unit): String? {
        val entries = if (book.mode == LibraryMode.NOVEL) {
            val paths = if (book.format == BookFormat.PDF) book.chapters.flatMap { it.pages.map { page -> page.textPath } }
                else book.chapters.map { it.textPath }
            paths.map { it to -1 }
        } else book.chapters.flatMap { it.pages }.map { it.path to it.pdfPage }
        val inputs = JSONArray()
        var trustworthy = entries.isNotEmpty()
        for ((source, page) in entries) {
            check()
            val token = source?.let { observe(it, check) }
            if (source == null || token == null) trustworthy = false
            inputs.put(JSONArray().put(source?.let(::sourceId)).put(token).put(page))
        }
        // Cache the whole original algorithm: per-chapter SHA concatenation would change text-v1.
        identityKey = if (trustworthy) hash("identity-v1:${book.mode}:${book.format}:$inputs") else null
        identity = if (identityKey != null && previousIdentity != null && identityKey == previousIdentityKey) previousIdentity else
            cloudBookContentIdentity(context, book, check, resources) { hashes[sourceId(it)] }
        verify(check)
        // Null also represents an optional transient read failure; it cannot establish a checkpoint.
        if (identity == null) identityKey = null
        return identity
    }

    private fun observe(source: String, check: () -> Unit): String? {
        check()
        val token = resources.strongToken(source) ?: return null
        val key = sourceId(source)
        val old = observed[key]
        require(old == null || old.second == token) { "备份时源文件发生变化，请重试" }
        observed[key] = source to token
        return token
    }

    /** Recheck even cache hits immediately before manifest publication; ZIP still hashes actual bytes. */
    fun verify(check: () -> Unit) {
        for ((source, token) in observed.values) {
            check()
            require(resources.strongToken(source) == token) { "备份时源文件发生变化，请重试" }
        }
    }

    fun save(check: () -> Unit) {
        verify(check)
        if (current.isEmpty() && identityKey == null) return
        var output: java.io.FileOutputStream? = null
        try {
            val rows = JSONArray()
            current.forEach { (source, row) ->
                check()
                rows.put(JSONObject().put("source", source).put("token", row.token).put("bytes", row.bytes).put("sha", row.sha))
            }
            val bytes = JSONObject().put("version", 1).put("rows", rows)
                .put("identityKey", identityKey ?: JSONObject.NULL).put("identity", identity ?: JSONObject.NULL)
                .toString().toByteArray(Charsets.UTF_8)
            if (bytes.size > DIGEST_CACHE_LIMIT - 32) return
            file.baseFile.parentFile?.mkdirs()
            output = file.startWrite()
            output.write(bytes)
            output.write(MessageDigest.getInstance("SHA-256").digest(bytes))
            check()
            file.finishWrite(output)
        } catch (error: Exception) {
            output?.let(file::failWrite)
            if (error !is IOException && error !is SecurityException) throw error
            // The cache is disposable; a full verified backup must still work on cache IO failure.
        }
    }

    private fun read() {
        try {
            val bytes = file.openRead().use { input ->
                if (input.channel.size() !in 33L..DIGEST_CACHE_LIMIT.toLong()) return
                input.readBytes()
            }
            val payload = bytes.copyOf(bytes.size - 32)
            require(MessageDigest.getInstance("SHA-256").digest(payload).contentEquals(bytes.copyOfRange(payload.size, bytes.size)))
            val json = JSONObject(payload.toString(Charsets.UTF_8))
            require(json.getInt("version") == 1)
            val rows = json.getJSONArray("rows")
            require(rows.length() < CLOUD_ENTRY_LIMIT)
            val loaded = linkedMapOf<String, Row>()
            var total = 0L
            for (index in 0 until rows.length()) {
                val row = rows.getJSONObject(index)
                val source = row.getString("source")
                val token = row.getString("token")
                val size = row.getLong("bytes")
                val sha = row.getString("sha")
                require(source.length in 1..16384 && token.length in 1..4096 && size in 0..CLOUD_ARCHIVE_LIMIT &&
                    sha.matches(Regex("[a-f0-9]{64}")) && source !in loaded)
                require(size <= CLOUD_ARCHIVE_LIMIT - total)
                total += size
                loaded[source] = Row(token, size, sha)
            }
            val key = if (json.isNull("identityKey")) null else json.getString("identityKey")
            val value = if (json.isNull("identity")) null else json.getString("identity")
            require(key == null || key.matches(Regex("[a-f0-9]{64}")))
            require(value == null || value.matches(Regex("(?:text|pages)-v1:[a-f0-9]{64}")))
            previous.putAll(loaded)
            previousIdentityKey = if (value != null) key else null
            previousIdentity = value
        } catch (error: Exception) {
            if (error is CancellationException) throw error
            previous.clear()
        }
    }

    private fun sourceId(source: String): String = documentFile(source)?.canonicalPath ?: source
    private companion object {
        fun hash(value: String): String = CloudArchive.hex(MessageDigest.getInstance("SHA-256").digest(value.toByteArray(Charsets.UTF_8)))
    }
}
