package com.eyue.reader.ui

import android.icu.text.BreakIterator
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import kotlin.math.ceil
import kotlin.math.floor

private data class CoverGlyph(val layout: TextLayoutResult, val position: Offset)

/** The cover is fixed-size artwork: fit measured glyph boxes, never crop text into short cells. */
@Composable
internal fun BookCoverTypography(title: String, author: String, ink: Color) {
    val measurer = rememberTextMeasurer()
    val density = LocalDensity.current
    val style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Medium, color = ink)
    BoxWithConstraints(Modifier.fillMaxSize().semantics { contentDescription = "《$title》封面" }) {
        val width = with(density) { maxWidth.toPx() }
        val height = with(density) { maxHeight.toPx() }
        val glyphs = remember(title, author, width, height, density.fontScale, style, measurer) {
            val output = ArrayList<CoverGlyph>()
            val authorSize = (maxWidth.value * .052f).coerceAtLeast(7f)
            val authorLayout = author.takeIf { it.isNotBlank() }?.let {
                measurer.measure(AnnotatedString(it), style.copy(fontSize = with(density) { authorSize.dp.toSp() },
                    lineHeight = with(density) { (authorSize * 1.3f).dp.toSp() }, color = Color(0xFF6B6A66)),
                    maxLines = 1, overflow = TextOverflow.Ellipsis,
                    constraints = Constraints(maxWidth = (width * .76f).toInt().coerceAtLeast(1)))
            }
            val authorTop = height - width * .08f - (authorLayout?.size?.height ?: 0)
            val top = height * .13f
            val bottom = minOf(height * .82f, authorTop - height * .04f)
            val availableHeight = (bottom - top).coerceAtLeast(1f)
            val availableWidth = width * .68f
            // Bound decorative work independently of book metadata length. ICU keeps emoji,
            // combining marks and supplementary characters together; the full title stays in semantics.
            val iterator = BreakIterator.getCharacterInstance().apply { setText(title) }
            val clusters = ArrayList<String>()
            var start = iterator.first()
            var end = iterator.next()
            while (end != BreakIterator.DONE && clusters.size < 48 && end <= 2048) {
                val cluster = title.substring(start, end)
                if (cluster.isNotBlank()) clusters += cluster
                start = end; end = iterator.next()
            }
            val sourceTruncated = end != BreakIterator.DONE
            if (clusters.isEmpty()) clusters += "书"
            val nominal = minOf(maxWidth.value * .145f, maxHeight.value * .128f)
            var layouts: List<TextLayoutResult> = emptyList()
            var rows = 1; var columns = 1; var cellWidth = 1f; var cellHeight = 1f
            for (step in 0..6) {
                val size = nominal * (1f - step * .05f)
                // Cover lettering is artwork sized to its box; system font scaling remains on
                // the full, accessible title outside the cover instead of clipping this thumbnail.
                val glyphStyle = style.copy(fontSize = with(density) { size.dp.toSp() },
                    lineHeight = with(density) { (size * 1.2f).dp.toSp() })
                val measured = (clusters + "…").distinct().associateWith {
                    measurer.measure(AnnotatedString(it), glyphStyle, softWrap = false, maxLines = 1)
                }
                layouts = (clusters + "…").map { measured.getValue(it) }
                cellWidth = layouts.maxOf { it.size.width }.coerceAtLeast(1) * 1.2f
                cellHeight = layouts.maxOf { it.size.height }.coerceAtLeast(1) * 1.06f
                rows = floor(availableHeight / cellHeight).toInt().coerceAtLeast(1)
                columns = floor(availableWidth / cellWidth).toInt().coerceIn(1, 3)
                if (clusters.size <= rows * columns || step == 6) break
            }
            val capacity = rows * columns
            val truncated = clusters.size > capacity || sourceTruncated
            val count = minOf(clusters.size, capacity)
            val usedColumns = ceil(count.toFloat() / rows).toInt().coerceAtLeast(1)
            val right = if (usedColumns == 1) width * .62f else width * .84f - cellWidth / 2
            for (index in 0 until count) {
                val layout = if (truncated && index == count - 1) layouts.last() else layouts[index]
                val x = right - (index / rows) * cellWidth - layout.size.width / 2f
                val y = top + (index % rows) * cellHeight
                output += CoverGlyph(layout, Offset(x, y))
            }
            authorLayout?.let { output += CoverGlyph(it, Offset(width * .08f, authorTop)) }
            output
        }
        Canvas(Modifier.fillMaxSize()) { glyphs.forEach { drawText(it.layout, topLeft = it.position) } }
    }
}
