package com.eyue.reader.data

/**
 * 无封面文件时的书封：纸色 + 竖排书名。
 * 配色按书名稳定选取，排版换算被书架卡片和示例封面图共用，保证两处长得一样。
 */
internal fun coverPaper(title: String): Pair<Long, Long> = listOf(
    0xFFF4EFE4L to 0xFF26313FL,
    0xFFE6EEE9L to 0xFF22403BL,
    0xFFF3E7E7L to 0xFF4A2B3AL,
    0xFFEDEAE0L to 0xFF2C3444L
)[(title.hashCode() and Int.MAX_VALUE) % 4]

/** 返回（字号, 字距, 起始 y），竖排整列占封面高度的 72%。 */
internal fun verticalType(width: Float, height: Float, count: Int): Triple<Float, Float, Float> {
    val size = minOf(width * .145f, height * .128f)
    return Triple(size, height * .72f / maxOf(1, count), height * .13f)
}
