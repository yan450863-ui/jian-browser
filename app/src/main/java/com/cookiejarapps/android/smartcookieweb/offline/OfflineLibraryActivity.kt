// SPDX-License-Identifier: Apache-2.0
package com.cookiejarapps.android.smartcookieweb.offline

import com.cookiejarapps.android.smartcookieweb.components.toolbar.JianFeedback

import android.content.Context
import android.content.Intent
import android.database.sqlite.SQLiteException
import android.graphics.Typeface
import android.net.Uri
import android.os.Bundle
import android.text.InputFilter
import android.text.TextUtils
import android.util.Log
import android.view.Gravity
import android.view.View
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.view.inputmethod.EditorInfo
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView
import androidx.activity.OnBackPressedCallback
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.widget.AppCompatButton
import androidx.appcompat.widget.PopupMenu
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.isVisible
import androidx.core.widget.doAfterTextChanged
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.ListAdapter
import androidx.recyclerview.widget.RecyclerView
import com.cookiejarapps.android.smartcookieweb.BrowserActivity
import com.cookiejarapps.android.smartcookieweb.IntentReceiverActivity
import com.cookiejarapps.android.smartcookieweb.R
import com.cookiejarapps.android.smartcookieweb.browser.JianWebAppUrl
import com.cookiejarapps.android.smartcookieweb.components.toolbar.JianChromeStyle
import com.cookiejarapps.android.smartcookieweb.ext.components
import com.cookiejarapps.android.smartcookieweb.settings.activity.SettingsActivity
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.snackbar.Snackbar
import java.text.NumberFormat
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import mozilla.components.ui.icons.R as Icons

internal class OfflineLibraryActivity : AppCompatActivity() {
    private lateinit var root: LinearLayout
    private lateinit var title: TextView
    private lateinit var searchRow: LinearLayout
    private lateinit var search: EditText
    private lateinit var list: RecyclerView
    private lateinit var statusPanel: LinearLayout
    private lateinit var state: TextView
    private lateinit var retry: View
    private lateinit var openOriginal: View
    private val rows = Rows()
    private var load: Job? = null
    private var positionWrite: Job? = null
    private var displayedQuery: String? = null
    private var listRequest = 0L
    private var packId: Long? = null
    private var packTitle: String? = null
    private val readerBackStack = ArrayDeque<Long>()
    private var reading: Long? = null
    private var reader: OfflineReaderView? = null
    private var readerRevision: Long? = null
    private var savedReaderPosition: Int? = null
    private var readerCheckpoint: OfflineReadingCheckpoint? = null
    private var originalUrl: String? = null
    private val deleting = mutableSetOf<Long>()
    private val medium = Typeface.create("sans-serif-medium", Typeface.NORMAL)
    private val percentFormat by lazy { NumberFormat.getPercentInstance(resources.configuration.locales[0]) }

    override fun finish() {
        super.finish()
        JianFeedback.page(this, closing = true)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (savedInstanceState == null || android.os.Build.VERSION.SDK_INT >= 34) JianFeedback.page(this)
        root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(JianChromeStyle.color(context, R.color.jian_browser_surface))
        }
        val top = LinearLayout(this).apply {
            gravity = Gravity.CENTER_VERTICAL
            minimumHeight = dp(56)
            setBackgroundColor(JianChromeStyle.color(context, R.color.jian_browser_library_fill))
        }
        top.addView(JianChromeStyle.icon(this, Icons.drawable.mozac_ic_back_24, getString(R.string.jian_browser_back),
            tone = JianChromeStyle.Tone.Library, click = ::goBack),
            LinearLayout.LayoutParams(dp(48), dp(48)))
        title = label(20, R.color.jian_browser_library_ink).apply {
            setText(R.string.jian_offline_library)
            typeface = medium
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
        }
        ViewCompat.setAccessibilityHeading(title, true)
        top.addView(title, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
        openOriginal = JianChromeStyle.icon(this, Icons.drawable.mozac_ic_external_link_24,
            getString(R.string.jian_offline_open_original), tone = JianChromeStyle.Tone.Library) {
            originalUrl?.let(::openSource)
        }.apply { isVisible = false }
        top.addView(openOriginal, LinearLayout.LayoutParams(dp(48), dp(48)))
        root.addView(top)
        search = EditText(this).apply {
            setSingleLine(true)
            minimumHeight = dp(52)
            imeOptions = EditorInfo.IME_ACTION_DONE or EditorInfo.IME_FLAG_NO_EXTRACT_UI
            importantForAutofill = View.IMPORTANT_FOR_AUTOFILL_NO
            filters = arrayOf(InputFilter.LengthFilter(120))
            hint = getString(R.string.jian_offline_search)
            textSize = 16f
            setTextColor(JianChromeStyle.color(context, R.color.jian_browser_ink))
            setHintTextColor(getColor(R.color.jian_browser_muted))
            val searchIcon = context.getDrawable(Icons.drawable.mozac_ic_search_24)?.mutate()
            searchIcon?.setTint(getColor(R.color.jian_browser_library_ink))
            setCompoundDrawablesRelativeWithIntrinsicBounds(searchIcon, null, null, null)
            compoundDrawablePadding = dp(8)
            background = JianChromeStyle.background(context)
            setPaddingRelative(dp(12), dp(6), dp(12), dp(6))
            setOnEditorActionListener { _, action, _ ->
                if (action != EditorInfo.IME_ACTION_DONE) return@setOnEditorActionListener false
                WindowCompat.getInsetsController(window, this).hide(WindowInsetsCompat.Type.ime())
                true
            }
            setText(savedInstanceState?.getString(SEARCH_QUERY).orEmpty())
        }
        searchRow = LinearLayout(this).apply {
            gravity = Gravity.CENTER_VERTICAL
            background = JianChromeStyle.shape(context, getColor(R.color.jian_browser_library_fill), 12)
            addView(search, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
        }
        val clearSearch = JianChromeStyle.icon(this, Icons.drawable.mozac_ic_cross_24, getString(R.string.jian_offline_clear_search)) {
            search.requestFocus()
            search.text.clear()
        }.apply { isVisible = search.text.isNotEmpty() }
        searchRow.addView(clearSearch, LinearLayout.LayoutParams(dp(48), dp(48)))
        root.addView(searchRow, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply {
            marginStart = dp(16); marginEnd = dp(16); topMargin = dp(12); bottomMargin = dp(8)
        })
        state = label(16, R.color.jian_browser_muted).apply {
            gravity = Gravity.CENTER
            accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE
        }
        retry = AppCompatButton(this).apply {
            setText(R.string.jian_offline_retry)
            isAllCaps = false
            minimumHeight = dp(48)
            setTextColor(getColor(R.color.jian_browser_library_ink))
            background = JianChromeStyle.background(context, tone = JianChromeStyle.Tone.Library)
            setOnClickListener {
                showStatus(R.string.jian_offline_list_loading)
                refresh()
            }
        }
        statusPanel = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setPadding(dp(16), dp(16), dp(16), dp(16))
            addView(state, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
            addView(retry, LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT).apply { topMargin = dp(8) })
        }
        root.addView(statusPanel, LinearLayout.LayoutParams(MATCH_PARENT, 0, 1f))
        list = RecyclerView(this).apply {
            layoutManager = LinearLayoutManager(context)
            adapter = rows
            itemAnimator = null
        }
        root.addView(list, LinearLayout.LayoutParams(MATCH_PARENT, 0, 1f))
        root.isFocusableInTouchMode = true
        setContentView(root)
        root.requestFocus()
        WindowCompat.setDecorFitsSystemWindows(window, false)
        WindowCompat.getInsetsController(window, root).apply {
            isAppearanceLightStatusBars = resources.getBoolean(R.bool.jian_light_bars)
            isAppearanceLightNavigationBars = resources.getBoolean(R.bool.jian_light_bars)
        }
        ViewCompat.setOnApplyWindowInsetsListener(root) { view, insets ->
            val safe = insets.getInsets(WindowInsetsCompat.Type.systemBars() or
                WindowInsetsCompat.Type.displayCutout() or WindowInsetsCompat.Type.ime())
            view.setPadding(safe.left, safe.top, safe.right, safe.bottom)
            WindowInsetsCompat.CONSUMED
        }
        ViewCompat.requestApplyInsets(root)
        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() = goBack()
        })
        search.doAfterTextChanged {
            clearSearch.isVisible = !it.isNullOrEmpty()
            displayedQuery = null
            if (reading == null) refresh()
        }
        val restored = savedInstanceState?.getLong(EXTRA_ARTICLE_ID, 0L) ?: intent.getLongExtra(EXTRA_ARTICLE_ID, 0L)
        packId = (savedInstanceState?.getLong(EXTRA_PACK_ID, 0L) ?: intent.getLongExtra(EXTRA_PACK_ID, 0L))
            .takeIf { it > 0 }
        savedInstanceState?.getLongArray(READING_BACK_STACK)?.takeLast(32)?.let { readerBackStack.addAll(it.toList()) }
        val checkpoint = savedInstanceState?.let { state ->
            if (state.containsKey(READING_REVISION) && state.containsKey(READING_POSITION)) {
                OfflineReadingCheckpoint(state.getLong(READING_REVISION), state.getInt(READING_POSITION))
            } else null
        }
        if (savedInstanceState == null && (restored > 0 || packId != null)) {
            showLibrary()
            openSite(packId, restored.takeIf { it > 0 })
        } else if (restored > 0) open(restored, checkpoint) else showLibrary()
    }

    private fun refresh() {
        val query = search.text.toString()
        val request = ++listRequest
        load?.cancel()
        load = lifecycleScope.launch {
            try {
                positionWrite?.join()
                val requestedPack = packId
                val library = components.offlineLibrary
                val pack = requestedPack?.let { library.pack(it) }
                if (reading != null || request != listRequest || requestedPack != packId) return@launch
                if (requestedPack != null && pack == null) {
                    packId = null
                    packTitle = null
                    showLibrary()
                    return@launch
                }
                val matches = library.entries(query, requestedPack, unpackedOnly = requestedPack == null && query.isBlank())
                val groups = if (requestedPack == null) library.packs(query) else emptyList()
                if (reading != null || request != listRequest || requestedPack != packId) return@launch
                packTitle = pack?.title
                if (pack != null) title.text = getString(R.string.jian_offline_pack_title_count, pack.title, pack.count)
                val display = buildList<LibraryRow> {
                    if (requestedPack == null) {
                        addAll(groups.map { LibraryRow.PackRow(it) })
                        addAll(matches.map { LibraryRow.ArticleRow(it) })
                    } else {
                        // Automatic directory index; within each section retain visit order.
                        matches.groupBy { it.packPath ?: "/" }.forEach { (directory, pages) ->
                            add(LibraryRow.Heading(directory))
                            addAll(pages.map { LibraryRow.ArticleRow(it) })
                        }
                    }
                }
                rows.submitList(display) {
                    if (reading != null || request != listRequest || requestedPack != packId) return@submitList
                    displayedQuery = query
                    if (display.isEmpty()) {
                        showStatus(if (query.isNotBlank()) R.string.jian_offline_no_results else
                            if (requestedPack != null) R.string.jian_offline_pack_empty else R.string.jian_offline_empty)
                    } else {
                        statusPanel.isVisible = false
                        list.isVisible = true
                    }
                }
            } catch (e: CancellationException) { throw e }
            catch (_: Exception) {
                showStatus(R.string.jian_offline_list_failed, canRetry = true)
            }
        }
    }

    private fun showStatus(message: Int, canRetry: Boolean = false) {
        list.isVisible = false
        state.setText(message)
        retry.isVisible = canRetry
        statusPanel.isVisible = true
    }

    private fun showLibrary() {
        reading = null
        title.text = packTitle ?: getString(R.string.jian_offline_library)
        search.hint = getString(if (packId == null) R.string.jian_offline_pack_search_root else R.string.jian_offline_pack_search_inside)
        searchRow.isVisible = true
        showStatus(R.string.jian_offline_list_loading)
        refresh()
    }

    private fun open(id: Long, checkpoint: OfflineReadingCheckpoint? = null) {
        if (reading != null) return
        reading = id
        readerCheckpoint = checkpoint
        WindowCompat.getInsetsController(window, root).hide(WindowInsetsCompat.Type.ime())
        searchRow.isVisible = false
        showStatus(R.string.jian_offline_loading)
        load?.cancel()
        load = lifecycleScope.launch {
            try {
                positionWrite?.join()
                val article = components.offlineLibrary.load(id) ?: error("Missing offline article")
                if (reading != id) return@launch
                title.setText(R.string.jian_offline_reading)
                val revision = article.entry.revision
                val position = offlineReadingRestorePosition(revision, article.entry.position, checkpoint)
                readerCheckpoint = OfflineReadingCheckpoint(revision, position)
                val view = OfflineReaderView(this@OfflineLibraryActivity).apply {
                    setBackgroundColor(context.getColor(R.color.jian_browser_surface))
                    settings.javaScriptEnabled = false
                    settings.domStorageEnabled = false
                    settings.allowFileAccess = false
                    settings.allowContentAccess = false
                    settings.blockNetworkLoads = true
                    webViewClient = object : WebViewClient() {
                        override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
                            if (request.isForMainFrame) followLink(view, id, request.url.toString())
                            return true
                        }

                        override fun onPageFinished(view: WebView, url: String?) {
                            if (reader !== view || reading != id || savedReaderPosition != null) return
                            view.postVisualStateCallback(id, object : WebView.VisualStateCallback() {
                                override fun onComplete(requestId: Long) {
                                    val current = reader ?: return
                                    if (current !== view || reading != id || savedReaderPosition != null) return
                                    current.scrollTo(0, offlineReadingOffset(position, current.scrollableHeight()))
                                    savedReaderPosition = article.entry.position
                                }
                            })
                        }
                    }
                }
                reader = view
                readerRevision = revision
                statusPanel.isVisible = false
                root.addView(view, LinearLayout.LayoutParams(MATCH_PARENT, 0, 1f))
                val html = OfflineArticleHtml.document(article.entry.title, article.entry.url, article.html,
                    !resources.getBoolean(R.bool.jian_light_bars))
                view.loadDataWithBaseURL(null, html, "text/html", "UTF-8", null)
                originalUrl = article.entry.url.takeIf(JianWebAppUrl::browserUrl)
                openOriginal.isVisible = originalUrl != null
            } catch (e: CancellationException) { throw e }
            catch (_: Exception) {
                closeReader()
                showLibrary()
                Snackbar.make(root, R.string.jian_offline_open_failed, Snackbar.LENGTH_LONG).show()
            }
        }
    }

    private var openingSite = false

    private fun openSite(siteId: Long?, articleId: Long?) {
        if (openingSite || isFinishing) return
        openingSite = true
        lifecycleScope.launch {
            try {
                val url = components.offlineCapture.siteUrl(siteId, articleId)
                if (url == null) {
                    Snackbar.make(root, R.string.jian_offline_open_failed, Snackbar.LENGTH_LONG).show()
                    return@launch
                }
                if (isFinishing || isDestroyed) return@launch
                if (intent.getBooleanExtra(EXTRA_FROM_SETTINGS, false)) {
                    setResult(SettingsActivity.RESULT_OPEN_PAGE, SettingsActivity.pageResult(url, newTab = true))
                } else {
                    val tabId = components.tabsUseCases.addTab(url, selectTab = true, private = false)
                    components.offlineCapture.siteBridge?.rememberHub(tabId)
                    startActivity(BrowserActivity.showTabIntent(this@OfflineLibraryActivity, tabId))
                }
                finish()
            } catch (e: CancellationException) { throw e }
            catch (_: Exception) { Snackbar.make(root, R.string.jian_offline_open_failed, Snackbar.LENGTH_LONG).show() }
            finally { openingSite = false }
        }
    }

    private fun enterPack(pack: OfflineLibrary.Pack) {
        if (reading != null || !canActOnPack(pack)) return
        JianFeedback.tick(root)
        packId = pack.id
        packTitle = pack.title
        readerBackStack.clear()
        search.text.clear()
        showLibrary()
    }

    private fun followLink(view: WebView, fromId: Long, raw: String) {
        if (reader !== view || reading != fromId) return
        val target = OfflinePackUrls.decodeOfflineLink(raw) ?: return
        val source = originalUrl ?: return
        if (!OfflinePackUrls.sameOrigin(source, target)) return
        val currentPack = packId
        lifecycleScope.launch {
            val targetId = try { components.offlineLibrary.findByPageKey(target, currentPack) }
                catch (e: CancellationException) { throw e }
                catch (_: Exception) {
                    Snackbar.make(root, R.string.jian_offline_open_failed, Snackbar.LENGTH_SHORT).show()
                    return@launch
                }
            if (isFinishing || reader !== view || reading != fromId || packId != currentPack) return@launch
            if (targetId == fromId) return@launch
            if (targetId != null) {
                if (readerBackStack.size >= 32) readerBackStack.removeFirst()
                JianFeedback.tick(view)
                readerBackStack.addLast(fromId)
                closeReader()
                reading = null
                open(targetId)
            } else {
                // Offline reading never starts a network load on its own.
                MaterialAlertDialogBuilder(this@OfflineLibraryActivity)
                    .setTitle(R.string.jian_offline_pack_missing_link)
                    .setMessage(target.take(300))
                    .setNegativeButton(android.R.string.cancel, null)
                    .setPositiveButton(R.string.jian_offline_open_original) { _, _ ->
                        if (reader === view && reading == fromId) openSource(target)
                    }.show()
            }
        }
    }

    private fun showPackMenu(anchor: View, pack: OfflineLibrary.Pack) {
        if (!canActOnPack(pack)) return
        PopupMenu(this, anchor, Gravity.END).apply {
            menu.add(R.string.jian_offline_pack_manage_pages).setOnMenuItemClickListener {
                if (canActOnPack(pack)) enterPack(pack)
                true
            }
            menu.add(R.string.jian_offline_pack_rename).setOnMenuItemClickListener {
                if (canActOnPack(pack)) renamePack(pack)
                true
            }
            menu.add(R.string.jian_offline_pack_delete).setOnMenuItemClickListener {
                if (canActOnPack(pack)) confirmDeletePack(pack)
                true
            }
        }.show()
    }

    private fun canActOnPack(pack: OfflineLibrary.Pack): Boolean =
        reading == null && packId == null && !isFinishing && list.isVisible &&
            displayedQuery == search.text.toString() &&
            rows.currentList.any { it is LibraryRow.PackRow && it.pack.id == pack.id && it.pack.updated == pack.updated }

    private fun renamePack(pack: OfflineLibrary.Pack) {
        val input = EditText(this).apply {
            setSingleLine(true)
            filters = arrayOf(InputFilter.LengthFilter(120))
            setText(pack.title)
        }
        MaterialAlertDialogBuilder(this).setTitle(R.string.jian_offline_pack_rename)
            .setView(input).setNegativeButton(android.R.string.cancel, null)
            .setPositiveButton(android.R.string.ok) { _, _ ->
                val name = input.text.toString().trim()
                if (name.isBlank() || !canActOnPack(pack)) return@setPositiveButton
                lifecycleScope.launch {
                    try {
                        if (!components.offlineLibrary.renamePack(pack.id, name)) {
                            Snackbar.make(root, "资料已变化，请在刷新后重试", Snackbar.LENGTH_LONG).show()
                        }
                        refresh()
                    }
                    catch (e: CancellationException) { throw e }
                    catch (_: Exception) { Snackbar.make(root, R.string.jian_offline_save_failed, Snackbar.LENGTH_SHORT).show() }
                }
            }.show()
    }

    private fun confirmDeletePack(pack: OfflineLibrary.Pack) {
        if (components.offlinePackCollector.state.value?.pack?.id == pack.id) {
            Snackbar.make(root, R.string.jian_offline_pack_stop_first, Snackbar.LENGTH_LONG).show()
            return
        }
        MaterialAlertDialogBuilder(this).setTitle(R.string.jian_offline_pack_delete)
            .setMessage(R.string.jian_offline_pack_delete_note)
            .setNegativeButton(android.R.string.cancel, null)
            .setPositiveButton(R.string.jian_offline_delete) { _, _ ->
                if (!canActOnPack(pack) || components.offlinePackCollector.state.value?.pack?.id == pack.id) return@setPositiveButton
                lifecycleScope.launch {
                    try {
                        if (!components.offlineLibrary.deletePack(pack.id)) {
                            Snackbar.make(root, "资料已变化，请在刷新后重试", Snackbar.LENGTH_LONG).show()
                        }
                        refresh()
                    }
                    catch (e: CancellationException) { throw e }
                    catch (_: Exception) { Snackbar.make(root, R.string.jian_offline_delete_failed, Snackbar.LENGTH_SHORT).show() }
                }
            }.show()
    }

    private fun openSource(url: String) {
        if (isFinishing || !JianWebAppUrl.browserUrl(url)) return
        if (intent.getBooleanExtra(EXTRA_FROM_SETTINGS, false)) {
            setResult(SettingsActivity.RESULT_OPEN_PAGE, SettingsActivity.pageResult(url, newTab = true))
            finish()
        } else {
            startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url), this, IntentReceiverActivity::class.java))
        }
    }

    private fun showEntryMenu(anchor: View, row: OfflineLibrary.Entry) {
        if (!canActOnEntry(row)) return
        PopupMenu(this, anchor, Gravity.END).apply {
            if (JianWebAppUrl.browserUrl(row.url)) {
                menu.add(R.string.jian_offline_open_original).setOnMenuItemClickListener {
                    if (canActOnEntry(row)) openSource(row.url)
                    true
                }
            }
            if (packId != null) {
                menu.add(R.string.jian_offline_pack_remove_page).setOnMenuItemClickListener {
                    val currentPack = packId
                    if (currentPack != null && components.offlinePackCollector.state.value?.pack?.id == currentPack) {
                        Snackbar.make(root, R.string.jian_offline_pack_stop_first, Snackbar.LENGTH_LONG).show()
                    } else if (currentPack != null && canActOnEntry(row)) lifecycleScope.launch {
                        try {
                            if (!components.offlineLibrary.removeFromPack(currentPack, row)) {
                                Snackbar.make(root, "资料已变化，请在刷新后重试", Snackbar.LENGTH_LONG).show()
                            }
                            refresh()
                        }
                        catch (e: CancellationException) { throw e }
                        catch (_: Exception) { Snackbar.make(root, R.string.jian_offline_delete_failed, Snackbar.LENGTH_SHORT).show() }
                    }
                    true
                }
            }
            menu.add(R.string.jian_offline_remove_copy).setOnMenuItemClickListener {
                if (canActOnEntry(row)) confirmDelete(row)
                true
            }
        }.show()
    }

    private fun canActOnEntry(row: OfflineLibrary.Entry): Boolean {
        if (reading != null || isFinishing || row.id in deleting) return false
        if (list.isVisible && displayedQuery == search.text.toString() &&
            rows.currentList.any { it is LibraryRow.ArticleRow && it.entry.id == row.id && it.entry.revision == row.revision }) return true
        Snackbar.make(root, R.string.jian_offline_search_changed, Snackbar.LENGTH_SHORT).show()
        return false
    }

    private fun confirmDelete(row: OfflineLibrary.Entry) {
        MaterialAlertDialogBuilder(this).setTitle(R.string.jian_offline_delete_question)
            .setMessage(row.title + "\n" + getString(R.string.jian_offline_pack_delete_copy_note)).setNegativeButton(R.string.jian_shortcut_cancel, null)
            .setPositiveButton(R.string.jian_offline_delete) { _, _ ->
                if (!canActOnEntry(row) || !deleting.add(row.id)) return@setPositiveButton
                lifecycleScope.launch {
                    try {
                        val removed = components.offlineLibrary.delete(row)
                        if (reading == null) {
                            refresh()
                            Snackbar.make(root, if (removed) R.string.jian_offline_deleted else R.string.jian_offline_copy_changed,
                                Snackbar.LENGTH_SHORT).show()
                        }
                    } catch (e: CancellationException) { throw e }
                    catch (_: Exception) { Snackbar.make(root, R.string.jian_offline_delete_failed, Snackbar.LENGTH_LONG).show() }
                    finally { deleting.remove(row.id) }
                }
            }.show()
    }

    private fun goBack() {
        if (reading == null) {
            if (packId == null) { finish(); return }
            packId = null
            packTitle = null
            readerBackStack.clear()
            search.text.clear()
            showLibrary()
            return
        }
        load?.cancel()
        closeReader()
        reading = null
        val previous = readerBackStack.removeLastOrNull()
        if (previous != null) open(previous) else showLibrary()
    }

    private fun closeReader() {
        saveReaderPosition()
        originalUrl = null
        openOriginal.isVisible = false
        reader?.let { view ->
            root.removeView(view)
            view.destroy()
        }
        reader = null
        readerRevision = null
        savedReaderPosition = null
        readerCheckpoint = null
    }

    private fun visibleReaderPosition(): Int? {
        if (savedReaderPosition == null) return null
        val view = reader ?: return null
        return offlineReadingPosition(view.scrollY, view.scrollableHeight())
    }

    private fun saveReaderPosition() {
        val id = reading ?: return
        val revision = readerRevision ?: return
        val previous = savedReaderPosition ?: return
        val position = visibleReaderPosition() ?: return
        readerCheckpoint = OfflineReadingCheckpoint(revision, position)
        if (position == previous) return
        savedReaderPosition = position
        val library = components.offlineLibrary
        positionWrite = components.applicationScope.launch {
            try {
                library.savePosition(id, revision, position)
            } catch (error: SQLiteException) {
                Log.w("OfflineLibrary", "Could not save reading position", error)
            }
        }
    }

    override fun onStop() {
        saveReaderPosition()
        super.onStop()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putLong(EXTRA_ARTICLE_ID, reading ?: 0L)
        outState.putLong(EXTRA_PACK_ID, packId ?: 0L)
        outState.putLongArray(READING_BACK_STACK, readerBackStack.toLongArray())
        outState.putString(SEARCH_QUERY, search.text.toString())
        val visibleCheckpoint = readerRevision?.let { revision ->
            visibleReaderPosition()?.let { position -> OfflineReadingCheckpoint(revision, position) }
        }
        (visibleCheckpoint ?: readerCheckpoint)?.let { checkpoint ->
            outState.putLong(READING_REVISION, checkpoint.revision)
            outState.putInt(READING_POSITION, checkpoint.position)
        }
    }

    override fun onDestroy() { closeReader(); super.onDestroy() }

    private fun dp(value: Int) = JianChromeStyle.dp(this, value)
    private fun label(sp: Int, color: Int) = TextView(this).apply {
        textSize = sp.toFloat(); setTextColor(JianChromeStyle.color(context, color))
    }

    private class OfflineReaderView(context: Context) : WebView(context) {
        private val progress = android.graphics.Paint().apply { color = context.getColor(R.color.jian_browser_focus) }
        private val thickness = 2f * resources.displayMetrics.density

        override fun onDrawForeground(canvas: android.graphics.Canvas) {
            super.onDrawForeground(canvas)
            val scrollable = scrollableHeight()
            if (scrollable <= 0) return
            val fraction = (scrollY.toFloat() / scrollable).coerceIn(0f, 1f)
            canvas.drawRect(scrollX.toFloat(), scrollY.toFloat(), scrollX + width * fraction, scrollY + thickness, progress)
        }

        fun scrollableHeight(): Int = computeVerticalScrollRange() - computeVerticalScrollExtent()
    }

    companion object {
        private const val EXTRA_ARTICLE_ID = "reading"
        private const val EXTRA_PACK_ID = "offline_pack_id"
        private const val READING_BACK_STACK = "offline_reading_back_stack"
        private const val EXTRA_FROM_SETTINGS = "from_settings"
        private const val SEARCH_QUERY = "offline_search_query"
        private const val READING_REVISION = "offline_reading_revision"
        private const val READING_POSITION = "offline_reading_position"

        internal fun settingsIntent(context: Context): Intent =
            Intent(context, OfflineLibraryActivity::class.java).putExtra(EXTRA_FROM_SETTINGS, true)

        internal fun readIntent(context: Context, id: Long, packId: Long? = null): Intent =
            Intent(context, OfflineLibraryActivity::class.java).putExtra(EXTRA_ARTICLE_ID, id)
                .putExtra(EXTRA_PACK_ID, packId ?: 0L)

        internal fun packIntent(context: Context, packId: Long): Intent =
            Intent(context, OfflineLibraryActivity::class.java).putExtra(EXTRA_PACK_ID, packId)
    }

    private sealed interface LibraryRow {
        data class PackRow(val pack: OfflineLibrary.Pack) : LibraryRow
        data class ArticleRow(val entry: OfflineLibrary.Entry) : LibraryRow
        data class Heading(val directory: String) : LibraryRow
    }

    private inner class Rows : ListAdapter<LibraryRow, Row>(object : DiffUtil.ItemCallback<LibraryRow>() {
        override fun areItemsTheSame(oldItem: LibraryRow, newItem: LibraryRow) = when {
            oldItem is LibraryRow.PackRow && newItem is LibraryRow.PackRow -> oldItem.pack.id == newItem.pack.id
            oldItem is LibraryRow.ArticleRow && newItem is LibraryRow.ArticleRow -> oldItem.entry.id == newItem.entry.id
            oldItem is LibraryRow.Heading && newItem is LibraryRow.Heading -> oldItem.directory == newItem.directory
            else -> false
        }
        override fun areContentsTheSame(oldItem: LibraryRow, newItem: LibraryRow) = oldItem == newItem
    }) {
        override fun onCreateViewHolder(parent: android.view.ViewGroup, viewType: Int) = Row()
        override fun onBindViewHolder(holder: Row, position: Int) = holder.bind(getItem(position))
    }

    private inner class Row : RecyclerView.ViewHolder(LinearLayout(this@OfflineLibraryActivity).apply {
        gravity = Gravity.CENTER_VERTICAL; setPadding(dp(12), 0, dp(8), 0)
        layoutParams = RecyclerView.LayoutParams(MATCH_PARENT, WRAP_CONTENT)
    }) {
        private val wrapper = itemView as LinearLayout
        private val head = label(16, R.color.jian_browser_ink).apply {
            typeface = medium
            maxLines = 2
            ellipsize = TextUtils.TruncateAt.END
        }
        private val source = label(13, R.color.jian_browser_muted).apply { maxLines = 1; ellipsize = TextUtils.TruncateAt.END }
        private var row: LibraryRow? = null
        private val labels = LinearLayout(this@OfflineLibraryActivity).apply {
            orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER_VERTICAL; minimumHeight = dp(64)
            setPadding(dp(4), dp(8), dp(8), dp(8))
            background = JianChromeStyle.background(context)
            isFocusable = true
            setOnClickListener {
                when (val current = row) {
                    is LibraryRow.ArticleRow -> if (canActOnEntry(current.entry)) {
                        openSite(packId, current.entry.id)
                    }
                    is LibraryRow.PackRow -> if (canActOnPack(current.pack)) openSite(current.pack.id, null)
                    else -> Unit
                }
            }
            addView(head)
            addView(source, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { topMargin = dp(2) })
        }
        private val more = JianChromeStyle.icon(this@OfflineLibraryActivity, Icons.drawable.mozac_ic_ellipsis_vertical_24,
            getString(R.string.abc_action_menu_overflow_description)) {}.apply {
            setOnClickListener { anchor ->
                when (val current = row) {
                    is LibraryRow.ArticleRow -> showEntryMenu(anchor, current.entry)
                    is LibraryRow.PackRow -> showPackMenu(anchor, current.pack)
                    else -> Unit
                }
            }
        }

        init {
            wrapper.addView(labels, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
            wrapper.addView(more, LinearLayout.LayoutParams(dp(48), dp(48)))
        }

        fun bind(item: LibraryRow) {
            row = item
            val heading = item is LibraryRow.Heading
            labels.minimumHeight = dp(if (heading) 36 else 64)
            labels.isClickable = !heading
            labels.isFocusable = !heading
            ViewCompat.setAccessibilityHeading(head, heading)
            more.isVisible = !heading
            source.isVisible = !heading
            head.setTextColor(getColor(if (heading) R.color.jian_browser_library_ink else R.color.jian_browser_ink))
            when (item) {
                is LibraryRow.Heading -> {
                    head.text = if (item.directory == "/") getString(R.string.jian_offline_pack_root_directory) else item.directory
                    source.text = ""
                }
                is LibraryRow.PackRow -> {
                    head.text = item.pack.title
                    source.text = getString(R.string.jian_offline_pack_card, item.pack.count, item.pack.origin)
                    more.contentDescription = getString(R.string.jian_offline_actions_named, item.pack.title)
                }
                is LibraryRow.ArticleRow -> {
                    val entry = item.entry
                    head.text = entry.title
                    val host = Uri.parse(entry.url).host ?: entry.url
                    val progress = offlineReadingPercent(entry.position)
                    source.text = if (progress == null) host else {
                        getString(R.string.jian_offline_progress_source, percentFormat.format(progress / 100.0), host)
                    }
                    more.contentDescription = getString(R.string.jian_offline_actions_named, entry.title)
                }
            }
            more.tooltipText = more.contentDescription
        }
    }
}
