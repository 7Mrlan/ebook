package com.eyue.reader.ui

import android.app.Activity
import android.graphics.Bitmap
import android.view.PixelCopy
import android.os.Handler
import android.os.Looper
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import com.eyue.reader.data.Book
import com.eyue.reader.data.ReaderFonts
import com.eyue.reader.data.ReaderSettings
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import java.io.File
import kotlin.coroutines.resume
import kotlin.math.roundToInt
import kotlin.math.sqrt

/**
 * The page the reader last showed, kept as an image so the next open paints it immediately while the
 * engine reopens behind it. This is the technique fast readers share: the user is back on their page
 * within one frame, and the live rendition replaces the bitmap as soon as it reports a position.
 *
 * The file name carries a style fingerprint, so a page captured with another type size or reading
 * mode is never passed off as current; it simply is not shown.
 */
internal object ReaderOpenSnapshot {
    /** Style identity decides whether a remembered page still looks like what is configured now. */
    internal fun styleKey(settings: ReaderSettings): String = listOf(
        settings.fontSize, settings.lineHeight, settings.letterSpacing, settings.paragraphSpacing,
        settings.readingMode.name, settings.fontName, settings.fontPath,
        // A bundled font's bytes change between app versions while its name does not;
        // the revision is what the page tables already key on, so the snapshot must
        // not outlive it either.
        ReaderFonts.find(settings.fontName)?.revision,
        settings.nightMode, settings.background.name,
        settings.marginLeft, settings.marginRight, settings.marginTop, settings.marginBottom,
        settings.useSourceCss, settings.bold, settings.chineseConversion.name,
    ).joinToString("|").hashCode().toString(16)

    internal fun file(context: android.content.Context, book: Book, settings: ReaderSettings): File =
        File(context.filesDir, "books/${book.id}/reader-open-${styleKey(settings)}.webp")

    /**
     * Capture happens on leaving the reader. It must not run on the caller's coroutine scope: the
     * reader composable is disposed the moment it closes and would cancel a suspend capture midway,
     * so the copy callback writes on its own thread and nothing depends on the leaving UI.
     */
    fun captureAndStore(activity: Activity?, bounds: Rect, context: android.content.Context,
        book: Book, settings: ReaderSettings, onDone: () -> Unit = {}) {
        // Every exit path must call onDone: closeReader() defers closing the reader to
        // this callback, so an early return here would leave the reader un-closable
        // (bounds stay Rect.Zero until the turn layer is first placed).
        val window = activity?.window
        if (window == null || bounds.width < 1 || bounds.height < 1 || !window.decorView.isAttachedToWindow) {
            onDone(); return
        }
        val scale = minOf(1.0, sqrt(2_500_000.0 / (bounds.width * bounds.height)))
        val image = Bitmap.createBitmap((bounds.width * scale).roundToInt().coerceAtLeast(1),
            (bounds.height * scale).roundToInt().coerceAtLeast(1), Bitmap.Config.ARGB_8888)
        try {
            PixelCopy.request(window, android.graphics.Rect(bounds.left.roundToInt(), bounds.top.roundToInt(),
                bounds.right.roundToInt(), bounds.bottom.roundToInt()), image, { status ->
                if (status == PixelCopy.SUCCESS) Thread {
                    runCatching { store(context, book, settings, image) }
                    image.recycle()
                    Handler(Looper.getMainLooper()).post { onDone() }
                }.start()
                else { image.recycle(); onDone() }
            }, Handler(Looper.getMainLooper()))
        } catch (_: IllegalArgumentException) { image.recycle(); onDone() }
    }

    fun store(context: android.content.Context, book: Book, settings: ReaderSettings, bitmap: Bitmap) {
        val target = file(context, book, settings)
        runCatching {
            target.parentFile?.mkdirs()
            // WEBP_LOSSY is an API 30 constant; on 28/29 it throws and the snapshot silently never
            // lands. Plain WEBP is the same lossy encoder on every API this app supports.
            target.outputStream().use { output -> bitmap.compress(Bitmap.CompressFormat.WEBP, 90, output) }
            // Only one snapshot per book is useful; older styles simply expire.
            target.parentFile?.listFiles()?.filter { it.name.startsWith("reader-open-") && it != target }
                ?.forEach { it.delete() }
        }
    }

    fun clear(context: android.content.Context, book: Book) {
        runCatching { File(context.filesDir, "books/${book.id}").listFiles()
            ?.filter { it.name.startsWith("reader-open-") }?.forEach { it.delete() } }
    }

    private suspend fun load(context: android.content.Context, book: Book, settings: ReaderSettings): Bitmap? =
        withContext(Dispatchers.IO) {
            val source = file(context, book, settings)
            if (!source.isFile) return@withContext null
            runCatching {
                source.inputStream().use { input -> BitmapFactoryCompat.decode(input) }
            }.getOrNull()
        }

    /** Draws the remembered page until the live session takes over; null when nothing usable exists. */
    @Composable
    internal fun Placeholder(context: android.content.Context, book: Book, settings: ReaderSettings,
        visible: Boolean, content: @Composable () -> Unit) {
        val remembered by produceState<Bitmap?>(null, book.id, settings.fontSize, settings.readingMode,
            settings.fontName, settings.nightMode, settings.background) {
            if (visible) value = load(context, book, settings)
        }
        val image = remembered
        if (visible && image != null) {
            Image(image.asImageBitmap(), null, Modifier.fillMaxSize(), contentScale = ContentScale.FillBounds)
        } else content()
    }
}

private object BitmapFactoryCompat {
    fun decode(input: java.io.InputStream): Bitmap? = android.graphics.BitmapFactory.decodeStream(input)
}
