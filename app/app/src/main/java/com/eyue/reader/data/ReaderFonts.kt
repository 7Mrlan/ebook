package com.eyue.reader.data

import com.eyue.reader.R

object ReaderTypographyDefaults {
    const val FONT_NAME = "霞鹜文楷屏幕版"
    const val FONT_SIZE = 21f
    const val LETTER_SPACING = 2.2f
    const val LINE_HEIGHT = 2f
    const val PARAGRAPH_SPACING = .85f
    const val HORIZONTAL_MARGIN = 30f
}

data class BundledReaderFont(val name: String, val label: String, val description: String,
    val resourceId: Int, val revision: String)

object ReaderFonts {
    // Revisions identify the actual packaged bytes. Font updates must not reuse a
    // persistent page table measured with an older font, even when its name is unchanged.
    val bundled: List<BundledReaderFont> = listOf(
        BundledReaderFont("霞鹜文楷屏幕版", "文楷", "屏幕楷体 · 清晰耐读", R.font.reader_wenkai, "2b65beeb43c44c2e"),
        BundledReaderFont("霞鹜臻楷", "臻楷", "饱满楷书 · 自然笔触", R.font.reader_zhenkai, "76efad289fe4dbd8"),
        BundledReaderFont("朱雀仿宋", "仿宋", "正文仿宋 · 清雅舒展", R.font.reader_serif, "aecf2c21d1391959"),
        BundledReaderFont("小赖", "小赖", "圆润手写 · 轻松亲切", R.font.reader_xiaolai, "9ef679e5d6d80c81"),
        BundledReaderFont("悠哉", "悠哉", "自然随笔 · 舒展自在", R.font.reader_yozai, "e8e47d111d2ec691")
    )
    fun resolveName(name: String): String = when (name) {
        "霞鹜文楷" -> "霞鹜文楷屏幕版"
        "Droid 黑体", "系统宋体", "系统黑体" -> ReaderTypographyDefaults.FONT_NAME
        else -> name
    }
    fun find(name: String): BundledReaderFont? = bundled.firstOrNull { it.name == resolveName(name) }
}

/** Only the exact generated 1.9.9 preset is corrected. A user's file, custom size,
 * spacing, profile identity and other appearance fields remain their own choices. */
internal fun ReaderAppearance.withAvailableReaderFont(): ReaderAppearance {
    if (fontPath != null) return this
    val previousPreset = fontName in setOf("霞鹜文楷", "Droid 黑体") &&
        fontSize == 22f && letterSpacing == 3f && lineHeight == 2.15f && paragraphSpacing == .9f &&
        marginLeft == 30f && marginRight == 30f
    return if (previousPreset) copy(fontName = ReaderTypographyDefaults.FONT_NAME,
        fontSize = ReaderTypographyDefaults.FONT_SIZE, letterSpacing = ReaderTypographyDefaults.LETTER_SPACING,
        lineHeight = ReaderTypographyDefaults.LINE_HEIGHT, paragraphSpacing = ReaderTypographyDefaults.PARAGRAPH_SPACING)
    else copy(fontName = ReaderFonts.resolveName(fontName))
}

internal fun ReaderSettings.withAvailableReaderFonts(): ReaderSettings {
    val appearance = appearanceSnapshot().withAvailableReaderFont()
    return copy(fontName = appearance.fontName, fontSize = appearance.fontSize,
        letterSpacing = appearance.letterSpacing, lineHeight = appearance.lineHeight,
        paragraphSpacing = appearance.paragraphSpacing, appearanceProfiles = appearanceProfiles.map {
            it.copy(appearance = it.appearance.withAvailableReaderFont())
        })
}

/** Missing fields in an already saved pre-1.9.9 profile mean its old typography,
 * not a request to silently adopt the new/reset reference appearance. */
internal fun legacyReaderTypography(): ReaderSettings = ReaderSettings(fontSize = 19f,
    lineHeight = 1.85f, paragraphSpacing = .8f, letterSpacing = 0f, fontName = "跟随系统",
    marginLeft = 24f, marginRight = 24f)
