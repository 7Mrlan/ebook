package com.eyue.reader.data.cloud

import android.content.Context
import com.eyue.reader.data.openDocumentStream
import java.io.File
import java.io.InputStream
import java.io.RandomAccessFile

/** Counts bytes returned by real source streams, including identity and ZIP reads. Not lazy EPUB IO. */
internal class CountingCloudResources(
    private val context: Context,
    private val token: (String) -> String?
) : CloudResourceAccess {
    val bytes = linkedMapOf<String, Long>()
    var onRead: (String) -> Unit = {}
    override fun strongToken(source: String): String? = token(source)
    override fun open(source: String): InputStream {
        val input = openDocumentStream(context, source)
        return object : InputStream() {
            override fun read(): Int = input.read().also { if (it >= 0) counted(1) }
            override fun read(buffer: ByteArray, offset: Int, length: Int): Int =
                input.read(buffer, offset, length).also { if (it > 0) counted(it) }
            private fun counted(count: Int) {
                bytes[source] = (bytes[source] ?: 0L) + count
                onRead(source)
            }
            override fun close() = input.close()
        }
    }
}

internal class ResourceTestCredentials : CloudCredentialStore {
    var value = CloudCredentials("resource-test", "password")
    override fun read(): CloudCredentials = value
    override fun write(credentials: CloudCredentials) { value = credentials }
    override fun clear() = error("unused")
}

internal class ResourceTestTransport : CloudTransport {
    val files = linkedMapOf<String, ByteArray>()
    var uploads = 0
    var manifestReads = 0
    var beforeManifestRead: () -> Unit = {}
    override fun ensureCollection(path: String) {}
    override fun collections(path: String): List<String> = emptyList()
    override fun metadata(path: String, maximum: Int): ByteArray? {
        if (path.endsWith("/manifest.json")) { manifestReads++; beforeManifestRead() }
        return files[path]?.copyOf()?.also { require(it.size <= maximum) }
    }
    override fun putMetadata(path: String, bytes: ByteArray) { files[path] = bytes.copyOf() }
    override fun versionedMetadata(path: String): CloudVersionedMetadata? =
        files[path]?.let { CloudVersionedMetadata(it.copyOf(), it.contentHashCode().toString()) }
    override fun putVersionedMetadata(path: String, bytes: ByteArray, etag: String?): Boolean {
        if (etag != files[path]?.contentHashCode()?.toString()) return false
        putMetadata(path, bytes)
        return true
    }
    override fun deleteCollection(path: String) { files.keys.removeAll { it.startsWith(path) } }
    override fun upload(path: String, file: File, offset: Long, bytes: Long, progress: (Long) -> Unit) {
        files[path] = ByteArray(bytes.toInt()).also { data ->
            RandomAccessFile(file, "r").use { it.seek(offset); it.readFully(data) }
        }
        uploads++
        progress(bytes)
    }
    override fun download(path: String, file: File, append: Boolean, maximum: Long, progress: (Long) -> Unit): Long {
        val bytes = requireNotNull(files[path])
        require(bytes.size <= maximum)
        java.io.FileOutputStream(file, append).use { it.write(bytes) }
        progress(bytes.size.toLong())
        return bytes.size.toLong()
    }
}
