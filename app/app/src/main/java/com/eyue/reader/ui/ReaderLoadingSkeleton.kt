package com.eyue.reader.ui

import android.graphics.Bitmap
import android.graphics.Canvas as AndroidCanvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Shader
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * The approved wind-blown paper waiting state, using the reader's own paper and ink.
 * Only drawing reads the animation clock, so opening a book does not recompose its host each frame.
 * This composition owns its texture: theme/density changes replace it and leaving the loading layer
 * releases it without a global bitmap cache. E-ink, disabled motion and backgrounded readers hold one
 * bent page without running an infinite transition.
 */
@Composable
internal fun ReaderLoadingSkeleton(
    background: Color,
    foreground: Color,
    marginLeft: Float,
    marginRight: Float,
    marginTop: Float,
    marginBottom: Float,
    motion: Boolean,
) {
    val lifecycle: Lifecycle.State by LocalLifecycleOwner.current.lifecycle.currentStateFlow.collectAsState()
    val density: Float = LocalDensity.current.density
    val texture: Bitmap = remember(background, foreground, density) {
        createLoadingBookTexture(background.toArgb(), foreground.toArgb(), maxOf(2f, density))
    }
    val phase: State<Float> = if (motion && lifecycle.isAtLeast(Lifecycle.State.RESUMED)) {
        rememberInfiniteTransition(label = "loadingBook").animateFloat(
            initialValue = 0f,
            targetValue = 1f,
            animationSpec = infiniteRepeatable(tween(1350, easing = LinearEasing), RepeatMode.Restart),
            label = "loadingBookPage",
        )
    } else remember { mutableFloatStateOf(.28f) }
    val paint: Paint = remember { Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG) }
    Canvas(Modifier.fillMaxSize().background(background).testTag("reader_loading_skeleton")
        .semantics {
            contentDescription = "正在打开书籍"
            progressBarRangeInfo = ProgressBarRangeInfo.Indeterminate
        }
        .padding(start = marginLeft.coerceIn(0f, 160f).dp, end = marginRight.coerceIn(0f, 160f).dp,
            top = marginTop.coerceIn(0f, 160f).dp, bottom = marginBottom.coerceIn(0f, 160f).dp)) {
        val scale: Float = minOf(density, size.width / 340f, size.height / 280f)
        if (scale > 0f) {
            val canvas: AndroidCanvas = drawContext.canvas.nativeCanvas
            val saved: Int = canvas.save()
            canvas.translate((size.width - 340f * scale) / 2f, (size.height - 280f * scale) / 2f)
            canvas.scale(scale, scale)
            drawLoadingBook(canvas, texture, background.toArgb(), foreground.toArgb(), phase.value, paint)
            canvas.restoreToCount(saved)
        }
    }
}

/**
 * The right base, mirrored left base and turning mesh share one print. Keeping its UV orientation
 * through the turn prevents the landing page from suddenly changing style or mirror direction.
 */
private fun createLoadingBookTexture(paper: Int, ink: Int, density: Float): Bitmap {
    require(density > 0f && density.isFinite()) { "Loading page density must be positive and finite: $density" }
    val bitmap: Bitmap = Bitmap.createBitmap((132f * density).roundToInt(), (190f * density).roundToInt(), Bitmap.Config.ARGB_8888)
    val canvas: AndroidCanvas = AndroidCanvas(bitmap)
    canvas.scale(density, density)
    canvas.drawColor(paper)
    val paint: Paint = Paint(Paint.ANTI_ALIAS_FLAG)
    paint.color = android.graphics.Color.argb(14, 199, 190, 157)
    canvas.drawRect(0f, 0f, 132f, 190f, paint)
    // Fixed fibers avoid a new random texture flickering underneath the moving print.
    repeat(460) { index: Int ->
        val x: Float = ((index * 73 + 19) % 1300) / 10f + 1f
        val y: Float = ((index * 137 + 41) % 1880) / 10f + 1f
        paint.color = loadingInk(ink, .012f + (index % 5) * .004f)
        canvas.drawRect(x, y, x + .35f, y + (x % 3f) * .55f + .4f, paint)
    }
    paint.color = loadingInk(ink, .19f)
    paint.style = Paint.Style.STROKE
    paint.strokeWidth = .65f
    canvas.drawRect(.35f, .35f, 131.65f, 189.65f, paint)
    paint.style = Paint.Style.FILL
    paint.color = loadingInk(ink, .30f)
    canvas.drawRect(27f, 34f, 57f, 38f, paint)
    paint.color = loadingInk(ink, .18f)
    canvas.drawRect(27f, 60f, 108f, 62f, paint)
    canvas.drawRect(27f, 71f, 105.5f, 73f, paint)
    canvas.drawRect(27f, 82f, 87.75f, 84f, paint)
    canvas.drawRect(37f, 102f, 108f, 104f, paint)
    canvas.drawRect(27f, 113f, 108f, 115f, paint)
    canvas.drawRect(27f, 124f, 81.27f, 126f, paint)
    canvas.drawRect(27f, 135f, 108f, 137f, paint)
    canvas.drawRect(27f, 146f, 108f, 148f, paint)
    canvas.drawRect(62f, 176f, 70f, 177f, paint)
    return bitmap
}

/**
 * Integrates a flexible surface instead of rotating a rigid rectangle: the spine stays fixed while
 * the free edge bends and its corners lag. At phase 0/1 it lies on the matching base. Coordinates use
 * the approved 340 by 280 design space and row-major 22 by 10 bitmap-mesh cells.
 */
private fun loadingBookMesh(phase: Float): FloatArray {
    require(phase.isFinite() && phase in 0f..1f) { "Loading page phase must be in 0..1: $phase" }
    val progress: Double = phase - .36 * sin(2.0 * PI * phase) / (2.0 * PI)
    val lift: Double = sin(PI * phase).let { it * it }
    val vertices: FloatArray = FloatArray(23 * 11 * 2)
    for (row: Int in 0..10) {
        val v: Double = row / 10.0
        val twist: Double = .16 * lift * sin(2.0 * PI * phase) * (v - .5)
        for (column: Int in 0..22) {
            val u: Double = column / 22.0
            val distance: Double = 132.0 * u / 16.0
            var x: Double = 0.0
            var z: Double = 0.0
            // Both coordinates come from one integration without allocating a per-vertex array.
            for (step: Int in 0..15) {
                val along: Double = u * (step + .5) / 16.0
                val angle: Double = PI * progress + .88 * lift * sin(PI * along) + twist * along
                x += cos(angle) * distance
                z += sin(angle) * distance
            }
            val perspective: Double = 650.0 / (650.0 - z)
            val y: Double = (v - .5) * 190.0 + 7.0 * lift * u * u * sin(phase * PI * 1.3 + v * PI * 2.0)
            val index: Int = (row * 23 + column) * 2
            vertices[index] = (170.0 + x * perspective).toFloat()
            vertices[index + 1] = (140.0 + y * perspective).toFloat()
        }
    }
    return vertices
}

/** Native bitmap-mesh drawing preserves the approved UV/mirror contract without adding a WebView. */
private fun drawLoadingBook(canvas: AndroidCanvas, texture: Bitmap, paper: Int, ink: Int, phase: Float, bitmapPaint: Paint): Unit {
    val paint: Paint = Paint(Paint.ANTI_ALIAS_FLAG)
    paint.color = paper
    paint.setShadowLayer(12f, 0f, 6f, loadingInk(ink, .07f))
    canvas.drawRect(38f, 45f, 302f, 235f, paint)
    paint.clearShadowLayer()
    for (offset: Int in 8 downTo 4 step 4) {
        paint.style = Paint.Style.FILL
        paint.color = paper
        canvas.drawRect(170f + offset, 45f + offset, 302f + offset, 235f + offset, paint)
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = .65f
        paint.color = loadingInk(ink, .19f)
        canvas.drawRect(170f + offset, 45f + offset, 302f + offset, 235f + offset, paint)
    }
    val saved: Int = canvas.save()
    canvas.translate(170f, 45f)
    canvas.scale(-1f, 1f)
    canvas.drawBitmap(texture, null, RectF(0f, 0f, 132f, 190f), bitmapPaint)
    canvas.restoreToCount(saved)
    canvas.drawBitmap(texture, null, RectF(170f, 45f, 302f, 235f), bitmapPaint)
    val envelope: Float = sin(PI * phase).toFloat().let { it * it }
    paint.style = Paint.Style.FILL
    paint.shader = LinearGradient(38f, 0f, 170f, 0f, intArrayOf(loadingInk(ink, 0f), loadingInk(ink, .055f * envelope)), null, Shader.TileMode.CLAMP)
    canvas.drawRect(38f, 45f, 170f, 235f, paint)
    paint.shader = null
    val mesh: FloatArray = loadingBookMesh(phase)
    canvas.drawBitmapMesh(texture, 22, 10, mesh, 0, null, 0, bitmapPaint)
    val outline: Path = loadingBookOutline(mesh)
    val bounds: RectF = RectF()
    outline.computeBounds(bounds, true)
    if (bounds.width() > .1f) {
        val clipped: Int = canvas.save()
        canvas.clipPath(outline)
        val strength: Float = .11f * envelope
        paint.shader = LinearGradient(bounds.left, 0f, bounds.right, 0f,
            intArrayOf(loadingInk(ink, 0f), loadingInk(ink, strength * .12f), loadingInk(ink, strength), loadingInk(ink, 0f)),
            floatArrayOf(0f, .32f, .68f, 1f), Shader.TileMode.CLAMP)
        canvas.drawRect(bounds, paint)
        canvas.restoreToCount(clipped)
    }
}

/** The mesh also defines the light boundary, so shading cannot spill outside the bent paper. */
private fun loadingBookOutline(mesh: FloatArray): Path = Path().apply {
    moveTo(mesh[0], mesh[1])
    for (column: Int in 1..22) lineTo(mesh[column * 2], mesh[column * 2 + 1])
    for (row: Int in 1..10) {
        val index: Int = (row * 23 + 22) * 2
        lineTo(mesh[index], mesh[index + 1])
    }
    for (column: Int in 21 downTo 0) {
        val index: Int = (10 * 23 + column) * 2
        lineTo(mesh[index], mesh[index + 1])
    }
    for (row: Int in 9 downTo 1) {
        val index: Int = row * 23 * 2
        lineTo(mesh[index], mesh[index + 1])
    }
    close()
}

/** Decorative ink follows the active reader palette instead of imposing a second loading theme. */
private fun loadingInk(ink: Int, alpha: Float): Int = android.graphics.Color.argb(
    (alpha * 255f).roundToInt().coerceIn(0, 255),
    android.graphics.Color.red(ink), android.graphics.Color.green(ink), android.graphics.Color.blue(ink),
)
