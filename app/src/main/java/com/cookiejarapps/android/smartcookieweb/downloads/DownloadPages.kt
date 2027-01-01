// SPDX-License-Identifier: Apache-2.0
package com.cookiejarapps.android.smartcookieweb.downloads

import android.content.Context
import mozilla.components.browser.state.state.content.DownloadState

/** The initiating tab is distinct from the HTTP Referer and the file URL. */
internal class DownloadPages(context: Context) {
    private val prefs = context.getSharedPreferences("jian_download_pages", Context.MODE_PRIVATE)

    fun record(task: DownloadState, page: String?) {
        if (task.private) return
        val source = page?.let { JianDownloadHandoff.publicUrl(it, false) }
            ?.takeUnless { it.substringBefore('#') == task.url.substringBefore('#') }
        prefs.edit().putString(task.id, source).apply()
    }

    fun markHls(id: String) = prefs.edit().putBoolean("hls/$id", true).apply()
    fun hls(id: String) = prefs.getBoolean("hls/$id", false)
    fun page(task: DownloadState) = if (task.private) null else prefs.getString(task.id, null)
    fun completed(task: DownloadState) {
        if (!task.private) prefs.edit().putLong("time/" + task.id, System.currentTimeMillis()).apply()
    }
    fun time(id: String) = prefs.getLong("time/$id", 0L).takeIf { it > 0 }
    fun remove(id: String) = prefs.edit().remove(id).remove("hls/$id").remove("time/$id").apply()
    fun clear() = prefs.edit().clear().apply()
}
