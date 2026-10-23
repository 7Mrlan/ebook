package com.eyue.reader.data

import android.content.Context
import android.net.Uri
import java.io.File
import java.io.IOException
import java.security.MessageDigest
import java.util.UUID
import java.util.zip.ZipFile

internal enum class DocumentImportFailure { PERMISSION, EMPTY, CORRUPT, UNSUPPORTED, DECODE, STORAGE }
internal class DocumentImportException(val reason: DocumentImportFailure, message: String, cause: Throwable? = null) : IOException(message, cause)

/** A process owns an unfinished directory until shelf commit; after a crash its marker grants recovery ownership. */
internal class StagedDocumentImport private constructor(val id: String, val directory: File) : AutoCloseable {
    private val marker = File(directory, ".importing")
    lateinit var original: File
        private set
    lateinit var sha256: String
        private set
    private var committed = false
    private var recoveryRequired = false

    fun copy(context: Context, uri: Uri, hint: BookFormat?, checkActive: () -> Unit): BookFormat {
        val temporary = File(directory, "original/source.part").apply { parentFile!!.mkdirs() }
        val digest = MessageDigest.getInstance("SHA-256")
        try {
            openDocumentStream(context, uri.toString()).use { input -> temporary.outputStream().use { output ->
                val buffer = ByteArray(64 * 1024)
                while (true) {
                    checkActive()
                    val count = input.read(buffer)
                    if (count < 0) break
                    output.write(buffer, 0, count)
                    digest.update(buffer, 0, count)
                }
                output.fd.sync()
            } }
        } catch (error: SecurityException) {
            throw DocumentImportException(DocumentImportFailure.PERMISSION, "没有源文件读取权限，请重新选择", error)
        }
        if (temporary.length() == 0L) throw DocumentImportException(DocumentImportFailure.EMPTY, "文件为空")
        checkActive()
        val format = detect(temporary, hint)
        original = File(temporary.parentFile, "source.${format.name.lowercase()}")
        check(temporary.renameTo(original)) { "无法提交原文件" }
        sha256 = digest.digest().joinToString("") { "%02x".format(it) }
        return format
    }

    fun commit() { committed = true; marker.delete() }
    fun deferRecovery() { recoveryRequired = true }
    override fun close() {
        try { if (!committed && !recoveryRequired) directory.deleteRecursively() }
        finally { synchronized(active) { active.remove(directory.absolutePath) } }
    }

    companion object {
        private val active = mutableSetOf<String>()
        fun begin(context: Context): StagedDocumentImport {
            val id = UUID.randomUUID().toString()
            val directory = File(context.filesDir, "books/$id")
            synchronized(active) {
                check(directory.mkdirs()) { "无法创建图书暂存目录" }
                active += directory.absolutePath
                try { File(directory, ".importing").writeText(id) }
                catch (error: Throwable) { active -= directory.absolutePath; directory.deleteRecursively(); throw error }
            }
            return StagedDocumentImport(id, directory)
        }

        fun recover(context: Context) {
            // A damaged catalogue cannot authorize deleting any potential user resource.
            synchronized(active) {
                val owned = LibraryRepository(context).load().books.mapTo(mutableSetOf()) { it.id }
                File(context.filesDir, "books").listFiles().orEmpty().filter { File(it, ".importing").isFile }.forEach {
                    if (it.absolutePath !in active) {
                        if (it.name in owned) File(it, ".importing").delete() else it.deleteRecursively()
                    }
                }
            }
        }

        private fun detect(file: File, hint: BookFormat?): BookFormat {
            val prefix = file.inputStream().use { input -> ByteArray(80).let { bytes -> bytes.copyOf(input.read(bytes).coerceAtLeast(0)) } }
            if (prefix.take(5).toByteArray().toString(Charsets.US_ASCII) == "%PDF-") return BookFormat.PDF
            if (prefix.size >= 68 && prefix.copyOfRange(60, 68).toString(Charsets.US_ASCII) in setOf("BOOKMOBI", "TEXtREAd")) return BookFormat.MOBI
            if (prefix.size >= 4 && prefix[0] == 0x50.toByte() && prefix[1] == 0x4b.toByte()) {
                try { ZipFile(file).use { zip ->
                    if (zip.getEntry("META-INF/container.xml") != null) return BookFormat.EPUB
                } } catch (error: IOException) { throw DocumentImportException(DocumentImportFailure.CORRUPT, "压缩文档已损坏", error) }
                throw DocumentImportException(DocumentImportFailure.UNSUPPORTED, "压缩文件不是 EPUB")
            }
            if (hint == BookFormat.TXT) return BookFormat.TXT
            if (hint == null) throw DocumentImportException(DocumentImportFailure.UNSUPPORTED, "不支持的文件格式")
            throw DocumentImportException(DocumentImportFailure.CORRUPT, "文件内容与声明的 ${hint.name} 格式不符")
        }
    }
}
