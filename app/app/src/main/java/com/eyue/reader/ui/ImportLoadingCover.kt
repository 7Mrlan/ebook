package com.eyue.reader.ui

import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.Easing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.eyue.reader.data.PendingImport
import com.eyue.reader.data.coverPaper

/** Deceleration settles each sheet into the stack while the next sheet is already arriving. */
private val ImportPaperEasing: Easing = CubicBezierEasing(.24f, .52f, .43f, 1f)

/**
 * Paper gathering in the existing import cover; its clock never represents import progress.
 * Three sheets overlap on a 1500ms loop, giving feedback every 500ms without delaying completion.
 * Only drawing observes the clock. Queued work, e-ink, disabled motion and backgrounded screens hold
 * a static stack; the library owns removal of the cover when the actual import commits.
 */
@Composable
internal fun ImportLoadingCover(pending: PendingImport, modifier: Modifier): Unit {
    val colors: ColorScheme = MaterialTheme.colorScheme
    val lifecycle: Lifecycle.State by LocalLifecycleOwner.current.lifecycle.currentStateFlow.collectAsState()
    val moving: Boolean = !pending.queued && LocalAppMotionEnabled.current && !LocalAppEinkMode.current &&
        lifecycle.isAtLeast(Lifecycle.State.RESUMED)
    val phase: State<Float> = if (moving) {
        rememberInfiniteTransition(label = "importPaperGather").animateFloat(
            initialValue = 0f,
            targetValue = 1f,
            animationSpec = infiniteRepeatable(tween(1500, easing = LinearEasing), RepeatMode.Restart),
            label = "importPaperPhase",
        )
    } else remember { mutableFloatStateOf(.76f) }
    val fraction: Float? = pending.progress?.fraction?.coerceIn(0f, 1f)
    val (paper, _) = coverPaper(pending.title)
    Canvas(modifier.testTag("pending_import_progress").semantics {
        contentDescription = if (pending.queued) "等待导入" else "正在导入图书"
        progressBarRangeInfo = fraction?.let { value: Float -> ProgressBarRangeInfo(value, 0f..1f) }
            ?: ProgressBarRangeInfo.Indeterminate
    }) {
        // 与成书封面同一张纸：翻纸只发生在这张纸上，不再另画插画。
        drawRect(Color(paper))
        val factor: Float = minOf(size.width * .92f / 220f, size.height * .94f / 270f)
        withTransform({
            translate((size.width - 220f * factor) / 2f, (size.height - 270f * factor) / 2f)
            scale(factor, factor, pivot = Offset.Zero)
        }) {
            drawImportBinding(colors)
            withTransform({ translate(69f, 108f) }) { drawImportSheet(colors, 1f) }
            val sheets: List<Float> = listOf(phase.value % 1f, (phase.value + 1f / 3f) % 1f,
                (phase.value + 2f / 3f) % 1f).sortedDescending()
            for (position: Float in sheets) {
                val travel: Float = ImportPaperEasing.transform((position / .88f).coerceIn(0f, 1f))
                val opacity: Float = minOf(position / .08f, (1f - position) / .12f, 1f).coerceAtLeast(0f)
                withTransform({
                    translate(95f - 26f * travel, 37f + 71f * travel)
                    rotate(8f * (1f - travel), pivot = Offset(41f, 113f))
                }) { drawImportSheet(colors, opacity) }
            }
            // The binding masks the last part of a sheet so the next loop does not visibly reset it.
            val binding: Path = Path().apply {
                moveTo(43f, 84f); lineTo(43f, 247f); lineTo(174f, 247f)
                lineTo(174f, 234f); lineTo(56f, 234f); lineTo(56f, 84f); close()
            }
            drawPath(binding, colors.primaryContainer)
            drawPath(binding, colors.outlineVariant, style = Stroke(1f))
            drawRect(colors.primary.copy(alpha = .13f), Offset(43f, 84f), Size(13f, 150f))
        }
    }
}

/** The fixed book remains visible between sheets, avoiding a blank beat at the loop boundary. */
private fun DrawScope.drawImportBinding(colors: ColorScheme): Unit {
    drawRoundRect(colors.primaryContainer, Offset(43f, 84f), Size(131f, 163f), CornerRadius(3f, 3f))
    drawRoundRect(colors.outlineVariant, Offset(43f, 84f), Size(131f, 163f), CornerRadius(3f, 3f), style = Stroke(1f))
    drawRect(colors.surface, Offset(52f, 87f), Size(115f, 151f))
    drawRect(colors.outlineVariant, Offset(52f, 87f), Size(115f, 151f), style = Stroke(1f))
}

/** Every moving sheet uses the same print as the resting sheet, so settling does not swap its style. */
private fun DrawScope.drawImportSheet(colors: ColorScheme, opacity: Float): Unit {
    drawRoundRect(colors.surface.copy(alpha = opacity), Offset.Zero, Size(82f, 113f), CornerRadius(1.5f, 1.5f))
    drawRoundRect(colors.outlineVariant.copy(alpha = opacity), Offset.Zero, Size(82f, 113f),
        CornerRadius(1.5f, 1.5f), style = Stroke(1f))
    val ink: Color = colors.onSurfaceVariant.copy(alpha = .38f * opacity)
    drawLine(ink, Offset(17f, 27f), Offset(42f, 27f), 1.4f)
    drawLine(ink, Offset(17f, 43f), Offset(66f, 43f), 1.4f)
    drawLine(ink, Offset(17f, 53f), Offset(63f, 53f), 1.4f)
    drawLine(ink, Offset(17f, 63f), Offset(51f, 63f), 1.4f)
    drawLine(ink, Offset(17f, 80f), Offset(65f, 80f), 1.4f)
    drawLine(ink, Offset(17f, 90f), Offset(56f, 90f), 1.4f)
}
