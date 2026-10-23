package com.eyue.reader.ui

import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import com.eyue.reader.engine.ReaderSession
import com.eyue.reader.engine.ReaderStyle
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.awaitCancellation

/** The content identity alone owns opening/closing. Recomposition can only update its controller. */
@Composable
internal fun ReaderSessionHost(identity: String, style: ReaderStyle,
    open: suspend (ReaderStyle) -> ReaderSession, onFailure: (Exception) -> Unit = {},
    placeholder: @Composable () -> Unit = { CircularProgressIndicator() },
    content: @Composable (ReaderSession) -> Unit) {
    val latestOpen by rememberUpdatedState(open)
    val latestFailure by rememberUpdatedState(onFailure)
    var session by remember(identity) { mutableStateOf<ReaderSession?>(null) }
    var error by remember(identity) { mutableStateOf<String?>(null) }
    LaunchedEffect(identity) {
        var acquired: ReaderSession? = null
        try {
            acquired = latestOpen(style)
            session = acquired
            awaitCancellation()
        } catch (cancelled: CancellationException) { throw cancelled }
        catch (failure: Exception) { error = failure.message ?: "阅读引擎无法打开文档，原文件和阅读数据已保留"; latestFailure(failure) }
        finally {
            session = null
            acquired?.close()
        }
    }
    LaunchedEffect(session, style) { session?.applyStyle(style) }
    val current = session
    if (current != null) content(current) else if (error != null) Text(error!!) else placeholder()
}
