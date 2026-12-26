// SPDX-License-Identifier: Apache-2.0
package com.cookiejarapps.android.smartcookieweb.components.toolbar

import android.content.Context
import android.graphics.Color
import android.graphics.Typeface
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.appcompat.widget.AppCompatButton
import androidx.core.view.ViewCompat
import com.cookiejarapps.android.smartcookieweb.R
import com.google.android.material.bottomsheet.BottomSheetBehavior
import com.google.android.material.bottomsheet.BottomSheetDialog
import com.google.android.material.R as MaterialResources

/** Page actions stay bound to the current tab and use the original feature handlers. */
internal class JianAdvancedPanel(
    private val context: Context,
    private val privateMode: () -> Boolean,
    private val rows: () -> List<Row>,
) {
    data class Action(val label: String, val enabled: Boolean, val close: Boolean = true, val run: () -> Unit)
    data class Row(val key: String, val title: String, val status: String, val icon: Int,
                   val highlighted: Boolean, val primary: Action, val secondary: Action? = null)

    private val wasPrivate = privateMode()
    private val dialog = BottomSheetDialog(context)
    private val list = LinearLayout(context).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(dp(16), 0, dp(16), dp(12))
    }
    private val scroll = ScrollView(context).apply {
        addView(list)
        overScrollMode = View.OVER_SCROLL_IF_CONTENT_SCROLLS
    }
    private val content = LinearLayout(context).apply {
        orientation = LinearLayout.VERTICAL
        background = JianChromeStyle.shape(context, color(R.color.jian_browser_surface), 24).apply {
            val radius = dp(24).toFloat()
            cornerRadii = floatArrayOf(radius, radius, radius, radius, 0f, 0f, 0f, 0f)
        }
        ViewCompat.setAccessibilityPaneTitle(this, context.getString(R.string.jian_advanced_panel_title))
        addView(View(context).apply {
            background = JianChromeStyle.shape(context, color(R.color.jian_browser_disabled), 2)
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
        }, LinearLayout.LayoutParams(dp(36), dp(4)).apply {
            gravity = Gravity.CENTER_HORIZONTAL
            topMargin = dp(10)
        })
        addView(LinearLayout(context).apply {
            gravity = Gravity.CENTER_VERTICAL
            setPaddingRelative(dp(20), dp(2), dp(8), dp(2))
            addView(label(context.getString(R.string.jian_advanced_panel_title), 18f, R.color.jian_browser_ink, true).apply {
                ViewCompat.setAccessibilityHeading(this, true)
            }, LinearLayout.LayoutParams(0, -2, 1f))
            addView(JianChromeStyle.icon(context, R.drawable.jian_chrome_close,
                context.getString(R.string.jian_sniffer_close), iconSize = 20) { dismiss() })
        }, LinearLayout.LayoutParams(-1, -2))
        addView(scroll, LinearLayout.LayoutParams(-1, -2, 1f))
    }
    private var rendered = emptyList<List<Any?>>()
    private fun dp(value: Int) = JianChromeStyle.dp(context, value)
    private fun color(id: Int) = JianChromeStyle.color(context, id)

    private fun label(value: String, size: Float, ink: Int, strong: Boolean = false) = TextView(context).apply {
        text = value
        textSize = size
        setTextColor(color(ink))
        if (strong) typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
    }

    val isShowing get() = dialog.isShowing
    fun show() {
        dialog.setContentView(content)
        dialog.setCanceledOnTouchOutside(true)
        dialog.behavior.apply {
            skipCollapsed = true
            state = BottomSheetBehavior.STATE_EXPANDED
        }
        if (wasPrivate) dialog.window?.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        JianFeedback.panel(dialog.window)
        dialog.show()
        dialog.findViewById<View>(MaterialResources.id.design_bottom_sheet)?.setBackgroundColor(Color.TRANSPARENT)
        refresh()
    }
    fun dismiss() = dialog.dismiss()

    fun refresh() {
        if (!isShowing) return
        if (wasPrivate != privateMode()) { dismiss(); return }
        val current = rows()
        val visual = current.map { listOf(it.key, it.title, it.status, it.icon, it.highlighted,
            it.primary.label, it.primary.enabled, it.secondary?.label, it.secondary?.enabled) }
        if (visual == rendered) return
        val previous = rendered
        rendered = visual
        val previousScroll = scroll.scrollY
        val focusedTag = list.findFocus()?.tag
        if (previous.map { it.first() } != visual.map { it.first() }) {
            list.removeAllViews()
            current.forEachIndexed { index, row -> list.addView(makeRow(row, index > 0)) }
        } else {
            current.forEachIndexed { index, row ->
                if (visual[index] != previous[index]) {
                    list.removeViewAt(index)
                    list.addView(makeRow(row, index > 0), index)
                }
            }
        }
        scroll.post {
            if (isShowing) {
                scroll.scrollTo(0, previousScroll)
                if (list.findFocus() == null) focusedTag?.let { list.findViewWithTag<View>(it)?.requestFocus() }
            }
        }
    }

    private fun makeRow(row: Row, divider: Boolean) = LinearLayout(context).apply {
        orientation = LinearLayout.VERTICAL
        if (divider) addView(View(context).apply {
            setBackgroundColor(color(R.color.jian_browser_menu_divider))
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
        }, LinearLayout.LayoutParams(-1, dp(1)))
        val stacked = context.resources.configuration.run { screenWidthDp < 340 || fontScale > 1.25f }
        val details = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            addView(label(row.title, 15f, R.color.jian_browser_ink, true))
            addView(label(row.status, 13f, R.color.jian_browser_muted).apply {
                accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE
            }, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(2) })
        }
        addView(LinearLayout(context).apply {
            gravity = Gravity.CENTER_VERTICAL
            minimumHeight = dp(64)
            setPadding(dp(4), dp(7), dp(4), dp(7))
            addView(TextView(context).apply {
                val icon = JianChromeStyle.plainBadge(context, row.icon, row.primary.enabled, true,
                    iconSize = 21, selected = row.highlighted)
                setCompoundDrawablesRelative(icon, null, null, null)
                importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
            }, LinearLayout.LayoutParams(dp(28), dp(28)).apply { marginEnd = dp(10) })
            addView(details, LinearLayout.LayoutParams(0, -2, 1f))
            if (!stacked && row.primary.enabled) addView(button(row.key, row.primary, false),
                LinearLayout.LayoutParams(-2, -2).apply { marginStart = dp(6) })
        }, LinearLayout.LayoutParams(-1, -2))
        if ((stacked && row.primary.enabled) || row.secondary?.enabled == true) {
            addView(LinearLayout(context).apply {
                gravity = Gravity.END
                if (stacked) orientation = LinearLayout.VERTICAL
                setPaddingRelative(dp(42), 0, dp(4), dp(4))
                if (stacked && row.primary.enabled) addView(button(row.key, row.primary, false), -2, -2)
                row.secondary?.takeIf { it.enabled }?.let { addView(button(row.key, it, true), -2, -2) }
            }, LinearLayout.LayoutParams(-1, -2))
        }
    }

    private fun button(key: String, action: Action, secondary: Boolean) = AppCompatButton(context).apply {
        text = action.label
        textSize = 14f
        isAllCaps = false
        minimumHeight = dp(48)
        minHeight = dp(48)
        minimumWidth = dp(72)
        minWidth = dp(72)
        setPaddingRelative(dp(12), dp(4), dp(12), dp(4))
        setTextColor(color(if (secondary) R.color.jian_browser_muted else R.color.jian_browser_focus))
        backgroundTintList = null
        background = JianChromeStyle.background(context, radius = 10)
        stateListAnimator = null
        tag = key + if (secondary) ":secondary" else ":primary"
        setOnClickListener {
            if (!isShowing || wasPrivate != privateMode()) { dismiss(); return@setOnClickListener }
            val live = rows().firstOrNull { it.key == key } ?: return@setOnClickListener
            val next = if (secondary) live.secondary else live.primary
            if (next == null || !next.enabled || next.label != action.label) {
                refresh()
                return@setOnClickListener
            }
            if (next.close) dismiss() else JianFeedback.tick(this)
            next.run()
            if (!next.close) refresh()
        }
    }
}


internal enum class AdvancedQuickAction { PANEL, VIDEO, READER_ENTER, READER_EXIT, OFFLINE_SITE, OFFLINE_STOP }

/**
 * Prefer a playing video, then a mode already running, then an available reader.
 * The offline badge stays independent of this action. Starting a collection is always an explicit choice in the menu/panel.
 */
internal fun advancedQuickAction(playingVideo: Boolean, readerActive: Boolean, readerAvailable: Boolean,
    collecting: Boolean, offlineSite: Boolean = false): AdvancedQuickAction = when {
    playingVideo -> AdvancedQuickAction.VIDEO
    offlineSite -> AdvancedQuickAction.OFFLINE_SITE
    readerActive -> AdvancedQuickAction.READER_EXIT
    collecting -> AdvancedQuickAction.OFFLINE_STOP
    readerAvailable -> AdvancedQuickAction.READER_ENTER
    else -> AdvancedQuickAction.PANEL
}
