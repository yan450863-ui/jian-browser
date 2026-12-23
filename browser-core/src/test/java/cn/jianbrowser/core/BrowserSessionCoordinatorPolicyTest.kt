// SPDX-License-Identifier: Apache-2.0
package cn.jianbrowser.core

import java.io.IOException
import java.util.Collections
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference
import mozilla.components.browser.session.storage.RecoverableBrowserState
import mozilla.components.browser.state.state.BrowserState
import mozilla.components.browser.state.state.ContentState
import mozilla.components.browser.state.state.TabSessionState
import mozilla.components.browser.state.state.recover.RecoverableTab
import mozilla.components.browser.state.state.recover.TabState
import org.junit.Assert.*
import org.junit.Test
import kotlin.concurrent.thread

class BrowserSessionCoordinatorPolicyTest {
    private val normal = TabSessionState(
        id = "normal", content = ContentState("https://example.test/"), lastAccess = 1,
    )
    private val recent = normal.copy(id = "recent", lastAccess = 10)
    private val privateTab = normal.copy(
        id = "private", content = ContentState("https://private.example.test/", private = true),
    )
    private val task = normal.copy(id = "task", lastAccess = 100)

    @Test fun privacyFilteringDoesNotMutateLiveTabsAndSelectsNewestPersistableTab() {
        val state = BrowserState(tabs = listOf(normal, privateTab, task, recent), selectedTabId = task.id)
        val snapshot = state.forCoreSessionSnapshot(task.id)
        assertEquals(listOf(normal, recent), snapshot.tabs)
        assertEquals(recent.id, snapshot.selectedTabId)
        assertEquals(task.id, state.selectedTabId)
        assertEquals(4, state.tabs.size)
    }

    @Test fun multipleTransientIdsAreExcludedFromTheCapturedSnapshot() {
        val state = BrowserState(tabs = listOf(normal, task, recent, privateTab), selectedTabId = task.id)
        val snapshot = state.forCoreSessionSnapshot(setOf(task.id, recent.id))
        assertEquals(listOf(normal), snapshot.tabs)
        assertEquals(normal.id, snapshot.selectedTabId)
    }

    @Test fun privateOnlyAndTaskOnlySessionCannotBePersisted() {
        val state = BrowserState(tabs = listOf(privateTab, task), selectedTabId = privateTab.id)
        val snapshot = state.forCoreSessionSnapshot(task.id)
        assertTrue(snapshot.tabs.isEmpty())
        assertNull(snapshot.selectedTabId)
    }

    @Test fun existingNormalSelectionAvoidsCopyingUnchangedStore() {
        val state = BrowserState(tabs = listOf(normal, recent), selectedTabId = normal.id)
        assertSame(state, state.forCoreSessionSnapshot())
    }

    @Test fun oldPrivateRecoverySnapshotIsFilteredBeforeAndAfterHostTransform() {
        val publicTab = RecoverableTab(null, TabState(id = "public", url = "https://example.test/"))
        val privateRecovery = RecoverableTab(null, TabState(
            id = "private", url = "https://private.example.test/", private = true,
        ))
        val state = RecoverableBrowserState(listOf(publicTab, privateRecovery), "private")
        val filtered = state.withoutPrivateTabs()
        assertEquals(listOf(publicTab), filtered.tabs)
        assertEquals("public", filtered.selectedTabId)
        assertSame(filtered, filtered.withoutPrivateTabs())
        assertEquals(2, state.tabs.size)
    }

    @Test fun noWritesBeforeRestoreAndIOExceptionIsAReportedFailure() {
        var restored = false
        var count = 0
        val checkpoint = LatestSessionCheckpoint(
            readLatest = { restored },
            canSave = { it },
            write = {
                count++
                throw IOException("disk unavailable")
            },
        )
        assertTrue(checkpoint.saveLatest())
        assertEquals(0, count)
        restored = true
        assertFalse(checkpoint.saveLatest())
        assertEquals(1, count)
    }

    @Test fun queuedCheckpointReadsLatestStateAfterAcquiringTheLock() {
        val current = AtomicReference("original")
        val written = Collections.synchronizedList(mutableListOf<String>())
        val firstWriting = CountDownLatch(1)
        val releaseFirst = CountDownLatch(1)
        val error = AtomicReference<Throwable?>()
        val checkpoint = LatestSessionCheckpoint(
            readLatest = { current.get() },
            canSave = { true },
            write = {
                written.add(it)
                if (it == "original") {
                    firstWriting.countDown()
                    check(releaseFirst.await(5, TimeUnit.SECONDS))
                }
                true
            },
        )
        fun runSave() = thread {
            try { check(checkpoint.saveLatest()) }
            catch (t: Throwable) { error.compareAndSet(null, t) }
        }
        val first = runSave()
        var queued: Thread? = null
        try {
            assertTrue(firstWriting.await(5, TimeUnit.SECONDS))
            current.set("queued-stale")
            val waiter = runSave()
            queued = waiter
            val deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5)
            while (waiter.state != Thread.State.BLOCKED && waiter.isAlive && System.nanoTime() < deadline) {
                Thread.sleep(1)
            }
            assertEquals(Thread.State.BLOCKED, waiter.state)
            current.set("newest-after-lock")
        } finally {
            releaseFirst.countDown()
            first.join(5000)
            queued?.join(5000)
        }
        assertFalse(first.isAlive)
        assertFalse(queued?.isAlive ?: true)
        assertNull(error.get())
        assertEquals(listOf("original", "newest-after-lock"), written)
    }
}
