package com.eyue.reader.mobi

import java.io.File
import java.nio.file.Files

/** Offline, blocking conversion. Call from Dispatchers.IO and pass coroutineContext::ensureActive. */
object MobiConverter {
    // The old filename identifies persisted EPUBs that still need the reader's layout repair.
    const val LEGACY_RENDITION_NAME = "publication-libmobi-0.12.epub"
    const val RENDITION_NAME = "publication-libmobi-0.12-layout2.epub"

    @JvmStatic
    @JvmOverloads
    fun convert(source: File, destination: File, checkActive: () -> Unit = {}): File {
        checkActive()
        val original = source.canonicalFile
        val output = destination.canonicalFile
        require(original != output) { "MOBI source must never be overwritten" }
        require(original.isFile && original.canRead()) { "MOBI source is not readable" }
        require(!output.exists()) { "Conversion destination already exists" }
        val parent = requireNotNull(output.parentFile)
        check(parent.isDirectory || parent.mkdirs()) { "Cannot create conversion directory" }
        // This invocation owns the staging directory. A cancelled/failed conversion never becomes a
        // reusable cache; only the caller's subsequent import transaction may publish the EPUB.
        val staging = Files.createTempDirectory(parent.toPath(), ".mobi-convert-").toFile()
        try {
            val resources = File(staging, "resources").apply { check(mkdir()) }
            NativeMobi.extract(original.path, resources.path, Runnable { checkActive() })
            checkActive()
            EpubPackager.write(resources, output, Runnable { checkActive() })
            return output
        } catch (failure: java.util.concurrent.CancellationException) {
            throw failure
        } catch (failure: MobiConversionException) {
            throw failure
        } catch (failure: java.io.IOException) {
            val message = if (failure.message?.contains("ENOSPC", ignoreCase = true) == true || failure.message?.contains("No space left", ignoreCase = true) == true)
                "存储空间不足，无法保存转换后的书籍。原书未修改。"
            else "无法保存转换后的书籍，原书未修改，请重试。"
            throw MobiConversionException(MobiConversionException.Reason.IO, message).apply { initCause(failure) }
        } catch (failure: Exception) {
            throw MobiConversionException(MobiConversionException.Reason.CORRUPT, failure.message ?: "Reconstructed EPUB is invalid").apply { initCause(failure) }
        } finally {
            staging.deleteRecursively()
        }
    }
}
