// SPDX-License-Identifier: Apache-2.0
package com.cookiejarapps.android.smartcookieweb.downloads.ac

import android.content.Context
import com.cookiejarapps.android.smartcookieweb.downloads.TransferStats
import com.cookiejarapps.android.smartcookieweb.downloads.DownloadFailures
import com.cookiejarapps.android.smartcookieweb.downloads.DownloadRenamer
import com.cookiejarapps.android.smartcookieweb.downloads.DownloadRenameJournal
import com.cookiejarapps.android.smartcookieweb.media.MediaDownloads
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import mozilla.components.browser.state.action.BrowserAction
import mozilla.components.browser.state.action.DownloadAction
import mozilla.components.browser.state.state.BrowserState
import mozilla.components.browser.state.state.content.DownloadState
import mozilla.components.browser.state.state.content.DownloadState.Status
import mozilla.components.feature.downloads.DownloadStorage
import mozilla.components.lib.state.Middleware
import mozilla.components.lib.state.Store
import mozilla.components.support.utils.DownloadFileUtils

// Scratch files are optional. A failed cleanup or checkpoint must not hide later records.
internal fun recoverTransfer(
    task: DownloadState,
    inspect: (finished: Boolean) -> Pair<Long, Long?>,
): DownloadState {
    val finished = task.status == Status.COMPLETED || task.status == Status.CANCELLED
    val details = if (!task.isHttpTransfer()) null else try {
        inspect(finished)
    } catch (e: CancellationException) {
        throw e
    } catch (_: Exception) {
        null
    }
    if (finished) return task
    return task.copy(
        status = if (details != null && task.status != Status.FAILED) Status.PAUSED else Status.FAILED,
        currentBytesCopied = details?.first ?: 0L,
        contentLength = details?.second ?: task.contentLength,
    )
}

internal class DownloadRecovery(
    private val context: Context,
    private val scope: CoroutineScope,
    private val files: DownloadFileUtils,
) : Middleware<BrowserState, BrowserAction> {
    private val storage by lazy { DownloadStorage(context) }
    private val pages by lazy { com.cookiejarapps.android.smartcookieweb.downloads.DownloadPages(context) }
    private val sources by lazy { DownloadRequestSources.create(context) }
    private val failures by lazy { DownloadFailures.get(context) }

    override fun invoke(store: Store<BrowserState, BrowserAction>, next: (BrowserAction) -> Unit, action: BrowserAction) {
        if (action is DownloadAction.RestoreDownloadsStateAction) {
            scope.launch(Dispatchers.IO) {
                try {
                    HttpDownloadPart.clearPreviousPrivateParts(context)
                } catch (_: SecurityException) {
                    // Retry on the next startup. Ordinary downloads use a separate directory.
                }
                for (stored in storage.getDownloadsList()) {
                    if (stored.private || store.state.downloads.containsKey(stored.id)) continue
                    val renamed = try {
                        DownloadRenamer.recover(context, files, stored)
                    } catch (e: CancellationException) {
                        throw e
                    } catch (_: Exception) {
                        stored
                    }
                    val old = sources.restore(renamed)
                    val restored = recoverTransfer(old) { finished ->
                        val part = HttpDownloadPart(context, old)
                        part.exclusive {
                            if (finished) {
                                part.clear()
                                0L to null
                            } else part.size() to part.checkpoint()?.total
                        }
                    }
                    if (store.state.downloads.containsKey(stored.id)) continue
                    store.dispatch(DownloadAction.UpdateDownloadAction(restored))
                }
            }
            return
        }
        if (action is DownloadAction.RemoveDownloadAction) {
            val old = store.state.downloads[action.downloadId]
            if (old != null && old.isHttpTransfer() && old.status in setOf(Status.COMPLETED, Status.CANCELLED, Status.FAILED)) {
                scope.launch(Dispatchers.IO) {
                    runCatching { HttpDownloadPart(context, old) }.getOrNull()?.let { it.exclusive { it.clear() } }
                }
            }
        }
        val removedIds = if (action is DownloadAction.RemoveAllDownloadsAction) store.state.downloads.keys.toSet() else emptySet()
        val previous = if (action is DownloadAction.UpdateDownloadAction) store.state.downloads[action.download.id] else null
        next(action)
        // Byte counters and estimated totals do not affect the retained source or failure reason.
        if (action is DownloadAction.UpdateDownloadAction && previous != null) {
            val current = store.state.downloads[action.download.id]
            if (current != null && current.status == previous.status && current.private == previous.private &&
                current.url == previous.url && current.referrerUrl == previous.referrerUrl) return
        }
        when (action) {
            is DownloadAction.AddDownloadAction -> store.state.downloads[action.download.id]?.let { task ->
                sources.remember(task)
                val tab = store.state.tabs.firstOrNull { it.id == task.sessionId && !it.content.private }
                if (tab != null) pages.record(task, tab.content.url)
                if (MediaDownloads.marker(context, task)?.startsWith("hls\n") == true) pages.markHls(task.id)
            }
            is DownloadAction.UpdateDownloadAction -> store.state.downloads[action.download.id]?.let { task ->
                sources.remember(task)
                if (previous != null && previous.status != Status.COMPLETED && task.status == Status.COMPLETED)
                    pages.completed(task)
            }
            is DownloadAction.RemoveDownloadAction -> {
                TransferStats.forget(context, action.downloadId)
                sources.remove(action.downloadId)
                pages.remove(action.downloadId)
                MediaDownloads.forget(context, action.downloadId)
            }
            is DownloadAction.RemoveAllDownloadsAction -> {
                sources.removeAll()
                pages.clear()
                removedIds.forEach {
                    TransferStats.forget(context, it)
                    MediaDownloads.forget(context, it)
                }
            }
            else -> Unit
        }
        if (action is DownloadAction.UpdateDownloadAction &&
            (action.download.status == Status.COMPLETED || action.download.status == Status.CANCELLED)) {
            MediaDownloads.forget(context, action.download.id)
        }
        when (action) {
            is DownloadAction.AddDownloadAction -> if (action.download.status != Status.FAILED) failures.remove(action.download.id)
            is DownloadAction.UpdateDownloadAction -> if (action.download.status != Status.FAILED) failures.remove(action.download.id)
            is DownloadAction.RemoveDownloadAction -> {
                failures.remove(action.downloadId)
                DownloadRenameJournal.create(context).remove(action.downloadId)
            }
            is DownloadAction.RemoveAllDownloadsAction -> {
                failures.removeAll()
                val journal = DownloadRenameJournal.create(context)
                scope.launch(Dispatchers.IO) { removedIds.forEach(journal::remove) }
            }
            else -> Unit
        }
    }
}
