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
}
