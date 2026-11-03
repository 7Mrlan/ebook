package com.eyue.reader.ui

import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.unit.dp
import com.eyue.reader.data.UnderlineStyle

/**
 * Stroke styles offered for 划线. Sized and coloured for the dark selection sheet: an outlined
 * Material button would be nearly invisible there, so the preview itself is the button.
 */
@Composable
internal fun ReaderUnderlineStylePicker(selected: UnderlineStyle, onSelect: (UnderlineStyle) -> Unit,
    onDark: Boolean = true) {
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier.testTag("reader_underline_styles")) {
        UnderlineStyle.entries.forEach { style ->
            val active = selected == style
            // Two palettes: the selection sheet is always dark, the note dialog follows the app theme.
            val strongInk = if (onDark) Color(0xFFF2F3F5) else MaterialTheme.colorScheme.onSurface
            val softInk = if (onDark) Color(0xFFA8ACB6) else MaterialTheme.colorScheme.onSurfaceVariant
            val activeFill = if (onDark) Color(0xFF3A3E48) else MaterialTheme.colorScheme.secondaryContainer
            val ink by animateColorAsState(if (active) strongInk else softInk, label = "underline-ink")
            val fill by animateColorAsState(if (active) activeFill else Color(0x00000000), label = "underline-fill")
            Box(Modifier.size(width = 52.dp, height = 44.dp)
                .clip(RoundedCornerShape(12.dp))
                .background(fill)
                .border(1.dp, if (onDark) {
                    if (active) Color(0x33FFFFFF) else Color(0x1AFFFFFF)
                } else {
                    if (active) MaterialTheme.colorScheme.outline else MaterialTheme.colorScheme.outlineVariant
                }, RoundedCornerShape(12.dp))
                .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null,
                    onClick = { onSelect(style) })
                .testTag(if (style == UnderlineStyle.STRAIGHT) "reader_action_straight" else "reader_action_wavy")
                .semantics {
                    contentDescription = if (style == UnderlineStyle.STRAIGHT) "直线" else "波浪线"
                    this.selected = active
                },
                contentAlignment = Alignment.Center) {
                Canvas(Modifier.size(width = 30.dp, height = 14.dp)) {
                    val y = size.height / 2f
                    val width = 1.8.dp.toPx()
                    if (style == UnderlineStyle.STRAIGHT) {
                        drawLine(ink, Offset(0f, y), Offset(size.width, y), strokeWidth = width)
                    } else {
                        val path = Path().apply {
                            moveTo(0f, y)
                            readerUnderlineCurves(0f, size.width, y, 1.9.dp.toPx(), 3.5.dp.toPx()).forEach {
                                quadraticBezierTo(it.control.x, it.control.y, it.end.x, it.end.y)
                            }
                        }
                        drawPath(path, ink, style = Stroke(width = width))
                    }
                }
            }
        }
    }
}
