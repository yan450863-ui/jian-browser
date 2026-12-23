package com.cookiejarapps.android.smartcookieweb.utils

import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test

class PreviewResourceOwnershipTest {
    @Test fun distinctTransformsReleasedAndSourceRetained() {
        val source = Any()
        val crop = Any()
        val scaled = Any()
        val freed = mutableListOf<Any>()
        assertSame(scaled, withDerivedPreview(source, { crop }, { scaled }, { freed.add(it) }, { it }))
        assertEquals(listOf(scaled, crop), freed)
    }

    @Test fun aliasingDoesNotReleaseSourceOrDoubleFree() {
        val source = Any()
        val crop = Any()
        val freed = mutableListOf<Any>()
        withDerivedPreview(source, { it }, { it }, { freed.add(it) }) { Unit }
        assertTrue(freed.isEmpty())
        withDerivedPreview(source, { crop }, { it }, { freed.add(it) }) { Unit }
        assertEquals(listOf(crop), freed)
        withDerivedPreview(source, { crop }, { source }, { freed.add(it) }) { Unit }
        assertEquals(listOf(crop, crop), freed)
    }

    @Test fun exceptionsReleaseDerivedResources() {
        val source = Any()
        val crop = Any()
        val scaled = Any()
        val freed = mutableListOf<Any>()
        runCatching { withDerivedPreview(source, { crop }, { error("resize") }, { freed.add(it) }) { Unit } }
        assertEquals(listOf(crop), freed)
        freed.clear()
        runCatching { withDerivedPreview(source, { crop }, { scaled }, { freed.add(it) }) { error("consume") } }
        assertEquals(listOf(scaled, crop), freed)
    }

    @Test fun lateCallbackAfterCancellationReleasesImage() = runBlocking {
        lateinit var callback: (Any?) -> Unit
        val resource = Any()
        val freed = mutableListOf<Any>()
        val job = launch(start = CoroutineStart.UNDISPATCHED) {
            awaitOwnedPreview<Any>({ callback = it }, { freed.add(it) })
            fail("Cancelled consumer resumed")
        }
        job.cancelAndJoin()
        callback(resource)
        assertEquals(listOf(resource), freed)
    }

    @Test fun promptCancellationReleasesQueuedResult() = runBlocking {
        lateinit var callback: (Any?) -> Unit
        val resource = Any()
        val freed = mutableListOf<Any>()
        val job = launch(start = CoroutineStart.UNDISPATCHED) {
            awaitOwnedPreview<Any>({ callback = it }, { freed.add(it) })
            fail("Cancelled consumer resumed")
        }
        callback(resource)
        job.cancelAndJoin()
        assertEquals(listOf(resource), freed)
    }

    @Test fun successfulDeliveryTransfersOwnership() = runBlocking {
        val resource = Any()
        val freed = mutableListOf<Any>()
        val received = awaitOwnedPreview<Any>({ it(resource) }, { freed.add(it) })
        assertSame(resource, received)
        assertTrue(freed.isEmpty())
    }
}
