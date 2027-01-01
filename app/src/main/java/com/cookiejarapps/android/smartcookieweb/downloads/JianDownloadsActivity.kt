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
import com.cookiejarapps.android.smartcookieweb.BrowserActivity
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
import mozilla.components.browser.state.selector.selectedTab
import mozilla.components.browser.state.state.SessionState
import mozilla.components.browser.state.state.content.DownloadState
import mozilla.components.browser.state.state.content.DownloadState.Status
import mozilla.components.feature.downloads.INTENT_EXTRA_DOWNLOAD_ID
import com.cookiejarapps.android.smartcookieweb.downloads.ac.JianFetchDownloadService
import com.cookiejarapps.android.smartcookieweb.downloads.ac.canCancelFromQueue
import com.cookiejarapps.android.smartcookieweb.downloads.ac.isHttpTransfer
import mozilla.components.lib.state.ext.flowScoped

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
            setBackgroundColor(android.graphics.Color.WHITE)
        }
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
            setCompoundDrawablesWithIntrinsicBounds(0, R.drawable.jian_dl_download, 0, 0)
            compoundDrawablePadding = dp(12)
            setPadding(dp(16), dp(16), dp(16), dp(16))
            accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE
            isVisible = false
        }
        content.addView(empty, FrameLayout.LayoutParams(-2, -2, Gravity.CENTER))
        heading = createHeading(savedQuery)
        root.addView(heading, -1, dp(52))
        setupControls()
        root.addView(content, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))

        setContentView(root)
        lifecycleScope.launch {
            repeatOnLifecycle(androidx.lifecycle.Lifecycle.State.STARTED) {
                showProgress.collectLatest { active ->
                    sampleSpeed()
                    if (!active) return@collectLatest
                    while (true) {
                        delay(1000)
                        sampleSpeed()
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
            "zip", "7z", "rar", "tar", "gz", "bz2", "xz" -> 5
            "avi", "ts", "m3u8" -> 1
            "mp3", "aac", "flac", "wav", "m4a", "ogg" -> 2
            "pdf", "doc", "docx", "xls", "xlsx", "txt", "ppt", "pptx", "epub" -> 3
            "jpg", "jpeg", "png", "gif", "webp", "heic", "avif" -> 4
            else -> 0
        }
    }

    private val tabLabels = listOf("全部", "传输中", "已完成", "失败")
    private val types = listOf("全部类型", "视频", "音频", "文档", "图片", "压缩包")
    private val sorts = listOf("最新优先", "最早优先", "名称", "大文件优先")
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

    private val ui by lazy { DownloadViews(this) }
    private val pages by lazy { DownloadPages(this) }
    private lateinit var totalRate: TextView
    private val rates = mutableMapOf<String, Long>()
    private var sampleBytes = emptyMap<String, Long>()
    private var sampleAt = 0L

    private fun sampleSpeed() {
        val now = android.os.SystemClock.elapsedRealtime()
        val elapsed = now - sampleAt
        val active = components.store.state.downloads.values.filter {
            it.private == privateMode && it.status == Status.DOWNLOADING
        }.associate { it.id to it.currentBytesCopied }
        rates.clear()
        if (elapsed > 0) active.forEach { (id, bytes) ->
            sampleBytes[id]?.let { rates[id] = (bytes - it).coerceAtLeast(0L) * 1000 / elapsed }
        }
        sampleAt = now
        sampleBytes = active
        val total = rates.values.sum()
        totalRate.text = if (total > 0) speed(total) else ""
        totalRate.isVisible = total > 0 && !searchState.value.active
    }

    private fun speed(bytes: Long) = Formatter.formatShortFileSize(this, bytes) + "/s"
    private fun iconFor(kind: Int) = when (kind) {
        1 -> R.drawable.jian_dl_movie
        2 -> R.drawable.jian_dl_sound
        3 -> R.drawable.jian_dl_doc
        4 -> R.drawable.jian_dl_photo
        else -> R.drawable.jian_dl_zip
    }

    private fun setupControls() {
        selection = ui.box().apply {
            isVisible = false
            setPadding(dp(6), 0, dp(6), 0)
            addView(ui.icon(R.drawable.jian_dl_close, "退出多选").apply {
                setOnClickListener { select(emptySet()) }
            }, dp(43), dp(44))
            addView(ui.text("", 20f).apply {
                setTypeface(null, Typeface.BOLD)
                setPadding(dp(6), 0, 0, 0)
                setSingleLine()
            }, LinearLayout.LayoutParams(0, -2, 1f))
            fun action(name: String, click: () -> Unit) {
                addView(ui.text(name, color = BLUE).apply {
                    setPadding(dp(10), 0, dp(10), 0)
                    setOnClickListener { click() }
                }, -2, dp(42))
            }
            action("反选") { select(rows.currentList.map { it.id }.toSet() - selected) }
            action("全选") { select(if (selected.size == rows.itemCount) emptySet() else rows.currentList.map { it.id }.toSet()) }
            addView(ui.icon(R.drawable.jian_dl_dots, "批量操作").apply {
                setOnClickListener { manage(it, selected.toList()) }
            }, dp(43), dp(44))
        }
        root.addView(selection, -1, dp(52))
        tabs = ui.box().apply { setPadding(dp(19), 0, dp(19), 0) }
        tabLabels.forEachIndexed { i, name ->
            if (i > 0) tabs.addView(View(this), LinearLayout.LayoutParams(0, 1, 1f))
            tabs.addView(ui.text(name).apply {
                setSingleLine()
                setOnClickListener {
                    if (searchState.value.tab != i) JianFeedback.tick(this)
                    searchState.value = searchState.value.copy(tab = i)
                    list.scrollToPosition(0)
                }
            }, -2, -1)
        }
        strip = android.widget.HorizontalScrollView(this).apply {
            isFillViewport = true
            isHorizontalScrollBarEnabled = false
            addView(tabs, -2, -1)
        }
        root.addView(strip, -1, dp(43))
        actionStrip = ui.box().apply { setPadding(dp(19), 0, 0, 0) }
        root.addView(android.widget.HorizontalScrollView(this).apply {
            isVisible = false
            isHorizontalScrollBarEnabled = false
            addView(actionStrip, -2, -1)
        }, -1, dp(43))
        root.addView(View(this).apply { setBackgroundColor(LINE) }, -1, dp(1))
    }

    private fun updateTabs(search: DownloadSearch, counts: List<Int>) {
        tabLabels.forEachIndexed { index, name ->
            val button = tabs.getChildAt(index * 2) as TextView
            val active = index == search.tab
            val caption = "$name ${counts[index]}"
            if (button.text.toString() == caption && button.isSelected == active) return@forEachIndexed
            button.isSelected = active
            button.text = android.text.SpannableString(caption).apply {
                setSpan(android.text.style.RelativeSizeSpan(12f / 14), name.length, length, 0)
                if (active) setSpan(android.text.style.StyleSpan(Typeface.BOLD), 0, name.length, 0)
            }
            button.setTextColor(if (active) 0xff142131.toInt() else 0xff697582.toInt())
            button.background = if (!active) null else android.graphics.drawable.LayerDrawable(
                arrayOf(android.graphics.drawable.ColorDrawable(BLUE))
            ).apply {
                setLayerHeight(0, dp(2))
                setLayerGravity(0, Gravity.BOTTOM or Gravity.FILL_HORIZONTAL)
            }
        }
    }

    private fun options(anchor: View) {
        ui.Menu().apply {
            item("下载文件夹", R.drawable.jian_dl_folder) { openFolder(DownloadFolder.location(this@JianDownloadsActivity)) }
            item("筛选与排序", R.drawable.jian_dl_sort) { filters() }
            item("下载设置", R.drawable.jian_dl_download) { downloadSettings() }
            show(anchor)
        }
    }

    private fun filters() {
        val state = searchState.value
        ui.Modal("筛选与排序").apply {
            fun option(name: String, icon: Int, active: Boolean, updated: DownloadSearch) {
                body.addView(ui.choice(name, icon, if (active) "✓" else "", if (active) BLUE else INK) {
                    dismiss()
                    searchState.value = updated
                    list.scrollToPosition(0)
                })
            }
            listOf(0, 1, 4, 3, 5, 2).forEach { i ->
                option(types[i], if (i == 0) R.drawable.jian_dl_folder else iconFor(i), state.type == i, state.copy(type = i))
            }
            ui.line(body)
            listOf(0, 3).forEach { i -> option(sorts[i], R.drawable.jian_dl_sort, state.sort == i, state.copy(sort = i)) }
            button("关闭")
            show()
        }
    }

    private fun downloadSettings() {
        ui.Modal("下载设置").apply {
            body.addView(ui.choice("保存位置", R.drawable.jian_dl_folder, folderLabel(DownloadFolder.location(this@JianDownloadsActivity))) {
                if (!privateMode && android.os.Build.VERSION.SDK_INT >= 29) {
                    dismiss()
                    folderSettings()
                }
            })
            pair("下载前确认", "已开启")
            button("关闭")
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
        actionStrip.removeAllViews()
        if (active) {
            val chosen = ids.mapNotNull(::available)
            batchActions(chosen).take(3).forEach { action ->
                actionStrip.addView(ui.text("${action.name} ${action.count}", color = BLUE).apply {
                    setPadding(0, 0, dp(22), 0)
                    setOnClickListener { action.run() }
                }, -2, -1)
            }
            if (actionStrip.childCount == 0) actionStrip.addView(ui.text("请勾选文件", color = MUTED))
        }
        (actionStrip.parent as View).isVisible = active
        (selection.getChildAt(3) as TextView).text = if (ids.isNotEmpty() && ids.size == rows.itemCount) "取消全选" else "全选"
        (selection.getChildAt(1) as TextView).text = "已选 ${ids.size} 项"
        if (active) WindowCompat.getInsetsController(window, root).hide(WindowInsetsCompat.Type.ime())
        rows.currentList.forEachIndexed { i, row ->
            if (changed.isEmpty() != ids.isEmpty() || (row.id in changed) != (row.id in ids)) rows.notifyItemChanged(i)
        }
    }

    private fun toggle(id: String) = select(if (id in selected) selected - id else selected + id)

    private fun createHeading(savedQuery: String?): View {
        val heading = ui.box()
        title = ui.text("下载", 20f).apply {
            setTypeface(null, Typeface.BOLD)
            setPadding(dp(6), 0, dp(13), 0)
            setSingleLine()
            setAccessibilityHeading(true)
        }
        totalRate = ui.text("", 12f, 0xff5d6b79.toInt()).apply {
            val arrow = getDrawable(R.drawable.jian_dl_download)?.mutate()?.apply {
                setTint(currentTextColor)
                setBounds(0, 0, dp(13), dp(13))
            }
            setCompoundDrawables(arrow, null, null, null)
            compoundDrawablePadding = dp(3)
            isVisible = false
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
            backgroundTintList = ColorStateList.valueOf(BLUE)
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
        val back = ui.icon(R.drawable.jian_dl_back, "返回")
        val search = ui.icon(R.drawable.jian_dl_search, "搜索下载")
        val clear = ui.icon(R.drawable.jian_dl_close, "清空搜索").apply {
            setOnClickListener { input.requestFocus(); input.text.clear() }
        }
        val more = ui.icon(R.drawable.jian_dl_dots, "下载菜单")
        more.setOnClickListener { options(it) }
        fun showSearch(show: Boolean) {
            back.setImageResource(if (show) R.drawable.jian_dl_close else R.drawable.jian_dl_back)
            heading.setPaddingRelative(dp(6), 0, dp(6), 0)
            totalRate.isVisible = !show && rates.values.sum() > 0
            more.isVisible = !show
            searchState.value = searchState.value.copy(show, if (show) input.text.toString() else "")
            title.isVisible = !show
            search.isVisible = !show
            heading.getChildAt(3).isVisible = !show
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
        heading.addView(back, dp(43), dp(44))
        heading.addView(title, -2, -2)
        heading.addView(totalRate, -2, -2)
        heading.addView(View(this), LinearLayout.LayoutParams(0, 1, 1f))
        heading.addView(input, LinearLayout.LayoutParams(0, dp(39), 1f))
        heading.addView(search, dp(43), dp(44))
        heading.addView(clear, dp(43), dp(44))
        heading.addView(more, dp(43), dp(44))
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
                    else !runCatching { utils.localUri(this@JianDownloadsActivity, file.name, file.directory) != null }.getOrDefault(false)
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
                showProgress.value = components.store.state.downloads.values.any { it.private == privateMode && it.status == Status.DOWNLOADING }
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

    private data class Action(val name: String, val icon: Int, val count: Int, val run: () -> Unit)

    private fun completed(tasks: List<DownloadState>) = tasks.filter {
        it.status == Status.COMPLETED && it.id !in unavailable.value
    }

    private fun batchActions(tasks: List<DownloadState>) = buildList {
        TaskAction.entries.forEach { action ->
            val targets = tasks.filter { it.isHttpTransfer() && action.request.accepts(it.status) }
            if (targets.isNotEmpty()) add(Action(getString(action.title), action.icon, targets.size) {
                select(emptySet())
                targets.forEach { requestTransfer(it.id, action.request) }
            })
        }
        val done = completed(tasks)
        if (done.isNotEmpty()) add(Action("分享", R.drawable.jian_dl_share, done.size) { share(done) })
    }

    private fun manage(anchor: View, ids: List<String>, single: Boolean = false) {
        val tasks = ids.mapNotNull(::available)
        val done = completed(tasks)
        val active = tasks.filter { it.isHttpTransfer() && it.status.canCancelFromQueue() }
        val deletable = done.filterNot { it.directoryPath.startsWith("content:") }
        val movable = done.filter { it.fileName != null }
        val modern = android.os.Build.VERSION.SDK_INT >= 29
        fun caption(label: String, count: Int) = if (single) label else "$label ($count)"
        ui.Menu().apply {
            if (single && done.isNotEmpty()) {
                val task = done.first()
                item("分享文件", R.drawable.jian_dl_share) { share(done) }
                if (task.fileName != null) item("重命名", R.drawable.jian_dl_edit) { showRename(task.id) }
            } else {
                batchActions(tasks).forEach { action ->
                    item(caption(action.name, action.count), action.icon, action = action.run)
                }
            }
            if (modern && movable.isNotEmpty()) item(caption("移动", movable.size), R.drawable.jian_dl_move) {
                showMove(movable)
            }
            if (single) {
                val task = tasks.singleOrNull() ?: return
                if (task.id in unavailable.value) item("重新检查文件", R.drawable.jian_dl_retry) {
                    checkFiles(completedFiles(components.store.state.downloads.values), task.id)
                }
                if (task.status == Status.COMPLETED || primaryAction(task.status) != null) divider()
                val link = JianDownloadHandoff.publicUrl(task.url, false)
                if (task.status == Status.COMPLETED)
                    item("重新下载", R.drawable.jian_dl_again, enabled = link != null) { again(task) }
                item("查看下载链接", R.drawable.jian_dl_link, enabled = link != null) { showLink(task) }
                val page = pages.page(task)
                item(if (page == null) "未记录来源网页" else "打开来源网页", R.drawable.jian_dl_globe, enabled = page != null) {
                    if (page != null) {
                        sourceTabId = components.tabsUseCases.addTab(page, selectTab = true,
                            parentId = components.store.state.selectedTabId)
                        finish()
                    }
                }
                if (active.isNotEmpty() || modern && deletable.isNotEmpty()) divider()
            }
            if (active.isNotEmpty()) item(caption("取消下载", active.size), R.drawable.jian_dl_close, danger = true) {
                confirmFiles(active, deleting = false)
            }
            if (modern && deletable.isNotEmpty()) item(caption("删除文件", deletable.size), R.drawable.jian_dl_trash, danger = true) {
                confirmFiles(deletable, deleting = true)
            }
            if (!single && batchActions(tasks).isEmpty() && active.isEmpty() && done.isEmpty())
                item("全选", R.drawable.jian_dl_select) { select(rows.currentList.map { it.id }.toSet()) }
            show(anchor, row = single)
        }
    }

    private fun confirmFiles(tasks: List<DownloadState>, deleting: Boolean) {
        val n = tasks.size
        ui.Modal(if (deleting) "删除 $n 个本地文件？" else "取消 $n 个下载任务？").apply {
            note(if (deleting) "下载记录也会移除，删除后无法恢复。" else "将停止传输并清除未下载完的内容。", size = 14f)
            val files = ui.box(true)
            tasks.forEach { files.addView(filename(it), -1, dp(29)) }
            body.addView(android.widget.ScrollView(context).apply { addView(files) }, -1, minOf(dp(220), dp(29) * n))
            button("返回")
            button(if (deleting) "删除文件" else "取消下载", RED) {
                if (deleting) remove(tasks)
                else {
                    select(emptySet())
                    tasks.forEach { requestTransfer(it.id, RequestKind.Cancel) }
                }
            }
            show()
        }
    }

    private fun filename(task: DownloadState) = ui.text(displayName(task.fileName), 15f).apply {
        typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
        setSingleLine()
        ellipsize = TextUtils.TruncateAt.MIDDLE
    }

    private fun showLink(task: DownloadState) {
        ui.Modal("下载链接").apply {
            body.addView(filename(task))
            note(task.url, BLUE, 14f).setTextIsSelectable(true)
            note("这是文件直链，打开后可能触发下载。查看原文请用「打开来源网页」。")
            button("关闭")
            button("复制链接", BLUE) {
                getSystemService(android.content.ClipboardManager::class.java)
                    .setPrimaryClip(android.content.ClipData.newPlainText("下载链接", task.url))
                if (android.os.Build.VERSION.SDK_INT < 33) message("已复制下载链接")
            }
            show()
        }
    }

    private fun message(text: String) = Snackbar.make(root, text, Snackbar.LENGTH_LONG).show()

    private fun again(task: DownloadState) {
        lifecycleScope.launch {
            val dir = components.downloadFileUtils.currentDownloadLocation
            val name = task.fileName ?: DownloadNames.suggestion(task.url, null, null, task.contentType)
            val dot = name.lastIndexOf('.').takeIf { it > 0 } ?: name.length
            val pending = components.store.state.downloads.values.mapNotNull { it.fileName }.toSet()
            val copyName = kotlinx.coroutines.withContext(Dispatchers.IO) {
                var n = 1
                var candidate: String
                do {
                    val suffix = " ($n)" + name.substring(dot)
                    candidate = name.take(dot).take((240 - suffix.length).coerceAtLeast(1)) + suffix
                    n++
                } while (candidate in pending || components.downloadFileUtils.fileExists(dir, candidate))
                candidate
            }
            ui.Modal("重新下载？").apply {
                body.addView(filename(task))
                note(listOfNotNull(sizeOf(task), downloadSourceHost(task.url)).joinToString(" · "))
                pair("保存为", copyName)
                pair("保存位置", folderLabel(dir))
                note("将新增一条下载任务，原有文件和任务都会保留。")
                button("取消")
                button("开始下载", BLUE) {
                    lifecycleScope.launch {
                        val taken = kotlinx.coroutines.withContext(Dispatchers.IO) {
                            components.downloadFileUtils.fileExists(dir, copyName)
                        }
                        if (taken || components.store.state.downloads.values.any { it.fileName == copyName } ||
                            dir != components.downloadFileUtils.currentDownloadLocation) {
                            again(task)
                            return@launch
                        }
                        val fresh = DownloadState(url = task.url, fileName = copyName, contentType = task.contentType,
                            private = task.private, referrerUrl = task.referrerUrl, directoryPath = dir)
                        pages.record(fresh, pages.page(task))
                        if (pages.hls(task.id)) {
                            MediaDownloads.enqueue(this@JianDownloadsActivity, fresh,
                                com.cookiejarapps.android.smartcookieweb.media.MediaSniffer.Kind.HLS)
                        } else {
                            components.store.dispatch(mozilla.components.browser.state.action.DownloadAction.AddDownloadAction(fresh))
                        }
                        searchState.value = DownloadSearch()
                        list.scrollToPosition(0)
                        message("已新建下载任务")
                    }
                }
                show()
            }
        }
    }

    private fun showDetails(anchor: View, id: String) {
        val task = currentDownload(id) ?: return
        val row = rows.currentList.firstOrNull { it.id == id } ?: return
        val done = row.status == Status.COMPLETED
        val failed = row.status == Status.FAILED
        val dialog = ui.Modal()
        with(dialog) {
            val header = ui.box()
            header.addView(ui.icon(iconFor(row.category), "", 0xff394857.toInt()), dp(32), dp(34))
            val labels = ui.box(true).apply { setPadding(dp(8), 0, dp(8), 0) }
            labels.addView(filename(task))
            val state = ui.text("", 12f, MUTED).apply { setPadding(0, dp(3), 0, 0) }
            labels.addView(state)
            header.addView(labels, LinearLayout.LayoutParams(0, -2, 1f))
            header.addView(ui.icon(R.drawable.jian_dl_close, "关闭").apply { setOnClickListener { dismiss() } }, dp(33), dp(34))
            body.addView(header, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(8) })
            ui.line(body)
            val metrics = TransferStats.read(this@JianDownloadsActivity, id, privateMode)
            state.text = when {
                row.missing -> "文件不可用"
                row.merging -> "正在校验"
                done -> "已完成"
                failed -> "失败"
                row.status == Status.PAUSED -> "已暂停"
                row.status == Status.INITIATED -> "等待下载"
                row.status == Status.CANCELLED -> "已取消"
                (metrics?.parts ?: 0) > 1 -> "${metrics?.parts} 段下载中"
                else -> "下载中"
            }
            val folder = folderLabel(task.directoryPath)
            if (done) {
                pair("文件大小", sizeOf(task))
                pair("完成时间", pages.time(id)?.let(::formatDate) ?: "未记录")
                body.addView(ui.choice("所在文件夹", R.drawable.jian_dl_folder, "$folder  ›") { openFolder(task.directoryPath) })
            } else if (failed || row.status == Status.CANCELLED) {
                if (failed) pair("失败原因", row.failure?.label?.let(::getString) ?: "未记录")
                pair("文件大小", sizeOf(task))
                pair("保存位置", folder)
            } else {
                val progress = pair("下载进度", "")
                val running = row.status == Status.DOWNLOADING && !row.merging
                val rate = if (running) pair("当前速度", "") else null
                val remaining = if (running) pair("预计剩余", "") else null
                pair("保存位置", folder)
                val ticking = lifecycleScope.launch {
                    while (true) {
                        val latest = currentDownload(id)
                        if (latest?.status != task.status) {
                            dismiss()
                            if (latest != null && anchor.isAttachedToWindow) showDetails(anchor, id)
                            break
                        }
                        val bytes = latest.currentBytesCopied
                        val total = latest.contentLength
                        val current = TransferStats.read(this@JianDownloadsActivity, id, privateMode)
                        val pct = transferFraction(bytes, total, current)?.let { "${(it * 100).toInt()}%" }
                        val size = listOfNotNull(sizeOf(bytes) ?: "0 B", sizeOf(total)).joinToString(" / ")
                        progress.text = listOfNotNull(size, pct).joinToString("　")
                        val perSecond = rates[id] ?: 0L
                        rate?.text = speed(perSecond)
                        remaining?.text = if (perSecond > 0 && total != null && total > bytes)
                            android.text.format.DateUtils.formatElapsedTime((total - bytes - 1) / perSecond + 1) else "估算中"
                        delay(1000)
                    }
                }
                setOnDismissListener { ticking.cancel() }
            }
            button("更多操作") { showTaskMenu(anchor, id) }
            val action = primaryAction(row.status)
            when {
                done && !row.missing -> button("打开文件", BLUE) { openDownload(id) }
                row.http && action != null -> button(getString(action.title), BLUE) { requestTransfer(id, action.request) }
                else -> button("知道了", BLUE)
            }
            show()
        }
    }

    private fun remove(tasks: List<DownloadState>) {
        select(emptySet())
        val locked = tasks.filter { available(it.id) == it }
        val ids = locked.map { it.id }.toSet()
        renamingIds.value += ids
        lifecycleScope.launch {
            var count = 0
            try {
                for (task in locked) {
                    if (currentDownload(task.id) != task) continue
                    if (!DownloadRenamer.deleteOwned(this@JianDownloadsActivity, components.store,
                            components.downloadFileUtils, task)) continue
                    if (currentDownload(task.id) != task) continue
                    components.downloadsUseCases.removeDownload(task.id, removeFromDisk = false)
                    count++
                }
            } finally {
                renamingIds.value -= ids
            }
            val msg = "已删除 $count 个文件"
            val skipped = tasks.size - count
            Snackbar.make(root, msg + if (skipped > 0) "，$skipped 项未处理，请检查文件或任务状态" else "",
                Snackbar.LENGTH_LONG).show()
        }
    }

    private fun share(tasks: List<DownloadState>) {
        val files = tasks.filter { available(it.id) == it }
        if (files.isEmpty()) return
        runCatching {
            val uris = ArrayList(files.map { task ->
                requireNotNull(fileIntent(task)?.data?.takeIf { it.scheme == "content" })
            })
            val multiple = uris.size > 1
            val send = Intent(if (multiple) Intent.ACTION_SEND_MULTIPLE else Intent.ACTION_SEND).apply {
                type = files.map { it.contentType }.distinct().singleOrNull() ?: "*/*"
                if (multiple) putParcelableArrayListExtra(Intent.EXTRA_STREAM, uris)
                else putExtra(Intent.EXTRA_STREAM, uris.first())
                clipData = android.content.ClipData.newRawUri("download", uris.first()).apply {
                    uris.drop(1).forEach { addItem(android.content.ClipData.Item(it)) }
                }
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            startActivity(Intent.createChooser(send, "分享文件"))
        }.onFailure { message(getString(R.string.jian_downloads_no_access)) }
    }

    private fun folderLabel(path: String): String = if (path.startsWith("content:")) {
        android.provider.DocumentsContract.getTreeDocumentId(android.net.Uri.parse(path)).substringAfter(':')
    } else path.trimEnd('/').substringAfterLast('/')

    private fun openFolder(path: String) {
        val folder = if (path.startsWith("content:")) {
            val tree = android.net.Uri.parse(path)
            android.provider.DocumentsContract.buildDocumentUriUsingTree(tree,
                android.provider.DocumentsContract.getTreeDocumentId(tree))
        } else android.provider.DocumentsContract.buildDocumentUri("com.android.externalstorage.documents",
            "primary:" + folderLabel(path))
        val intent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(folder, android.provider.DocumentsContract.Document.MIME_TYPE_DIR)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        runCatching { startActivity(intent) }.onFailure { message("无法打开文件夹 · " + folderLabel(path)) }
    }

    private fun fileIntent(task: DownloadState): Intent? {
        val files = components.downloadFileUtils
        if (publicFolders.drop(1).none { publicPath(it) == task.directoryPath })
            return files.createOpenFileIntent(task.fileName, task.directoryPath, task.contentType)
        val uri = files.localUri(this, task.fileName, task.directoryPath) ?: return null
        return Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, files.getSafeContentType(task.fileName, task.contentType, uri))
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
    }

    private fun showMove(tasks: List<DownloadState>) {
        ui.Modal("移动到").apply {
            note(if (tasks.size == 1) displayName(tasks.first().fileName) else "已选 ${tasks.size} 个已完成文件")
            var destination = ""
            button("取消")
            val confirm = button("移动到此处", BLUE) { moveFiles(tasks, destination) }
            val choices = ui.box(true)
            body.addView(choices)
            fun render() {
                choices.removeAllViews()
                publicFolders.forEach { folder ->
                    val current = tasks.all { it.directoryPath == publicPath(folder) }
                    val selected = folder == destination
                    val tail = if (selected) "✓" else if (current) "当前目录" else ""
                    choices.addView(ui.choice(folder, R.drawable.jian_dl_folder, tail, if (selected) BLUE else INK) {
                        destination = folder
                        render()
                    }.apply { minimumHeight = dp(43) })
                }
                confirm.isEnabled = destination.isNotEmpty() && tasks.any { it.directoryPath != publicPath(destination) }
                confirm.alpha = if (confirm.isEnabled) 1f else .5f
            }
            render()
            show()
        }
    }

    private fun moveFiles(tasks: List<DownloadState>, destination: String) {
        select(emptySet())
        val targets = tasks.filter { it.directoryPath != publicPath(destination) && available(it.id) == it }
        val ids = targets.map { it.id }.toSet()
        renamingIds.value += ids
        lifecycleScope.launch {
            var count = 0
            try {
                for (task in targets) {
                    if (DownloadRenamer.move(applicationContext, components.store, components.downloadFileUtils, task, destination))
                        count++
                }
            } finally {
                renamingIds.value -= ids
            }
            val skipped = targets.size - count
            message("已移动 $count 个文件" + if (skipped > 0) "，$skipped 项未移动，请检查文件名、类型或目录权限" else "")
        }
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
            val open = fileIntent(download)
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

    private fun formatDate(time: Long) = java.text.SimpleDateFormat("MM-dd HH:mm", java.util.Locale.getDefault())
        .format(java.util.Date(time))

    private fun sizeOf(bytes: Long?) = bytes?.takeIf { it > 0 }?.let { Formatter.formatShortFileSize(this, it) }
    private fun sizeOf(task: DownloadState) = sizeOf(task.contentLength) ?: sizeOf(task.currentBytesCopied) ?: "大小未知"

    private inner class RowView(val layout: TransferLayout) : RecyclerView.ViewHolder(layout) {
        val badge = android.widget.ImageView(this@JianDownloadsActivity).apply {
            scaleType = android.widget.ImageView.ScaleType.CENTER_INSIDE
        }
        val name = ui.text("", 14.3f).apply {
            typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
            setSingleLine()
            ellipsize = TextUtils.TruncateAt.MIDDLE
        }
        val details = ui.text("", 11.8f, MUTED).apply {
            setSingleLine()
            ellipsize = TextUtils.TruncateAt.END
        }
        val percent = ui.text("", 12.5f, 0xff20588f.toInt()).apply {
            gravity = Gravity.END or Gravity.CENTER_VERTICAL
            minWidth = dp(32)
            typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
        }
        val transfer = ui.icon(R.drawable.jian_dl_pause, "暂停", 0xff244769.toInt())
        val menu = ui.icon(R.drawable.jian_dl_dots, "文件菜单", 0xff617182.toInt())
        init {
            layout.gravity = Gravity.CENTER_VERTICAL
            layout.setPaddingRelative(dp(9), 0, dp(7), 0)
            layout.layoutParams = RecyclerView.LayoutParams(-1, dp(49))
            layout.addView(badge, dp(39), -1)
            val text = ui.box(true).apply {
                setPaddingRelative(dp(7), 0, dp(7), 0)
                addView(name, -1, dp(21))
                addView(details, -1, dp(17))
            }
            layout.addView(text, LinearLayout.LayoutParams(0, -2, 1f))
            layout.addView(percent, -2, -2)
            layout.addView(transfer, dp(39), dp(44))
            layout.addView(menu, dp(39), dp(44))
        }
    }

    private inner class DownloadRows : ListAdapter<DownloadRow, RowView>(DIFF) {
        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int) = RowView(TransferLayout(parent.context))

        override fun onBindViewHolder(holder: RowView, position: Int) = bindTask(holder, getItem(position), position)

        override fun onBindViewHolder(holder: RowView, position: Int, payloads: List<Any>) {
            val row = getItem(position)
            if (payloads.isNotEmpty() && payloads.all { it === ProgressChanged }) {
                bindProgress(holder, row)
            } else {
                onBindViewHolder(holder, position)
            }
        }

        private fun bindTask(holder: RowView, row: DownloadRow, position: Int) {
            val name = displayName(row.name)
            val source = row.source?.let(::displayHost)
            val description = source?.let { getString(R.string.jian_downloads_name_with_source, name, it) }
            val checked = row.id in selected
            holder.badge.setImageResource(if (checked) R.drawable.jian_dl_check else iconFor(row.category))
            holder.badge.imageTintList = ColorStateList.valueOf(if (checked) BLUE else 0xff394857.toInt())
            holder.layout.divider = when {
                position == 0 -> 0
                downloadStatusTab(getItem(position - 1).status) == 1 -> 2
                else -> 1
            }
            val height = dp(if (downloadStatusTab(row.status) == 1) 55 else 49)
            if (holder.layout.layoutParams.height != height) {
                holder.layout.layoutParams = RecyclerView.LayoutParams(-1, height)
            }
            holder.percent.setPadding(dp(2), 0, if (selected.isEmpty()) 0 else dp(14), 0)
            holder.name.text = name
            holder.name.contentDescription = description
            bindProgress(holder, row)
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
            holder.layout.setBackgroundColor(if (checked) 0xfff0f5fa.toInt() else android.graphics.Color.TRANSPARENT)
            holder.layout.setOnLongClickListener { toggle(row.id); true }
            holder.layout.setOnClickListener {
                if (selected.isNotEmpty()) {
                    JianFeedback.tick(it)
                    toggle(row.id)
                } else showDetails(holder.menu, row.id)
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
            val retry = if (active && row.requested == null)
                com.cookiejarapps.android.smartcookieweb.downloads.ac.DownloadRetry.waiting(row.id) else null
            val prefix = when {
                row.renaming -> "处理中"
                row.requested != null -> status
                retry != null -> getString(R.string.jian_downloads_reconnecting, retry)
                row.merging -> "正在校验文件"
                active -> rates[row.id]?.let(::speed) ?: status
                row.status == Status.FAILED -> if (row.failure != null) "下载失败 · $status" else status
                finished && !row.missing -> null
                else -> status
            }
            val date = if (finished && !row.missing) formatDate(pages.time(row.id) ?: row.created) else null
            val meta = listOfNotNull(prefix, if (row.merging) null else size, date).joinToString("　")
            holder.details.text = android.text.SpannableString(meta).apply {
                if (prefix != null && (active || row.status == Status.FAILED || row.missing)) {
                    setSpan(android.text.style.ForegroundColorSpan(if (active) 0xff255887.toInt() else RED), 0, prefix.length, 0)
                }
            }
            holder.percent.isVisible = downloadStatusTab(row.status) == 1 && percent != null
            holder.percent.text = percent
            holder.percent.setTextColor(if (row.status == Status.PAUSED) MUTED else 0xff20588f.toInt())
            holder.layout.progress(fraction, metrics, row.status, row.merging)
        }
    }

    private fun primaryAction(status: Status) = when (status) {
        Status.DOWNLOADING -> TaskAction.Pause
        Status.PAUSED -> TaskAction.Resume
        Status.FAILED -> TaskAction.Retry
        else -> null
    }

    private enum class TaskAction(val title: Int, val icon: Int, val request: RequestKind) {
        Pause(R.string.jian_downloads_pause, R.drawable.jian_dl_pause, RequestKind.Pause),
        Resume(R.string.jian_downloads_resume, R.drawable.jian_dl_play, RequestKind.Resume),
        Retry(R.string.jian_downloads_retry, R.drawable.jian_dl_retry, RequestKind.Retry),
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
        private var sourceTabId: String? = null

        fun canReturnFromSource(tab: SessionState?) =
            tab != null && tab.id == sourceTabId && !tab.content.canGoBack

        fun returnFromSource(activity: BrowserActivity?): Boolean {
            val tab = activity?.components?.store?.state?.selectedTab ?: return false
            if (!canReturnFromSource(tab)) return false
            sourceTabId = null
            activity.closeJianTabs(listOf(tab))
            open(activity, privateMode = false)
            return true
        }
        private const val SEARCH_ACTIVE = "downloadSearchActive"
        private const val SEARCH_QUERY = "downloadSearchQuery"
        private const val SEARCH_TAB = "downloadSearchTab"
        private const val SEARCH_TYPE = "downloadSearchType"
        private const val SEARCH_SORT = "downloadSearchSort"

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
