// SPDX-License-Identifier: Apache-2.0
package com.cookiejarapps.android.smartcookieweb.components.toolbar

import android.animation.AnimatorSet
import android.animation.ObjectAnimator
import android.animation.ValueAnimator
import android.app.Dialog
import android.content.Context
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.LayerDrawable
import android.content.res.ColorStateList
import android.text.Layout
import android.text.StaticLayout
import android.text.TextDirectionHeuristics
import android.text.TextUtils
import android.view.Gravity
import android.view.MotionEvent
import android.view.ViewConfiguration
import com.cookiejarapps.android.smartcookieweb.preferences.UserPreferences
import android.view.View
import android.view.ViewGroup
import android.view.Window
import android.view.WindowManager
import android.view.accessibility.AccessibilityNodeInfo
import android.widget.Button
import android.widget.FrameLayout
import android.widget.ImageButton
import android.widget.LinearLayout
import android.widget.Toast
import androidx.core.content.ContextCompat
import androidx.core.view.ViewCompat
import androidx.core.view.accessibility.AccessibilityNodeInfoCompat.AccessibilityActionCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.doOnNextLayout
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.PagerSnapHelper
import androidx.recyclerview.widget.RecyclerView
import com.cookiejarapps.android.smartcookieweb.R
import kotlin.math.ceil
import kotlin.math.max

/** Inset-safe bottom sheet with a fixed footer. */
internal class JianToolPanel(
    context: Context,
    private val currentTools: () -> List<Tool>,
    private val currentPageControls: () -> List<Tool>,
    private val isPrivate: () -> Boolean,
    private val onSettings: () -> Unit,
    private val onExit: () -> Unit,
    private val onVisibilityChanged: (Boolean) -> Unit = {},
) : Dialog(context) {
    data class Tool(
        val key: String,
        val label: String,
        val icon: Int,
        val enabled: Boolean = true,
        val selected: Boolean = false,
        val toggle: Boolean = false,
        val longAction: (() -> Unit)? = null,
        val longActionLabel: Int? = null,
        val page: Int = 0,
        val stateDescription: Int? = null,
        // Set the stable widest label when real states have different lengths.
        val layoutLabel: String? = null,
        val keepOpenOnToggle: Boolean = false,
        val action: () -> Unit
    )

    private val root = FrameLayout(context)
    private val sheet = LinearLayout(context)
    private var tools: List<Tool> = emptyList()
    private var pager: RecyclerView? = null
    private var pageSnap: PagerSnapHelper? = null
    private var currentPage = 0
    private var pages = 1
    private var pageItems: List<List<Tool>> = emptyList()
    private var indicator: MenuPageIndicator? = null
    private val footerButtons = mutableMapOf<String, ImageButton>()
    private val footerBound = mutableMapOf<String, Tool>()
    private var geometry = ""
    private var rebuildPending = false
    private var animateOpening = false
    private var reportedVisible = false
    private val lastKeepOpenClick = mutableMapOf<String, Long>()
    private val rebuild = Runnable {
        rebuildPending = false
        layoutPanel()
    }

    init {
        requestWindowFeature(Window.FEATURE_NO_TITLE)
        setContentView(root)
        root.setOnClickListener { dismiss() }
        sheet.isClickable = true
        sheet.background = JianChromeStyle.shape(context,
            JianChromeStyle.color(context, R.color.jian_browser_surface), 24).apply {
            val radius = dp(24).toFloat()
            cornerRadii = floatArrayOf(radius, radius, radius, radius, 0f, 0f, 0f, 0f)
        }
        root.addView(sheet, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM))
        ViewCompat.setAccessibilityPaneTitle(sheet, context.getString(R.string.jian_browser_tools))
        root.addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ -> scheduleLayout() }
        ViewCompat.setOnApplyWindowInsetsListener(root) { view, insets ->
            val safe = insets.getInsets(WindowInsetsCompat.Type.systemBars()
                or WindowInsetsCompat.Type.displayCutout() or WindowInsetsCompat.Type.ime())
            view.setPadding(safe.left, safe.top, safe.right, safe.bottom)
            scheduleLayout()
            WindowInsetsCompat.CONSUMED
        }
        setOnDismissListener {
            finishMove(false)
            root.removeCallbacks(rebuild)
            rebuildPending = false
            pageSnap?.attachToRecyclerView(null)
            pageSnap = null
            pager?.adapter = null
            pager = null
            footerButtons.clear()
            footerBound.clear()
            publishVisibility()
        }
    }

    private fun publishVisibility() {
        val visible = isShowing
        if (visible != reportedVisible) {
            reportedVisible = visible
            onVisibilityChanged(visible)
        }
    }

    fun showTools(value: List<Tool>) {
        animateOpening = android.animation.ValueAnimator.areAnimatorsEnabled()
        lastKeepOpenClick.clear()
        tools = value
        pageItems = emptyList()
        currentPage = 0
        geometry = ""
        sheet.removeAllViews()
        footerButtons.clear()
        footerBound.clear()
        window?.apply {
            if (isPrivate()) addFlags(WindowManager.LayoutParams.FLAG_SECURE)
            else clearFlags(WindowManager.LayoutParams.FLAG_SECURE)
        }
        JianFeedback.panel(window)
        show()
        window?.apply {
            setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
            setLayout(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
            addFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND)
            setDimAmount(if (context.resources.getBoolean(R.bool.jian_wide_window)) 0.18f else 0.32f)
            setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE)
            WindowCompat.setDecorFitsSystemWindows(this, false)
            WindowCompat.getInsetsController(this, root).apply {
                isAppearanceLightStatusBars = context.resources.getBoolean(R.bool.jian_light_bars)
                isAppearanceLightNavigationBars = context.resources.getBoolean(R.bool.jian_light_bars)
            }
        }
        ViewCompat.requestApplyInsets(root)
        scheduleLayout()
        publishVisibility()
    }

    fun updateTools(value: List<Tool>) {
        val previous = tools
        tools = value
        if (!isShowing) return
        updateFooter()
        if (isPrivate()) window?.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        val layoutChanged = previous.size != value.size || value.indices.any { index ->
            menuToolStructureChanged(previous[index], value[index])
        }
        if (layoutChanged) {
            finishMove(false)
            geometry = ""
            scheduleLayout()
            return
        }
        if (geometry.isEmpty()) return
        val adapter = pager?.adapter ?: return
        val changedKeys = value.indices.mapNotNull { index ->
            val before = previous[index]
            val after = value[index]
            after.key.takeIf { menuToolStateChanged(before, after) }
        }.toSet()
        if (changedKeys.isEmpty()) return
        val change = ToolStateChange(changedKeys)
        pageItems.forEachIndexed { index, page ->
            if (page.any { it.key in changedKeys }) adapter.notifyItemChanged(index, change)
        }
    }

    private fun dp(value: Int) = JianChromeStyle.dp(context, value)

    private fun scheduleLayout() {
        if (!rebuildPending && isShowing) {
            rebuildPending = true
            root.post(rebuild)
        }
    }

    private fun layoutPanel() {
        if (!isShowing) return
        val wide = context.resources.getBoolean(R.bool.jian_wide_window)
        val usableWidth = root.width - root.paddingLeft - root.paddingRight
        val width = if (wide) minOf(usableWidth - dp(16), dp(408)) else usableWidth
        val edgeMargin = if (wide) dp(8) else 0
        val available = root.height - root.paddingTop - root.paddingBottom - 2 * edgeMargin
        if (width <= 0 || available <= 0) return
        val signature = "$wide/$width/$available/${context.resources.configuration.fontScale}/${root.layoutDirection}"
        if (signature == geometry) return
        val preferredCap = (available * 0.55).toInt()
        val paint = menuButton().paint
        val font = paint.fontMetricsInt
        val twoLines = font.bottom - font.top + ceil(paint.fontSpacing.toDouble()).toInt()
        val normalRow = max(dp(76), dp(JianChromeStyle.badgeSize(false)) + dp(4) + 2 * dp(1) + twoLines)
        val dividerHeight = dp(1).coerceAtLeast(1)
        val pagerIndicatorHeight = dp(12)
        val touchSize = dp(48)
        val footerColumns = menuFooterColumns(width, touchSize)
        val footerRows = 4 / footerColumns
        val standardFooter = dp(56) * footerRows
        val standardPadding = dp(10)
        val standardFixedHeight = standardFooter + standardPadding + pagerIndicatorHeight + dividerHeight
        val needsCompact = preferredCap < normalRow + standardFixedHeight
        val compactRow = max(touchSize, twoLines + dp(4))
        val compactRows = compactMenuRows(compactRow, touchSize * footerRows + dividerHeight, preferredCap)
        val maxRows = if (width > available) 2 else 3
        val minimumPanelWidth = touchSize * 3
        val labels = tools.flatMap { listOfNotNull(it.label, it.layoutLabel) }
        val textDirection = if (root.layoutDirection == View.LAYOUT_DIRECTION_RTL) {
            TextDirectionHeuristics.FIRSTSTRONG_RTL
        } else TextDirectionHeuristics.FIRSTSTRONG_LTR
        fun columnsThatFit(pagerWidth: Int, compact: Boolean): Int {
            val minimumTileWidth = dp(if (compact) 90 else 64)
            val contentInsets = 2 * dp(4) + if (compact) dp(JianChromeStyle.badgeSize(true)) + dp(6) else 0
            return (4 downTo 2).firstOrNull { columns ->
                val tileWidth = pagerWidth / columns
                fun fits(label: String, labelWidth: Int): Boolean {
                    if (labelWidth <= 0) return false
                    val layout = StaticLayout.Builder.obtain(label, 0, label.length, paint, labelWidth)
                        .setBreakStrategy(Layout.BREAK_STRATEGY_SIMPLE)
                        .setHyphenationFrequency(Layout.HYPHENATION_FREQUENCY_NONE)
                        .setTextDirection(textDirection)
                        .setMaxLines(2)
                        .build()
                    return layout.lineCount in 1..2 && layout.getLineEnd(layout.lineCount - 1) == label.length &&
                        (0 until layout.lineCount).all { line -> layout.getLineMax(line) <= labelWidth }
                }
                tileWidth >= minimumTileWidth && labels.all { fits(it, tileWidth - contentInsets) }
            } ?: 1
        }
        val canGainRow = maxRows == 2 && compactRows == 2 && preferredCap < 2 * normalRow + standardFixedHeight
        val compactColumns = if (needsCompact || canGainRow) columnsThatFit(width, compact = true) else 0
        val compact = needsCompact || compactColumns >= 2
        val footerItemHeight = if (compact) touchSize else dp(56)
        val footer = footerItemHeight * footerRows
        val paddingTop = if (compact) 0 else standardPadding
        val sidePadding = minOf(paddingTop, ((width - maxOf(minimumPanelWidth, footerColumns * touchSize)) / 2).coerceAtLeast(0))
        val pagerWidth = width - sidePadding * 2
        val columns = when {
            pagerWidth < touchSize * 5 -> 1
            compact -> compactColumns
            else -> columnsThatFit(pagerWidth, compact = false)
        }
        val verticalList = columns == 1
        val compactTiles = compact || verticalList
        val rowHeight = if (compactTiles) compactRow else normalRow
        val wideRows = if (wide && !verticalList) wideMenuRows(
            tools.size, columns, rowHeight, footer + dividerHeight + paddingTop, available,
        ) else null
        val indicatorHeight = if (compact || verticalList || wideRows != null) 0 else pagerIndicatorHeight
        val fixedHeight = footer + dividerHeight + indicatorHeight + paddingTop
        val threeRowHeight = rowHeight * 3 + fixedHeight
        val portraitGridFits = !compact && maxRows == 3 && threeRowHeight <= (available * 0.65).toInt() &&
            columns >= 3
        val rowBudget = if (portraitGridFits) max(preferredCap, threeRowHeight) else preferredCap
        val toolGroups = tools.groupBy { it.page }.toSortedMap().values
        val contentRows = (toolGroups.maxOfOrNull { (it.size + columns - 1) / columns } ?: 1).coerceAtLeast(1)
        val rows = when {
            verticalList -> 1
            wideRows != null -> wideRows
            compact -> minOf(compactRows, contentRows)
            else -> ((rowBudget - fixedHeight) / rowHeight).coerceIn(1, minOf(maxRows, contentRows))
        }
        val toolAreaHeight = if (verticalList) singleColumnMenuHeight(
            rowHeight, tools.size, rowBudget - fixedHeight, available - fixedHeight,
        ) else rowHeight * rows
        val height = toolAreaHeight + fixedHeight
        if (height > available || toolAreaHeight < rowHeight || pagerWidth < minimumPanelWidth) {
            dismiss()
            Toast.makeText(context, R.string.jian_browser_space_needed, Toast.LENGTH_SHORT).show()
            return
        }
        val slots = columns * rows
        geometry = signature
        val oldPager = pager
        val previousListPosition = (oldPager?.layoutManager as? LinearLayoutManager)
            ?.takeIf { it.orientation == RecyclerView.VERTICAL }
            ?.findFirstVisibleItemPosition()?.takeIf { it != RecyclerView.NO_POSITION }
        val previousPage = previousListPosition ?: currentPage
        val previousKeys = pageItems.getOrNull(previousPage).orEmpty().map { it.key }
        val focused = sheet.findFocus()?.takeUnless { it.isInTouchMode }
        val focusedPage = focused?.let { oldPager?.findContainingViewHolder(it) as? Page }
        val focusedKey = focusedPage?.buttons?.entries?.firstOrNull { it.value === focused }?.key
        val focusedFooter = footerButtons.entries.firstOrNull { it.value === focused }?.key
        val preferredKey = focusedKey?.takeIf { key ->
            tools.any { it.key == key && it.enabled }
        }
        // Keep normal phone pages. A tight grid must not strand a tool on its own page.
        pageItems = if (wideRows != null || toolGroups.any { it.size > slots }) {
            tools.chunked(slots)
        } else toolGroups.toList()
        pages = max(1, pageItems.size)
        fun pageFor(key: String): Int? = pageItems.indexOfFirst { page -> page.any { it.key == key } }.takeIf { it >= 0 }
        currentPage = (preferredKey?.let(::pageFor) ?: previousKeys.firstNotNullOfOrNull(::pageFor) ?: previousPage)
            .coerceIn(0, pages - 1)
        finishMove(false)
        sheet.removeAllViews()
        sheet.orientation = LinearLayout.VERTICAL
        sheet.setPadding(sidePadding, paddingTop, sidePadding, 0)
        if (wide) {
            val edge = if (UserPreferences(context).shouldUseBottomToolbar) Gravity.BOTTOM else Gravity.TOP
            sheet.background = JianChromeStyle.shape(context, context.getColor(R.color.jian_browser_surface), 20)
            sheet.layoutParams = FrameLayout.LayoutParams(width, height, Gravity.END or edge).apply {
                marginEnd = edgeMargin
                topMargin = edgeMargin
                bottomMargin = edgeMargin
            }
        } else {
            sheet.layoutParams = FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, height, Gravity.BOTTOM)
        }
        if (animateOpening && wide) {
            val bottom = UserPreferences(context).shouldUseBottomToolbar
            sheet.pivotX = if (root.layoutDirection == View.LAYOUT_DIRECTION_RTL) 0f else width.toFloat()
            sheet.pivotY = if (bottom) height.toFloat() else 0f
            sheet.scaleX = 0.94f
            sheet.scaleY = 0.94f
            sheet.alpha = 0.5f
            sheet.animate().alpha(1f).scaleX(1f).scaleY(1f).setDuration(170L)
                .setInterpolator(android.view.animation.DecelerateInterpolator()).start()
        }
        animateOpening = false
        val recycler = RecyclerView(context).apply {
            id = View.generateViewId()
            layoutManager = LinearLayoutManager(context, if (verticalList) RecyclerView.VERTICAL else RecyclerView.HORIZONTAL, false)
            isVerticalScrollBarEnabled = verticalList
            isNestedScrollingEnabled = false
            overScrollMode = View.OVER_SCROLL_NEVER
            itemAnimator = null
            adapter = Pages(columns, rows, rowHeight, pagerWidth, compactTiles, verticalList)
        }
        pageSnap?.attachToRecyclerView(null)
        pager?.adapter = null
        pager = recycler
        pageSnap = if (verticalList) null else PagerSnapHelper().also { it.attachToRecyclerView(recycler) }
        if (!verticalList) recycler.addOnScrollListener(object : RecyclerView.OnScrollListener() {
            override fun onScrolled(view: RecyclerView, dx: Int, dy: Int) {
                if (view !== pager || view.width <= 0) return
                val child = view.getChildAt(0) ?: return
                val index = view.getChildAdapterPosition(child)
                if (index == RecyclerView.NO_POSITION || child.width == 0) return
                val start = if (view.layoutDirection == View.LAYOUT_DIRECTION_RTL) view.width - child.right else child.left
                indicator?.show(pages, index - start.toFloat() / child.width)
            }

            override fun onScrollStateChanged(view: RecyclerView, state: Int) {
                if (view !== pager) return
                if (state == RecyclerView.SCROLL_STATE_IDLE) settlePage(view)
            }
        })
        sheet.addView(recycler, LinearLayout.LayoutParams(pagerWidth, toolAreaHeight))
        indicator = if (indicatorHeight > 0) MenuPageIndicator(context).apply {
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
            sheet.addView(this, LinearLayout.LayoutParams(pagerWidth, indicatorHeight))
        } else null
        sheet.addView(View(context).apply {
            setBackgroundColor(context.getColor(R.color.jian_browser_menu_divider))
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
        }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dividerHeight).apply {
            marginStart = dp(8)
            marginEnd = dp(8)
        })
        footerButtons.clear()
        footerBound.clear()
        val actions = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        footerTools().chunked(footerColumns).forEach { row ->
            val controls = LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER
            }
            val centered = footerColumns == 4
            val edgeWidth = if (centered) menuFooterEdgeWidth(pagerWidth, touchSize, dp(72)) else 0
            row.forEachIndexed { index, tool ->
                // The equal flexible gaps isolate the navigation pair without shrinking touch targets.
                if (centered && (index == 1 || index == 3)) {
                    controls.addView(View(context).apply {
                        importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
                    }, LinearLayout.LayoutParams(0, footerItemHeight, 1f))
                }
                val button = JianChromeStyle.icon(context, tool.icon, tool.label, iconSize = 26) {
                    clickFooter(tool.key)
                }
                button.tag = tool.key
                footerButtons[tool.key] = button
                val params = if (centered) {
                    val buttonWidth = if (index == 0 || index == 3) edgeWidth else touchSize
                    LinearLayout.LayoutParams(buttonWidth, footerItemHeight)
                } else LinearLayout.LayoutParams(0, footerItemHeight, 1f)
                controls.addView(button, params)
            }
            actions.addView(controls, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, footerItemHeight))
        }
        updateFooter()
        sheet.addView(actions, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, footer))
        val restoredPage = currentPage
        (recycler.layoutManager as LinearLayoutManager).scrollToPositionWithOffset(restoredPage, 0)
        if (focusedKey != null || focusedFooter != null) recycler.doOnNextLayout {
            if (!isShowing || pager !== recycler || currentPage != restoredPage ||
                recycler.isInTouchMode || recycler.scrollState != RecyclerView.SCROLL_STATE_IDLE
            ) {
                return@doOnNextLayout
            }
            val page = recycler.findViewHolderForAdapterPosition(restoredPage) as? Page
            val target = when {
                focusedFooter != null -> actions.findViewWithTag<View>(focusedFooter)?.takeIf { it.isEnabled }
                else -> focusedKey?.let { page?.buttons?.get(it) }?.takeIf { it.isEnabled }
            }
            val fallback = pageItems.getOrNull(restoredPage)?.firstNotNullOfOrNull { tool ->
                page?.buttons?.get(tool.key)?.takeIf { it.isEnabled }
            }
            (target ?: fallback ?: actions.findViewWithTag<View>("footer-settings"))?.requestFocus()
        }
        if (!verticalList) updatePageLabel()
    }

    private fun footerTools(): List<Tool> = listOf(
        Tool("footer-exit", context.getString(R.string.jian_browser_exit), R.drawable.jian_chrome_exit, action = onExit)
    ) + currentPageControls() + listOf(
        Tool("footer-settings", context.getString(R.string.jian_browser_settings), R.drawable.jian_chrome_settings, action = onSettings)
    )

    private fun updateFooter() {
        if (footerButtons.isEmpty()) return
        footerTools().forEach { tool ->
            val button = footerButtons[tool.key] ?: return@forEach
            val before = footerBound[tool.key]
            footerBound[tool.key] = tool
            button.isEnabled = tool.enabled
            if (before?.icon != tool.icon) {
                ContextCompat.getDrawable(context, tool.icon)?.let { source ->
                    button.setImageDrawable(LayerDrawable(arrayOf(source)).apply {
                        setLayerSize(0, dp(26), dp(26))
                        setLayerGravity(0, Gravity.CENTER)
                    })
                }
            }
            button.imageTintList = if (tool.enabled && tool.selected)
                ColorStateList.valueOf(context.getColor(R.color.jian_browser_focus))
            else JianChromeStyle.ink(context)
            button.contentDescription = tool.label
            button.tooltipText = tool.label
            if (before != null && menuToolShouldAnimate(before, tool) && button.isAttachedToWindow &&
                ValueAnimator.areAnimatorsEnabled()) {
                button.animate().cancel()
                button.scaleX = .9f
                button.scaleY = .9f
                button.animate().scaleX(1f).scaleY(1f).setDuration(180L).start()
            }
            val allowLong = tool.enabled && tool.longAction != null
            button.setOnLongClickListener(if (allowLong) View.OnLongClickListener {
                val current = currentFooterTool(tool.key) ?: return@OnLongClickListener true
                val action = current.longAction ?: return@OnLongClickListener true
                dismiss()
                action()
                true
            } else null)
            button.isLongClickable = allowLong
            val accessibilityAction = AccessibilityActionCompat.ACTION_LONG_CLICK
            if (allowLong && tool.longActionLabel != null) {
                ViewCompat.replaceAccessibilityAction(button, accessibilityAction, context.getString(tool.longActionLabel)) { host, _ ->
                    host.performLongClick()
                }
            } else ViewCompat.removeAccessibilityAction(button, accessibilityAction.id)
        }
    }

    private fun currentFooterTool(key: String): Tool? {
        val shown = footerBound[key]
        val live = footerTools().firstOrNull { it.key == key }
        if (shown == null || live == null || !menuToolClickStillMatches(shown, live)) {
            updateFooter()
            return null
        }
        return live
    }

    private fun clickFooter(key: String) {
        val tool = currentFooterTool(key) ?: return
        val keepOpen = menuToolShouldKeepOpen(tool)
        if (keepOpen) {
            val now = android.os.SystemClock.elapsedRealtime()
            if (menuToolClickWithinTransition(lastKeepOpenClick[key], now)) return
            lastKeepOpenClick[key] = now
            JianFeedback.tick(sheet)
        } else dismiss()
        tool.action()
        if (keepOpen && isShowing) updateTools(currentTools())
    }

    private fun updatePageLabel() {
        ViewCompat.setStateDescription(pager ?: return,
            context.getString(R.string.jian_browser_page, currentPage + 1, pages))
        indicator?.show(pages, currentPage.toFloat())
    }

    private fun settlePage(recycler: RecyclerView) {
        if (!isShowing || recycler !== pager || recycler.scrollState != RecyclerView.SCROLL_STATE_IDLE) return
        val layout = recycler.layoutManager ?: return
        val snap = pageSnap ?: return
        val view = snap.findSnapView(layout) ?: return
        if (snap.calculateDistanceToFinalSnap(layout, view)?.any { it != 0 } == true) return
        val position = recycler.getChildAdapterPosition(view)
        if (position !in pageItems.indices) return
        if (position != currentPage) JianFeedback.tick(recycler)
        currentPage = position
        updatePageLabel()
    }

    private inner class Pages(private val columns: Int, private val rows: Int,
        private val rowHeight: Int, private val pageWidthPx: Int, private val compact: Boolean,
        private val verticalList: Boolean,
    ) : RecyclerView.Adapter<Page>() {
        override fun getItemCount() = pages
        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): Page = Page(LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            // The new View's width is still zero inside apply; use the measured page budget.
            layoutParams = RecyclerView.LayoutParams(this@Pages.pageWidthPx, rowHeight * rows)
        })

        override fun onBindViewHolder(holder: Page, position: Int) {
            holder.buttons.values.forEach { cancelToolMotion(it) }
            holder.content.removeAllViews()
            holder.buttons.clear()
            repeat(rows) { rowIndex ->
                val row = LinearLayout(context)
                repeat(columns) { column ->
                    val slot = rowIndex * columns + column
                    val key = pageItems.getOrNull(position)?.getOrNull(slot)?.key
                    val tool = tools.firstOrNull { it.key == key }
                    val button = when {
                        tool != null -> toolButton(tool, compact).also {
                            if (verticalList) it.gravity = Gravity.START or Gravity.CENTER_VERTICAL
                            holder.buttons[tool.key] = it
                        }
                        else -> View(context)
                    }
                    row.addView(button, LinearLayout.LayoutParams(0, rowHeight, 1f))
                }
                holder.content.addView(row, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, rowHeight))
            }
        }

        override fun onBindViewHolder(holder: Page, position: Int, payloads: List<Any>) {
            if (payloads.isEmpty() || payloads.any { it !is ToolStateChange }) {
                onBindViewHolder(holder, position)
                return
            }
            val keys = payloads.filterIsInstance<ToolStateChange>().flatMapTo(mutableSetOf()) { it.keys }
            tools.forEach { tool ->
                if (tool.key in keys) holder.buttons[tool.key]?.let { updateToolButton(it, tool, compact, animate = true) }
            }
        }

        override fun onViewDetachedFromWindow(holder: Page) {
            holder.buttons.values.forEach { cancelToolMotion(it) }
            super.onViewDetachedFromWindow(holder)
        }

        override fun onViewRecycled(holder: Page) {
            holder.buttons.values.forEach { cancelToolMotion(it) }
            super.onViewRecycled(holder)
        }
    }

    private fun currentTool(shown: Tool): Tool? {
        val liveTools = currentTools()
        val current = liveTools.firstOrNull { it.key == shown.key }
        if (current != null && menuToolClickStillMatches(shown, current)) return current

        updateTools(liveTools)
        Toast.makeText(context, R.string.jian_toolbox_action_changed, Toast.LENGTH_SHORT).show()
        return null
    }

    private var touching = false
    private var downX = 0f
    private var downY = 0f
    private var held: Tool? = null
    private var ghost: View? = null
    private var originButton: ToolButton? = null
    private var target: ToolButton? = null
    private var moving = false
    private var edge = 0
    private val flip = Runnable {
        val next = currentPage + edge
        if (moving && next in pageItems.indices) {
            clearTarget()
            pager?.scrollToPosition(next)
            JianFeedback.tick(sheet)
            currentPage = next
            updatePageLabel()
        }
    }

    private fun beginMove(button: ToolButton, tool: Tool) {
        held = tool
        pager?.requestDisallowInterceptTouchEvent(true)
        originButton = button
        button.isPressed = false
        cancelToolMotion(button)
        button.alpha = 0f
        ghost = toolButton(tool, button.compoundDrawablesRelative[0] != null).apply {
            background = null
            scaleX = 1.09f
            scaleY = 1.09f
            val accent = context.getColor(R.color.jian_browser_focus)
            setTextColor(accent)
            compoundDrawables.filterNotNull().forEach { it.setTint(accent) }
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
            val pos = IntArray(2)
            button.getLocationInWindow(pos)
            root.overlay.add(this)
            measure(View.MeasureSpec.makeMeasureSpec(button.width, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(button.height, View.MeasureSpec.EXACTLY))
            layout(pos[0], pos[1], pos[0] + button.width, pos[1] + button.height)
        }
    }

    private fun clearTarget() {
        if (target !== originButton) target?.alpha = 1f
        target = null
    }

    private fun trackMove(x: Float, y: Float) {
        val list = pager ?: return
        if (!moving && kotlin.math.hypot(x - downX, y - downY) < ViewConfiguration.get(context).scaledTouchSlop) return
        moving = true
        ghost?.apply { translationX = x - downX; translationY = y - downY }
        clearTarget()
        val pos = IntArray(2)
        list.getLocationInWindow(pos)
        val localX = x - pos[0]
        val localY = y - pos[1]
        val page = list.findChildViewUnder(localX, localY)?.let { list.getChildViewHolder(it) as? Page }
        val direction = when {
            page == null || pageSnap == null -> 0
            localX < dp(24) -> -1
            localX > list.width - dp(24) -> 1
            else -> 0
        } * if (list.layoutDirection == View.LAYOUT_DIRECTION_RTL) -1 else 1
        if (edge != direction) {
            root.removeCallbacks(flip)
            edge = direction
            if (edge != 0) root.postDelayed(flip, 450)
        }
        target = page?.buttons?.values?.firstOrNull {
            it.getLocationInWindow(pos)
            x >= pos[0] && x < pos[0] + it.width && y >= pos[1] && y < pos[1] + it.height
        }
        if (target !== originButton) target?.let {
            cancelToolMotion(it)
            it.alpha = 0.25f
        }
    }

    private fun finishMove(commit: Boolean) {
        val tool = held ?: return
        held = null
        root.removeCallbacks(flip)
        edge = 0
        ghost?.let { root.overlay.remove(it) }
        ghost = null
        originButton?.alpha = 1f
        originButton = null
        pager?.requestDisallowInterceptTouchEvent(false)
        val destination = target?.let { button -> tools.firstOrNull { it.key == button.tag } }
        clearTarget()
        val dragged = moving
        moving = false
        if (!commit) return
        if (!dragged) {
            if (tool.longAction != null) currentTool(tool)?.longAction?.let { dismiss(); it() }
            return
        }
        if (destination == null || destination.key == tool.key) return
        val keys = tools.map { it.key }.toMutableList()
        val index = keys.indexOf(destination.key)
        if (!keys.remove(tool.key)) return
        keys.add(index, tool.key)
        val prefs = context.getSharedPreferences("jian_menu", Context.MODE_PRIVATE)
        val old = prefs.getString("order", null)?.split(',').orEmpty()
        for ((slot, key) in old.withIndex()) if (key !in keys) keys.add(minOf(slot, keys.size), key)
        prefs.edit().putString("order", keys.joinToString(",")).apply()
        JianFeedback.confirm(sheet)
        pageItems = emptyList()
        updateTools(currentTools())
    }

    override fun dispatchTouchEvent(event: MotionEvent): Boolean {
        val action = event.actionMasked
        if (action == MotionEvent.ACTION_DOWN) {
            finishMove(false)
            touching = true
            downX = event.x
            downY = event.y
        }
        if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL) touching = false
        if (held == null) return super.dispatchTouchEvent(event)
        if (action == MotionEvent.ACTION_MOVE || action == MotionEvent.ACTION_UP) trackMove(event.x, event.y)
        if (action != MotionEvent.ACTION_MOVE) {
            val cancel = MotionEvent.obtain(event)
            cancel.action = MotionEvent.ACTION_CANCEL
            super.dispatchTouchEvent(cancel)
            cancel.recycle()
            finishMove(action == MotionEvent.ACTION_UP)
        }
        return true
    }

    private fun menuButton() = ToolButton(context).apply {
        textSize = 13f
        isAllCaps = false
        letterSpacing = 0f
        breakStrategy = Layout.BREAK_STRATEGY_SIMPLE
        hyphenationFrequency = Layout.HYPHENATION_FREQUENCY_NONE
        textDirection = View.TEXT_DIRECTION_FIRST_STRONG
    }

    private fun toolButton(tool: Tool, compact: Boolean) = menuButton().apply {
        text = tool.label
        minWidth = dp(48)
        minHeight = dp(48)
        val verticalPadding = dp(if (compact) 2 else if (resources.configuration.fontScale <= 1.05f) 7 else 1)
        setPadding(dp(4), verticalPadding, dp(4), verticalPadding)
        gravity = if (compact) Gravity.START or Gravity.CENTER_VERTICAL else Gravity.CENTER
        maxLines = 2
        ellipsize = TextUtils.TruncateAt.END
        tag = tool.key
        contentDescription = tool.label
        setTextColor(JianChromeStyle.ink(context))
        background = JianChromeStyle.background(context)
        stateListAnimator = null
        elevation = 0f
        compoundDrawablePadding = dp(if (compact) 6 else 4)

        accessibilityDelegate = object : View.AccessibilityDelegate() {
            override fun onInitializeAccessibilityNodeInfo(host: View, info: AccessibilityNodeInfo) {
                super.onInitializeAccessibilityNodeInfo(host, info)
                val shown = (host as? ToolButton)?.boundTool ?: return
                info.isCheckable = shown.toggle
                info.isChecked = shown.toggle && host.isActivated
                if (host.isEnabled && host.isLongClickable && shown.longActionLabel != null) {
                    val action = AccessibilityNodeInfo.AccessibilityAction.ACTION_LONG_CLICK
                    info.removeAction(action)
                    info.addAction(AccessibilityNodeInfo.AccessibilityAction(action.id, context.getString(shown.longActionLabel)))
                }
            }
        }
        setOnClickListener {
            val shown = boundTool ?: return@setOnClickListener
            val current = currentTool(shown) ?: return@setOnClickListener
            val keepOpen = menuToolShouldKeepOpen(current)
            if (keepOpen) {
                val now = android.os.SystemClock.elapsedRealtime()
                if (menuToolClickWithinTransition(lastKeepOpenClick[current.key], now)) return@setOnClickListener
                lastKeepOpenClick[current.key] = now
                JianFeedback.tick(this)
            } else dismiss()
            current.action()
            // Sync from real state only; async changes will be published by the browser observer.
            if (keepOpen && isShowing) updateTools(currentTools())
        }
        setOnLongClickListener {
            val shown = boundTool ?: return@setOnLongClickListener true
            if (touching && isPressed) {
                val current = currentTool(shown) ?: return@setOnLongClickListener true
                beginMove(this, current)
                return@setOnLongClickListener true
            }
            val action = currentTool(shown)?.longAction ?: return@setOnLongClickListener true
            dismiss()
            action()
            true
        }
        updateToolButton(this, tool, compact)
    }

    private fun cancelToolMotion(button: ToolButton) {
        button.stateMotion?.cancel()
        button.stateMotion = null
        button.scaleX = 1f
        button.scaleY = 1f
        // Dragging uses alpha for the hidden source and drop target.
        if (button !== originButton && button !== target) button.alpha = 1f
    }

    private fun updateToolButton(button: ToolButton, tool: Tool, compact: Boolean, animate: Boolean = false) {
        val old = button.boundTool
        cancelToolMotion(button)
        button.boundTool = tool
        button.text = tool.label
        button.contentDescription = tool.label
        button.isEnabled = tool.enabled
        button.isLongClickable = tool.enabled
        button.isActivated = tool.selected
        if (tool.enabled && tool.selected) button.setTextColor(context.getColor(R.color.jian_browser_focus))
        else button.setTextColor(JianChromeStyle.ink(context))
        ViewCompat.setStateDescription(button, tool.stateDescription?.let(context::getString))
        val icon = JianChromeStyle.plainBadge(context, tool.icon, tool.enabled, compact,
            iconSize = 23, selected = tool.selected)
        if (compact) button.setCompoundDrawablesRelative(icon, null, null, null)
        else button.setCompoundDrawables(null, icon, null, null)

        // Apply the confirmed icon and the sole label together before motion. No delayed or
        // optimistic replacement, so a rapid click/rebind always sees the actual shown Tool.
        if (animate && old != null && menuToolShouldAnimate(old, tool) && held == null &&
            button.isAttachedToWindow && ValueAnimator.areAnimatorsEnabled()) {
            button.stateMotion = AnimatorSet().apply {
                playTogether(
                    ObjectAnimator.ofFloat(button, View.ALPHA, 0.72f, 1f),
                    ObjectAnimator.ofFloat(button, View.SCALE_X, 0.92f, 1.04f, 1f),
                    ObjectAnimator.ofFloat(button, View.SCALE_Y, 0.92f, 1.04f, 1f),
                )
                duration = 180L
                start()
            }
        }
    }

    private class ToolButton(context: Context) : Button(context) {
        var boundTool: Tool? = null
        var stateMotion: AnimatorSet? = null
    }

    private data class ToolStateChange(val keys: Set<String>)

    private class Page(val content: LinearLayout) : RecyclerView.ViewHolder(content) {
        val buttons = mutableMapOf<String, ToolButton>()
    }
}

internal fun menuToolStructureChanged(before: JianToolPanel.Tool, after: JianToolPanel.Tool): Boolean =
    before.key != after.key || before.page != after.page || before.layoutLabel != after.layoutLabel

internal fun menuToolStateChanged(before: JianToolPanel.Tool, after: JianToolPanel.Tool): Boolean =
    before.label != after.label || before.icon != after.icon || before.enabled != after.enabled ||
        before.selected != after.selected || before.toggle != after.toggle ||
        before.keepOpenOnToggle != after.keepOpenOnToggle || before.stateDescription != after.stateDescription ||
        before.longActionLabel != after.longActionLabel || (before.longAction == null) != (after.longAction == null)

internal fun menuToolClickStillMatches(shown: JianToolPanel.Tool, current: JianToolPanel.Tool): Boolean =
    shown.key == current.key && current.enabled && !menuToolStateChanged(shown, current)

internal fun menuToolShouldKeepOpen(tool: JianToolPanel.Tool): Boolean = tool.toggle && tool.keepOpenOnToggle

// Do not dispatch a second command while the previous action's state change is being rendered.
internal fun menuToolClickWithinTransition(previous: Long?, now: Long): Boolean =
    previous != null && now >= previous && now - previous < 180L

internal fun menuToolShouldAnimate(before: JianToolPanel.Tool, after: JianToolPanel.Tool): Boolean =
    before.key == after.key && before.enabled && after.enabled &&
        (before.label != after.label || before.icon != after.icon || before.selected != after.selected)

internal fun singleColumnMenuHeight(rowHeight: Int, toolCount: Int, preferredHeight: Int, availableHeight: Int): Int =
    minOf(rowHeight * toolCount.coerceAtLeast(1), preferredHeight.coerceAtLeast(rowHeight), availableHeight.coerceAtLeast(0))

internal fun compactMenuRows(rowHeight: Int, fixedHeight: Int, preferredHeight: Int): Int =
    if (preferredHeight - fixedHeight >= 2 * rowHeight) 2 else 1

/** The side panel may use the full safe height when that eliminates paging. */
internal fun wideMenuRows(count: Int, columns: Int, rowHeight: Int, fixedHeight: Int, available: Int): Int? =
    ((count + columns - 1) / columns).takeIf { it > 0 && it * rowHeight + fixedHeight <= available }

internal fun menuFooterColumns(width: Int, touchSize: Int): Int = if (width >= 4 * touchSize) 4 else 2

/** On the four-button row, keep the two navigation targets adjacent at the center. */
internal fun menuFooterEdgeWidth(width: Int, touchSize: Int, maximum: Int): Int =
    minOf((width / 5).coerceIn(touchSize, maximum), (width - 2 * touchSize) / 2)
