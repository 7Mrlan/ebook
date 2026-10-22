package com.eyue.reader.data

import com.eyue.reader.R

object ReaderTypographyDefaults {
    const val FONT_NAME = "霞鹜文楷"
    const val FONT_SIZE = 22f
    const val LETTER_SPACING = 3f
    const val LINE_HEIGHT = 2.15f
    const val PARAGRAPH_SPACING = .9f
    const val HORIZONTAL_MARGIN = 30f
}

data class BundledReaderFont(val name: String, val label: String, val description: String,
    val resourceId: Int, val revision: String)

object ReaderFonts {
    // Revisions identify the actual packaged bytes. Font updates must not reuse a
    // persistent page table measured with an older font, even when its name is unchanged.
    val bundled: List<BundledReaderFont> = listOf(
        BundledReaderFont("霞鹜文楷", "文楷", "手写楷书 · Lite Medium", R.font.reader_wenkai, "9282063131640c95"),
        BundledReaderFont("朱雀仿宋", "仿宋", "清雅仿宋 · 书卷感", R.font.reader_serif, "558c62730844fe54"),
        BundledReaderFont("Droid 黑体", "Droid", "简洁黑体 · 清晰正文", R.font.reader_sans, "05d71b179ef97b82")
    )
    fun find(name: String): BundledReaderFont? = bundled.firstOrNull { it.name == name }
}

/** Missing fields in an already saved pre-1.9.9 profile mean its old typography,
 * not a request to silently adopt the new/reset reference appearance. */
internal fun legacyReaderTypography(): ReaderSettings = ReaderSettings(fontSize = 19f,
    lineHeight = 1.85f, paragraphSpacing = .8f, letterSpacing = 0f, fontName = "跟随系统",
    marginLeft = 24f, marginRight = 24f)
