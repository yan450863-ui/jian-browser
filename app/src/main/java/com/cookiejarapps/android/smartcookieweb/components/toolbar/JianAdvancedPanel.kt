// SPDX-License-Identifier: Apache-2.0
package com.cookiejarapps.android.smartcookieweb.components.toolbar

import android.content.Context
import android.graphics.Typeface
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.appcompat.widget.AppCompatButton
import com.cookiejarapps.android.smartcookieweb.R
import com.google.android.material.dialog.MaterialAlertDialogBuilder

/** Small native status/control panel. Every action still goes through its original feature. */
internal class JianAdvancedPanel(
    private val context: Context,
    private val privateMode: () -> Boolean,
    private val rows: () -> List<Row>,
) {
    data class Action(val label: String, val enabled: Boolean, val close: Boolean = true, val run: () -> Unit)
    data class Row(val key: String, val title: String, val status: String, val icon: Int,
                   val highlighted: Boolean, val primary: Action, val secondary: Action? = null)

    private val wasPrivate = privateMode()
    private val list = LinearLayout(context).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(dp(16), dp(4), dp(16), dp(8))
    }
    private val scroll = ScrollView(context).apply {
        isFillViewport = false
        addView(list)
    }
    private val dialog = MaterialAlertDialogBuilder(context)
        .setTitle(R.string.jian_advanced_title)
        .setView(scroll)
        .setNegativeButton(android.R.string.cancel, null)
        .create()
    private var rendered = emptyList<List<Any?>>()
    private fun dp(value: Int) = JianChromeStyle.dp(context, value)

    val isShowing get() = dialog.isShowing
    fun show() {
        if (wasPrivate) dialog.window?.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        dialog.show()
        if (wasPrivate) dialog.window?.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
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
        rendered = visual
        val previousScroll = scroll.scrollY
        val focusedTag = list.findFocus()?.tag
        list.removeAllViews()
        current.forEachIndexed { index, row ->
            if (index > 0) list.addView(View(context).apply {
                setBackgroundColor(context.getColor(R.color.jian_browser_menu_divider))
                importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
            }, LinearLayout.LayoutParams(-1, dp(1)))
            val item = LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(dp(4), dp(10), dp(4), dp(8))
            }
            val title = TextView(context).apply {
                text = row.title
                textSize = 16f
                typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
                gravity = Gravity.CENTER_VERTICAL
                setTextColor(context.getColor(if (row.highlighted) R.color.jian_browser_focus else R.color.jian_browser_ink))
                val badge = JianChromeStyle.plainBadge(context, row.icon, true, true, selected = row.highlighted)
                setCompoundDrawablesRelative(badge, null, null, null)
                compoundDrawablePadding = dp(8)
            }
            val status = TextView(context).apply {
                text = row.status
                textSize = 13f
                setTextColor(context.getColor(if (row.highlighted) R.color.jian_browser_focus else R.color.jian_browser_muted))
                accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE
                setPaddingRelative(dp(4), dp(4), dp(4), dp(4))
            }
            item.addView(title)
            item.addView(status)
            fun button(action: Action, secondary: Boolean) = AppCompatButton(context).apply {
                text = action.label
                isAllCaps = false
                isEnabled = action.enabled
                minimumHeight = dp(48)
                setTextColor(JianChromeStyle.ink(context))
                background = JianChromeStyle.background(context)
                tag = row.key + if (secondary) ":secondary" else ":primary"
                setOnClickListener {
                    if (!isShowing || wasPrivate != privateMode()) { dismiss(); return@setOnClickListener }
                    val live = rows().firstOrNull { it.key == row.key } ?: return@setOnClickListener
                    val next = if (secondary) live.secondary else live.primary
                    if (next == null || !next.enabled || next.label != action.label) {
                        refresh()
                        return@setOnClickListener
                    }
                    if (next.close) dismiss()
                    next.run()
                    if (!next.close) refresh()
                }
            }
            val buttons = LinearLayout(context).apply { gravity = Gravity.END; orientation = LinearLayout.HORIZONTAL }
            row.secondary?.let { buttons.addView(button(it, true), LinearLayout.LayoutParams(0, dp(48), 1f)) }
            buttons.addView(button(row.primary, false), LinearLayout.LayoutParams(0, dp(48), 1f))
            item.addView(buttons, LinearLayout.LayoutParams(-1, -2))
            list.addView(item, LinearLayout.LayoutParams(-1, -2))
        }
        scroll.post {
            if (isShowing) {
                scroll.scrollTo(0, previousScroll)
                focusedTag?.let { list.findViewWithTag<View>(it)?.takeIf { view -> view.isEnabled }?.requestFocus() }
            }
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
