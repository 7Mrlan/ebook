package com.eyue.reader.data.cloud

import android.content.Context
import android.os.Build
import android.system.Os
import com.eyue.reader.data.documentFile
import com.eyue.reader.data.openDocumentStream
import java.io.File
import java.io.InputStream

/** Resource bytes and the filesystem evidence used to decide whether their digest is reusable. */
internal interface CloudResourceAccess {
    fun open(source: String): InputStream
    fun strongToken(source: String): String?
}

internal class AndroidCloudResourceAccess(private val context: Context) : CloudResourceAccess {
    private val privateRoots by lazy { listOf(context.filesDir.canonicalPath, context.cacheDir.canonicalPath) }
    override fun open(source: String): InputStream = openDocumentStream(context, source)

    override fun strongToken(source: String): String? {
        if (Build.VERSION.SDK_INT < 27) return null
        return runCatching {
            val file = documentFile(source)?.canonicalFile ?: return null
            // Provider/FUSE timestamps do not establish a trustworthy version. Only app-private
            // files have filesystem-controlled identity here; unavailable evidence means reread.
            val owned = privateRoots.any { root ->
                file.path.startsWith(root + File.separator)
            }
            if (!owned || !file.isFile) return null
            val stat = Os.stat(file.path)
            if (stat.st_ino == 0L || stat.st_ctim.tv_sec <= 0L) null else
                "${stat.st_dev}:${stat.st_ino}:${stat.st_size}:${stat.st_mtim.tv_sec}:${stat.st_mtim.tv_nsec}:${stat.st_ctim.tv_sec}:${stat.st_ctim.tv_nsec}"
        }.getOrNull()
    }
}
