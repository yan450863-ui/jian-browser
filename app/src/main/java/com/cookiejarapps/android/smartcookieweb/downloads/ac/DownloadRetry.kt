// SPDX-License-Identifier: Apache-2.0
package com.cookiejarapps.android.smartcookieweb.downloads.ac

import com.cookiejarapps.android.smartcookieweb.downloads.DownloadHttpException
import com.cookiejarapps.android.smartcookieweb.downloads.DownloadIncompleteException
import java.io.EOFException
import java.net.SocketException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import java.util.concurrent.ConcurrentHashMap

/** Only transient GET failures. Never replay a private transfer or discard a partial file automatically. */
internal object DownloadRetry {
    private val waiting = ConcurrentHashMap<String, Int>()

    fun waiting(id: String) = waiting[id]
    fun mark(id: String, attempt: Int) { waiting[id] = attempt }
    fun clear(id: String) { waiting.remove(id) }

    fun delayMs(error: Exception, attempt: Int, privateMode: Boolean, bytes: Long, resumable: Boolean): Long? {
        if (privateMode || attempt !in 1..2 || (bytes > 0 && !resumable)) return null
        val temporary = when (error) {
            is DownloadHttpException -> error.status in setOf(408, 500, 502, 503, 504)
            is SocketTimeoutException, is SocketException, is UnknownHostException -> true
            is DownloadIncompleteException, is EOFException -> bytes > 0 && resumable
            else -> false
        }
        if (!temporary) return null
        return if (attempt == 1) 1200L else 3000L
    }
}
