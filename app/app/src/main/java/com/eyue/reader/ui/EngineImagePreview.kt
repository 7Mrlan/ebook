package com.eyue.reader.ui

import android.graphics.BitmapFactory
import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.rememberTransformableState
import androidx.compose.foundation.gestures.transformable
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.eyue.reader.engine.ReaderInteraction
import com.eyue.reader.engine.ReaderSession
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

@Composable
internal fun EngineImagePreview(session: ReaderSession, image: ReaderInteraction.Image, onClose: () -> Unit) {
    var bitmap by remember(image) { mutableStateOf<android.graphics.Bitmap?>(null) }
    var error by remember(image) { mutableStateOf<String?>(null) }
    var zoom by remember(image) { mutableFloatStateOf(1f) }
    var pan by remember(image) { mutableStateOf(Offset.Zero) }
    LaunchedEffect(image) {
        try { bitmap = withContext(Dispatchers.IO) {
            val bytes = session.resource(image.resource) ?: error("原书图片资源不可用，原文件已保留")
            val size = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size, size)
            var sample = 1
            while (size.outWidth.toLong() * size.outHeight / sample / sample > 4_000_000) sample *= 2
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size, BitmapFactory.Options().apply { inSampleSize = sample })
                ?: error("此图片格式暂不能放大预览，原书中的图片仍保留")
        } } catch (cancelled: kotlinx.coroutines.CancellationException) { throw cancelled }
        catch (failure: Exception) { error = failure.message }
    }
    // A Dialog is its own window with no built-in entrance, so the preview opens the way the tap
    // asks for: the picture scales up from the middle of the screen ([MotionTokens.MediaEnterScale])
    // while the dark surround fades in. Only this overlay animates — 底层正文既不缩放也不模糊，
    // 整窗缩放是性能规范明确禁止的。减弱动效 / 墨水屏下全部退化为 snap。
    val motion = LocalAppMotionEnabled.current && !LocalAppEinkMode.current
    val enter = remember(image) { Animatable(if (motion) 0f else 1f) }
    val fade = remember(image) { Animatable(if (motion) 0f else 1f) }
    // 位图是 IO 协程 decode 出来的，Dialog 的首帧还没有它：缩放必须等位图就绪才开始，否则
    // 0.78 → 1 的放大在图片出现之前就播完了，读者看到的只是一张 scale=1 的硬切。
    val pictureReady = bitmap != null
    LaunchedEffect(image, pictureReady) { if (motion && pictureReady) enter.animateTo(1f, MotionTokens.overlayIn) }
    // 暗底不跟着等：它属于窗口本身，跟着首帧用 overlayFade 淡入，位图到了再放大落位。
    LaunchedEffect(image) { if (motion) fade.animateTo(1f, MotionTokens.overlayFade) }
    // Every close path (drag-to-dismiss, back, the close button) fades out on overlayOut first, so
    // the wind-up is not a hard cut; the caller's onClose then removes the Dialog.
    var closing by remember(image) { mutableStateOf(false) }
    val close: () -> Unit = { if (motion) closing = true else onClose() }
    LaunchedEffect(closing) {
        if (closing) { fade.animateTo(0f, MotionTokens.overlayOut); onClose() }
    }
    Dialog(onDismissRequest = close, properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) {
        Box(Modifier.fillMaxSize().background(Color(0xFF101010)).graphicsLayer { alpha = fade.value }) {
            bitmap?.let { value ->
                val transform = rememberTransformableState { scale, offset, _ -> zoom = (zoom * scale).coerceIn(1f, 6f); pan = if (zoom == 1f) Offset.Zero else pan + offset }
                Image(value.asImageBitmap(), image.description, Modifier.fillMaxSize().transformable(transform)
                    .pointerInput(image) { detectTapGestures(onDoubleTap = { zoom = if (zoom > 1f) 1f else 2.5f; pan = Offset.Zero }) }
                    .graphicsLayer {
                        val intro = MotionTokens.MediaEnterScale + (1f - MotionTokens.MediaEnterScale) * enter.value
                        transformOrigin = TransformOrigin.Center
                        scaleX = zoom * intro; scaleY = zoom * intro
                        translationX = pan.x; translationY = pan.y
                    }, contentScale = ContentScale.Fit)
            }
            if (bitmap == null && error == null) CircularProgressIndicator(Modifier.align(Alignment.Center))
            error?.let { Text(it, Modifier.align(Alignment.Center).padding(24.dp), color = Color.White) }
            IconButton(onClick = close, modifier = Modifier.align(Alignment.TopEnd).statusBarsPadding().padding(12.dp)
                .semantics { contentDescription = "关闭图片预览" }) {
                KubaiGlyphIcon(KubaiIcon.CLOSE, Color.White, Modifier.size(24.dp))
            }
        }
    }
}
