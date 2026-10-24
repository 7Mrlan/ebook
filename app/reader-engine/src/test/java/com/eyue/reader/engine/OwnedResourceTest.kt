package com.eyue.reader.engine

import kotlinx.coroutines.*
import org.junit.Assert.assertEquals
import org.junit.Test
import java.util.concurrent.atomic.AtomicInteger

class OwnedResourceTest {
    @Test fun cancellationBeforeResourceDeliveryClosesTheUndeliveredResourceExactlyOnce() = runBlocking {
        val closed = AtomicInteger()
        lateinit var request: Job
        request = launch(start = CoroutineStart.LAZY) {
            acquireOwnedResource(Dispatchers.Default) {
                val resource = AutoCloseable { closed.incrementAndGet() }
                request.cancel()
                resource
            }
            error("Cancelled acquisition must never reach the caller")
        }
        request.start()
        request.join()
        assertEquals(1, closed.get())
    }
    @Test fun successfulDeliveryTransfersCloseOwnershipToTheCaller() = runBlocking {
        val closed = AtomicInteger()
        val resource = acquireOwnedResource(Dispatchers.Default) { AutoCloseable { closed.incrementAndGet() } }
        assertEquals(0, closed.get())
        resource.close()
        assertEquals(1, closed.get())
    }
}
