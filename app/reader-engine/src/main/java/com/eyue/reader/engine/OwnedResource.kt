package com.eyue.reader.engine

import kotlinx.coroutines.withContext
import kotlin.coroutines.CoroutineContext

/** Until delivery completes, the acquiring scope owns resources even if withContext discards its result. */
internal suspend fun <T : AutoCloseable> acquireOwnedResource(context: CoroutineContext, open: suspend () -> T): T {
    var acquired: T? = null
    try { return withContext(context) { open().also { acquired = it } } }
    catch (error: Throwable) {
        try { acquired?.close() } catch (closeFailure: Throwable) { error.addSuppressed(closeFailure) }
        throw error
    }
}
