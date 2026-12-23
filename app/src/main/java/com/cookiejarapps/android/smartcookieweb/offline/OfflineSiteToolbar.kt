// SPDX-License-Identifier: Apache-2.0
package com.cookiejarapps.android.smartcookieweb.offline

import androidx.appcompat.app.AlertDialog
import androidx.core.widget.doAfterTextChanged
import com.cookiejarapps.android.smartcookieweb.R
import com.cookiejarapps.android.smartcookieweb.components.toolbar.JianCompactFeatureBar
import com.cookiejarapps.android.smartcookieweb.components.toolbar.JianSecondaryBar
import com.cookiejarapps.android.smartcookieweb.ext.components
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import mozilla.components.browser.state.state.TabSessionState
import mozilla.components.browser.toolbar.BrowserToolbar

/** A user-opened secondary bar, independent of the stored document and ordinary video/reader shortcuts. */
internal class OfflineSiteToolbar(
    private val toolbar: BrowserToolbar,
    private val bar: JianSecondaryBar,
    private val current: () -> TabSessionState?,
) {
    private val context get() = toolbar.context
    private val bridge get() = context.components.offlineCapture.siteBridge
    private var scope: CoroutineScope? = null
    private var openTab: String? = null
    private var rendered: List<Any?>? = null
    private var action: Job? = null
    private var picker: AlertDialog? = null
    private var countJob: Job? = null
    private var savedCount: Int? = null
    val isShowing get() = openTab != null

    fun start(scope: CoroutineScope) { this.scope = scope }
    fun toggle() {
        val tab = current() ?: return
        if (bridge?.siteFor(tab) == null) return
        if (openTab == tab.id) close() else {
            openTab = tab.id
            refresh()
        }
    }

    fun close() {
        openTab = null
        rendered = null
        countJob?.cancel(); countJob = null
        savedCount = null
        picker?.dismiss(); picker = null
        bar.setManual(null)
    }

    fun stop() { close(); action?.cancel(); action = null; scope = null }

    fun refresh() {
        if (openTab == null) return
        val tab = current()
        val controller = bridge ?: run { close(); return }
        val site = controller.siteFor(tab)
        if (tab == null || tab.id != openTab || site == null) { close(); return }
        val saving = controller.isSaving(tab)
        val canSave = site.online && OfflineCapture.canSave(tab) && !saving
        val signature = listOf(tab.id, tab.content.url, tab.content.loadRequest, site, saving, canSave)
        if (signature == rendered) return
        rendered = signature
        picker?.dismiss(); picker = null
        savedCount = null
        countJob?.cancel()
        fun renderBar() {
            fun action(label: Int, icon: Int, enabled: Boolean = true, accent: Boolean = false,
                       run: () -> Unit) = JianCompactFeatureBar.Action(context.getString(label), icon, enabled, accent) {
                if (openTab == tab.id && rendered == signature && enabled) run()
            }
            val statusIcon = if (site.online) R.drawable.jian_chrome_site_online else R.drawable.jian_chrome_site_offline
            val detail = savedCount?.let { context.getString(R.string.jian_secondary_saved_count, it) }
                ?: context.getString(R.string.jian_secondary_status_loading)
            val strip = JianCompactFeatureBar.create(context, statusIcon,
                context.getString(if (site.online) R.string.jian_offline_site_online else R.string.jian_offline_site_local),
                detail, listOf(
                    action(if (site.online) R.string.jian_secondary_local else R.string.jian_secondary_online,
                        if (site.online) R.drawable.jian_chrome_site_offline else R.drawable.jian_chrome_site_online,
                        enabled = !saving, accent = true) { launch { controller.toggle(tab) } },
                    action(if (saving) R.string.jian_offline_site_saving else R.string.jian_secondary_update,
                        R.drawable.jian_chrome_save, enabled = canSave) { launch { controller.saveOnline(tab) } },
                    action(R.string.jian_offline_site_directory, R.drawable.jian_chrome_folder) { showPages(tab, false) },
                    action(R.string.jian_offline_site_history, R.drawable.jian_chrome_history) { showPages(tab, true) }),
                context.getString(R.string.jian_offline_site_close_bar),
                onStatus = { if (rendered == signature) showPages(tab, false) }) { close() }
            bar.setManual(strip)
        }
        renderBar()
        countJob = scope?.launch {
            try {
                val count = controller.pages(tab, false).size
                if (openTab == tab.id && rendered == signature) {
                    savedCount = count
                    renderBar()
                }
            } catch (e: CancellationException) { throw e }
            catch (_: Exception) { /* the bar stays usable if count cannot be read */ }
        }
    }

    private fun launch(run: suspend () -> Unit) {
        if (action?.isActive == true) return
        action = scope?.launch {
            try { run() }
            catch (e: CancellationException) { throw e }
            catch (_: Exception) {
                android.widget.Toast.makeText(context, R.string.jian_offline_open_failed, android.widget.Toast.LENGTH_SHORT).show()
            }
        }
    }

    private fun showPages(tab: TabSessionState, history: Boolean) {
        launch {
            val controller = bridge ?: return@launch
            val signature = rendered
            try {
                val pages = controller.pages(tab, history)
                if (openTab != tab.id || signature != rendered) return@launch
                val builder = MaterialAlertDialogBuilder(context)
                    .setTitle(if (history) R.string.jian_offline_site_history else R.string.jian_offline_site_directory)
                    .setNegativeButton(android.R.string.cancel, null)
                if (pages.isEmpty()) builder.setMessage(R.string.jian_offline_site_empty_list)
                else {
                    val input = android.widget.EditText(context).apply {
                        hint = "搜索标题或路径"
                        setSingleLine()
                        textSize = 16f
                        isSaveEnabled = false
                    }
                    val list = android.widget.ListView(context)
                    val body = android.widget.LinearLayout(context).apply {
                        orientation = android.widget.LinearLayout.VERTICAL
                        val pad = (16 * resources.displayMetrics.density).toInt()
                        setPadding(pad, 0, pad, 0)
                        addView(input, -1, -2)
                        addView(list, -1, (resources.displayMetrics.heightPixels * 0.42f).toInt())
                    }
                    fun filter(query: String) {
                        val matches = pages.filter { it.title.contains(query,true) || it.detail.contains(query,true) || it.path.contains(query,true) }
                        val labels = mutableListOf<String>()
                        val ids = mutableListOf<Long?>()
                        for ((path, entries) in matches.groupBy { if (history) "" else it.path }.toSortedMap()) {
                            if (!history) {
                                labels.add(path.ifBlank { "/" })
                                ids.add(null)
                            }
                            for (entry in entries) {
                                labels.add(entry.title.ifBlank { entry.path } + if (history) "\n" + entry.detail else "")
                                ids.add(entry.id)
                            }
                        }
                        if (labels.isEmpty()) { labels.add("没有匹配的页面"); ids.add(null) }
                        list.adapter = object : android.widget.ArrayAdapter<String>(context, android.R.layout.simple_list_item_1, labels) {
                            override fun areAllItemsEnabled() = false
                            override fun isEnabled(position: Int) = ids[position] != null
                            override fun getView(position: Int, recycled: android.view.View?, parent: android.view.ViewGroup): android.view.View {
                                val row = super.getView(position, recycled, parent) as android.widget.TextView
                                val page = isEnabled(position)
                                row.setSingleLine(false)
                                row.maxLines = 3
                                row.textSize = if (page) 15f else 13f
                                row.setTextColor(context.getColor(if (page) R.color.jian_browser_ink else R.color.jian_browser_muted))
                                return row
                            }
                        }
                        list.setOnItemClickListener { _, _, index, _ ->
                            val id = ids.getOrNull(index) ?: return@setOnItemClickListener
                            if (openTab == tab.id && signature == rendered) {
                                picker?.dismiss()
                                this@OfflineSiteToolbar.launch { controller.openPage(tab, id) }
                            }
                        }
                    }
                    filter("")
                    input.doAfterTextChanged { filter(it.toString().trim()) }
                    builder.setView(body)
                }
                picker?.dismiss()
                picker = builder.show()
            } catch (e: CancellationException) { throw e }
            catch (_: Exception) {
                android.widget.Toast.makeText(context, R.string.jian_offline_list_failed, android.widget.Toast.LENGTH_SHORT).show()
            }
        }
    }
}
