// SPDX-License-Identifier: Apache-2.0
package com.cookiejarapps.android.smartcookieweb.downloads.ac

import com.cookiejarapps.android.smartcookieweb.downloads.DownloadHttpException
import com.cookiejarapps.android.smartcookieweb.downloads.DownloadIncompleteException
import com.cookiejarapps.android.smartcookieweb.downloads.DownloadStorageException
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.io.IOException
import java.net.SocketTimeoutException

class DownloadRetryTest {
    @Test fun limitsDelayAndAttempts() {
        val timeout = SocketTimeoutException()
        assertEquals(1200L, DownloadRetry.delayMs(timeout, 1, false, 0L, false))
        assertEquals(3000L, DownloadRetry.delayMs(DownloadHttpException(503), 2, false, 0L, false))
        assertNull(DownloadRetry.delayMs(timeout, 3, false, 0L, false))
    }

    @Test fun noReplayOfPrivateOrNonResumableData() {
        assertNull(DownloadRetry.delayMs(SocketTimeoutException(), 1, true, 0L, false))
        assertNull(DownloadRetry.delayMs(SocketTimeoutException(), 1, false, 50L, false))
        assertNull(DownloadRetry.delayMs(DownloadIncompleteException(), 1, false, 0L, false))
        assertEquals(1200L, DownloadRetry.delayMs(DownloadIncompleteException(), 1, false, 50L, true))
    }

    @Test fun prematureEofRetriesOnlyFromAVerifiedPublicCheckpoint() {
        val error = java.io.EOFException()
        assertEquals(1200L, DownloadRetry.delayMs(error, 1, false, 32L, true))
        assertNull(DownloadRetry.delayMs(error, 1, false, 32L, false))
        assertNull(DownloadRetry.delayMs(error, 1, true, 32L, true))
        assertNull(DownloadRetry.delayMs(error, 1, false, 0L, true))
    }

    @Test fun avoidPermanentOrStorageErrors() {
        for (status in listOf(401, 403, 404, 410, 416, 429)) {
            assertNull(DownloadRetry.delayMs(DownloadHttpException(status), 1, false, 0L, false))
        }
        assertNull(DownloadRetry.delayMs(DownloadStorageException(IOException()), 1, false, 0L, false))
    }
}
