package com.cookiejarapps.android.smartcookieweb.downloads

import com.cookiejarapps.android.smartcookieweb.downloads.ac.canCancelFromQueue
import mozilla.components.browser.state.state.content.DownloadState.Status
import org.junit.Assert.assertEquals
import org.junit.Test

class DownloadQueueCancelTest {
    @Test fun queueCancelIsLimitedToRunningAndPausedTransfers() {
        assertEquals(setOf(Status.DOWNLOADING, Status.PAUSED), Status.entries.filter { it.canCancelFromQueue() }.toSet())
    }

    @Test fun queueTabsSeparateCancelledFailedAndCompleted() {
        assertEquals(setOf(Status.INITIATED, Status.DOWNLOADING, Status.PAUSED), Status.entries.filter { downloadStatusTab(it) == 1 }.toSet())
        assertEquals(listOf(Status.COMPLETED), Status.entries.filter { downloadStatusTab(it) == 2 })
        assertEquals(listOf(Status.FAILED), Status.entries.filter { downloadStatusTab(it) == 3 })
        assertEquals(-1, downloadStatusTab(Status.CANCELLED))
    }

    @Test fun progressPrefersKnownBytesAndFallsBackToVerifiedParts() {
        val parts = TransferTime(4500L, 3, 4)
        assertEquals(0.5f, transferFraction(5, 10, parts))
        assertEquals(0.75f, transferFraction(5, null, parts))
        assertEquals(null, transferFraction(5, null, null))
        assertEquals(1f, transferFraction(25, 10, null))
        assertEquals(0f, transferFraction(-1, 10, null))
    }
}
