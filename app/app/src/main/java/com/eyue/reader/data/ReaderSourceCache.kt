package com.eyue.reader.data

import android.content.Context
import android.util.AtomicFile
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import java.security.MessageDigest

private val readerSourceLocks = Array(32) { Mutex() }

internal fun readerCacheToken(value: String): String = MessageDigest.getInstance("SHA-256")
    .digest(value.toByteArray(Charsets.UTF_8)).joinToString("") { "%02x".format(it) }

/** Private imported originals are already durable. Only legacy SAF sources need a local projection. */
internal suspend fun prepareReaderSource(context: Context, book: Book): File = withContext(Dispatchers.IO) {
    val source = book.renditionPath ?: (if (book.sourceLinked) book.sourceUri ?: book.sourcePath else book.sourcePath ?: book.sourceUri)
        ?: throw java.io.IOException("缺少原始文件，阅读数据已保留")
    documentFile(source)?.takeIf { it.isFile }?.let { return@withContext it }
    val identity = readerCacheToken("${book.id}:${book.contentVersion}:${book.sourceSha256}:${documentSourceIdentity(context, source)}")
    val target = File(context.filesDir, "books/${book.id}/engine/$identity/source.${book.format.name.lowercase()}")
    readerSourceLocks[(identity.hashCode() and Int.MAX_VALUE) % readerSourceLocks.size].withLock {
        val atomic = AtomicFile(target)
        // AtomicFile owns crash recovery; a canceled copy cannot replace a previously complete original.
        if (atomic.baseFile.isFile && atomic.baseFile.length() > 0) return@withLock atomic.openRead().use { target }
        val output = atomic.startWrite()
        try {
            openDocumentStream(context, source).use { input ->
                val buffer = ByteArray(64 * 1024)
                while (true) {
                    currentCoroutineContext().ensureActive()
                    val count = input.read(buffer)
                    if (count < 0) break
                    output.write(buffer, 0, count)
                }
            }
            require(output.channel.size() > 0) { "原始文件为空" }
            currentCoroutineContext().ensureActive()
            atomic.finishWrite(output)
        } catch (error: Throwable) { atomic.failWrite(output); throw error }
        target
    }
}

internal suspend fun prepareReaderRendition(context: Context, book: Book): File {
    val source = prepareReaderSource(context, book)
    if (book.format != BookFormat.MOBI || book.renditionPath != null) return source
    return withContext(Dispatchers.IO) {
        val identity = readerCacheToken("${book.id}:${book.contentVersion}:${book.sourceSha256}:${source.absolutePath}:${source.length()}:${source.lastModified()}:${com.eyue.reader.mobi.MobiConverter.RENDITION_NAME}")
        val target = File(context.filesDir, "books/${book.id}/engine/$identity/publication.epub")
        readerSourceLocks[(identity.hashCode() and Int.MAX_VALUE) % readerSourceLocks.size].withLock {
            if (!target.isFile) {
                val active = currentCoroutineContext()
                com.eyue.reader.mobi.MobiConverter.convert(source, target) { active.ensureActive() }
            }
            target
        }
    }
}

/** Metadata is only reused while the immutable original and its generation still match. */
internal fun readerSpeechSourceIdentity(book: Book): String {
    val source = (book.renditionPath ?: book.sourcePath)?.let(::File)
    return readerCacheToken("speech-v2:${book.id}:${book.contentVersion}:${book.sourceSha256}:${book.renditionPath}:${book.sourcePath}:${book.sourceUri}:${source?.length()}:${source?.lastModified()}")
}
