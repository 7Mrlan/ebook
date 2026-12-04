package com.eyue.reader.ui

import androidx.compose.foundation.Canvas
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.vector.PathParser
import java.util.concurrent.ConcurrentHashMap

/**
 * Kubai Icons 的双色（duotone）图形，MIT 许可（icons.kubai.design，版权 2026 Kubai087）。
 *
 * 每个图标由两层组成：**背面层**是 currentColor 与白色 40/60 混合（原文 color-mix
 * in srgb, currentColor 40%, #fff），**正面层**是 currentColor。两层叠起来就有双色感，
 * 不需要第二套配色。图形坐标来自 16×16 视区，这里等比缩放到控件尺寸。
 *
 * 只给玻璃皮肤用；蓝色皮肤保留原来手绘的多色图标。
 */
internal enum class KubaiIcon { READ, LIBRARY, SETTINGS, SUN, MOON, NOTES, IMPORT }

private data class KubaiGlyph(
    val back: List<String>,
    val front: List<String> = emptyList(),
    val strokes: List<Pair<String, Float>> = emptyList(),
    /** 额外视区变换：plus-square 用的是 translate(8 8) scale(1.083) translate(-8 -8)。 */
    val scaleAroundCenter: Float = 1f,
)

private val glyphs: Map<KubaiIcon, KubaiGlyph> = mapOf(
    KubaiIcon.READ to KubaiGlyph(
        back = listOf(
            "M1 7.4C1 5.171 1 3.757 1.879 2.879C2.757 2 4.171 2 6.4 2L7.5 2L7.5 14L6.4 14C4.171 14 2.757 14 1.879 13.121C1 12.243 1 10.829 1 8.6Z",
            "M8.5 2L9.6 2C11.829 2 13.243 2 14.121 2.879C15 3.757 15 5.171 15 7.4L15 8.6C15 10.829 15 12.243 14.121 13.121C13.243 14 11.829 14 9.6 14L8.5 14Z",
        ),
        front = listOf(
            "M3 6.625C3 6.28 3.28 6 3.625 6L4.875 6C5.22 6 5.5 6.28 5.5 6.625L5.5 6.625C5.5 6.97 5.22 7.25 4.875 7.25L3.625 7.25C3.28 7.25 3 6.97 3 6.625ZM3 9.375C3 9.03 3.28 8.75 3.625 8.75L4.875 8.75C5.22 8.75 5.5 9.03 5.5 9.375L5.5 9.375C5.5 9.72 5.22 10 4.875 10L3.625 10C3.28 10 3 9.72 3 9.375Z",
            "M10.5 6.625C10.5 6.28 10.78 6 11.125 6L12.375 6C12.72 6 13 6.28 13 6.625L13 6.625C13 6.97 12.72 7.25 12.375 7.25L11.125 7.25C10.78 7.25 10.5 6.97 10.5 6.625ZM10.5 9.375C10.5 9.03 10.78 8.75 11.125 8.75L12.375 8.75C12.72 8.75 13 9.03 13 9.375L13 9.375C13 9.72 12.72 10 12.375 10L11.125 10C10.78 10 10.5 9.72 10.5 9.375Z",
        ),
    ),
    KubaiIcon.LIBRARY to KubaiGlyph(
        back = listOf(
            "M1 3.655C1 3.057 1 2.586 1.293 2.293C1.586 2 2.057 2 2.655 2L2.655 2C3.253 2 3.724 2 4.017 2.293C4.31 2.586 4.31 3.057 4.31 3.655L4.31 12.345C4.31 12.943 4.31 13.414 4.017 13.707C3.724 14 3.253 14 2.655 14L2.655 14C2.057 14 1.586 14 1.293 13.707C1 13.414 1 12.943 1 12.345Z",
            "M11.959 3.832C12.096 3.411 12.242 2.963 12.611 2.775C12.98 2.587 13.428 2.732 13.85 2.869L13.85 2.869C14.271 3.006 14.719 3.152 14.907 3.521C15.095 3.89 14.95 4.338 14.813 4.759L12.341 12.368C12.204 12.789 12.058 13.237 11.689 13.425C11.32 13.613 10.872 13.468 10.45 13.331L10.45 13.331C10.029 13.194 9.581 13.048 9.393 12.679C9.205 12.31 9.35 11.862 9.487 11.441Z",
        ),
        front = listOf(
            "M5.31 5.5C5.31 5.057 5.31 4.586 5.603 4.293C5.896 4 6.367 4 6.81 4L6.81 4C7.253 4 7.724 4 8.017 4.293C8.31 4.586 8.31 5.057 8.31 5.5L8.31 12.5C8.31 12.943 8.31 13.414 8.017 13.707C7.724 14 7.253 14 6.81 14L6.81 14C6.367 14 5.896 14 5.603 13.707C5.31 13.414 5.31 12.943 5.31 12.5Z",
        ),
    ),
    KubaiIcon.SETTINGS to KubaiGlyph(
        back = listOf(
            "M2.75 8A5.25 5.25 0 1 1 13.25 8A5.25 5.25 0 1 1 2.75 8ZM12.2 8C12.2 7.493 12.2 7.139 12.42 6.92C12.639 6.7 12.993 6.7 13.5 6.7L13.7 6.7C14.207 6.7 14.561 6.7 14.78 6.92C15 7.139 15 7.493 15 8L15 8C15 8.507 15 8.861 14.78 9.08C14.561 9.3 14.207 9.3 13.7 9.3L13.5 9.3C12.993 9.3 12.639 9.3 12.42 9.08C12.2 8.861 12.2 8.507 12.2 8ZM10.97 10.97C11.329 10.611 11.578 10.361 11.889 10.361C12.2 10.361 12.45 10.611 12.808 10.97L12.95 11.111C13.308 11.47 13.558 11.72 13.558 12.031C13.558 12.341 13.308 12.591 12.95 12.95L12.95 12.95C12.591 13.308 12.341 13.558 12.031 13.558C11.72 13.558 11.47 13.308 11.111 12.95L10.97 12.808C10.611 12.45 10.361 12.2 10.361 11.889C10.361 11.578 10.611 11.329 10.97 10.97ZM8 12.2C8.507 12.2 8.861 12.2 9.08 12.42C9.3 12.639 9.3 12.993 9.3 13.5L9.3 13.7C9.3 14.207 9.3 14.561 9.08 14.78C8.861 15 8.507 15 8 15L8 15C7.493 15 7.139 15 6.92 14.78C6.7 14.561 6.7 14.207 6.7 13.7L6.7 13.5C6.7 12.993 6.7 12.639 6.92 12.42C7.139 12.2 7.493 12.2 8 12.2ZM5.03 10.97C5.389 11.329 5.639 11.578 5.639 11.889C5.639 12.2 5.389 12.45 5.03 12.808L4.889 12.95C4.53 13.308 4.28 13.558 3.969 13.558C3.659 13.558 3.409 13.308 3.05 12.95L3.05 12.95C2.692 12.591 2.442 12.341 2.442 12.031C2.442 11.72 2.692 11.47 3.05 11.111L3.192 10.97C3.55 10.611 3.8 10.361 4.111 10.361C4.422 10.361 4.671 10.611 5.03 10.97ZM3.8 8C3.8 8.507 3.8 8.861 3.58 9.08C3.361 9.3 3.007 9.3 2.5 9.3L2.3 9.3C1.793 9.3 1.439 9.3 1.22 9.08C1 8.861 1 8.507 1 8L1 8C1 7.493 1 7.139 1.22 6.92C1.439 6.7 1.793 6.7 2.3 6.7L2.5 6.7C3.007 6.7 3.361 6.7 3.58 6.92C3.8 7.139 3.8 7.493 3.8 8ZM5.03 5.03C4.671 5.389 4.422 5.639 4.111 5.639C3.8 5.639 3.55 5.389 3.192 5.03L3.05 4.889C2.692 4.53 2.442 4.28 2.442 3.969C2.442 3.659 2.692 3.409 3.05 3.05L3.05 3.05C3.409 2.692 3.659 2.442 3.969 2.442C4.28 2.442 4.53 2.692 4.889 3.05L5.03 3.192C5.389 3.55 5.639 3.8 5.639 4.111C5.639 4.422 5.389 4.671 5.03 5.03ZM8 3.8C7.493 3.8 7.139 3.8 6.92 3.58C6.7 3.361 6.7 3.007 6.7 2.5L6.7 2.3C6.7 1.793 6.7 1.439 6.92 1.22C7.139 1 7.493 1 8 1L8 1C8.507 1 8.861 1 9.08 1.22C9.3 1.439 9.3 1.793 9.3 2.3L9.3 2.5C9.3 3.007 9.3 3.361 9.08 3.58C8.861 3.8 8.507 3.8 8 3.8ZM10.97 5.03C10.611 4.671 10.361 4.422 10.361 4.111C10.361 3.8 10.611 3.55 10.97 3.192L11.111 3.05C11.47 2.692 11.72 2.442 12.031 2.442C12.341 2.442 12.591 2.692 12.95 3.05L12.95 3.05C13.308 3.409 13.558 3.659 13.558 3.969C13.558 4.28 13.308 4.53 12.95 4.889L12.808 5.03C12.45 5.389 12.2 5.639 11.889 5.639C11.578 5.639 11.329 5.389 10.97 5.03Z",
        ),
        front = listOf(
            "M5.75 8A2.25 2.25 0 1 1 10.25 8A2.25 2.25 0 1 1 5.75 8Z",
        ),
    ),
    KubaiIcon.SUN to KubaiGlyph(
        back = listOf("M3.75 8A4.25 4.25 0 1 1 12.25 8A4.25 4.25 0 1 1 3.75 8Z"),
        front = listOf(
            "M13.25 8A0.875 0.875 0 1 1 15 8A0.875 0.875 0 1 1 13.25 8ZM7.125 14.125A0.875 0.875 0 1 1 8.875 14.125A0.875 0.875 0 1 1 7.125 14.125ZM1 8A0.875 0.875 0 1 1 2.75 8A0.875 0.875 0 1 1 1 8ZM7.125 1.875A0.875 0.875 0 1 1 8.875 1.875A0.875 0.875 0 1 1 7.125 1.875Z",
            "M11.456 12.331A0.875 0.875 0 1 1 13.206 12.331A0.875 0.875 0 1 1 11.456 12.331ZM2.794 12.331A0.875 0.875 0 1 1 4.544 12.331A0.875 0.875 0 1 1 2.794 12.331ZM2.794 3.669A0.875 0.875 0 1 1 4.544 3.669A0.875 0.875 0 1 1 2.794 3.669ZM11.456 3.669A0.875 0.875 0 1 1 13.206 3.669A0.875 0.875 0 1 1 11.456 3.669Z",
        ),
    ),
    KubaiIcon.MOON to KubaiGlyph(
        back = listOf("M6.921 1.084A7 7 0 1 0 14.916 9.079A0.5 0.5 0 0 0 14.07 8.648A4.75 4.75 0 0 1 7.352 1.93A0.5 0.5 0 0 0 6.921 1.084Z"),
        strokes = listOf("M3.75 9.5A4.5 4.5 0 0 0 6.5 12.25" to 1.25f),
    ),
    KubaiIcon.NOTES to KubaiGlyph(
        back = listOf(
            "M2 4.6C2 3.114 2 2.172 2.586 1.586C3.172 1 4.114 1 5.6 1L10.4 1C11.886 1 12.828 1 13.414 1.586C14 2.172 14 3.114 14 4.6L14 11.4C14 12.886 14 13.828 13.414 14.414C12.828 15 11.886 15 10.4 15L5.6 15C4.114 15 3.172 15 2.586 14.414C2 13.828 2 12.886 2 11.4Z",
        ),
        front = listOf("M6.75 1L10.25 1L10.25 8.5L6.75 8.5Z"),
    ),
    KubaiIcon.IMPORT to KubaiGlyph(
        back = listOf(
            "M2 6.5C2 4.643 2 3.464 2.732 2.732C3.464 2 4.643 2 6.5 2L9.5 2C11.357 2 12.536 2 13.268 2.732C14 3.464 14 4.643 14 6.5L14 9.5C14 11.357 14 12.536 13.268 13.268C12.536 14 11.357 14 9.5 14L6.5 14C4.643 14 3.464 14 2.732 13.268C2 12.536 2 11.357 2 9.5Z",
        ),
        strokes = listOf("M8 5V11" to 1.385f, "M5 8H11" to 1.385f),
        scaleAroundCenter = 1.083f,
    ),
)

private val pathCache = ConcurrentHashMap<String, Path>()
private fun cachedPath(data: String): Path = pathCache.getOrPut(data) {
    PathParser().parsePathString(data).toPath()
}

/** 背面层颜色：currentColor 40% + 白色 60%，对应图标源里的 color-mix。 */
private fun duoBack(accent: Color): Color = lerp(accent, Color.White, 0.6f)

@Composable
internal fun KubaiGlyphIcon(icon: KubaiIcon, accent: Color, modifier: Modifier) {
    val glyph = glyphs.getValue(icon)
    val back = duoBack(accent)
    Canvas(modifier) {
        val scale = size.minDimension / 16f
        withTransform({ scale(scale, scale, pivot = Offset.Zero) }) {
            if (glyph.scaleAroundCenter != 1f) {
                withTransform({
                    translate(8f, 8f)
                    scale(glyph.scaleAroundCenter, glyph.scaleAroundCenter, pivot = Offset.Zero)
                    translate(-8f, -8f)
                }) { drawGlyph(glyph, back, accent) }
            } else drawGlyph(glyph, back, accent)
        }
    }
}

private fun androidx.compose.ui.graphics.drawscope.DrawScope.drawGlyph(glyph: KubaiGlyph, back: Color, accent: Color) {
    glyph.back.forEach { drawPath(cachedPath(it), back) }
    glyph.front.forEach { drawPath(cachedPath(it), accent) }
    glyph.strokes.forEach { (data, width) ->
        drawPath(cachedPath(data), accent, style = Stroke(width, cap = StrokeCap.Round, join = StrokeJoin.Round))
    }
}
