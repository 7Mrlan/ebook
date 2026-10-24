package com.eyue.reader.ui

import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.eyue.reader.data.LOCAL_NETWORK_PERMISSION
import com.eyue.reader.data.LocalNetworkAccess
import com.eyue.reader.data.LocalNetworkPermissionException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/** The composition owns pending actions; a late system result must not restart a disposed reader. */
internal class LocalNetworkPermissionGate(
    private val needsPermission: suspend (String) -> Boolean,
    private val permissionGranted: () -> Boolean,
    private val foreground: () -> Boolean,
    private val launchPermission: () -> Unit
) {
    private val requests = Mutex()
    private var pending: CompletableDeferred<Boolean>? = null
    private var closed = false
    private var denied = false

    suspend fun ensureAccess(endpoint: String) {
        checkOpen()
        if (!needsPermission(endpoint)) { checkOpen(); return }
        requests.withLock {
            checkOpen()
            if (permissionGranted()) return@withLock
            // AI prefetch shares this result. A refusal must not open a new dialog for each chunk.
            if (denied || !foreground()) throw LocalNetworkPermissionException()
            val result = CompletableDeferred<Boolean>()
            pending = result
            try {
                launchPermission()
                val granted = result.await()
                currentCoroutineContext().ensureActive()
                checkOpen()
                if (!granted || !permissionGranted()) {
                    denied = true
                    throw LocalNetworkPermissionException()
                }
            } finally { if (pending === result) pending = null }
        }
    }

    fun onResult(granted: Boolean) { pending?.complete(granted) }

    fun close() {
        closed = true
        pending?.cancel(CancellationException("网络操作页面已关闭"))
        pending = null
    }

    private fun checkOpen() {
        if (closed) throw CancellationException("网络操作页面已关闭")
    }
}

@Composable
internal fun rememberLocalNetworkPermissionGate(): LocalNetworkPermissionGate {
    val context = LocalContext.current
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val access = remember(context) { LocalNetworkAccess(context) }
    var gate: LocalNetworkPermissionGate? = null
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { gate?.onResult(it) }
    val remembered = remember(context, lifecycle, launcher) {
        LocalNetworkPermissionGate(access::needsPermission,
            { ContextCompat.checkSelfPermission(context, LOCAL_NETWORK_PERMISSION) == PackageManager.PERMISSION_GRANTED },
            { lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED) },
            { launcher.launch(LOCAL_NETWORK_PERMISSION) })
    }
    gate = remembered
    DisposableEffect(remembered) { onDispose { remembered.close() } }
    return remembered
}
