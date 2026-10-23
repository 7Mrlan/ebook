@file:OptIn(org.readium.r2.shared.InternalReadiumApi::class)
package com.eyue.reader.engine

import android.util.AtomicFile
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import org.readium.r2.shared.publication.Locator
import org.readium.r2.shared.publication.Link
import org.readium.r2.shared.publication.services.PositionsService
import java.io.File

/** The publication owns its delegate. Cache is a disposable index, never reading-position data. */
internal class CachedPublicationPositions(
    private val delegate: PositionsService,
    private val readingOrder: List<Link>,
    private val cacheFile: File,
) : PositionsService {
    companion object {
        // Import prewarming and an already open session may request the same index concurrently.
        private val fileLocks = java.util.concurrent.ConcurrentHashMap<String, Mutex>()
    }
    private val mutex = fileLocks.getOrPut(cacheFile.absolutePath) { Mutex() }
    private var loaded: List<List<Locator>>? = null
    override suspend fun positionsByReadingOrder(): List<List<Locator>> = mutex.withLock {
        loaded ?: withContext(Dispatchers.IO) {
            readCache() ?: delegate.positionsByReadingOrder().also { writeCache(it) }
        }.also { loaded = it }
    }
    private fun readCache(): List<List<Locator>>? = try {
        val file = AtomicFile(cacheFile)
        run {
            val json = JSONObject(file.openRead().use { input ->
                require(input.channel.size() <= 32L * 1024 * 1024)
                input.bufferedReader().readText()
            })
            require(json.getInt("schema") == 1)
            val rows = json.getJSONArray("positions")
            require(rows.length() == readingOrder.size)
            List(rows.length()) { index ->
                val row = rows.getJSONArray(index)
                require(row.length() in 1..100_000)
                List(row.length()) { offset ->
                    requireNotNull(Locator.fromJSON(row.getJSONObject(offset))).also {
                        require(it.href.removeFragment().isEquivalent(readingOrder[index].url().removeFragment()))
                    }
                }
            }
        }
    } catch (_: Exception) { null }
    private fun writeCache(rows: List<List<Locator>>) {
        // Only complete indices are committed; cancellation or a process death leaves the old cache usable.
        if (rows.size != readingOrder.size || rows.any { it.isEmpty() }) return
        val file = AtomicFile(cacheFile)
        var output: java.io.FileOutputStream? = null
        try {
            cacheFile.parentFile?.mkdirs()
            val json = JSONObject().put("schema", 1).put("positions", JSONArray().also { array ->
                rows.forEach { row -> array.put(JSONArray().also { entries -> row.forEach { entries.put(it.toJSON()) } }) }
            })
            output = file.startWrite()
            output.write(json.toString().toByteArray())
            file.finishWrite(output)
        } catch (_: Exception) { output?.let(file::failWrite) }
    }
    override fun close() = delegate.close()
}
