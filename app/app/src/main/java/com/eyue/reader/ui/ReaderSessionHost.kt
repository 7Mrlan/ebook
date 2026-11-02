package com.eyue.reader.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.zIndex
import com.eyue.reader.engine.ReaderSession
import com.eyue.reader.engine.ReaderStyle
import com.eyue.reader.engine.ReaderRenderState
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeout

/** At most one visible and one candidate rendition. A failed replacement never unmounts the live page. */
@Composable
internal fun ReaderSessionHost(identity: String, style: ReaderStyle,
    open: suspend (ReaderStyle) -> ReaderSession, onFailure: (Exception) -> Unit = {},
    placeholder: @Composable () -> Unit = { CircularProgressIndicator() },
    content: @Composable (ReaderSession) -> Unit) {
    val latestOpen by rememberUpdatedState(open)
    val latestFailure by rememberUpdatedState(onFailure)
    var visible by remember { mutableStateOf<ReaderSession?>(null) }
    var candidate by remember { mutableStateOf<ReaderSession?>(null) }
    var error by remember(identity) { mutableStateOf<String?>(null) }
    val owned = remember { mutableSetOf<ReaderSession>() }
    DisposableEffect(Unit) { onDispose { owned.toList().forEach { it.close() }; owned.clear() } }
    LaunchedEffect(identity) {
        var acquired: ReaderSession? = null
        var retired: ReaderSession? = null
        try {
            val next = latestOpen(style)
            acquired = next; owned += next
            val old = visible
            if (old != null) {
                candidate = next
                // Candidate Content is mounted at its real size below, but is not interactive.
                next.rendering?.let { states ->
                    val ready = withTimeout(30_000) { states.first {
                        it.phase == ReaderRenderState.Phase.READY || it.phase == ReaderRenderState.Phase.FAILED || it.phase == ReaderRenderState.Phase.CLOSED
                    } }
                    check(ready.phase == ReaderRenderState.Phase.READY) { ready.message ?: "新版本排版失败，当前页面保留" }
                }
                withFrameNanos { }
                withFrameNanos { }
            }
            visible = next; candidate = null
            retired = old
            if (old != null) {
                withFrameNanos { }
                old.close(); owned -= old
            }
        } catch (timeout: TimeoutCancellationException) {
            error = "新版本准备超时，当前页面已保留"
            latestFailure(IllegalStateException(error, timeout))
        } catch (cancelled: CancellationException) { throw cancelled }
        catch (failure: Exception) { error = failure.message ?: "阅读引擎无法打开文档，当前页面已保留"; latestFailure(failure) }
        finally {
            retired?.takeIf { it !== visible }?.let { it.close(); owned -= it }
            if (candidate === acquired) candidate = null
            if (acquired != null && acquired !== visible) { acquired.close(); owned -= acquired }
        }
    }
    LaunchedEffect(visible, candidate, style) { visible?.applyStyle(style); candidate?.applyStyle(style) }
    Box(Modifier.fillMaxSize()) {
        val current = visible
        if (current != null) key(current) { content(current) }
        else if (error != null) Text(error!!) else placeholder()
        candidate?.takeIf { it !== current }?.let { staged ->
            key(staged) { staged.Content(Modifier.fillMaxSize().zIndex(-1f).alpha(0f)) }
        }
    }
}
