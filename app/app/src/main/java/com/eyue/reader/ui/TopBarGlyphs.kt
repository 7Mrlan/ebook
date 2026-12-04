package com.eyue.reader.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/**
 * 顶栏图标：统一用 Kubai 双色图形，颜色由调用方给（顶栏按钮一律取主题主色）。
 * 日/夜、书签与笔记、导入在形状上区分，不再各自使用一套多色手绘图形。
 */

@Composable internal fun NightModeGlyph(night: Boolean, glyphSize: Dp = 24.dp, modifier: Modifier = Modifier) {
    KubaiGlyphIcon(if (night) KubaiIcon.MOON else KubaiIcon.SUN,
        MaterialTheme.colorScheme.primary, modifier.size(glyphSize))
}

@Composable internal fun NotesGlyph(glyphSize: Dp = 24.dp, modifier: Modifier = Modifier) {
    KubaiGlyphIcon(KubaiIcon.NOTEBOOK, MaterialTheme.colorScheme.primary, modifier.size(glyphSize))
}

@Composable internal fun ImportGlyph(enabled: Boolean = true, modifier: Modifier = Modifier) {
    val color = if (enabled) MaterialTheme.colorScheme.primary
    else MaterialTheme.colorScheme.primary.copy(alpha = .42f)
    KubaiGlyphIcon(KubaiIcon.PLUS_SQUARE, color, modifier.size(24.dp))
}

/** 行尾的方向箭头：16 网格的圆角细线，和 Kubai 图形的圆角语言一致，但不占一套双色图形。 */
@Composable internal fun RowChevron(color: Color, modifier: Modifier = Modifier) {
    Canvas(modifier.size(16.dp)) {
        val s = size.minDimension / 16f
        val path = Path().apply {
            moveTo(6f * s, 3.5f * s)
            lineTo(10.5f * s, 8f * s)
            lineTo(6f * s, 12.5f * s)
        }
        drawPath(path, color, style = Stroke(1.6f * s, cap = StrokeCap.Round, join = StrokeJoin.Round))
    }
}
