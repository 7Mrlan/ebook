package com.eyue.reader.data

import android.content.Context
import android.util.AtomicFile
import org.json.JSONObject
import java.io.File
import java.security.MessageDigest

/** Small sidecars; LibraryRepository's process-wide lock owns every read/write, including AtomicFile recovery. */
internal class ReadingPositionStore(context: Context) {
    private val directory = File(context.filesDir, "reading-positions")

    fun read(bookId: String, owner: String): ReadingPosition? {
        val json = readJson(positionFile(bookId)) ?: return null
        if (json.optString("bookId") != bookId || json.optString("owner") != owner) return null
        return ReadingPosition(json.optInt("chapter"), json.optInt("page"), json.optInt("offset"),
            json.optDouble("progress").toFloat(), json.optLong("lastReadAt"),
            if (json.isNull("image")) null else json.optString("image"),
            if (json.isNull("readerAnchor")) null else json.optString("readerAnchor"))
    }

    fun write(bookId: String, owner: String, position: ReadingPosition) {
        val json = JSONObject().put("bookId", bookId).put("owner", owner)
            .put("chapter", position.chapter).put("page", position.page).put("offset", position.offset)
            .put("progress", position.progress.toDouble()).put("lastReadAt", position.lastReadAt)
            .put("image", position.imagePath ?: JSONObject.NULL)
            .put("readerAnchor", position.readerAnchor ?: JSONObject.NULL)
        writeJson(positionFile(bookId), json)
    }

    fun readingSeconds(): Long = readJson(AtomicFile(File(directory, "reading-time.json")))?.optLong("seconds") ?: 0L

    fun saveReadingSeconds(seconds: Long) {
        if (seconds > readingSeconds()) writeJson(AtomicFile(File(directory, "reading-time.json")), JSONObject().put("seconds", seconds))
    }

    fun retain(bookIds: Set<String>) {
        val retained = bookIds.mapTo(mutableSetOf()) { fileName(it) }
        directory.listFiles()?.filter { it.name != "reading-time.json" && !it.name.startsWith("reading-time.json.") }
            ?.forEach { file ->
                val base = file.name.removeSuffix(".bak").removeSuffix(".new")
                if (base !in retained) AtomicFile(File(directory, base)).delete()
            }
    }

    private fun positionFile(bookId: String) = AtomicFile(File(directory, fileName(bookId)))
    private fun fileName(bookId: String) = MessageDigest.getInstance("SHA-256").digest(bookId.toByteArray())
        .joinToString("") { "%02x".format(it) } + ".json"

    private fun readJson(file: AtomicFile): JSONObject? {
        if (!file.baseFile.exists() && !File(file.baseFile.path + ".bak").exists()) return null
        return JSONObject(file.readFully().toString(Charsets.UTF_8))
    }

    private fun writeJson(file: AtomicFile, json: JSONObject) {
        check(directory.isDirectory || directory.mkdirs()) { "无法创建阅读位置目录" }
        val output = file.startWrite()
        try {
            output.write(json.toString().toByteArray(Charsets.UTF_8))
            file.finishWrite(output)
        } catch (error: Exception) {
            file.failWrite(output)
            throw error
        }
    }
}

internal data class ReadingPosition(val chapter: Int, val page: Int, val offset: Int, val progress: Float,
                                    val lastReadAt: Long, val imagePath: String?, val readerAnchor: String? = null) {
    fun applyTo(book: Book) = book.copy(chapterIndex = chapter, pageIndex = page, characterOffset = offset,
        progress = progress, lastReadAt = lastReadAt, positionImagePath = imagePath, readerAnchor = readerAnchor)

    companion object {
        fun from(book: Book) = ReadingPosition(book.chapterIndex, book.pageIndex, book.characterOffset,
            book.progress, book.lastReadAt, book.positionImagePath, book.readerAnchor)
    }
}
