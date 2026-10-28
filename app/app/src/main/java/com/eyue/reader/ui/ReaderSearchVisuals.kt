package com.eyue.reader.ui

import androidx.annotation.DrawableRes
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.eyue.reader.R

/** Fixed geometry and explicit role colors preserve the approved duotone at every call-site size. */
@Composable
internal fun ReaderSearchGlyph(name: String, dark: Boolean, modifier: Modifier = Modifier) {
    Image(
        painter = painterResource(searchGlyphResource(name, dark)),
        contentDescription = null,
        modifier = modifier.size(20.dp),
        contentScale = ContentScale.Fit,
    )
}

@DrawableRes
private fun searchGlyphResource(name: String, dark: Boolean): Int = if (dark) {
    when (name) {
        "sword" -> R.drawable.reader_search_sword_dark
        "shutter" -> R.drawable.reader_search_shutter_dark
        "observe" -> R.drawable.reader_search_observe_dark
        "clear" -> R.drawable.reader_search_clear_dark
        "edit" -> R.drawable.reader_search_edit_dark
        "replace" -> R.drawable.reader_search_replace_dark
        "book" -> R.drawable.reader_search_book_dark
        "chapter" -> R.drawable.reader_search_chapter_dark
        "contains" -> R.drawable.reader_search_contains_dark
        "word" -> R.drawable.reader_search_word_dark
        "regex" -> R.drawable.reader_search_regex_dark
        "proximity" -> R.drawable.reader_search_proximity_dark
        "lettercase" -> R.drawable.reader_search_lettercase_dark
        "accent" -> R.drawable.reader_search_accent_dark
        else -> R.drawable.reader_search_observe_dark
    }
} else {
    when (name) {
        "sword" -> R.drawable.reader_search_sword_light
        "shutter" -> R.drawable.reader_search_shutter_light
        "observe" -> R.drawable.reader_search_observe_light
        "clear" -> R.drawable.reader_search_clear_light
        "edit" -> R.drawable.reader_search_edit_light
        "replace" -> R.drawable.reader_search_replace_light
        "book" -> R.drawable.reader_search_book_light
        "chapter" -> R.drawable.reader_search_chapter_light
        "contains" -> R.drawable.reader_search_contains_light
        "word" -> R.drawable.reader_search_word_light
        "regex" -> R.drawable.reader_search_regex_light
        "proximity" -> R.drawable.reader_search_proximity_light
        "lettercase" -> R.drawable.reader_search_lettercase_light
        "accent" -> R.drawable.reader_search_accent_light
        else -> R.drawable.reader_search_observe_light
    }
}

/**
 * This layer owns its clock. Only the draw callback reads it, so the reader and its search results
 * do not recompose on each scan frame. Removing the layer cancels it immediately; reduced motion
 * and a backgrounded reader create no infinite transition and retain the approved middle frame.
 */
@Composable
internal fun ReaderSearchLoading(
    dark: Boolean,
    motion: Boolean,
    query: String,
    modifier: Modifier = Modifier,
) {
    val lifecycle by LocalLifecycleOwner.current.lifecycle.currentStateFlow.collectAsState()
    val phase: State<Float> = if (motion && lifecycle.isAtLeast(Lifecycle.State.RESUMED)) {
        rememberInfiniteTransition(label = "searchScan").animateFloat(
            initialValue = 0f,
            targetValue = 1f,
            animationSpec = infiniteRepeatable(tween(3_600, easing = LinearEasing), RepeatMode.Restart),
            label = "searchScanPhase",
        )
    } else {
        remember { mutableFloatStateOf(1_900f / 3_600f) }
    }
    val palette = remember(dark) { searchLoadingPalette(dark) }
    val gradient = remember(dark) { Brush.linearGradient(listOf(palette.start, palette.end)) }
    val caption = remember(query) { searchQueryCaption(query) }
    val shape = RoundedCornerShape(12.dp)
    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(233.dp)
            .shadow(if (dark) 6.dp else 3.dp, shape, ambientColor = palette.shadow, spotColor = palette.shadow)
            .clip(shape)
            .background(gradient)
            .semantics(mergeDescendants = true) {
                contentDescription = "正在查找 $query"
                progressBarRangeInfo = ProgressBarRangeInfo.Indeterminate
            },
    ) {
        Canvas(Modifier.matchParentSize()) {
            val inset = 22.dp.toPx()
            val availableWidth = (size.width - inset * 2f).coerceAtLeast(0f)
            val horizontalScale = (availableWidth / 316.dp.toPx()).coerceIn(0f, 1f)
            val unit = 1.dp.toPx() * horizontalScale
            val dashHeight = 5.dp.toPx()
            val rowGap = 46.dp.toPx()
            val frame = phase.value
            repeat(3) { row ->
                val rowPhase = (frame + row * (2f / 3f)) % 1f
                val centerY = 47.dp.toPx() + row * rowGap
                var x = inset
                repeat(9) { dash ->
                    val width = (if (dash % 3 == 2) 23f else 16f) * unit
                    // Delayed ink follows the moving pearl and fades back before this row repeats.
                    val inkPhase = (rowPhase - dash * (.095f / 3.6f) + 1f) % 1f
                    drawRoundRect(
                        color = searchScanInk(inkPhase, palette),
                        topLeft = Offset(x, centerY - dashHeight / 2f),
                        size = Size(width, dashHeight),
                        cornerRadius = CornerRadius(dashHeight / 2f),
                    )
                    x += width + 7f * unit
                }
                if (rowPhase < .32f && horizontalScale > 0f) {
                    val alpha = when {
                        rowPhase < .02f -> rowPhase / .02f
                        rowPhase > .28f -> 1f - (rowPhase - .28f) / .04f
                        else -> 1f
                    }.coerceIn(0f, 1f)
                    val travel = if (rowPhase <= .28f) {
                        -9f + 231f * rowPhase / .28f
                    } else {
                        222f + 16f * (rowPhase - .28f) / .03f
                    }
                    val center = Offset(inset + (travel + 13f) * unit, centerY)
                    drawLine(
                        color = palette.teal,
                        start = center - Offset(30f * unit, 0f),
                        end = center - Offset(3f * unit, 0f),
                        strokeWidth = 4.dp.toPx(),
                        cap = StrokeCap.Round,
                        alpha = .65f * alpha,
                    )
                    drawCircle(palette.coral, 13.dp.toPx(), center, alpha = .10f * alpha)
                    drawCircle(
                        palette.coral,
                        13.dp.toPx(),
                        center,
                        alpha = .7f * alpha,
                        style = Stroke(1.dp.toPx()),
                    )
                    drawCircle(palette.coral, 6.dp.toPx(), center, alpha = alpha)
                    drawCircle(
                        Color.White,
                        1.5.dp.toPx(),
                        center - Offset(2.5.dp.toPx(), 2.5.dp.toPx()),
                        alpha = .85f * alpha,
                    )
                }
            }
            drawLine(
                color = palette.rule,
                start = Offset(inset, 180.dp.toPx()),
                end = Offset(size.width - inset, 180.dp.toPx()),
                strokeWidth = 1.dp.toPx(),
            )
        }
        Text(
            text = caption,
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .padding(end = 22.dp, bottom = 15.dp)
                .widthIn(max = 100.dp),
            color = palette.query,
            fontSize = 11.5.sp,
            lineHeight = 20.sp,
            fontWeight = FontWeight.Normal,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

private data class SearchLoadingPalette(
    val start: Color,
    val end: Color,
    val path: Color,
    val teal: Color,
    val coral: Color,
    val afterglow: Color,
    val query: Color,
    val rule: Color,
    val shadow: Color,
)

private fun searchLoadingPalette(dark: Boolean): SearchLoadingPalette = if (dark) {
    SearchLoadingPalette(
        start = Color(0xFF244151),
        end = Color(0xFF1A3042),
        path = Color(0xFF3A5B68),
        teal = Color(0xFF48C9B3),
        coral = Color(0xFFFF9D87),
        afterglow = Color(0xFFF0AF97),
        query = Color(0xFFFF99AD),
        rule = Color(0xFF355365),
        shadow = Color(0x38030911),
    )
} else {
    SearchLoadingPalette(
        start = Color(0xFFF0FCF6),
        end = Color(0xFFE3F5EB),
        path = Color(0xFFC2E1D7),
        teal = Color(0xFF28B7A3),
        coral = Color(0xFFF5796B),
        afterglow = Color(0xFFF9A18A),
        query = Color(0xFFBC3754),
        rule = Color(0xFFCBE1D9),
        shadow = Color(0x12255A41),
    )
}

private fun searchScanInk(phase: Float, palette: SearchLoadingPalette): Color = when {
    phase < .02f || phase >= .45f -> palette.path
    phase < .10f -> lerp(palette.path, palette.teal, scanEase((phase - .02f) / .08f))
    phase < .27f -> palette.teal
    phase < .33f -> lerp(palette.teal, palette.afterglow, scanEase((phase - .27f) / .06f))
    else -> lerp(palette.afterglow, palette.path, scanEase((phase - .33f) / .12f))
}

private fun scanEase(value: Float): Float = value * value * (3f - 2f * value)

private fun searchQueryCaption(query: String): String {
    val compact = query.trim().replace('\n', ' ').replace('\r', ' ')
    return if (compact.codePointCount(0, compact.length) <= 6) compact
    else compact.substring(0, compact.offsetByCodePoints(0, 6)) + "…"
}

/** A quiet star track for a card's upper-right corner; its parent owns placement and clipping. */
@Composable
internal fun ReaderSearchEtching(dark: Boolean, modifier: Modifier = Modifier) {
    val etching = remember {
        Path().apply {
            moveTo(2f, 20f)
            quadraticTo(20f, -8f, 48f, 9f)
            moveTo(12f, 22f)
            quadraticTo(27f, 0f, 50f, 15f)
            moveTo(31f, 4f)
            lineTo(33f, 7f)
            lineTo(36f, 8f)
            lineTo(33f, 9f)
            lineTo(31f, 12f)
            lineTo(29f, 9f)
            lineTo(26f, 8f)
            lineTo(29f, 7f)
            close()
        }
    }
    val color = if (dark) Color(0xFFA4CCD2).copy(alpha = .13f) else Color(0xFF4B8C7C).copy(alpha = .20f)
    Canvas(modifier.size(width = 51.dp, height = 22.dp)) {
        val scale = minOf(size.width / 51f, size.height / 22f)
        if (scale > 0f) {
            withTransform({
                translate((size.width - 51f * scale) / 2f, (size.height - 22f * scale) / 2f)
                scale(scale, scale, pivot = Offset.Zero)
            }) {
                drawPath(etching, color, style = Stroke(.8f, cap = StrokeCap.Round, join = StrokeJoin.Round))
                drawCircle(color, 1.1f, Offset(45f, 4f), style = Stroke(.8f))
            }
        }
    }
}
