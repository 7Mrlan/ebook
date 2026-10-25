@file:OptIn(androidx.compose.ui.text.ExperimentalTextApi::class)
package com.eyue.reader.ui

import androidx.compose.runtime.*
import androidx.compose.ui.platform.LocalFontFamilyResolver
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import com.eyue.reader.data.ReaderFonts
import com.eyue.reader.data.ReaderSettings
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

private val bundledFamilies by lazy {
    ReaderFonts.bundled.associate { it.name to FontFamily(Font(it.resourceId)) }
}

internal fun readerFontFamily(settings: ReaderSettings): FontFamily =
    settings.fontPath?.let { path -> runCatching { FontFamily(Font(File(path))) }.getOrNull() }
        ?: bundledFamilies[ReaderFonts.resolveName(settings.fontName)]
        ?: when (settings.fontName) {
            "等宽字体" -> FontFamily.Monospace
            else -> FontFamily.Default
        }

@Composable internal fun WarmReaderFont(settings: ReaderSettings) {
    val resolver = LocalFontFamilyResolver.current
    LaunchedEffect(resolver, settings.fontName, settings.fontPath) {
        if (settings.fontPath == null && ReaderFonts.find(settings.fontName) != null) {
            try { withContext(Dispatchers.IO) { resolver.preload(readerFontFamily(settings)) } }
            catch (cancelled: CancellationException) { throw cancelled }
            catch (_: Exception) { /* Prewarming is optional; selection reports a loading failure explicitly. */ }
        }
    }
}

internal class ReaderFontSelectionHandle(val choose: (String, String?) -> Unit, val invalidate: () -> Unit) {
    operator fun invoke(name: String, path: String?) = choose(name, path)
}

@Composable internal fun rememberReaderFontSelection(settings: ReaderSettings,
    onSettings: (ReaderSettings) -> Unit, owner: Any? = Unit, prepareNative: Boolean = true): ReaderFontSelectionHandle {
    val latestSettings by rememberUpdatedState(settings)
    val latestApply by rememberUpdatedState(onSettings)
    val context = LocalContext.current.applicationContext
    val resolver = LocalFontFamilyResolver.current
    val scope = rememberCoroutineScope()
    val selector = remember(scope, resolver, owner, prepareNative) { ReaderFontSelection(scope) { request ->
        if (prepareNative && (request.fontPath != null || ReaderFonts.find(request.fontName) != null)) {
            withContext(Dispatchers.IO) { resolver.preload(readerFontFamily(request)) }
        }
    } }
    DisposableEffect(selector, settings.activeAppearanceProfileId) {
        onDispose { selector.invalidate() }
    }
    return remember(selector, context) { ReaderFontSelectionHandle({ name, path ->
            selector.select(name, path, { latestSettings }, { latestApply(it) }, {
                android.widget.Toast.makeText(context, "字体暂时无法加载，请选择其他字体", android.widget.Toast.LENGTH_SHORT).show()
            })
        }, selector::invalidate)
    }
}
