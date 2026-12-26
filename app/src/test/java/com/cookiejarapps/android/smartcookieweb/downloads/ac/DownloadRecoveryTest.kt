package com.cookiejarapps.android.smartcookieweb.downloads.ac

import kotlinx.coroutines.CancellationException
import mozilla.components.browser.state.state.content.DownloadState
import mozilla.components.browser.state.state.content.DownloadState.Status
import org.junit.Assert.*
import org.junit.Test

class DownloadRecoveryTest {
    private val record = DownloadState("https://example.test/file", directoryPath = "/downloads",
        status = Status.COMPLETED, currentBytesCopied = 80L, contentLength = 80L)

    @Test fun missingPartsDoNotDropAnyRecordsOrRestartInterruptedTransfers() {
        val tasks = listOf(record, record.copy(status = Status.DOWNLOADING, id = "2"),
            record.copy(status = Status.CANCELLED, id = "3"), record.copy(id = "4"))
        val result = tasks.map { recoverTransfer(it) { throw SecurityException() } }
        assertEquals(tasks.map { it.id }, result.map { it.id })
        assertEquals(listOf(Status.COMPLETED, Status.FAILED, Status.CANCELLED, Status.COMPLETED),
            result.map { it.status })
        assertEquals(record, result.first())
    }

    @Test fun interruptedTaskUsesCheckpointAndFailedTaskStaysFailed() {
        val interrupted = record.copy(status = Status.DOWNLOADING)
        val restored = recoverTransfer(interrupted) { finished ->
            assertFalse(finished)
            24L to 90L
        }
        assertEquals(interrupted.copy(status = Status.PAUSED, currentBytesCopied = 24L, contentLength = 90L), restored)
        assertEquals(Status.FAILED, recoverTransfer(record.copy(status = Status.FAILED)) { 12L to null }.status)
    }

    @Test(expected = CancellationException::class)
    fun cancellationIsNotAStorageFailure() {
        recoverTransfer(record) { throw CancellationException() }
    }
}
