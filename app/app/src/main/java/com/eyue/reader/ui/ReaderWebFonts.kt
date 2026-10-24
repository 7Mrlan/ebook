package com.eyue.reader.ui

import android.content.Context
import com.eyue.reader.data.ReaderFonts
import com.eyue.reader.data.ReaderSettings
import com.eyue.reader.engine.ReaderFontResource
import com.eyue.reader.engine.ReaderFontSource
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File

private val webFontsLock = Mutex()

/** Registration does no font copying: the engine projects only families actually requested by a chapter. */
internal suspend fun readerWebFonts(context: Context, settings: ReaderSettings): List<ReaderFontResource> = withContext(Dispatchers.IO) {
    webFontsLock.withLock {
        val bundled = ReaderFonts.bundled.map { font ->
            ReaderFontResource(font.name, ReaderFontSource.Bundled(font.resourceId, font.revision))
        }
        // A font update ships new bytes under a new revision file name; without this
        // sweep the previous build's projections would stay in filesDir forever. Only
        // bundled projections ever live here, so a name outside the current revision
        // set cannot belong to a live session (an APK update restarts the process).
        val liveRevisions = ReaderFonts.bundled.map { it.revision }.toSet()
        File(context.filesDir, "reader-web-fonts").listFiles()?.forEach { stale ->
            if (stale.isFile && stale.nameWithoutExtension !in liveRevisions) runCatching { stale.delete() }
        }
        val imported = settings.fonts.map { it.name to it.path } +
            settings.appearanceProfiles.mapNotNull { it.appearance.fontPath?.let { path -> it.appearance.fontName to path } } +
            listOfNotNull(settings.fontPath?.let { settings.fontName to it })
        bundled + imported.filter { File(it.second).isFile }.distinctBy { it.first }
            .map { ReaderFontResource(it.first, ReaderFontSource.LocalFile(it.second)) }
    }
}

internal fun readerWebFontCatalogue(settings: ReaderSettings): List<Pair<String, String?>> =
    (settings.fonts.map { it.name to it.path } +
        settings.appearanceProfiles.mapNotNull { profile -> profile.appearance.fontPath?.let { profile.appearance.fontName to it } } +
        listOfNotNull(settings.fontPath?.let { settings.fontName to it }))
        .distinct().sortedBy { "${it.first}|${it.second}" }
