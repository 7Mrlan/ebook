package com.eyue.reader.ui

import android.content.Context
import android.util.AtomicFile
import com.eyue.reader.data.ReaderFonts
import com.eyue.reader.data.ReaderSettings
import com.eyue.reader.engine.ReaderFontResource
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File

private val webFontsLock = Mutex()

/** Resource fonts are projected into the session's private container; WebViews never need file:// access. */
internal suspend fun readerWebFonts(context: Context, settings: ReaderSettings): List<ReaderFontResource> = withContext(Dispatchers.IO) {
    webFontsLock.withLock {
        val bundled = ReaderFonts.bundled.map { font ->
            val target = File(context.filesDir, "reader-web-fonts/${font.revision}.ttf")
            if (!target.isFile) {
                val atomic = AtomicFile(target)
                val output = atomic.startWrite()
                try {
                    context.resources.openRawResource(font.resourceId).use { input ->
                        val buffer = ByteArray(64 * 1024)
                        while (true) { currentCoroutineContext().ensureActive(); val count = input.read(buffer); if (count < 0) break; output.write(buffer, 0, count) }
                    }
                    atomic.finishWrite(output)
                } catch (error: Throwable) { atomic.failWrite(output); throw error }
            }
            ReaderFontResource(font.name, target.absolutePath)
        }
        // A font update ships new bytes under a new revision file name; without this
        // sweep the previous build's projections would stay in filesDir forever. Only
        // bundled projections ever live here, so a name outside the current revision
        // set cannot belong to a live session (an APK update restarts the process).
        val liveRevisions = ReaderFonts.bundled.map { it.revision }.toSet()
        File(context.filesDir, "reader-web-fonts").listFiles()?.forEach { stale ->
            if (stale.isFile && stale.nameWithoutExtension !in liveRevisions) runCatching { stale.delete() }
        }
        val imported = settings.fonts.map { ReaderFontResource(it.name, it.path) } +
            settings.appearanceProfiles.mapNotNull { it.appearance.fontPath?.let { path -> ReaderFontResource(it.appearance.fontName, path) } }
        bundled + imported.filter { File(it.path).isFile }.distinctBy { it.name }
    }
}

internal fun readerWebFontCatalogue(settings: ReaderSettings): List<Pair<String, String?>> =
    (settings.fonts.map { it.name to it.path } +
        settings.appearanceProfiles.mapNotNull { profile -> profile.appearance.fontPath?.let { profile.appearance.fontName to it } })
        .distinct().sortedBy { "${it.first}|${it.second}" }
