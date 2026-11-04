package com.eyue.reader.engine

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import kotlinx.coroutines.flow.buffer
import kotlinx.coroutines.flow.channelFlow
import kotlinx.coroutines.flow.collect
import java.util.concurrent.atomic.AtomicBoolean

/** A UI owns a lease, while the recent-reader slot may own the underlying live rendition. */
internal class ReaderSessionLease(
    private val session: ReaderSession,
    private val release: () -> Unit,
) : ReaderSession by session {
    private val released = AtomicBoolean(false)
    private val calls = SupervisorJob()

    private suspend fun <T> access(action: suspend () -> T): T = withContext(Dispatchers.Main.immediate) {
        check(!released.get()) { "阅读会话已关闭" }
        coroutineScope {
            // Cancel callers belonging to the old UI before transferring the rendition. Keeping
            // the caller's job preserves its cancellation too; replacing it with calls would not.
            val subscription = calls.invokeOnCompletion { cancel() }
            try { action() } finally { subscription.dispose() }
        }
    }

    @Composable override fun Content(modifier: Modifier) {
        if (!released.get()) session.Content(modifier)
    }
    override suspend fun navigate(anchor: ReaderAnchor) = access { session.navigate(anchor) }
    override suspend fun seek(progression: Double) = access { session.seek(progression) }
    override suspend fun next() = access { session.next() }
    override suspend fun previous() = access { session.previous() }
    override suspend fun previewTextEdit(edit: ReaderTextPreview) = access { session.previewTextEdit(edit) }
    override suspend fun rollbackTextPreview() = access { session.rollbackTextPreview() }
    override suspend fun sourceAnchor(anchor: ReaderAnchor) = access { session.sourceAnchor(anchor) }
    override suspend fun captureEditPosition() = access { session.captureEditPosition() }
    override suspend fun isIdle() = access { session.isIdle() }
    override suspend fun selection() = access { session.selection() }
    override suspend fun resource(resource: String) = access { session.resource(resource) }
    override suspend fun search(query: String, limit: Int) = access { session.search(query, limit) }
    override suspend fun search(request: ReaderSearchRequest) = access { session.search(request) }
    override fun searchBatches(request: ReaderSearchRequest) = channelFlow {
        // The lease guard must live for collection, not just creation of the cold flow. A channel
        // preserves this guard across dispatcher changes while caller/release cancellation wins.
        access { session.searchBatches(request).collect { send(it) } }
    }.buffer(0)
    override suspend fun text(entry: Int) = access { session.text(entry) }
    private fun update(action: () -> Unit) {
        val guarded = { if (!released.get()) action() }
        if (android.os.Looper.myLooper() == android.os.Looper.getMainLooper()) guarded()
        else android.os.Handler(android.os.Looper.getMainLooper()).post { guarded() }
    }
    override fun configureSelectionActions(editable: Boolean, role: Boolean) = update { session.configureSelectionActions(editable, role) }
    override fun applyStyle(style: ReaderStyle) = update { session.applyStyle(style) }
    override fun decorate(decorations: List<ReaderDecoration>) = update { session.decorate(decorations) }
    override fun close() {
        if (!released.compareAndSet(false, true)) return
        calls.cancel()
        release()
    }
}
