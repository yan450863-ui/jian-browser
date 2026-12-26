package com.cookiejarapps.android.smartcookieweb.downloads

import com.cookiejarapps.android.smartcookieweb.components.toolbar.JianFeedback

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.content.res.ColorStateList
import android.app.DownloadManager.EXTRA_DOWNLOAD_ID
import android.graphics.Typeface
import android.os.Bundle
import android.os.Parcelable
import android.text.InputFilter
import android.text.InputType
import android.text.TextUtils
import android.text.format.Formatter
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.view.inputmethod.EditorInfo
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.LinearLayout
import androidx.lifecycle.repeatOnLifecycle
import android.widget.TextView
import androidx.activity.OnBackPressedCallback
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.widget.PopupMenu
import androidx.core.text.BidiFormatter
import androidx.core.text.TextDirectionHeuristicsCompat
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
import com.cookiejarapps.android.smartcookieweb.R
import com.cookiejarapps.android.smartcookieweb.media.MediaDownloads
import com.cookiejarapps.android.smartcookieweb.media.isVideoDownload
import com.cookiejarapps.android.smartcookieweb.components.toolbar.JianChromeStyle
import com.cookiejarapps.android.smartcookieweb.ext.components
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.snackbar.Snackbar
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import mozilla.components.browser.state.state.content.DownloadState
import mozilla.components.browser.state.state.content.DownloadState.Status
import mozilla.components.feature.downloads.INTENT_EXTRA_DOWNLOAD_ID
import com.cookiejarapps.android.smartcookieweb.downloads.ac.JianFetchDownloadService
import com.cookiejarapps.android.smartcookieweb.downloads.ac.canCancelFromQueue
import com.cookiejarapps.android.smartcookieweb.downloads.ac.isHttpTransfer
import mozilla.components.lib.state.ext.flowScoped
import mozilla.components.ui.icons.R as Icons

internal class JianDownloadsActivity : AppCompatActivity() {
    private lateinit var root: LinearLayout
    private lateinit var empty: TextView
    private lateinit var list: RecyclerView
    private lateinit var rows: DownloadRows
    private val privateMode by lazy { intent.getBooleanExtra(EXTRA_PRIVATE, false) }
    private val pendingRequests = MutableStateFlow<Map<String, TransferRequest>>(emptyMap())
    private val renamingIds = MutableStateFlow<Set<String>>(emptySet())
    private val searchState = MutableStateFlow(DownloadSearch())
    private val unavailable = MutableStateFlow<Set<String>>(emptySet())
    private val showProgress = MutableStateFlow(false)
    private var scan: kotlinx.coroutines.Job? = null
    private var lastFiles: List<CompletedFile>? = null
    private lateinit var actionStrip: LinearLayout

    private var restoredScroll: Parcelable? = null
    private var shownQuery = ""
    private var scope: CoroutineScope? = null

    override fun finish() {
        super.finish()
        JianFeedback.page(this, closing = true)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (savedInstanceState == null || android.os.Build.VERSION.SDK_INT >= 34) JianFeedback.page(this)
        if (privateMode) window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)

        root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(getColor(R.color.jian_browser_surface))
        }
        val tone = if (privateMode) JianChromeStyle.Tone.Private else JianChromeStyle.Tone.Download
        if (!privateMode && savedInstanceState != null) {
            val active = savedInstanceState.getBoolean(SEARCH_ACTIVE, false)
            searchState.value = DownloadSearch(
                active = active,
                query = if (active) savedInstanceState.getString(SEARCH_QUERY).orEmpty() else "",
                tab = savedInstanceState.getInt(SEARCH_TAB, 0).coerceIn(tabLabels.indices),
                type = savedInstanceState.getInt(SEARCH_TYPE, 0).coerceIn(types.indices),
                sort = savedInstanceState.getInt(SEARCH_SORT, 0).coerceIn(sorts.indices)
            )
        }
        val savedQuery = searchState.value.query.takeIf { searchState.value.active }

        val content = FrameLayout(this)

        rows = DownloadRows()
        list = RecyclerView(this).apply {
            layoutManager = LinearLayoutManager(context)
            adapter = rows
            itemAnimator = null
            setPaddingRelative(0, 0, 0, dp(12))
            clipToPadding = false
        }
        content.addView(list, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        empty = label(16, R.color.jian_browser_muted).apply {
            text = getString(R.string.jian_downloads_empty)
            gravity = Gravity.CENTER
            val badge = JianChromeStyle.badge(context, R.drawable.jian_chrome_download, JianChromeStyle.Tone.Download, true, false)
            setCompoundDrawables(null, badge, null, null)
            compoundDrawablePadding = dp(12)
            setPadding(dp(16), dp(16), dp(16), dp(16))
            accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE
            isVisible = false
        }
        content.addView(empty, FrameLayout.LayoutParams(-2, -2, Gravity.CENTER))
        heading = createHeading(tone, savedQuery)
        root.addView(heading)
        setupControls()
        root.addView(content, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))

        setContentView(root)
        lifecycleScope.launch {
            repeatOnLifecycle(androidx.lifecycle.Lifecycle.State.STARTED) {
                showProgress.collectLatest { active ->
                    if (!active) return@collectLatest
                    while (true) {
                        delay(1000)
                        val manager = list.layoutManager as LinearLayoutManager
                        for (i in manager.findFirstVisibleItemPosition()..manager.findLastVisibleItemPosition()) {
                            if (rows.currentList.getOrNull(i)?.status == Status.DOWNLOADING) {
                                rows.notifyItemChanged(i, ProgressChanged)
                            }
                        }
                    }
                }
            }
        }
        WindowCompat.setDecorFitsSystemWindows(window, false)
        WindowCompat.getInsetsController(window, root).apply {
            isAppearanceLightStatusBars = resources.getBoolean(R.bool.jian_light_bars)
            isAppearanceLightNavigationBars = resources.getBoolean(R.bool.jian_light_bars)
        }
        ViewCompat.setOnApplyWindowInsetsListener(root) { view, insets ->
            val safe = insets.getInsets(WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout() or
                WindowInsetsCompat.Type.ime())
            view.setPadding(safe.left, safe.top, safe.right, safe.bottom)
            WindowInsetsCompat.CONSUMED
        }
        ViewCompat.requestApplyInsets(root)
    }

    private fun category(task: DownloadState): Int {
        if (isVideoDownload(task.contentType, task.fileName)) return 1
        if (task.contentType?.startsWith("audio/", true) == true) return 2
        return when (task.fileName.orEmpty().substringAfterLast('.', "").lowercase()) {
            "avi", "ts", "m3u8" -> 1
            "mp3", "aac", "flac", "wav", "m4a", "ogg" -> 2
            "pdf", "doc", "docx", "xls", "xlsx", "txt", "ppt", "pptx", "epub" -> 3
            "jpg", "jpeg", "png", "gif", "webp", "heic", "avif" -> 4
            else -> 0
        }
    }

    private val tabLabels = listOf("全部", "下载中", "已完成", "失败")
    private val types = listOf("全部类型", "视频", "音频", "文档", "图片")
    private val sorts = listOf("最新优先", "最早优先", "名称", "大小优先")
    private val selected = mutableSetOf<String>()
    private lateinit var heading: View
    private lateinit var selection: LinearLayout
    private lateinit var tabs: LinearLayout
    private lateinit var strip: View
    private lateinit var title: TextView

    private val chooseFolder = registerForActivityResult(androidx.activity.result.contract.ActivityResultContracts.OpenDocumentTree()) { uri ->
        if (uri == null || privateMode) return@registerForActivityResult
        lifecycleScope.launch {
            val ok = kotlinx.coroutines.withContext(Dispatchers.IO) {
                runCatching {
                    val doc = android.provider.DocumentsContract.buildDocumentUriUsingTree(uri,
                        android.provider.DocumentsContract.getTreeDocumentId(uri))
                    val flags = android.provider.DocumentsContract.Document.COLUMN_FLAGS
                    require(contentResolver.query(doc, arrayOf(flags), null, null, null)?.use {
                        it.moveToFirst() && it.getInt(0) and android.provider.DocumentsContract.Document.FLAG_DIR_SUPPORTS_CREATE != 0
                    } == true)
                    contentResolver.takePersistableUriPermission(uri,
                        Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION)
                    DownloadFolder.set(this@JianDownloadsActivity, uri.toString())
                }.isSuccess
            }
            Snackbar.make(root, if (ok) "新下载将保存到所选文件夹" else "文件夹不可写，原位置未变", Snackbar.LENGTH_LONG).show()
        }
    }

    private fun folderSettings() {
        val custom = DownloadFolder.custom(this)?.let(android.net.Uri::parse)
        val name = DownloadFolder.label(this)
        val dialog = MaterialAlertDialogBuilder(this).setTitle("下载文件夹")
            .setMessage("当前位置 · $name\n仅影响新任务，已有文件不会移动。")
            .setPositiveButton("选择文件夹") { _, _ ->
                try { chooseFolder.launch(custom) }
                catch (_: ActivityNotFoundException) { Snackbar.make(root, "系统文件选择器不可用", Snackbar.LENGTH_LONG).show() }
            }
            .setNegativeButton("取消", null)
        if (custom != null) dialog.setNeutralButton("恢复默认") { _, _ ->
            DownloadFolder.set(this, null)
            Snackbar.make(root, "已恢复系统下载目录", Snackbar.LENGTH_SHORT).show()
        }
        dialog.show()
    }

    private fun setupControls() {
        selection = LinearLayout(this).apply {
            gravity = Gravity.CENTER_VERTICAL
            minimumHeight = dp(64)
            isVisible = false
            addView(JianChromeStyle.icon(context, R.drawable.jian_chrome_close, "退出多选") { select(emptySet()) },
                LinearLayout.LayoutParams(dp(48), dp(48)))
            addView(label(17, R.color.jian_browser_ink), LinearLayout.LayoutParams(0, -2, 1f))
            fun action(name: String, click: (View) -> Unit) {
                addView(label(15, R.color.jian_browser_focus).apply {
                    text = name
                    gravity = Gravity.CENTER
                    minimumHeight = dp(48)
                    setPadding(dp(10), 0, dp(10), 0)
                    setOnClickListener(click)
                })
            }
            action("反选") { select(rows.currentList.map { it.id }.toSet() - selected) }
            action("全选") { select(if (selected.size == rows.itemCount) emptySet() else rows.currentList.map { it.id }.toSet()) }

        }
        root.addView(selection)
        tabs = LinearLayout(this)
        tabLabels.forEachIndexed { i, name ->
            tabs.addView(label(14, R.color.jian_browser_muted).apply {
                text = name
                gravity = Gravity.CENTER
                minimumHeight = dp(48)
                setSingleLine()
                setPadding(dp(8), 0, dp(8), 0)
                setOnClickListener {
                    if (searchState.value.tab != i) {
                        JianFeedback.tick(this)
                        JianFeedback.reveal(list)
                    }
                    searchState.value = searchState.value.copy(tab = i)
                    list.scrollToPosition(0)
                }
            }, LinearLayout.LayoutParams(-2, -2, 1f))
        }
        strip = android.widget.HorizontalScrollView(this).apply {
            isFillViewport = true
            isHorizontalScrollBarEnabled = false
            addView(tabs)
        }
        root.addView(strip)
        actionStrip = LinearLayout(this)
        root.addView(android.widget.HorizontalScrollView(this).apply {
            isVisible = false
            addView(actionStrip)
        })
    }

    private fun updateTabs(search: DownloadSearch, counts: List<Int>) {
        tabLabels.forEachIndexed { index, name ->
            val button = tabs.getChildAt(index) as TextView
            val caption = "$name ${counts[index]}"
            if (button.text != caption) button.text = caption
            val active = index == search.tab
            if (button.background == null || button.isSelected != active) {
                button.isSelected = active
                button.setTextColor(getColor(if (active) R.color.jian_browser_focus else R.color.jian_browser_muted))
                button.setTypeface(null, if (active) Typeface.BOLD else Typeface.NORMAL)
                button.background = android.graphics.drawable.LayerDrawable(arrayOf(
                    android.graphics.drawable.ColorDrawable(if (active) button.currentTextColor else getColor(R.color.jian_browser_menu_divider))
                )).apply {
                    setLayerHeight(0, dp(if (active) 2 else 1))
                    setLayerGravity(0, Gravity.BOTTOM or Gravity.FILL_HORIZONTAL)
                }
            }
        }
    }

    private fun options(anchor: View) {
        val state = searchState.value
        PopupMenu(this, anchor).apply {
            fun choices(label: String, names: List<String>, current: Int, change: (Int) -> Unit) {
                val sub = menu.addSubMenu("$label · ${names[current]}")
                names.forEachIndexed { i, name ->
                    sub.add(name).apply {
                        isCheckable = true
                        isChecked = i == current
                        setOnMenuItemClickListener {
                            change(i)
                            list.scrollToPosition(0)
                            true
                        }
                    }
                }
            }
            choices("类型", types, state.type) { searchState.value = state.copy(type = it) }
            choices("排序", sorts, state.sort) { searchState.value = state.copy(sort = it) }
            if (state.tab != 0 || state.type != 0) {
                menu.add("清除筛选").setOnMenuItemClickListener {
                    searchState.value = state.copy(tab = 0, type = 0)
                    list.scrollToPosition(0)
                    true
                }
            }
            show()
        }
    }

    private fun select(ids: Set<String>) {
        val active = ids.isNotEmpty()
        val changed = selected.toSet()
        selected.clear()
        selected.addAll(ids)
        heading.isVisible = !active
        selection.isVisible = active
        strip.isVisible = !active
        (actionStrip.parent as View).scrollTo(0, 0)
        actionStrip.removeAllViews()
        if (active) actions(ids.toList(), false) { name, run ->
            actionStrip.addView(label(15, R.color.jian_browser_ink).apply {
                text = name
                minimumHeight = dp(48)
                gravity = Gravity.CENTER
                minimumWidth = dp(48)
                setPadding(dp(10), 0, dp(10), 0)
                setOnClickListener { run() }
            })
        }
        (actionStrip.parent as View).isVisible = active && actionStrip.childCount > 0
        (selection.getChildAt(3) as TextView).text = if (ids.isNotEmpty() && ids.size == rows.itemCount) "取消全选" else "全选"
        (selection.getChildAt(1) as TextView).text = "已选 ${ids.size} / ${rows.itemCount}"
        if (active) WindowCompat.getInsetsController(window, root).hide(WindowInsetsCompat.Type.ime())
        rows.currentList.forEachIndexed { i, row ->
            if (changed.isEmpty() != ids.isEmpty() || (row.id in changed) != (row.id in ids)) rows.notifyItemChanged(i)
        }
    }

    private fun toggle(id: String) = select(if (id in selected) selected - id else selected + id)

    private fun createHeading(tone: JianChromeStyle.Tone, savedQuery: String?): View {
        val heading = LinearLayout(this).apply {
            gravity = Gravity.CENTER_VERTICAL
            minimumHeight = dp(64)
            setPaddingRelative(dp(4), dp(4), dp(8), dp(4))
        }
        title = label(18, R.color.jian_browser_ink).apply {
            text = if (privateMode) getString(R.string.jian_downloads_private) else "下载"
            typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
            val icon = if (privateMode) Icons.drawable.mozac_ic_private_mode_24 else R.drawable.jian_chrome_download
            if (privateMode) setCompoundDrawablesRelative(JianChromeStyle.badge(context, icon, tone, true, true), null, null, null)
            gravity = Gravity.CENTER_VERTICAL
            compoundDrawablePadding = dp(10)
            ViewCompat.setAccessibilityHeading(this, true)
        }
        val input = EditText(this).apply {
            setCompoundDrawablesRelativeWithIntrinsicBounds(R.drawable.jian_chrome_search, 0, 0, 0)
            compoundDrawableTintList = ColorStateList.valueOf(getColor(R.color.jian_browser_muted))
            compoundDrawablePadding = dp(8)
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
            setSingleLine(true)
            minimumHeight = dp(48)
            hint = if (privateMode) getString(R.string.jian_downloads_private_search_hint) else "搜索文件名"
            textSize = 16f
            setTextColor(getColor(R.color.jian_browser_ink))
            setHintTextColor(getColor(R.color.jian_browser_muted))
            background = JianChromeStyle.shape(context, getColor(R.color.jian_browser_address), 22)
            setPaddingRelative(dp(12), dp(4), dp(12), dp(4))
            isSaveEnabled = false
            importantForAutofill = View.IMPORTANT_FOR_AUTOFILL_NO
            filters = arrayOf(InputFilter.LengthFilter(160))
            imeOptions = EditorInfo.IME_ACTION_DONE or EditorInfo.IME_FLAG_NO_EXTRACT_UI or
                (if (privateMode) EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING else 0)
            setOnEditorActionListener { _, action, _ ->
                if (action != EditorInfo.IME_ACTION_DONE) return@setOnEditorActionListener false
                WindowCompat.getInsetsController(window, this).hide(WindowInsetsCompat.Type.ime())
                true
            }
            setText(savedQuery.orEmpty())
        }
        val back = JianChromeStyle.icon(this, R.drawable.jian_chrome_back, getString(R.string.jian_browser_back)) {}
        val search = JianChromeStyle.icon(this, R.drawable.jian_chrome_search,
            getString(R.string.jian_downloads_search)) {}
        val clear = JianChromeStyle.icon(this, R.drawable.jian_chrome_close,
            getString(R.string.jian_downloads_clear_search)) {
            input.requestFocus()
            input.text.clear()
        }
        val cancel = label(15, R.color.jian_browser_ink).apply {
            text = "取消"
            gravity = Gravity.CENTER
        }
        val folder = JianChromeStyle.icon(this, R.drawable.jian_chrome_folder, "下载文件夹") { folderSettings() }
        val more = JianChromeStyle.icon(this, R.drawable.jian_chrome_more, "筛选与排序") {}
        more.setOnClickListener { options(it) }
        fun showSearch(show: Boolean) {
            cancel.isVisible = show
            back.isVisible = !show
            heading.setPaddingRelative(dp(if (show) 16 else 4), dp(4), dp(8), dp(4))
            folder.isVisible = !show && !privateMode && android.os.Build.VERSION.SDK_INT >= 29
            more.isVisible = !show
            searchState.value = searchState.value.copy(show, if (show) input.text.toString() else "")
            title.isVisible = !show
            search.isVisible = !show
            input.isVisible = show
            clear.isVisible = show && input.text.isNotEmpty()
            val backLabel = getString(if (show) R.string.jian_downloads_close_search else R.string.jian_browser_back)
            back.contentDescription = backLabel
            back.tooltipText = backLabel
        }
        fun goBack() {
            if (selected.isNotEmpty()) return select(emptySet())
            if (!searchState.value.active) {
                finish()
                return
            }
            WindowCompat.getInsetsController(window, input).hide(WindowInsetsCompat.Type.ime())
            input.clearFocus()
            showSearch(false)
            input.text.clear()
            search.requestFocus()
        }
        cancel.setOnClickListener { goBack() }
        fun closeOnBlank(view: View, event: android.view.MotionEvent): Boolean {
            if (!searchState.value.active || selected.isNotEmpty() || event.actionMasked != android.view.MotionEvent.ACTION_DOWN) return false
            if (view is RecyclerView && view.findChildViewUnder(event.x, event.y) != null) return false
            goBack()
            return true
        }
        list.setOnTouchListener(::closeOnBlank)
        empty.setOnClickListener { if (searchState.value.active) goBack() }
        (empty.parent as View).setOnClickListener { if (searchState.value.active && selected.isEmpty()) goBack() }
        back.setOnClickListener { goBack() }
        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() = goBack()
        })
        search.setOnClickListener {
            restoredScroll = list.layoutManager?.onSaveInstanceState()
            showSearch(true)
            if (input.requestFocus()) WindowCompat.getInsetsController(window, input).show(WindowInsetsCompat.Type.ime())
        }
        heading.addView(back, LinearLayout.LayoutParams(dp(48), dp(48)))
        heading.addView(title, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        heading.addView(input, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        heading.addView(search, LinearLayout.LayoutParams(dp(48), dp(48)))
        heading.addView(clear, LinearLayout.LayoutParams(dp(48), dp(48)))
        heading.addView(cancel, LinearLayout.LayoutParams(dp(54), dp(48)))
        heading.addView(folder, LinearLayout.LayoutParams(dp(48), dp(48)))
        heading.addView(more, LinearLayout.LayoutParams(dp(48), dp(48)))
        showSearch(savedQuery != null)
        input.doAfterTextChanged { text ->
            if (searchState.value.active) {
                clear.isVisible = !text.isNullOrEmpty()
                searchState.value = searchState.value.copy(active = true, query = text.toString())
            }
        }
        return heading
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        val search = searchState.value
        if (!privateMode) {
            outState.putBoolean(SEARCH_ACTIVE, search.active)
            if (search.active) outState.putString(SEARCH_QUERY, search.query)
            outState.putInt(SEARCH_TAB, search.tab)
            outState.putInt(SEARCH_TYPE, search.type)
            outState.putInt(SEARCH_SORT, search.sort)
        }
    }

    private data class CompletedFile(val id: String, val directory: String, val name: String?)

    private fun completedFiles(tasks: Collection<DownloadState>) = tasks.mapNotNull {
        if (it.status == Status.COMPLETED && it.private == privateMode) CompletedFile(it.id, it.directoryPath, it.fileName) else null
    }

    private fun checkFiles(files: List<CompletedFile>, retry: String? = null) {
        if (retry == null && lastFiles == files) return
        val previous = lastFiles
        lastFiles = files
        val utils = components.downloadFileUtils
        val known = unavailable.value
        val reuse = if (scan?.isActive == true) emptySet() else previous.orEmpty().toHashSet()
        scan?.cancel()
        scan = lifecycleScope.launch {
            val missing = kotlinx.coroutines.withContext(Dispatchers.IO) {
                files.filter { file ->
                    kotlinx.coroutines.currentCoroutineContext().ensureActive()
                    if (file.id != retry && file in reuse) file.id in known
                    else !runCatching { utils.fileExists(file.directory, file.name) }.getOrDefault(false)
                }.mapTo(mutableSetOf()) { it.id }
            }
            unavailable.value = missing
            if (retry != null && currentDownload(retry)?.status == Status.COMPLETED) {
                Snackbar.make(root, if (retry in missing) R.string.jian_downloads_check_failed
                    else R.string.jian_downloads_available, Snackbar.LENGTH_SHORT).show()
            }
        }
    }

    private data class Queue(val rows: List<DownloadRow>, val files: List<CompletedFile>)
    private data class Screen(val search: DownloadSearch, val counts: List<Int>, val downloads: List<DownloadRow>,
                              val files: List<CompletedFile>)

    // Build immutable rows on a worker. The main thread owns the file scan, views and adapter.
    private fun queueFor(tasks: Collection<DownloadState>): Queue {
        val downloads = tasks.filter { it.private == privateMode }
        val sources = duplicateDownloadSources(downloads)
        val failures = DownloadFailures.get(applicationContext)
        val rows = downloads.sortedWith(compareByDescending<DownloadState> { it.createdTime }.thenBy { it.id })
            .map { task ->
                DownloadRow(task.id, task.fileName, task.currentBytesCopied, task.contentLength, task.status,
                    task.isHttpTransfer(), category(task), created = task.createdTime, source = sources[task.id],
                    failure = failures.reason(task),
                    merging = task.status == Status.DOWNLOADING && task.contentLength != null &&
                        task.currentBytesCopied == task.contentLength &&
                        MediaDownloads.marker(applicationContext, task)?.startsWith("hls\n") == true)
            }
        return Queue(rows, completedFiles(downloads))
    }

    override fun onStart() {
        super.onStart()
        val unnamed = getString(R.string.jian_downloads_unnamed)
        scope = components.store.flowScoped(dispatcher = Dispatchers.Main) { flow ->
            val queue = flow.map { it.downloads }.distinctUntilChanged()
                .flowOn(Dispatchers.Main.immediate).conflate()
                .map { queueFor(it.values) }.distinctUntilChanged()
            combine(queue, pendingRequests, searchState, renamingIds, unavailable) { data, pending, search, renaming, missing ->
                val matches = downloadFilenameFilter(search.query)
                val counts = IntArray(tabLabels.size)
                val visible = data.rows.mapNotNull { row ->
                    if (search.type != 0 && row.category != search.type) return@mapNotNull null
                    if (!matches(row.name?.takeIf(String::isNotBlank) ?: unnamed)) return@mapNotNull null
                    counts[0]++
                    val statusTab = downloadStatusTab(row.status)
                    if (statusTab > 0) counts[statusTab]++
                    if (search.tab != 0 && statusTab != search.tab) return@mapNotNull null
                    val request = pending[row.id]?.kind?.takeIf { it.accepts(row.status) }
                    val isMissing = row.status == Status.COMPLETED && row.id in missing
                    if (request == null && row.id !in renaming && !isMissing) row
                    else row.copy(requested = request, renaming = row.id in renaming, missing = isMissing)
                }
                val ordered = when (search.sort) {
                    1 -> visible.sortedBy { it.created }
                    2 -> visible.sortedBy { it.name.orEmpty().lowercase() }
                    3 -> visible.sortedByDescending { it.total }
                    else -> visible
                }
                Screen(search, counts.toList(), ordered, data.files)
            }.flowOn(Dispatchers.Default).conflate().collect { (search, counts, downloads, files) ->
                if (search != searchState.value) return@collect
                checkFiles(files)
                showProgress.value = downloads.any { it.status == Status.DOWNLOADING }
                val pending = pendingRequests.value
                pendingRequests.value = pending.filter { (id, request) ->
                    currentDownload(id)?.status?.let(request.kind::accepts) == true
                }
                updateTabs(search, counts)
                val caption = if (search.type != 0) types[search.type] else if (privateMode) getString(R.string.jian_downloads_private) else "下载"
                if (title.text != caption) title.text = caption
                val previous = rows.currentList
                rows.submitList(downloads) {
                    if (selected.isNotEmpty() && (previous.size != downloads.size || previous.filter { it.id in selected }.map { Triple(it.id, it.status, it.requested to (it.renaming || it.missing)) } !=
                        downloads.filter { it.id in selected }.map { Triple(it.id, it.status, it.requested to (it.renaming || it.missing)) })) {
                        select(selected.intersect(downloads.map { it.id }.toSet()))
                    }

                    if (search != searchState.value) return@submitList
                    empty.setText(if (search.query.isBlank() && search.tab == 0 && search.type == 0) R.string.jian_downloads_empty else R.string.jian_downloads_no_results)
                    empty.isVisible = downloads.isEmpty()
                    list.isVisible = downloads.isNotEmpty()
                    val scroll = restoredScroll
                    if (!search.active && scroll != null) {
                        restoredScroll = null
                        if (downloads.isNotEmpty()) list.layoutManager?.onRestoreInstanceState(scroll)
                    } else if (shownQuery != search.query && downloads.isNotEmpty()) {
                        list.scrollToPosition(0)
                    }
                    shownQuery = search.query
                }
            }
        }
    }

    override fun onStop() {
        showProgress.value = false
        scan?.cancel()
        scan = null
        lastFiles = null
        scope?.cancel()
        scope = null
        super.onStop()
    }

    private fun showTaskMenu(anchor: View, id: String) = manage(anchor, listOf(id), single = true)

    private fun available(id: String) = currentDownload(id)?.takeUnless {
        id in pendingRequests.value || id in renamingIds.value
    }

    private fun manage(anchor: View, ids: List<String>, single: Boolean = false) {
        val popup = PopupMenu(this, anchor)
        actions(ids, single) { name, block ->
            popup.menu.add(name).setOnMenuItemClickListener { block(); true }
        }
        if (popup.menu.hasVisibleItems()) popup.show()
    }

    private fun actions(ids: List<String>, single: Boolean, add: (String, () -> Unit) -> Unit) {
        val tasks = ids.mapNotNull(::available)
        val done = tasks.filter { it.status == Status.COMPLETED && it.id !in unavailable.value }
        val missing = tasks.singleOrNull()?.takeIf { it.id in unavailable.value }
        if (missing != null) add("重新检查文件") {
            checkFiles(completedFiles(components.store.state.downloads.values), missing.id)
        }
        val deletable = done.filterNot { it.directoryPath.startsWith("content:") }
        if (ids.size == 1 && done.size == 1) {
            val task = done.first()
            add("打开") { openDownload(task.id) }
            add(if (single) "分享文件" else "分享") { share(task) }
            if (task.fileName != null) add("重命名") { showRename(task.id) }
        }
        fun caption(name: String, count: Int) = if (count == ids.size) name else "$name ($count)"
        TaskAction.entries.forEach { action ->
            val targets = tasks.filter { it.isHttpTransfer() && action.request.accepts(it.status) }
            if (targets.isNotEmpty()) add(caption(getString(action.title), targets.size)) {
                select(emptySet())
                targets.forEach { requestTransfer(it.id, action.request) }
            }
        }
        val active = tasks.filter { it.isHttpTransfer() && it.status.canCancelFromQueue() }
        if (active.isNotEmpty()) add(caption("取消下载", active.size)) {
            if (single) confirmCancel(active.first().id)
            else confirm("取消下载", "停止 ${active.size} 项下载并清除未完成的部分？") {
                select(emptySet())
                active.forEach { requestTransfer(it.id, RequestKind.Cancel) }
            }
        }
        val records = tasks.filter { it.status in REMOVABLE }
        if (records.isNotEmpty()) add(caption("移除记录", records.size)) {
            val warning = if (records.any { it.status == Status.FAILED })
                "\n失败任务的临时文件和视频分片将被清除，之后无法续传。" else ""
            confirm("移除记录", "移除 ${records.size} 条下载记录？已完成的文件会保留。$warning") { remove(records, false) }
        }
        if (deletable.isNotEmpty() && android.os.Build.VERSION.SDK_INT >= 29) add(caption("删除文件", deletable.size)) {
            confirm("删除文件", "永久删除 ${deletable.size} 个已完成的文件及其下载记录？此操作无法撤销。无法核实归属的文件和记录将保留。") {
                remove(deletable, true)
            }
        }
        if (single) add("多选") { select(ids.toSet()) }
    }

    private fun confirm(label: String, message: String, action: () -> Unit) {
        val dialog = MaterialAlertDialogBuilder(this).setTitle(label).setMessage(message)
            .setNegativeButton("返回", null).setPositiveButton(label) { _, _ -> action() }.create()
        if (privateMode) dialog.window?.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        dialog.show()
    }

    private fun remove(tasks: List<DownloadState>, disk: Boolean) {
        select(emptySet())
        val locked = tasks.filter { available(it.id) == it }
        val ids = locked.map { it.id }.toSet()
        renamingIds.value += ids
        lifecycleScope.launch {
            var count = 0
            try {
                for (task in locked) {
                    if (currentDownload(task.id) != task) continue
                    if (disk && !DownloadRenamer.deleteOwned(this@JianDownloadsActivity, components.store,
                            components.downloadFileUtils, task)) continue
                    if (currentDownload(task.id) != task) continue
                    components.downloadsUseCases.removeDownload(task.id, removeFromDisk = false)
                    count++
                }
            } finally {
                renamingIds.value -= ids
            }
            val msg = if (disk) "已删除 $count 个文件" else "已请求移除 $count 条记录"
            val skipped = tasks.size - count
            Snackbar.make(root, msg + if (skipped > 0) "，$skipped 项未处理，请检查文件或任务状态" else "",
                Snackbar.LENGTH_LONG).show()
        }
    }

    private fun share(task: DownloadState) {
        if (available(task.id) != task) return
        runCatching {
            val file = components.downloadFileUtils.createOpenFileIntent(task.fileName, task.directoryPath, task.contentType)
            val uri = requireNotNull(file?.data?.takeIf { it.scheme == "content" })
            val send = Intent(Intent.ACTION_SEND).apply {
                type = file.type ?: "*/*"
                putExtra(Intent.EXTRA_STREAM, uri)
                clipData = android.content.ClipData.newRawUri("download", uri)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            startActivity(Intent.createChooser(send, "分享文件"))
        }.onFailure { Snackbar.make(root, R.string.jian_downloads_no_access, Snackbar.LENGTH_LONG).show() }
    }

    private fun showRename(id: String) {
        val task = currentDownload(id)?.takeIf { it.status == Status.COMPLETED } ?: return
        val old = task.fileName ?: return
        val field = androidx.appcompat.widget.AppCompatEditText(this).apply {
            setSingleLine(true)
            setText(old)
            setSelection(0, old.lastIndexOf('.').takeIf { it > 0 } ?: old.length)
            isSaveEnabled = false
            importantForAutofill = View.IMPORTANT_FOR_AUTOFILL_NO_EXCLUDE_DESCENDANTS
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD
            imeOptions = EditorInfo.IME_ACTION_DONE or EditorInfo.IME_FLAG_NO_EXTRACT_UI or
                if (privateMode) EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING else 0
            doAfterTextChanged { error = null }
        }
        val body = FrameLayout(this).apply {
            setPadding(dp(24), dp(8), dp(24), 0)
            addView(field, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(56)))
        }
        val dialog = MaterialAlertDialogBuilder(this).setTitle(R.string.jian_download_rename).setView(body)
            .setNegativeButton(android.R.string.cancel, null).setPositiveButton(android.R.string.ok, null).create()
        if (privateMode) dialog.window?.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        dialog.show()
        fun submit() {
            if (id in renamingIds.value) return
            if (DownloadNames.edited(field.text.toString(), old) == null) {
                field.error = getString(R.string.jian_download_name_invalid)
                return
            }
            val requested = field.text.toString()
            renamingIds.value += id
            field.isEnabled = false
            dialog.setCancelable(false)
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).isEnabled = false
            dialog.getButton(AlertDialog.BUTTON_NEGATIVE).isEnabled = false
            lifecycleScope.launch {
                try {
                    val result = DownloadRenamer.rename(applicationContext, components.store, components.downloadFileUtils,
                        task, requested)
                    if (isFinishing || isDestroyed) return@launch
                    if (result == DownloadRenameResult.Done) dialog.dismiss()
                    else field.error = getString(when (result) {
                        DownloadRenameResult.Invalid -> R.string.jian_download_name_invalid
                        DownloadRenameResult.Missing -> R.string.jian_downloads_missing
                        DownloadRenameResult.Exists -> R.string.jian_download_name_exists
                        else -> R.string.jian_download_rename_failed
                    })
                } finally {
                    renamingIds.value -= id
                    field.isEnabled = true
                    dialog.setCancelable(true)
                    dialog.getButton(AlertDialog.BUTTON_POSITIVE).isEnabled = true
                    dialog.getButton(AlertDialog.BUTTON_NEGATIVE).isEnabled = true
                }
            }
        }
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener { submit() }
        field.setOnEditorActionListener { _, action, _ ->
            if (action == EditorInfo.IME_ACTION_DONE) { submit(); true } else false
        }
    }

    private fun confirmCancel(id: String) {
        val task = currentDownload(id)?.takeIf { it.isHttpTransfer() && it.status.canCancelFromQueue() } ?: return
        if (id in pendingRequests.value) return
        val source = downloadSourceHost(task.url)?.let { getString(R.string.jian_download_confirm_source, displayHost(it)) }
        val confirmation = getString(R.string.jian_downloads_cancel_message, displayName(task.fileName))
        val dialog = MaterialAlertDialogBuilder(this)
            .setTitle(R.string.jian_downloads_cancel_transfer)
            .setMessage(listOfNotNull(source, confirmation).joinToString("\n"))
            .setNegativeButton(R.string.jian_downloads_keep_transfer, null)
            .setPositiveButton(R.string.jian_downloads_cancel_transfer) { _, _ ->
                requestTransfer(id, RequestKind.Cancel)
            }
            .create()
        if (privateMode) dialog.window?.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        dialog.show()
    }

    private fun currentDownload(id: String): DownloadState? =
        components.store.state.downloads[id]?.takeIf { it.private == privateMode }

    private fun requestTransfer(id: String, kind: RequestKind) {
        if (id in pendingRequests.value) return
        val download = currentDownload(id)?.takeIf { it.isHttpTransfer() && kind.accepts(it.status) }
        if (download == null) {
            if (kind == RequestKind.Cancel) Snackbar.make(root, kind.unavailable, Snackbar.LENGTH_LONG).show()
            return
        }
        val requested = try {
            if (kind == RequestKind.Pause) {
                sendBroadcast(Intent(kind.action).setPackage(packageName).putExtra(INTENT_EXTRA_DOWNLOAD_ID, download.id))
                true
            } else {
                startService(Intent(this, DownloadService::class.java)
                    .setAction(kind.action).putExtra(EXTRA_DOWNLOAD_ID, download.id)) != null
            }
        } catch (_: IllegalStateException) {
            false
        } catch (_: SecurityException) {
            false
        }
        if (!requested) {
            Snackbar.make(root, kind.unavailable, Snackbar.LENGTH_LONG).show()
            return
        }
        val request = TransferRequest(kind)
        pendingRequests.value = pendingRequests.value + (id to request)
        if (kind == RequestKind.Retry || kind == RequestKind.Cancel) {
            Snackbar.make(root, kind.feedback, Snackbar.LENGTH_SHORT).show()
        }
        lifecycleScope.launch {
            delay(3_000)
            if (pendingRequests.value[id] !== request) return@launch
            pendingRequests.value = pendingRequests.value - id
            val status = currentDownload(id)?.status ?: return@launch
            if (!kind.accepts(status)) return@launch
            val timeout = when (kind) {
                RequestKind.Cancel -> R.string.jian_downloads_cancel_timeout
                RequestKind.Pause, RequestKind.Resume -> R.string.jian_downloads_transfer_timeout
                RequestKind.Retry -> return@launch
            }
            Snackbar.make(root, timeout, Snackbar.LENGTH_LONG).show()
        }
    }

    private fun openDownload(id: String) {
        if (id in renamingIds.value) return
        val download = currentDownload(id)?.takeIf { it.status == Status.COMPLETED } ?: return
        try {
            val open = components.downloadFileUtils.createOpenFileIntent(
                download.fileName, download.directoryPath, download.contentType)
            if (open?.action == Intent.ACTION_VIEW && open.data?.scheme == "content") {
                startActivity(MediaDownloads.openIntent(this, download, open))
                return
            }
        } catch (_: ActivityNotFoundException) {
            Snackbar.make(root, R.string.jian_downloads_no_viewer, Snackbar.LENGTH_LONG).show()
            return
        } catch (_: SecurityException) {
            Snackbar.make(root, R.string.jian_downloads_no_access, Snackbar.LENGTH_LONG).show()
            return
        }
        Snackbar.make(root, R.string.jian_downloads_missing, Snackbar.LENGTH_LONG).show()
    }

    private fun label(size: Int, color: Int) = TextView(this).apply {
        textSize = size.toFloat()
        setTextColor(JianChromeStyle.color(context, color))
    }

    private fun displayName(name: String?) = name?.takeIf { it.isNotBlank() } ?: getString(R.string.jian_downloads_unnamed)

    private fun displayHost(host: String) = BidiFormatter.getInstance().unicodeWrap(host, TextDirectionHeuristicsCompat.LTR)

    private fun dp(value: Int) = JianChromeStyle.dp(this, value)

    private inner class RowView(val layout: TransferLayout) : RecyclerView.ViewHolder(layout) {
        val badge = android.widget.ImageView(this@JianDownloadsActivity).apply {
            scaleType = android.widget.ImageView.ScaleType.CENTER_INSIDE
        }
        var sampleId = ""
        var sampleTime = 0L
        var sampleBytes = 0L
        var rate = ""
        val name = label(15, R.color.jian_browser_ink).apply {
            typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
            setSingleLine()
            ellipsize = TextUtils.TruncateAt.MIDDLE
        }
        val source = label(12, R.color.jian_browser_muted).apply {
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.MIDDLE
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
        }
        val details = label(12, R.color.jian_browser_muted).apply {
            setPaddingRelative(0, dp(3), 0, 0)
        }
        val transfer = JianChromeStyle.icon(this@JianDownloadsActivity, Icons.drawable.mozac_ic_pause_24,
            getString(R.string.jian_downloads_pause), JianChromeStyle.Tone.Download) {}
        val menu = JianChromeStyle.icon(this@JianDownloadsActivity, R.drawable.jian_chrome_more,
            getString(R.string.jian_downloads_task_actions)) {}
        val time = label(12, R.color.jian_browser_muted)
        val speed = label(12, R.color.jian_browser_muted).apply { setPadding(0, dp(3), 0, 0) }

        init {
            layout.gravity = Gravity.CENTER_VERTICAL
            layout.minimumHeight = dp(70)
            layout.setPaddingRelative(dp(14), dp(10), dp(4), dp(10))
            layout.layoutParams = RecyclerView.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
            val text = LinearLayout(this@JianDownloadsActivity).apply {
                orientation = LinearLayout.VERTICAL
                setPaddingRelative(0, 0, dp(2), 0)
            }
            layout.addView(badge, LinearLayout.LayoutParams(dp(26), dp(26)).apply { marginEnd = dp(12) })
            text.addView(LinearLayout(this@JianDownloadsActivity).apply {
                gravity = Gravity.CENTER_VERTICAL
                addView(name, LinearLayout.LayoutParams(0, -2, 1f))
                addView(time, LinearLayout.LayoutParams(-2, -2).apply { marginStart = dp(6) })
            })
            text.addView(source)
            text.addView(details)
            text.addView(speed)
            layout.addView(text, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            layout.addView(transfer, LinearLayout.LayoutParams(dp(48), dp(48)))
            layout.addView(menu, LinearLayout.LayoutParams(dp(48), dp(48)))
        }

    }

    private inner class DownloadRows : ListAdapter<DownloadRow, RowView>(DIFF) {
        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int) = RowView(TransferLayout(parent.context))

        override fun onBindViewHolder(holder: RowView, position: Int) = bindTask(holder, getItem(position))

        override fun onBindViewHolder(holder: RowView, position: Int, payloads: List<Any>) {
            val row = getItem(position)
            if (payloads.isNotEmpty() && payloads.all { it === ProgressChanged }) {
                bindProgress(holder, row)
            } else {
                onBindViewHolder(holder, position)
            }
        }

        private fun bindTask(holder: RowView, row: DownloadRow) {
            val name = displayName(row.name)
            val source = row.source?.let(::displayHost)
            val description = source?.let { getString(R.string.jian_downloads_name_with_source, name, it) }
            val kind = row.category
            val checked = row.id in selected
            holder.badge.setImageResource(when {
                checked -> R.drawable.jian_download_checked
                selected.isNotEmpty() -> R.drawable.jian_download_unchecked
                kind == 1 -> R.drawable.jian_chrome_advanced_video
                kind == 2 -> Icons.drawable.mozac_ic_audio_24
                kind == 3 -> R.drawable.jian_chrome_reader
                kind == 4 -> android.R.drawable.ic_menu_gallery
                else -> R.drawable.jian_chrome_archive
            })
            holder.badge.imageTintList = ColorStateList.valueOf(getColor(if (checked) R.color.jian_browser_focus else R.color.jian_browser_muted))

            holder.name.setTextColor(getColor(if (checked) R.color.jian_browser_focus else R.color.jian_browser_ink))
            holder.name.text = name
            holder.name.contentDescription = description
            holder.source.text = source
            holder.source.isVisible = source != null
            bindProgress(holder, row)
            val canOpen = row.status == Status.COMPLETED && !row.renaming && !row.missing
            holder.menu.isVisible = selected.isEmpty()
            holder.menu.isEnabled = row.requested == null && !row.renaming
            holder.menu.setOnClickListener { anchor -> showTaskMenu(anchor, row.id) }
            holder.menu.contentDescription = getString(R.string.jian_downloads_named_action,
                getString(R.string.jian_downloads_task_actions), description ?: name)
            holder.menu.tooltipText = holder.menu.contentDescription
            val action = if (row.http) primaryAction(row.status) else null
            holder.transfer.isVisible = selected.isEmpty() && action != null
            holder.transfer.isEnabled = row.requested == null
            if (action != null) {
                holder.transfer.setImageResource(action.icon)
                holder.transfer.contentDescription = getString(R.string.jian_downloads_named_action,
                    getString(action.title), description ?: name)
                holder.transfer.tooltipText = holder.transfer.contentDescription
                holder.transfer.setOnClickListener { requestTransfer(row.id, action.request) }
            } else {
                holder.transfer.setOnClickListener(null)
            }
            holder.layout.isSelected = checked
            holder.layout.setBackgroundColor(if (checked) androidx.core.graphics.ColorUtils.setAlphaComponent(getColor(R.color.jian_browser_focus), 48) else android.graphics.Color.TRANSPARENT)
            holder.layout.setOnLongClickListener { toggle(row.id); true }
            holder.layout.setOnClickListener {
                when {
                    selected.isNotEmpty() -> { JianFeedback.tick(it); toggle(row.id) }
                    canOpen -> openDownload(row.id)
                    else -> showTaskMenu(it, row.id)
                }
            }
            holder.layout.isFocusable = true

        }

        private fun bindProgress(holder: RowView, row: DownloadRow) {
            val status = getString(row.requested?.feedback ?: when (row.status) {
                Status.INITIATED -> R.string.jian_downloads_waiting
                Status.DOWNLOADING -> if (row.merging) R.string.jian_media_exporting else R.string.jian_downloads_active
                Status.PAUSED -> R.string.jian_downloads_paused
                Status.CANCELLED -> R.string.jian_downloads_cancelled
                Status.FAILED -> row.failure?.label ?: R.string.jian_downloads_failed
                Status.COMPLETED -> if (row.missing) R.string.jian_downloads_unavailable else R.string.jian_downloads_completed
            })
            val total = row.total?.takeIf { it > 0 }
            holder.details.setTextColor(getColor(if (row.requested != null) R.color.jian_browser_muted else when (row.status) {
                Status.DOWNLOADING -> R.color.jian_download_queue_active
                Status.FAILED -> R.color.jian_download_queue_failed
                Status.COMPLETED -> if (row.missing) R.color.jian_download_queue_failed else R.color.jian_browser_muted
                else -> R.color.jian_browser_muted
            }))
            val bytes = Formatter.formatShortFileSize(this@JianDownloadsActivity, row.bytes.coerceAtLeast(0))
            val metrics = TransferStats.read(this@JianDownloadsActivity, row.id, privateMode)
            val finished = row.status == Status.COMPLETED
            val active = row.status == Status.DOWNLOADING
            val fraction = if (finished) 1f else transferFraction(row.bytes, total, metrics)
            val percent = fraction?.let { "${(it * 100).toInt()}%" }
            val size = when {
                finished -> (total ?: row.bytes.takeIf { it > 0 })?.let { Formatter.formatShortFileSize(this@JianDownloadsActivity, it) }
                total != null -> "$bytes / " + Formatter.formatShortFileSize(this@JianDownloadsActivity, total)
                row.bytes > 0 -> bytes
                else -> null
            }
            val duration = metrics?.let {
                if (it.elapsed < 1000) "<1秒" else android.text.format.DateUtils.formatElapsedTime(it.elapsed / 1000)
            }
            val retry = if (active && row.requested == null) com.cookiejarapps.android.smartcookieweb.downloads.ac.DownloadRetry.waiting(row.id) else null
            holder.details.text = when {
                retry != null -> getString(R.string.jian_downloads_reconnecting, retry)
                row.status == Status.FAILED -> status
                finished -> listOfNotNull(size, status).joinToString("  ·  ")
                else -> listOfNotNull(percent, size, status).joinToString("  ·  ")
            }
            holder.time.text = duration?.let { "耗时 $it" } ?: java.text.SimpleDateFormat("MM-dd HH:mm", java.util.Locale.getDefault()).format(java.util.Date(row.created))
            holder.time.contentDescription = if (duration != null) "耗时 $duration" else "任务创建时间 ${holder.time.text}"
            val now = android.os.SystemClock.elapsedRealtime()
            if (holder.sampleId != row.id || !active || row.bytes < holder.sampleBytes || row.merging) {
                holder.sampleId = row.id
                holder.sampleTime = now
                holder.sampleBytes = row.bytes
                holder.rate = ""
            } else if (now - holder.sampleTime >= 650 && (row.bytes > holder.sampleBytes || now - holder.sampleTime >= 2500)) {
                val speed = (row.bytes - holder.sampleBytes) * 1000 / (now - holder.sampleTime)
                holder.rate = Formatter.formatShortFileSize(this@JianDownloadsActivity, speed) + "/s"
                if (speed > 0 && total != null && total > row.bytes) {
                    val seconds = (total - row.bytes - 1) / speed + 1
                    holder.rate += "  ·  剩余 " + android.text.format.DateUtils.formatElapsedTime(seconds)
                }
                holder.sampleTime = now
                holder.sampleBytes = row.bytes
            }
            val parts = metrics?.takeIf { it.parts > 0 }?.let { "分段 ${it.verified}/${it.parts}" }
            holder.speed.text = listOfNotNull(holder.rate.ifEmpty { null }, parts).joinToString("  ·  ")
            holder.speed.isVisible = holder.speed.text.isNotEmpty()
            holder.layout.progress(row.id, fraction ?: 0f, metrics, active || row.status == Status.PAUSED)
        }
    }

    private fun primaryAction(status: Status) = when (status) {
        Status.DOWNLOADING -> TaskAction.Pause
        Status.PAUSED -> TaskAction.Resume
        Status.FAILED -> TaskAction.Retry
        else -> null
    }

    private enum class TaskAction(val title: Int, val icon: Int, val request: RequestKind) {
        Pause(R.string.jian_downloads_pause, Icons.drawable.mozac_ic_pause_24, RequestKind.Pause),
        Resume(R.string.jian_downloads_resume, Icons.drawable.mozac_ic_play_fill_24, RequestKind.Resume),
        Retry(R.string.jian_downloads_retry, R.drawable.jian_chrome_reload, RequestKind.Retry),
    }

    private enum class RequestKind(val action: String, val feedback: Int, val unavailable: Int) {
        Pause(JianFetchDownloadService.ACTION_PAUSE, R.string.jian_downloads_pause_requested,
            R.string.jian_downloads_action_unavailable),
        Resume(JianFetchDownloadService.ACTION_RESUME, R.string.jian_downloads_resume_requested,
            R.string.jian_downloads_action_unavailable),
        Retry(JianFetchDownloadService.ACTION_TRY_AGAIN, R.string.jian_downloads_retry_requested,
            R.string.jian_downloads_retry_unavailable),
        Cancel(JianFetchDownloadService.ACTION_CANCEL, R.string.jian_downloads_cancel_requested,
            R.string.jian_downloads_cancel_unavailable);

        fun accepts(status: Status) = when (this) {
            Pause -> status == Status.DOWNLOADING
            Resume -> status == Status.PAUSED
            Retry -> status == Status.FAILED
            Cancel -> status.canCancelFromQueue()
        }
    }

    private class TransferRequest(val kind: RequestKind)

    private data class DownloadSearch(val active: Boolean = false, val query: String = "", val tab: Int = 0, val type: Int = 0, val sort: Int = 0)

    private data class DownloadRow(val id: String, val name: String?, val bytes: Long, val total: Long?, val status: Status,
        val http: Boolean, val category: Int, val created: Long, val source: String?, val requested: RequestKind? = null, val renaming: Boolean = false,
        val failure: DownloadFailureReason? = null, val merging: Boolean = false, val missing: Boolean = false)
    private object ProgressChanged

    companion object {
        private const val EXTRA_PRIVATE = "privateDownloads"
        private const val SEARCH_ACTIVE = "downloadSearchActive"
        private const val SEARCH_QUERY = "downloadSearchQuery"
        private const val SEARCH_TAB = "downloadSearchTab"
        private const val SEARCH_TYPE = "downloadSearchType"
        private const val SEARCH_SORT = "downloadSearchSort"

        private val REMOVABLE = setOf(Status.COMPLETED, Status.FAILED, Status.CANCELLED)
        private val DIFF = object : DiffUtil.ItemCallback<DownloadRow>() {
            override fun areItemsTheSame(oldItem: DownloadRow, newItem: DownloadRow) = oldItem.id == newItem.id

            override fun areContentsTheSame(oldItem: DownloadRow, newItem: DownloadRow) = oldItem == newItem

            override fun getChangePayload(oldItem: DownloadRow, newItem: DownloadRow): Any? =
                if (oldItem.copy(bytes = newItem.bytes, total = newItem.total) == newItem) ProgressChanged else null
        }

        fun open(context: Context, privateMode: Boolean) {
            context.startActivity(Intent(context, JianDownloadsActivity::class.java).putExtra(EXTRA_PRIVATE, privateMode))
        }
    }
}

private val downloadQueryWhitespace = Regex("[\\s\\p{Z}]+")

internal fun downloadFilenameFilter(query: String): (String) -> Boolean {
    if (query.isBlank()) return { true }
    val terms = query.split(downloadQueryWhitespace).filter(String::isNotEmpty)
    return { filename -> terms.all { filename.contains(it, ignoreCase = true) } }
}

internal fun downloadStatusTab(status: Status) = when (status) {
    Status.INITIATED, Status.DOWNLOADING, Status.PAUSED -> 1
    Status.COMPLETED -> 2
    Status.FAILED -> 3
    Status.CANCELLED -> -1
}
