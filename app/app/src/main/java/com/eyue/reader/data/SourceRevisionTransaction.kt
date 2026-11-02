package com.eyue.reader.data

import android.content.Context
import android.net.Uri
import android.util.AtomicFile
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileNotFoundException
import java.io.IOException
import java.security.MessageDigest
import java.util.UUID
import java.nio.file.Files
import java.nio.file.StandardCopyOption

/** A crash-recoverable external-source replacement. The candidate is owned by the caller. */
internal class SourceRevisionTransaction private constructor(
    private val context: Context,
    val bookId: String,
    val externalSource: String?,
    val oldPrivateSource: File,
    val candidate: File,
    private val transactionDirectory: File,
    private val backup: File?,
    private val baseSha256: String?,
    private val targetSha256: String,
    private var phase: Phase
) {
    enum class Phase { PREPARED, WRITING, WRITTEN }

    @Synchronized
    fun commitExternal() {
        check(candidate.isFile && fileHash(candidate) == targetSha256) { "候选版本已变化，未提交" }
        val source = externalSource ?: run { phase = Phase.WRITTEN; writeJournal(); return }
        if (isSameFileSource(source, oldPrivateSource)) {
            phase = Phase.WRITTEN
            writeJournal()
            return
        }
        val base = requireNotNull(baseSha256)
        val savedBackup = requireNotNull(backup)
        val actual = documentHash(context, source)
        check(actual == base) { "外部原件已变化，未覆盖该文件" }
        phase = Phase.WRITING
        writeJournal()
        try {
            replaceDocument(context, source, candidate)
            check(documentHash(context, source) == targetSha256) { "外部原件写入校验失败" }
            phase = Phase.WRITTEN
            writeJournal()
        } catch (error: Exception) {
            // SAF writes may be interrupted. Restore only while the observed bytes still match
            // either side of this transaction; an unknown revision belongs to another writer.
            runCatching { restoreIfOurs(context, source, savedBackup, base, targetSha256) }
            throw error
        }
    }

    /** Call only after the new private revision and its library record are durably committed. */
    @Synchronized
    fun finish() {
        require(phase == Phase.WRITTEN) { "外部原件尚未提交" }
        if (backup?.exists() == true && !backup.delete()) throw IOException("无法删除外部原件备份；事务记录已保留")
        atomicJournal(transactionDirectory).delete()
        if (!transactionDirectory.delete() && transactionDirectory.exists()) throw IOException("无法删除事务目录")
    }

    /** Restores our external write if still present. The candidate is never deleted. */
    @Synchronized
    fun rollback() {
        val source = externalSource
        val saved = backup
        val base = baseSha256
        if (source != null && saved != null && base != null && !isSameFileSource(source, oldPrivateSource)) {
            restoreIfOurs(context, source, saved, base, targetSha256)
            val current = documentHash(context, source)
            check(current == base) { "外部原件未恢复到基线；保留事务备份以便人工恢复" }
        }
        if (backup?.exists() == true && !backup.delete()) throw IOException("无法删除外部原件备份；事务记录已保留")
        atomicJournal(transactionDirectory).delete()
        if (!transactionDirectory.delete() && transactionDirectory.exists()) throw IOException("无法删除事务目录")
    }

    private fun writeJournal() {
        val json = JSONObject().put("version", VERSION).put("bookId", bookId)
            .put("transactionId", transactionDirectory.name).put("phase", phase.name)
            .put("externalSource", externalSource ?: JSONObject.NULL)
            .put("oldPrivateSource", oldPrivateSource.canonicalPath)
            .put("candidate", candidate.canonicalPath)
            .put("backup", backup?.canonicalPath ?: JSONObject.NULL)
            .put("baseSha256", baseSha256 ?: JSONObject.NULL).put("targetSha256", targetSha256)
        val atomic = atomicJournal(transactionDirectory)
        val output = atomic.startWrite()
        try {
            output.write(json.toString().toByteArray(Charsets.UTF_8))
            atomic.finishWrite(output)
        } catch (error: Exception) {
            atomic.failWrite(output)
            throw error
        }
    }

    companion object {
        private const val VERSION = 1
        private const val JOURNAL_FILE = "transaction.json"
        private val BOOK_ID = Regex("[A-Za-z0-9_-]{1,120}")
        private val SHA256 = Regex("[0-9a-fA-F]{64}")
        private val UUID_NAME = Regex("[0-9a-fA-F-]{36}")
        private const val MAX_JOURNAL_BYTES = 64 * 1024

        /** Creates backup and PREPARED journal before any external write is allowed. */
        fun prepare(
            context: Context,
            bookId: String,
            externalSource: String?,
            oldPrivateSource: File,
            candidate: File,
            newSha: String
        ): SourceRevisionTransaction {
            require(BOOK_ID.matches(bookId)) { "书籍标识不能安全用于事务目录" }
            require(SHA256.matches(newSha)) { "新版本 SHA-256 无效" }
            val old = oldPrivateSource.canonicalFile
            val next = candidate.canonicalFile
            check(old.isFile) { "旧私有版本不存在" }
            check(next.isFile) { "候选私有版本不存在" }
            require(old != next) { "候选版本必须是独立于旧版本的新文件" }
            val root = bookRoot(context, bookId)
            require(isChild(root, next) && !isChild(File(root, "source-transactions"), next)) {
                "候选版本必须位于该书的私有版本目录"
            }
            require(isChild(root, old)) { "旧私有版本必须位于该书的私有版本目录" }
            val targetSha = fileHash(next)
            require(targetSha.equals(newSha, ignoreCase = true)) { "候选版本与目标 SHA-256 不一致" }
            val oldSha = fileHash(old)
            val same = externalSource != null && isSameFileSource(externalSource, old)
            val transactionDirectory = File(File(root, "source-transactions"), UUID.randomUUID().toString())
            check(transactionDirectory.mkdirs()) { "无法创建源版本事务目录" }
            var backup: File? = null
            var baseSha: String? = null
            try {
                if (externalSource != null && !same) {
                    requireWritable(context, externalSource)
                    val destination = File(transactionDirectory, "external.backup")
                    backup = destination
                    documentInput(context, externalSource).use { input ->
                        destination.outputStream().use { output -> input.copyTo(output) }
                    }
                    val actual = fileHash(destination)
                    require(actual == oldSha) { "外部原件与旧私有版本不同，事务未准备" }
                    baseSha = actual
                }
                val transaction = SourceRevisionTransaction(context.applicationContext, bookId, externalSource,
                    old, next, transactionDirectory, backup, baseSha, targetSha, Phase.PREPARED)
                transaction.writeJournal()
                return transaction
            } catch (error: Exception) {
                backup?.delete()
                atomicJournal(transactionDirectory).delete()
                transactionDirectory.delete()
                if (error is SecurityException || error is FileNotFoundException) {
                    throw SourceWritePermissionRequiredException(externalSource.orEmpty())
                }
                throw error
            }
        }

        /** Recovers only transactions whose recorded paths are inside their expected private book area. */
        fun recover(context: Context, books: List<Book>): List<String> {
            val issues = mutableListOf<String>()
            val byId = books.associateBy { it.id }
            for ((bookId, book) in byId) {
                if (!BOOK_ID.matches(bookId)) continue
                val root = bookRoot(context, bookId)
                val transactions = File(root, "source-transactions")
                transactions.listFiles()?.filter { it.isDirectory && UUID_NAME.matches(it.name) }?.forEach { directory ->
                    try {
                        val journalFile = File(directory, JOURNAL_FILE)
                        if (!journalFile.exists() && !File(directory, "$JOURNAL_FILE.bak").exists() &&
                            directory.list().isNullOrEmpty()) {
                            if (!directory.delete() && directory.exists()) {
                                issues += "$bookId/${directory.name}: 空事务目录未能清理"
                            }
                            return@forEach
                        }
                        val record = readRecord(directory)
                        if (record.bookId != bookId || record.transactionId != directory.name ||
                            !validRecordPaths(root, directory, record, verifyExternalBackup = false) || !belongsToBook(book, record)) {
                            issues += "$bookId/${directory.name}: 事务记录路径无效，已保留"
                            return@forEach
                        }
                        val candidateIsCommitted = book.sourcePath?.let { path ->
                            runCatching { File(path).canonicalFile == record.candidate.canonicalFile &&
                                book.sourceSha256.equals(record.targetSha256, ignoreCase = true) &&
                                record.candidate.isFile && fileHash(record.candidate) == record.targetSha256 }.getOrDefault(false)
                        } ?: false
                        if (candidateIsCommitted) {
                            cleanup(directory, record.backup)
                            return@forEach
                        }
                        if (!validRecordPaths(root, directory, record, verifyExternalBackup = true)) {
                            issues += "$bookId/${directory.name}: 事务备份或旧版本校验失败，已保留"
                            return@forEach
                        }
                        val source = record.externalSource
                        val backup = record.backup
                        val base = record.baseSha256
                        if (source != null && backup != null && base != null && !isSameFileSource(source, record.oldPrivateSource)) {
                            val current = documentHash(context, source)
                            when (current) {
                                record.targetSha256 -> {
                                    if (!sourceRevisionMayHaveWritten(record.phase)) {
                                        issues += "$bookId/${directory.name}: 原件在事务写入前已变化，事务与备份均保留"
                                        return@forEach
                                    }
                                    check(backup.isFile && fileHash(backup) == base) { "事务备份缺失或 hash 无效，无法恢复外部原件" }
                                    replaceDocument(context, source, backup)
                                    check(documentHash(context, source) == base) { "原件恢复回读校验失败" }
                                }
                                base -> Unit
                                else -> {
                                    issues += "$bookId/${directory.name}: 外部原件 hash 已变化，事务与备份均保留"
                                    return@forEach
                                }
                            }
                        }
                        cleanup(directory, backup)
                    } catch (error: Exception) {
                        issues += "$bookId/${directory.name}: ${error.message ?: "恢复失败"}，事务与备份已保留"
                    }
                }
            }
            return issues
        }

        private data class Journal(
            val bookId: String,
            val transactionId: String,
            val phase: Phase,
            val externalSource: String?,
            val oldPrivateSource: File,
            val candidate: File,
            val backup: File?,
            val baseSha256: String?,
            val targetSha256: String
        )

        private fun readRecord(directory: File): Journal {
            val atomic = atomicJournal(directory)
            val bytes = atomic.openRead().use { input ->
                val out = ByteArrayOutputStream()
                val buffer = ByteArray(4096)
                while (true) {
                    val count = input.read(buffer)
                    if (count < 0) break
                    if (out.size() + count > MAX_JOURNAL_BYTES) throw IOException("事务记录超过大小限制")
                    out.write(buffer, 0, count)
                }
                out.toByteArray()
            }
            val json = JSONObject(bytes.toString(Charsets.UTF_8))
            require(json.getInt("version") == VERSION)
            val external = json.optString("externalSource").takeUnless { it.isEmpty() || it == "null" }
            val backupPath = json.optString("backup").takeUnless { it.isEmpty() || it == "null" }
            val base = json.optString("baseSha256").takeUnless { it.isEmpty() || it == "null" }
            val phase = try { Phase.valueOf(json.getString("phase")) } catch (error: Exception) { throw IOException("未知事务阶段", error) }
            return Journal(json.getString("bookId"), json.getString("transactionId"), phase, external,
                File(json.getString("oldPrivateSource")), File(json.getString("candidate")), backupPath?.let(::File), base,
                json.getString("targetSha256").lowercase())
        }

        private fun validRecordPaths(root: File, directory: File, record: Journal, verifyExternalBackup: Boolean): Boolean {
            if (!SHA256.matches(record.targetSha256) || record.baseSha256?.let(SHA256::matches) == false) return false
            if (!isChild(root, record.oldPrivateSource) || !isChild(root, record.candidate) || isChild(File(root, "source-transactions"), record.candidate)) return false
            if (record.oldPrivateSource.canonicalFile == record.candidate.canonicalFile) return false
            val expectedBackup = File(directory, "external.backup").canonicalFile
            if (record.backup?.canonicalFile != if (record.externalSource != null && record.baseSha256 != null) expectedBackup else null) return false
            val samePrivateFile = record.externalSource?.let { isSameFileSource(it, record.oldPrivateSource) } == true
            if (record.externalSource == null && (record.baseSha256 != null || record.backup != null)) return false
            if (record.externalSource != null && !samePrivateFile) {
                val base = record.baseSha256 ?: return false
                val backup = record.backup ?: return false
                // The external URI may be an explicitly selected replacement URI that differs
                // from the old library URI. Bind its authority to the exact private base and
                // transaction-owned backup captured before any external write.
                if (verifyExternalBackup && (!record.oldPrivateSource.isFile || fileHash(record.oldPrivateSource) != base ||
                    !backup.isFile || fileHash(backup) != base)) return false
            }
            return record.backup?.let { isChild(directory, it) } ?: true
        }

        private fun belongsToBook(book: Book, record: Journal): Boolean {
            val currentPrivate = book.sourcePath?.let { runCatching { File(it).canonicalFile }.getOrNull() } ?: return false
            if (currentPrivate != record.oldPrivateSource.canonicalFile && currentPrivate != record.candidate.canonicalFile) return false
            // Journal paths are accepted only after validRecordPaths binds the old private
            // revision, candidate, and backup to this book's private transaction directory.
            // The journal's external URI is the user-authorized write target and can differ from
            // the book's pre-save sourceUri when SAF returned a new URI for the same document.
            val external = record.externalSource ?: return true
            if (isSameFileSource(external, record.oldPrivateSource)) return true
            return record.baseSha256 != null && record.backup != null
        }

        private fun cleanup(directory: File, backup: File?) {
            if (backup?.exists() == true && !backup.delete()) throw IOException("无法删除事务备份")
            atomicJournal(directory).delete()
            if (!directory.delete() && directory.exists()) throw IOException("无法删除事务目录")
        }

        private fun restoreIfOurs(context: Context, source: String, backup: File, base: String, target: String) {
            when (documentHash(context, source)) {
                base -> Unit
                target -> {
                    check(backup.isFile && fileHash(backup) == base) { "事务备份 hash 无效，拒绝覆盖外部原件" }
                    replaceDocument(context, source, backup)
                    check(documentHash(context, source) == base) { "外部原件恢复校验失败" }
                }
                else -> throw IOException("外部原件已出现其他版本；保留事务备份")
            }
        }

        private fun requireWritable(context: Context, source: String) {
            try {
                val file = fileFor(source)
                if (file != null) {
                    if (!file.isFile || !file.canWrite() || file.absoluteFile.parentFile?.canWrite() != true) {
                        throw SourceWritePermissionRequiredException(source)
                    }
                } else {
                    context.contentResolver.openFileDescriptor(Uri.parse(source), "rw")?.use { }
                        ?: throw SourceWritePermissionRequiredException(source)
                }
            } catch (_: SecurityException) { throw SourceWritePermissionRequiredException(source) }
              catch (_: FileNotFoundException) { throw SourceWritePermissionRequiredException(source) }
        }

        private fun replaceDocument(context: Context, source: String, replacement: File) {
            val file = fileFor(source)
            if (file != null) {
                val parent = file.absoluteFile.parentFile ?: throw IOException("源文件目录不存在")
                val staging = File.createTempFile(".luoshu-revision-", ".tmp", parent)
                try {
                    replacement.inputStream().use { input -> staging.outputStream().use { output -> input.copyTo(output) } }
                    try { Files.move(staging.toPath(), file.toPath(), StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE) }
                    catch (_: java.nio.file.AtomicMoveNotSupportedException) {
                        Files.move(staging.toPath(), file.toPath(), StandardCopyOption.REPLACE_EXISTING)
                    }
                } finally { staging.delete() }
            } else {
                try {
                    context.contentResolver.openOutputStream(Uri.parse(source), "rwt")?.use { output ->
                        replacement.inputStream().use { it.copyTo(output) }
                    } ?: throw SourceWritePermissionRequiredException(source)
                } catch (_: SecurityException) { throw SourceWritePermissionRequiredException(source) }
                  catch (_: FileNotFoundException) { throw SourceWritePermissionRequiredException(source) }
            }
        }

        private fun documentHash(context: Context, source: String): String = try {
            documentInput(context, source).use(::streamHash)
        } catch (_: SecurityException) {
            throw SourceWritePermissionRequiredException(source)
        } catch (_: FileNotFoundException) {
            throw SourceWritePermissionRequiredException(source)
        }

        private fun documentInput(context: Context, source: String) = fileFor(source)?.inputStream()
            ?: context.contentResolver.openInputStream(Uri.parse(source))
            ?: throw SourceWritePermissionRequiredException(source)

        private fun fileFor(source: String): File? {
            val uri = Uri.parse(source)
            return when (uri.scheme?.lowercase()) {
                null -> File(source)
                "file" -> uri.path?.let(::File)
                else -> null
            }
        }

        private fun isSameFileSource(source: String, file: File): Boolean {
            val target = fileFor(source) ?: return false
            return runCatching { target.canonicalFile == file.canonicalFile }.getOrDefault(false)
        }

        private fun streamHash(input: java.io.InputStream): String {
            val digest = MessageDigest.getInstance("SHA-256")
            val buffer = ByteArray(64 * 1024)
            while (true) {
                val count = input.read(buffer)
                if (count < 0) break
                digest.update(buffer, 0, count)
            }
            return digest.digest().joinToString("") { "%02x".format(it) }
        }

        private fun fileHash(file: File): String = file.inputStream().use(::streamHash)

        private fun bookRoot(context: Context, bookId: String) = File(File(context.filesDir, "books"), bookId).canonicalFile

        private fun isChild(parent: File, child: File): Boolean {
            val parentPath = parent.canonicalPath.trimEnd(File.separatorChar) + File.separator
            return child.canonicalPath.startsWith(parentPath)
        }

        private fun atomicJournal(directory: File) = AtomicFile(File(directory, JOURNAL_FILE))
    }
}

/** PREPARED is persisted before the only external write; it cannot authorize undoing a target hash. */
internal fun sourceRevisionMayHaveWritten(phase: SourceRevisionTransaction.Phase): Boolean =
    phase == SourceRevisionTransaction.Phase.WRITING || phase == SourceRevisionTransaction.Phase.WRITTEN
