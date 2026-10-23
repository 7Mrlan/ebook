package com.eyue.reader.data

import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import java.net.InetAddress
import java.net.UnknownHostException

class LocalNetworkAccessTest {
    private fun addresses(vararg values: String) = values.map(InetAddress::getByName)
    private fun access(sdk: Int = 37, target: Int = 37, granted: () -> Boolean = { false },
        resolver: (String) -> List<InetAddress> = { error("Unexpected DNS: $it") }) =
        LocalNetworkAccess(sdk, target, granted, resolver)

    @Test fun localLiteralAddressesAndMdnsRequirePermission() = runBlocking {
        val local = listOf("10.1.2.3", "172.16.0.1", "172.31.255.254", "192.168.1.2", "169.254.2.3",
            "100.64.1.2", "[fd12::123]", "[fe80::123]", "nas.local", "NAS.LOCAL.")
        local.forEach { host -> assertTrue(host, access(resolver = { addresses(it) }).needsPermission("https://$host/dav/")) }
    }

    @Test fun publicAddressesAndReaderVirtualOriginDoNotRequestPermission() = runBlocking {
        listOf("8.8.8.8", "172.15.255.255", "172.32.0.1", "[2001:4860:4860::8888]").forEach { host ->
            assertFalse(host, access(resolver = { addresses(it) }).needsPermission("https://$host/v1"))
        }
        listOf("https://readium/book/page", "https://localhost/v1", "http://127.0.0.1/v1", "http://[::1]/v1",
            "file:///storage/book.epub", "").forEach { assertFalse(it, access().needsPermission(it)) }
    }

    @Test fun privateDnsAnswersAreResolvedOffTheCallingThread() = runBlocking {
        val caller = Thread.currentThread()
        val access = access(resolver = { host ->
            assertEquals("books.example.com", host)
            assertNotSame(caller, Thread.currentThread())
            addresses("8.8.8.8", "192.168.2.1")
        })
        assertTrue(access.needsPermission("https://books.example.com/dav/"))
    }

    @Test fun publicOrUnavailableDnsDoesNotAskForUnrelatedPermission() = runBlocking {
        assertFalse(access(resolver = { addresses("8.8.8.8") }).needsPermission("https://api.example.com/v1"))
        assertFalse(access(resolver = { throw UnknownHostException() }).needsPermission("https://missing.example.com/v1"))
    }

    @Test fun olderSystemsLowerTargetsAndGrantedPermissionSkipDns() = runBlocking {
        assertFalse(access(sdk = 36).needsPermission("https://nas.example.com"))
        assertFalse(access(target = 36).needsPermission("https://nas.example.com"))
        assertFalse(access(granted = { true }).needsPermission("https://nas.example.com"))
    }

    @Test fun backgroundGuardRechecksRevocationAndAllowsNoSuccessWithoutPermission() {
        var granted = true
        val access = access(granted = { granted }, resolver = { addresses("192.168.1.1") })
        val guard = access.guard("https://nas.example.com/dav/")
        guard()
        granted = false
        try { guard(); fail("Revoked permission must stop the background operation") }
        catch (denied: LocalNetworkPermissionException) {
            assertTrue(denied.message!!.contains("权限"))
            assertTrue(denied is SecurityException)
        }
    }

    @Test fun permissionFailureIsNotRetriedAsAnAiNetworkOutage() = runBlocking {
        var calls = 0
        try {
            retryAiSpeechSynthesis { calls++; throw LocalNetworkPermissionException() }
            fail("Permission denial must propagate")
        } catch (_: LocalNetworkPermissionException) { assertEquals(1, calls) }
    }
}
