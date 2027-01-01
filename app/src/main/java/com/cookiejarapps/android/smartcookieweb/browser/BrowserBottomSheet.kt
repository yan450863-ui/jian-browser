package com.cookiejarapps.android.smartcookieweb.browser

import com.cookiejarapps.android.smartcookieweb.components.toolbar.JianFeedback

import android.app.Dialog
import android.graphics.Outline
import android.graphics.Rect
import android.os.Build
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.ViewOutlineProvider
import android.view.ViewTreeObserver
import android.view.WindowManager
import androidx.activity.OnBackPressedCallback
import androidx.core.view.OneShotPreDrawListener
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.doOnPreDraw
import androidx.core.view.isVisible
import androidx.core.view.updatePadding
import androidx.coordinatorlayout.widget.CoordinatorLayout
import androidx.recyclerview.widget.RecyclerView
import com.cookiejarapps.android.smartcookieweb.BrowserActivity
import com.cookiejarapps.android.smartcookieweb.R
import com.cookiejarapps.android.smartcookieweb.components.toolbar.JianChromeStyle
import com.google.android.material.bottomsheet.BottomSheetBehavior
import com.google.android.material.bottomsheet.BottomSheetDialog
import com.google.android.material.bottomsheet.BottomSheetDialogFragment
import com.google.android.material.R as MaterialResources

abstract class BrowserBottomSheet : BottomSheetDialogFragment() {
    protected open val fullHeight: Boolean = false
    protected open fun preferredHalfBodyHeight(): Int? = null
    protected open val isSheetPrivate: Boolean
        get() = (requireActivity() as BrowserActivity).isJianPrivateMode

    private var resizeHandle: SheetResizeHandle? = null
    private var requestedExpansion: Boolean? = null
    private var viewportHost: View? = null
    private var viewportUpdate: OneShotPreDrawListener? = null
    private var restoreHalfAfterInput = false
    private val viewportLayoutListener = ViewTreeObserver.OnGlobalLayoutListener {
        scheduleViewportUpdate()
    }

    private fun isTabletWindow() = resources.getBoolean(R.bool.jian_wide_window)

    override fun onCreateDialog(savedInstanceState: Bundle?): Dialog =
        (super.onCreateDialog(savedInstanceState) as BottomSheetDialog).apply {
            // Material owns the dialog and its outside-tap/back handling, never a list gesture.
            JianFeedback.panel(window)
            behavior.isFitToContents = true
            behavior.skipCollapsed = true
            behavior.isDraggable = false
            behavior.isDraggableOnNestedScroll = false
            behavior.saveFlags = BottomSheetBehavior.SAVE_NONE
            behavior.state = BottomSheetBehavior.STATE_EXPANDED
            window?.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE)
        }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        val sheet = dialog as BottomSheetDialog
        requestedExpansion = savedInstanceState?.getInt(SHEET_STATE) == BottomSheetBehavior.STATE_EXPANDED
        resizeHandle = view.findViewById<SheetResizeHandle>(R.id.jian_sheet_resize)?.apply {
            isVisible = !isTabletWindow()
            onResize = { height ->
                restoreHalfAfterInput = false
                val container = sheet.findViewById<View>(MaterialResources.id.design_bottom_sheet)
                if (container != null && container.layoutParams.height != height) {
                    onSheetResize(height - container.height)
                    container.layoutParams = container.layoutParams.apply { this.height = height }
                }
            }
        }
        ViewCompat.setOnApplyWindowInsetsListener(view) { _, insets ->
            scheduleViewportUpdate()
            insets
        }
        sheet.onBackPressedDispatcher.addCallback(
            viewLifecycleOwner,
            object : OnBackPressedCallback(true) {
                override fun handleOnBackPressed() {
                    if (!handleSheetBack()) dismiss()
                }
            },
        )
    }

    override fun onStart() {
        super.onStart()
        updateSheetLayout()
    }

    override fun onConfigurationChanged(newConfig: android.content.res.Configuration) {
        super.onConfigurationChanged(newConfig)
        if (view != null && dialog?.isShowing == true) updateSheetLayout()
    }

    private val phoneSheetOutline = object : ViewOutlineProvider() {
        override fun getOutline(view: View, outline: Outline) {
            val radius = view.resources.getDimensionPixelSize(R.dimen.jian_sheet_corner_radius)
            outline.setRoundRect(0, 0, view.width, view.height + radius, radius.toFloat())
        }
    }

    private fun updateSheetLayout() {
        val sheet = dialog as BottomSheetDialog
        val container = sheet.findViewById<View>(MaterialResources.id.design_bottom_sheet) ?: return
        val tablet = isTabletWindow()
        container.setBackgroundResource(
            when {
                tablet -> R.drawable.jian_navigation_side_sheet_surface
                fullHeight -> R.color.jian_browser_surface
                else -> R.drawable.jian_navigation_sheet_surface
            }
        )
        // A round rect is clippable on all supported Android versions. Extend its
        // lower corners beyond the phone sheet to keep the bottom edge square.
        container.outlineProvider = if (tablet || fullHeight) ViewOutlineProvider.BACKGROUND else phoneSheetOutline
        container.clipToOutline = tablet || !fullHeight
        container.layoutParams = (container.layoutParams as CoordinatorLayout.LayoutParams).apply {
            // Start compact so the selected tab is laid out against the actual bottom edge.
            height = if (tablet || fullHeight) ViewGroup.LayoutParams.MATCH_PARENT else {
                (container.resources.displayMetrics.heightPixels * COMPACT_FRACTION).toInt() + compactHeightExtra()
            }
            width = if (tablet) sideSheetWidth(container.context) else ViewGroup.LayoutParams.MATCH_PARENT
            gravity = Gravity.TOP or (if (tablet) Gravity.END else Gravity.START)
        }
        if (tablet) {
            restoreHalfAfterInput = false
            sheet.window?.addFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND)
            sheet.window?.setDimAmount(0.18f)
        } else if (fullHeight) {
            sheet.window?.clearFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND)
        } else {
            sheet.window?.setDimAmount(0.32f)
        }
        resizeHandle?.isVisible = !tablet
        setSheetPrivate(isSheetPrivate)
        val host = container.parent as View
        if (viewportHost !== host) {
            viewportHost?.viewTreeObserver?.removeOnGlobalLayoutListener(viewportLayoutListener)
            viewportHost = host
            host.viewTreeObserver.addOnGlobalLayoutListener(viewportLayoutListener)
        }
        scheduleViewportUpdate()
    }

    override fun onDestroyView() {
        restoreHalfAfterInput = false
        viewportHost?.viewTreeObserver?.removeOnGlobalLayoutListener(viewportLayoutListener)
        viewportHost = null
        viewportUpdate?.removeListener()
        viewportUpdate = null
        view?.let { ViewCompat.setOnApplyWindowInsetsListener(it, null) }
        resizeHandle?.apply {
            cancelMotion()
            onResize = null
        }
        resizeHandle = null
        super.onDestroyView()
    }

    protected fun scheduleViewportUpdate() {
        val content = view ?: return
        val sheet = dialog as? BottomSheetDialog ?: return
        val host = viewportHost ?: return
        if (viewportUpdate != null) return
        viewportUpdate = host.doOnPreDraw {
            viewportUpdate = null
            updateViewport(content, sheet, host)
        }
        host.invalidate()
    }

    private fun updateViewport(content: View, sheet: BottomSheetDialog, host: View) {
        if (host.height == 0) return
        val location = IntArray(2)
        host.getLocationOnScreen(location)
        val hostTop = location[1]
        val window = sheet.window ?: return
        val bottomTypes = WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout() or
            WindowInsetsCompat.Type.ime()
        val insets = ViewCompat.getRootWindowInsets(content)
        val windowBottom = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R && insets != null) {
            window.windowManager.currentWindowMetrics.bounds.bottom - insets.getInsets(bottomTypes).bottom
        } else {
            Rect().also(content::getWindowVisibleDisplayFrame).bottom
        }
        val visibleBottom = minOf(hostTop + host.height, windowBottom)
        val covered = (hostTop + host.height - visibleBottom).coerceIn(0, host.height)
        if (content.paddingBottom != covered) content.updatePadding(bottom = covered)

        val handle = resizeHandle ?: return
        val keyboardHidden = insets?.isVisible(WindowInsetsCompat.Type.ime()) != true
        if (isTabletWindow()) {
            if (keyboardHidden) onSheetViewportReady()
            return
        }
        val container = sheet.findViewById<View>(MaterialResources.id.design_bottom_sheet) ?: return
        val toolbar = content.findViewById<View>(R.id.toolbar_appbar)
        val topInset = insets?.getInsets(WindowInsetsCompat.Type.statusBars() or
            WindowInsetsCompat.Type.displayCutout())?.top ?: 0
        val maxHeight = (host.height - (topInset - hostTop).coerceAtLeast(0)).coerceAtLeast(1)
        val compactHeight = (host.height * COMPACT_FRACTION).toInt() + compactHeightExtra()
        val fixed = toolbar.measuredHeight + covered
        val body = preferredHalfBodyHeight()
        val naturalHeight = if (body == null) maxHeight else minOf(maxHeight, fixed + body)
        // Show a grip only when it can reveal more rows. The last row must never float above the toolbar.
        val canResize = body != null && naturalHeight > compactHeight &&
            fixed + handle.layoutParams.height + minimumHalfBodyHeight() <= compactHeight
        handle.isVisible = canResize
        if (restoreHalfAfterInput && insets?.isVisible(WindowInsetsCompat.Type.ime()) == false) {
            restoreHalfAfterInput = false
            requestedExpansion = false
        }
        val open = requestedExpansion ?: handle.expanded
        val height = if (canResize) {
            requestedExpansion = null
            val expandedHeight = minOf(maxHeight, naturalHeight + handle.layoutParams.height)
            handle.configure(compactHeight, expandedHeight, open)
        } else {
            handle.cancelMotion()
            naturalHeight
        }
        if (container.layoutParams.height != height) {
            container.layoutParams = container.layoutParams.apply { this.height = height }
        } else if (keyboardHidden && container.height == height && !content.isLayoutRequested) {
            onSheetViewportReady()
        }
    }

    protected open fun onSheetViewportReady() = Unit

    protected open fun onSheetResize(heightChange: Int) = Unit

    protected open fun compactHeightExtra(): Int = 0

    protected abstract fun minimumHalfBodyHeight(): Int

    protected fun halfSheetListHeight(rows: RecyclerView, emptyState: View, minimumRowHeight: Int): Int {
        if (emptyState.isVisible) {
            return maxOf(emptyState.measuredHeight, JianChromeStyle.dp(emptyState.context, 48))
        }
        val firstRow = rows.getChildAt(0)
        val measuredRow = firstRow?.let { rows.layoutManager?.getDecoratedMeasuredHeight(it) } ?: 0
        return rows.paddingTop + maxOf(minimumRowHeight, measuredRow) + rows.paddingBottom
    }

    protected fun expandSheetForInput(): Boolean {
        val wasHalf = restoreHalfAfterInput || resizeHandle?.let { it.isVisible && !it.expanded } == true
        restoreHalfAfterInput = false
        scheduleViewportUpdate()
        return wasHalf
    }

    protected fun restoreHalfSheetAfterInput() {
        restoreHalfAfterInput = true
        scheduleViewportUpdate()
    }

    protected fun setSheetPrivate(isPrivate: Boolean) {
        val window = dialog?.window ?: return
        if (isPrivate) window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        else window.clearFlags(WindowManager.LayoutParams.FLAG_SECURE)
    }

    protected open fun handleSheetBack() = false

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putInt(SHEET_STATE, if (resizeHandle?.expanded == true) BottomSheetBehavior.STATE_EXPANDED
            else BottomSheetBehavior.STATE_HALF_EXPANDED)
    }

    private companion object {
        const val COMPACT_FRACTION = 0.60f
        const val SHEET_STATE = "jian_navigation_sheet_state"
    }

    private fun sideSheetWidth(context: android.content.Context): Int {
        val screenWidthDp = context.resources.configuration.screenWidthDp.coerceAtLeast(600)
        val widthDp = if (fullHeight) (screenWidthDp / 2).coerceIn(360, 432)
            else (screenWidthDp * 0.64f).toInt().coerceIn(368, 576)
        return JianChromeStyle.dp(context, widthDp)
    }
}
