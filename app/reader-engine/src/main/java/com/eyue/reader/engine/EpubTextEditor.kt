package com.eyue.reader.engine

import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.nio.ByteBuffer
import java.nio.charset.CodingErrorAction
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.security.MessageDigest
import java.util.zip.ZipEntry
import java.util.zip.ZipFile
import java.util.zip.ZipOutputStream

/** Only a reflowable source resource is editable. Package paths never come from arbitrary UI text. */
object EpubTextEditor {
    private const val MAX_RESOURCE_BYTES = 4 * 1024 * 1024
    private const val MAX_BATCH_RESOURCES = 500
    private const val MAX_BATCH_TEXT_BYTES = 64L * 1024 * 1024
    private const val COPY_BUFFER_BYTES = 64 * 1024

    data class Resource(val href: String, val text: String)
    data class Change(val expected: String, val target: String, val selection: PublicationTextPatch.EditRange? = null)

    // Opening the reader's editor is a tap → dialog path, and the descent below (archive structure,
    // ZIP inflate, Jsoup parse of the whole chapter) dominated it. The source file is immutable while
    // its length/mtime are unchanged, so the derived plain text is safe to reuse across opens.
    private const val READ_CACHE_SIZE = 4
    private val readCache = object : LinkedHashMap<String, Resource>(READ_CACHE_SIZE, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Resource>?) =
            size > READ_CACHE_SIZE
    }

    fun read(file: File, href: String): Resource {
        val resourceHref = href.substringBefore('#')
        val key = "${file.absolutePath}|${file.length()}|${file.lastModified()}|$resourceHref"
        synchronized(readCache) { readCache[key]?.let { return it } }
        val item = EpubArchive(file).use { archive ->
            require(!archive.metadata(null).fixedLayout) { "固定版式暂不支持正文编辑" }
            archive.spine.singleOrNull { it.href == resourceHref }
                ?: error("编辑资源不属于当前阅读顺序")
        }
        ZipFile(file).use { zip ->
            requireUniqueEntries(zip)
            val entry = requireNotNull(zip.getEntry(item.path)) { "编辑资源不存在" }
            val bytes = zip.getInputStream(entry).use { readBounded(it) }
            val resource = Resource(item.href, PublicationTextPatch.text(decode(bytes)))
            synchronized(readCache) { readCache[key] = resource }
            return resource
        }
    }

    fun prepare(
        file: File,
        destination: File,
        href: String,
        expected: String,
        target: String,
        checkActive: () -> Unit = {}
    ) = prepareMany(file, destination, mapOf(href to Change(expected, target)), checkActive)

    /** Rewrites multiple reading-order resources in one ZIP pass, keeping unchanged bytes verifiable. */
    fun prepareMany(
        file: File,
        destination: File,
        changes: Map<String, Change>,
        checkActive: () -> Unit = {}
    ) {
        require(file.canonicalFile != destination.canonicalFile) { "候选文件不能覆盖正在读取的原件" }
        val parent = destination.absoluteFile.parentFile ?: throw IOException("候选文件目录不存在")
        require(parent.isDirectory) { "候选文件目录不存在" }
        val requested = LinkedHashMap<String, Change>()
        var batchTextBytes = 0L
        changes.forEach { (rawHref, change) ->
            val href = rawHref.substringBefore('#')
            require(href.isNotBlank() && requested.putIfAbsent(href, change) == null) { "同一 EPUB 资源被重复编辑" }
            requireWellFormedUtf16(change.expected)
            requireWellFormedUtf16(change.target)
            batchTextBytes += utf8Bytes(change.expected) + utf8Bytes(change.target)
            require(batchTextBytes <= MAX_BATCH_TEXT_BYTES) { "本次批量编辑文本超过 64 MiB" }
        }
        require(requested.isNotEmpty() && requested.size <= MAX_BATCH_RESOURCES) { "本次编辑资源数必须在 1 到 500 之间" }
        checkActive()
        val entryByHref = EpubArchive(file).use { archive ->
            require(!archive.metadata(null).fixedLayout) { "固定版式暂不支持正文编辑" }
            requested.keys.associateWith { href ->
                archive.spine.singleOrNull { it.href == href }?.path ?: error("编辑资源已失效：$href")
            }
        }
        require(entryByHref.values.toSet().size == entryByHref.size) { "多个目录资源映射到了同一 EPUB 文件" }

        val temporary = File.createTempFile(".luoshu-epub-edit-", ".tmp", parent)
        try {
            val expectedHashes = HashMap<String, String>()
            val allEntryNames = HashSet<String>()
            val changesByPath = entryByHref.entries.associate { (href, path) -> path to (href to requested.getValue(href)) }
            ZipFile(file).use { zip ->
                requireUniqueEntries(zip, checkActive)
                ZipOutputStream(temporary.outputStream().buffered()).use { output ->
                    zip.comment?.let(output::setComment)
                    val sourceEntries = zip.entries()
                    while (sourceEntries.hasMoreElements()) {
                        checkActive()
                        val old = sourceEntries.nextElement()
                        allEntryNames += old.name
                        val next = if (old.name in changesByPath) {
                            ZipEntry(old.name).apply {
                                time = old.time
                                comment = old.comment
                                extra = old.extra
                                method = ZipEntry.DEFLATED
                            }
                        } else {
                            ZipEntry(old).apply { if (method == ZipEntry.DEFLATED) compressedSize = -1 }
                        }
                        output.putNextEntry(next)
                        val change = changesByPath[old.name]
                        if (change != null) {
                            require(old.size < 0 || old.size <= MAX_RESOURCE_BYTES) { "正文资源过大：${change.first}" }
                            val original = zip.getInputStream(old).use { readBounded(it, checkActive) }
                            val updated = PublicationTextPatch.replace(decode(original), change.second.expected, change.second.target,
                                checkActive, change.second.selection)
                                .let(::updateDeclaredEncoding)
                            val updatedBytes = updated.toByteArray(Charsets.UTF_8)
                            require(updatedBytes.size <= MAX_RESOURCE_BYTES) { "修改后的正文资源超过 4 MiB：${change.first}" }
                            writeChecked(output, updatedBytes, checkActive)
                        } else {
                            val digest = MessageDigest.getInstance("SHA-256")
                            zip.getInputStream(old).use { input -> copyChecked(input, output, digest, checkActive) }
                            expectedHashes[old.name] = digest.digest().toHex()
                        }
                        output.closeEntry()
                    }
                }
            }

            require(changesByPath.keys.all { it in allEntryNames }) { "修改资源不在 EPUB ZIP 中" }
            verifyOutputResources(temporary, allEntryNames, expectedHashes, changesByPath, checkActive)
            checkActive()
            try {
                Files.move(temporary.toPath(), destination.toPath(), StandardCopyOption.REPLACE_EXISTING,
                    StandardCopyOption.ATOMIC_MOVE)
            } catch (_: java.nio.file.AtomicMoveNotSupportedException) {
                Files.move(temporary.toPath(), destination.toPath(), StandardCopyOption.REPLACE_EXISTING)
            }
        } finally {
            temporary.delete()
        }
    }

    private fun requireUniqueEntries(zip: ZipFile, checkActive: () -> Unit = {}) {
        val names = HashSet<String>()
        val entries = zip.entries()
        while (entries.hasMoreElements()) {
            checkActive()
            require(names.add(entries.nextElement().name)) { "EPUB资源名重复，无法安全编辑" }
        }
    }

    private fun readBounded(input: java.io.InputStream, checkActive: () -> Unit = {}): ByteArray {
        val output = ByteArrayOutputStream()
        val buffer = ByteArray(COPY_BUFFER_BYTES)
        while (true) {
            checkActive()
            val count = input.read(buffer)
            if (count < 0) break
            if (output.size() + count > MAX_RESOURCE_BYTES) throw IllegalArgumentException("正文资源超过 4 MiB")
            output.write(buffer, 0, count)
        }
        return output.toByteArray()
    }

    private fun writeChecked(output: ZipOutputStream, bytes: ByteArray, checkActive: () -> Unit) {
        var offset = 0
        while (offset < bytes.size) {
            checkActive()
            val count = minOf(COPY_BUFFER_BYTES, bytes.size - offset)
            output.write(bytes, offset, count)
            offset += count
        }
    }

    private fun copyChecked(
        input: java.io.InputStream,
        output: ZipOutputStream,
        digest: MessageDigest,
        checkActive: () -> Unit
    ) {
        val buffer = ByteArray(COPY_BUFFER_BYTES)
        while (true) {
            checkActive()
            val count = input.read(buffer)
            if (count < 0) break
            digest.update(buffer, 0, count)
            output.write(buffer, 0, count)
        }
    }

    private fun verifyOutputResources(
        file: File,
        expectedNames: Set<String>,
        unchangedHashes: Map<String, String>,
        changedResources: Map<String, Pair<String, Change>>,
        checkActive: () -> Unit
    ) {
        ZipFile(file).use { zip ->
            requireUniqueEntries(zip, checkActive)
            val actualNames = HashSet<String>()
            val outputEntries = zip.entries()
            while (outputEntries.hasMoreElements()) {
                checkActive()
                actualNames += outputEntries.nextElement().name
            }
            require(actualNames == expectedNames) { "候选 EPUB 资源目录与原件不一致" }
            unchangedHashes.forEach { (name, expectedHash) ->
                checkActive()
                val entry = requireNotNull(zip.getEntry(name)) { "候选 EPUB 缺少资源：$name" }
                val actual = zip.getInputStream(entry).use { input ->
                    val digest = MessageDigest.getInstance("SHA-256")
                    val buffer = ByteArray(COPY_BUFFER_BYTES)
                    while (true) {
                        checkActive()
                        val count = input.read(buffer)
                        if (count < 0) break
                        digest.update(buffer, 0, count)
                    }
                    digest.digest().toHex()
                }
                require(actual == expectedHash) { "EPUB 未修改资源校验失败：$name" }
            }
            changedResources.forEach { (path, change) ->
                checkActive()
                val entry = requireNotNull(zip.getEntry(path)) { "候选 EPUB 缺少修改资源：${change.first}" }
                require(entry.size < 0 || entry.size <= MAX_RESOURCE_BYTES) { "修改后的正文资源超过 4 MiB：${change.first}" }
                val actualText = zip.getInputStream(entry).use { input -> PublicationTextPatch.text(decode(readBounded(input, checkActive))) }
                require(actualText == change.second.target) { "修改后的 EPUB 正文校验失败：${change.first}" }
            }
        }
    }

    private fun requireWellFormedUtf16(value: String) {
        var index = 0
        while (index < value.length) {
            val char = value[index]
            when {
                char.isHighSurrogate() -> {
                    require(value.getOrNull(index + 1)?.isLowSurrogate() == true) { "替换文本包含无效 Unicode 字符" }
                    index += 2
                }
                char.isLowSurrogate() -> throw IllegalArgumentException("替换文本包含无效 Unicode 字符")
                else -> index++
            }
        }
    }

    private fun utf8Bytes(value: String): Long {
        var bytes = 0L
        var index = 0
        while (index < value.length) {
            val char = value[index]
            when {
                char.isHighSurrogate() -> { bytes += 4; index += 2 }
                char.isLowSurrogate() -> throw IllegalArgumentException("替换文本包含无效 Unicode 字符")
                char.code <= 0x7f -> { bytes++; index++ }
                char.code <= 0x7ff -> { bytes += 2; index++ }
                else -> { bytes += 3; index++ }
            }
        }
        return bytes
    }

    private fun updateDeclaredEncoding(source: String): String {
        val xmlDeclaration = Regex("(?is)^<\\?xml\\b[^?]*\\?>")
        var result = xmlDeclaration.find(source)?.let { match ->
            val encoding = Regex("(?i)(\\bencoding\\s*=\\s*)(['\"])([^'\"]+)(['\"])")
            val normalized = encoding.replace(match.value) { "${it.groupValues[1]}${it.groupValues[2]}UTF-8${it.groupValues[4]}" }
            source.replaceRange(match.range, normalized)
        } ?: source

        val headStart = Regex("(?i)<head\\b[^>]*>").find(result)?.range?.last?.plus(1) ?: return result
        val headEnd = listOfNotNull(
            Regex("(?i)</head\\s*>").find(result, headStart)?.range?.first,
            Regex("(?i)<body\\b").find(result, headStart)?.range?.first
        ).minOrNull() ?: result.length
        val head = result.substring(headStart, headEnd)
        val metaTag = Regex("(?is)<meta\\b[^>]*>")
        val charset = Regex("(?i)(?<![A-Za-z0-9_:-])(charset\\s*=\\s*['\"]?)([A-Za-z0-9._-]+)(['\"]?)")
        val updatedHead = metaTag.replace(head) { tag ->
            charset.replace(tag.value) { attr -> "${attr.groupValues[1]}UTF-8${attr.groupValues[3]}" }
        }
        return result.replaceRange(headStart, headEnd, updatedHead)
    }

    private fun decode(bytes: ByteArray): String {
        val charset = when {
            bytes.size >= 3 && bytes[0] == 0xef.toByte() && bytes[1] == 0xbb.toByte() && bytes[2] == 0xbf.toByte() -> Charsets.UTF_8
            bytes.size >= 2 && bytes[0] == 0xff.toByte() && bytes[1] == 0xfe.toByte() -> Charsets.UTF_16LE
            bytes.size >= 2 && bytes[0] == 0xfe.toByte() && bytes[1] == 0xff.toByte() -> Charsets.UTF_16BE
            else -> {
                require(bytes.none { it == 0.toByte() }) { "目前仅支持带 BOM 的 UTF-16 或 UTF-8 EPUB 正文资源" }
                Charsets.UTF_8
            }
        }
        val text = try {
            charset.newDecoder().onMalformedInput(CodingErrorAction.REPORT).onUnmappableCharacter(CodingErrorAction.REPORT)
                .decode(ByteBuffer.wrap(bytes)).toString().removePrefix("\uFEFF")
        } catch (error: Exception) {
            throw IllegalArgumentException("目前仅支持 UTF-8/UTF-16 编码的 EPUB 正文资源", error)
        }
        val declared = declaredCharsets(text)
        val actual = charset.name().uppercase()
        require(declared.all { name ->
            val canonical = runCatching { java.nio.charset.Charset.forName(name).name().uppercase() }.getOrNull()
            when (actual) {
                "UTF-8" -> canonical == "UTF-8"
                "UTF-16LE" -> canonical == "UTF-16" || canonical == "UTF-16LE"
                "UTF-16BE" -> canonical == "UTF-16" || canonical == "UTF-16BE"
                else -> false
            }
        }) { "目前仅支持 UTF-8/UTF-16 编码的 EPUB 正文资源" }
        return text
    }

    private fun declaredCharsets(text: String): List<String> {
        val values = mutableListOf<String>()
        val xml = Regex("(?is)^<\\?xml\\b[^?]*\\?>").find(text.removePrefix("\uFEFF"))?.value
        xml?.let { declaration ->
            Regex("(?i)\\bencoding\\s*=\\s*['\"]([^'\"]+)['\"]").find(declaration)?.groupValues?.get(1)?.let(values::add)
        }
        val headStart = Regex("(?i)<head\\b[^>]*>").find(text)?.range?.last?.plus(1) ?: return values
        val headEnd = Regex("(?i)</head\\s*>").find(text, headStart)?.range?.first ?: text.length
        val head = text.substring(headStart, headEnd)
        val meta = Regex("(?is)<meta\\b[^>]*>")
        val charset = Regex("(?i)\\bcharset\\s*=\\s*['\"]?([A-Za-z0-9._-]+)")
        meta.findAll(head).forEach { tag -> charset.findAll(tag.value).forEach { it.groupValues[1].let(values::add) } }
        return values
    }

    private fun ByteArray.toHex() = joinToString("") { "%02x".format(it) }
}
