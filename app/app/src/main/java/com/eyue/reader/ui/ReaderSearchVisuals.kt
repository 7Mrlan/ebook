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
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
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
import androidx.compose.ui.unit.dp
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
 * Tail-only loading row. Matches arrive resource by resource, so a full-height placeholder would
 * sit above hits that are already readable and read as a stuck screen; this row is appended after
 * the last loaded card by [ReaderSearchScreen], which also decides when the scan is actually
 * behind the reader. This layer owns its clock and only the draw callback reads it, so appended
 * batches never recompose on each frame. Removing the layer cancels it immediately; reduced motion
 * and a backgrounded reader create no infinite transition and draw a still in-progress frame.
 */
@Composable
internal fun ReaderSearchTailLoading(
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
            animationSpec = infiniteRepeatable(tween(2_400, easing = LinearEasing), RepeatMode.Restart),
            label = "searchScanPhase",
        )
    } else {
        // The still frame keeps the pearl on the track and its trail lit, so a reader without
        // animation still sees an unfinished scan instead of a static decoration.
        remember { mutableFloatStateOf(.42f) }
    }
    val palette = remember(dark) { searchLoadingPalette(dark) }
    val gradient = remember(dark) { Brush.linearGradient(listOf(palette.start, palette.end)) }
    val shape = RoundedCornerShape(12.dp)
    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(52.dp)
            .clip(shape)
            .background(gradient)
            .semantics(mergeDescendants = true) {
                contentDescription = "正在继续查找 ${tailQueryLabel(query)}"
                progressBarRangeInfo = ProgressBarRangeInfo.Indeterminate
            },
    ) {
        Canvas(Modifier.matchParentSize()) {
            val inset = 18.dp.toPx()
            val gap = 7.dp.toPx()
            val dashHeight = 4.dp.toPx()
            val centerY = size.height / 2f
            val track = (size.width - inset * 2f).coerceAtLeast(0f)
            val width = ((track - gap * 6f) / 7f).coerceAtLeast(0f)
            val frame = phase.value
            if (width <= 0f) return@Canvas
            repeat(7) { dash ->
                // Ink starts when the pearl reaches a dash and fades inside the same cycle, so the
                // row never wraps with stale highlights and the trail cannot outrun the pearl.
                val lag = (frame - dash / 6f * PEARL_TRAVEL) / INK_TRAIL
                drawRoundRect(
                    color = if (lag in 0f..1f) searchScanInk(lag, palette) else palette.path,
                    topLeft = Offset(inset + dash * (width + gap), centerY - dashHeight / 2f),
                    size = Size(width, dashHeight),
                    cornerRadius = CornerRadius(dashHeight / 2f),
                )
            }
            // One sweep per cycle: a shorter sweep would leave the row motionless for most of the
            // period, which is exactly what reads as a frozen screen.
            val sweep = (frame / PEARL_TRAVEL).coerceIn(0f, 1f)
            val alpha = when {
                frame < .05f -> frame / .05f
                frame > PEARL_TRAVEL -> 1f - (frame - PEARL_TRAVEL) / .1f
                else -> 1f
            }.coerceIn(0f, 1f)
            if (alpha > 0f) {
                val center = Offset(inset + (track - 16.dp.toPx()) * sweep + 8.dp.toPx(), centerY)
                drawLine(
                    color = palette.teal,
                    start = center - Offset(26.dp.toPx(), 0f),
                    end = center - Offset(4.dp.toPx(), 0f),
                    strokeWidth = 3.dp.toPx(),
                    cap = StrokeCap.Round,
                    alpha = .6f * alpha,
                )
                drawCircle(palette.coral, 8.dp.toPx(), center, alpha = .10f * alpha)
                drawCircle(palette.coral, 8.dp.toPx(), center, alpha = .7f * alpha, style = Stroke(1.dp.toPx()))
                drawCircle(palette.coral, 4.dp.toPx(), center, alpha = alpha)
            }
        }
    }
}

/** Share of the cycle the pearl needs to cross the track; the rest lets the trail fade out. */
private const val PEARL_TRAVEL = .72f

/** Share of the cycle a dash stays lit behind the pearl, measured from the moment it passes. */
private const val INK_TRAIL = .30f

/** The query can be 4096 characters; talk-back only needs enough to name the running search. */
private fun tailQueryLabel(query: String): String {
    val compact = query.trim()
    if (compact.codePointCount(0, compact.length) <= 6) return compact
    return compact.substring(0, compact.offsetByCodePoints(0, 6)) + "…"
}

private data class SearchLoadingPalette(
    val start: Color,
    val end: Color,
    val path: Color,
    val teal: Color,
    val coral: Color,
    val afterglow: Color,
)

private fun searchLoadingPalette(dark: Boolean): SearchLoadingPalette = if (dark) {
    SearchLoadingPalette(
        start = Color(0xFF244151),
        end = Color(0xFF1A3042),
        path = Color(0xFF3A5B68),
        teal = Color(0xFF48C9B3),
        coral = Color(0xFFFF9D87),
        afterglow = Color(0xFFF0AF97),
    )
} else {
    SearchLoadingPalette(
        start = Color(0xFFF0FCF6),
        end = Color(0xFFE3F5EB),
        path = Color(0xFFC2E1D7),
        teal = Color(0xFF28B7A3),
        coral = Color(0xFFF5796B),
        afterglow = Color(0xFFF9A18A),
    )
}

/** [lag] is 0 when the pearl reaches a dash and 1 once that dash's trail has fully faded. */
private fun searchScanInk(lag: Float, palette: SearchLoadingPalette): Color = when {
    lag < .04f || lag >= .92f -> palette.path
    lag < .22f -> lerp(palette.path, palette.teal, scanEase((lag - .04f) / .18f))
    lag < .58f -> palette.teal
    lag < .74f -> lerp(palette.teal, palette.afterglow, scanEase((lag - .58f) / .16f))
    else -> lerp(palette.afterglow, palette.path, scanEase((lag - .74f) / .18f))
}

private fun scanEase(value: Float): Float = value * value * (3f - 2f * value)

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
