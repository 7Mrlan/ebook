package com.eyue.reader

import android.annotation.SuppressLint
import android.app.Application
import android.webkit.WebView
import java.io.File

/**
 * Holds process-level housekeeping.
 *
 * The pre-warm WebView (a blank, never-attached instance created shortly after launch) was once
 * removed on the suspicion that it caused a native Chromium crash. The crash has since been traced
 * to our own font resources throwing across the Chromium JNI callback boundary
 * (PublicationFonts, fixed with the JNI serving barrier), so the pre-warm is back: it absorbs the
 * one-time Chromium runtime startup that otherwise competes with the loading animation on the main
 * thread during the first open. Destroyed on TRIM; re-warmed after a delay so a trimmed process
 * does not hand the next open a cold renderer.
 */
class EReadApplication : Application() {

    @Volatile private var warmWebView: WebView? = null

    override fun onCreate() {
        super.onCreate()
        if (applicationInfo.flags and android.content.pm.ApplicationInfo.FLAG_DEBUGGABLE != 0) {
            WebView.setWebContentsDebuggingEnabled(true)
        }
        // The open-snapshot mechanism is gone; old captures are dead weight on disk and used to be
        // counted against each book's storage. One silent sweep, best effort, off the main thread.
        Thread {
            runCatching {
                File(filesDir, "books").listFiles()?.forEach { book ->
                    book.listFiles()?.filter { it.name.startsWith("reader-open-") }?.forEach { it.delete() }
                }
            }
        }.start()
        // A blank WebView is never attached or shown; it only pays Chromium's startup cost early.
        mainHandler.postDelayed({ warmRenderer() }, 800)
    }

    @SuppressLint("SetJavaScriptEnabled")
    private fun warmRenderer() {
        if (warmWebView != null) return
        runCatching {
            warmWebView = WebView(this).apply { settings.javaScriptEnabled = true; loadData("", "text/plain", null) }
        }
    }

    private fun dropWarmRenderer() {
        val warmed = warmWebView ?: return
        warmWebView = null
        runCatching { warmed.destroy() }
    }

    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        if (level >= TRIM_MEMORY_RUNNING_LOW) {
            dropWarmRenderer()
            // Re-warm once the pressure passes: a trimmed process must not hand the next open a
            // cold renderer, but re-creating immediately under pressure would fight the system.
            mainHandler.postDelayed({ warmRenderer() }, 30_000)
        }
    }

    private companion object {
        val mainHandler = android.os.Handler(android.os.Looper.getMainLooper())
    }
}
