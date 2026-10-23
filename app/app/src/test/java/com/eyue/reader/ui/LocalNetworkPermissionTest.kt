package com.eyue.reader.ui

import com.eyue.reader.data.LocalNetworkPermissionException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.async
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test

class LocalNetworkPermissionTest {
    @Test fun concurrentNetworkActionsShareOneForegroundPermissionRequest() = runBlocking {
        var launches = 0
        var granted = false
        val gate = LocalNetworkPermissionGate({ true }, { granted }, { true }, { launches++ })
        val first = async(start = CoroutineStart.UNDISPATCHED) { gate.ensureAccess("https://nas.local") }
        val second = async(start = CoroutineStart.UNDISPATCHED) { gate.ensureAccess("https://nas.local") }
        assertEquals(1, launches)
        granted = true
        gate.onResult(true)
        first.await(); second.await()
        assertEquals(1, launches)
    }

    @Test fun denialStopsActionsAndDoesNotCreateAPrefetchPromptLoop() = runBlocking {
        var launches = 0
        var actions = 0
        val gate = LocalNetworkPermissionGate({ true }, { false }, { true }, { launches++ })
        val first = async(start = CoroutineStart.UNDISPATCHED) {
            try { gate.ensureAccess("https://nas.local"); actions++ }
            catch (_: LocalNetworkPermissionException) { }
        }
        gate.onResult(false)
        first.await()
        try { gate.ensureAccess("https://nas.local"); actions++; fail("Denied prefetch must stop") }
        catch (_: LocalNetworkPermissionException) { }
        assertEquals(0, actions)
        assertEquals(1, launches)
    }

    @Test fun leavingCompositionCancelsPendingActionEvenIfGrantArrivesLater() = runBlocking {
        var actions = 0
        val gate = LocalNetworkPermissionGate({ true }, { false }, { true }, { })
        val pending = async(start = CoroutineStart.UNDISPATCHED) { gate.ensureAccess("https://nas.local"); actions++ }
        pending.cancelAndJoin()
        gate.close()
        gate.onResult(true)
        assertTrue(pending.isCancelled)
        assertEquals(0, actions)
    }

    @Test fun backgroundTaskCannotOpenForegroundPermissionDialog() = runBlocking {
        val gate = LocalNetworkPermissionGate({ true }, { false }, { false }, { fail("Background request") })
        try { gate.ensureAccess("https://nas.local"); fail("Background permission must fail") }
        catch (_: LocalNetworkPermissionException) { }
    }

    @Test fun publicEndpointDoesNotPromptAndClosedGateCannotRestartAnAction() = runBlocking {
        val gate = LocalNetworkPermissionGate({ false }, { false }, { true }, { fail("Public endpoint prompt") })
        gate.ensureAccess("https://api.example.com")
        gate.close()
        try { gate.ensureAccess("https://api.example.com"); fail("Disposed action must stay cancelled") }
        catch (_: CancellationException) { }
    }
}
