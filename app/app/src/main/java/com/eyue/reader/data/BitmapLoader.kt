package com.eyue.reader.data

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.BitmapRegionDecoder
import android.graphics.Rect
import java.io.File
import java.io.IOException

object BitmapLoader {
    private val decodeLock = Any()

    fun decodeBounded(file: File, maxWidth: Int, maxHeight: Int, maxPixels: Int): Bitmap? = synchronized(decodeLock) {
        val bounds = bounds(file)
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return@synchronized null
        BitmapFactory.decodeFile(file.absolutePath, options(bounds.outWidth, bounds.outHeight, maxWidth, maxHeight, maxPixels))
    }

    /** 旧版缩略图固定裁成 3:2 只保留顶部，现有书架封面文件可能都是这种裁过的。 */
    const val COVER_THUMBNAIL_VERSION = 2

    /**
     * 封面缩略图。
     *
     * 早先会把封面裁成固定的 3:2（只保留顶部），三列书架格又是 0.8 比例，于是
     * "先裁一次、再按格裁一次"，书名常被切掉。现在保留整张封面、只做等比缩小，
     * 由显示端按格居中裁切；尺寸也从 480×720 提到 720×1080——三列格在 1080p 屏上
     * 实际要画约 880px 宽，480 宽放大后就是肉眼可见的糊。
     */
    fun decodeThumbnail(file: File): Bitmap? = synchronized(decodeLock) {
        val bounds = bounds(file)
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return@synchronized null
        decodeBounded(file, 720, 1080, 720 * 1080)
    }

    fun createThumbnail(source: File, directory: File): String {
        val bitmap = requireNotNull(decodeThumbnail(source)) { "图片损坏或系统不支持此格式" }
        val transparent = bitmap.hasAlpha()
        val destination = File(directory, if (transparent) "cover-thumbnail-v$COVER_THUMBNAIL_VERSION.png"
            else "cover-thumbnail-v$COVER_THUMBNAIL_VERSION.jpg")
        try {
            destination.outputStream().use { output ->
                check(bitmap.compress(if (transparent) Bitmap.CompressFormat.PNG else Bitmap.CompressFormat.JPEG, 92, output))
            }
        } finally { bitmap.recycle() }
        return destination.absolutePath
    }

    /** 判断一个封面路径是不是旧版裁切过的缩略图（需要重新生成）。 */
    fun isLegacyThumbnail(path: String?): Boolean =
        path != null && path.contains("cover-thumbnail.") && !path.contains("-v$COVER_THUMBNAIL_VERSION.")

    private fun bounds(file: File) = BitmapFactory.Options().apply {
        inJustDecodeBounds = true
        BitmapFactory.decodeFile(file.absolutePath, this)
    }

    private fun options(width: Int, height: Int, maxWidth: Int, maxHeight: Int, maxPixels: Int): BitmapFactory.Options {
        require(maxWidth > 0 && maxHeight > 0 && maxPixels > 0)
        var sample = 1
        while (true) {
            val sampledWidth = (width.toLong() + sample - 1) / sample
            val sampledHeight = (height.toLong() + sample - 1) / sample
            if (sampledWidth <= maxWidth && sampledHeight <= maxHeight && sampledWidth * sampledHeight <= maxPixels) break
            sample *= 2
        }
        // RGB_565 每个像素丢掉约 1 位色彩精度，封面渐变与书脊阴影会出现色带。
        // 封面只有几十 KB 级别，ARGB_8888 的额外内存换清晰度是划算的。
        return BitmapFactory.Options().apply { inSampleSize = sample; inPreferredConfig = Bitmap.Config.ARGB_8888; inScaled = false }
    }
}
