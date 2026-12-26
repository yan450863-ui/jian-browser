// SPDX-License-Identifier: Apache-2.0
package com.cookiejarapps.android.smartcookieweb.components.toolbar

import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Typeface
import android.text.TextUtils
import android.view.Gravity
import android.view.View
import android.widget.HorizontalScrollView
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import com.cookiejarapps.android.smartcookieweb.R

/** Compact, background-free status/actions layout shared by every secondary toolbar. */
internal object JianCompactFeatureBar {
    const val HEIGHT_DP = 48
    const val STATUS_WIDTH_DP = 104
    const val CLOSE_WIDTH_DP = 36
    const val MIN_ACTION_WIDTH_DP = 48

    data class Action(
        val label: String, val icon: Int, val enabled: Boolean = true,
        val accent: Boolean = false, val run: () -> Unit,
    )

    fun create(
        context: Context, statusIcon: Int, title: String, detail: String,
        actions: List<Action>, closeLabel: String, onStatus: (() -> Unit)? = null,
        onClose: () -> Unit,
    ): View {
        fun dp(n: Int) = JianChromeStyle.dp(context, n)
        val ink = context.getColor(R.color.jian_browser_ink)
        val focus = context.getColor(R.color.jian_browser_focus)
        val muted = context.getColor(R.color.jian_browser_muted)
        val disabled = context.getColor(R.color.jian_browser_disabled)
        val divider = context.getColor(R.color.jian_browser_menu_divider)
        val root = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(context.getColor(R.color.jian_browser_surface))
            isClickable = true
        }
        fun horizontalLine() = View(context).apply {
            setBackgroundColor(divider)
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
        }
        root.addView(horizontalLine(), LinearLayout.LayoutParams(-1, dp(1)))
        val body = LinearLayout(context).apply { gravity = Gravity.CENTER_VERTICAL }
        root.addView(body, LinearLayout.LayoutParams(-1, 0, 1f))
        val status = LinearLayout(context).apply {
            gravity = Gravity.CENTER_VERTICAL
            setPaddingRelative(dp(8), 0, dp(5), 0)
            contentDescription = "$title, $detail"
            accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE
            if (onStatus != null) { isFocusable = true; setOnClickListener { onStatus() } }
        }
        status.addView(ImageView(context).apply {
            setImageResource(statusIcon)
            imageTintList = ColorStateList.valueOf(focus)
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
        }, LinearLayout.LayoutParams(dp(18), dp(18)).apply { marginEnd = dp(5) })
        val labels = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        fun label(value: String, size: Float, color: Int, bold: Boolean = false) = TextView(context).apply {
            text = value; textSize = size; setTextColor(color)
            maxLines = 1; ellipsize = TextUtils.TruncateAt.END
            includeFontPadding = false
            if (bold) typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
        }
        labels.addView(label(title, 11.5f, ink, true))
        labels.addView(label(detail, 10f, muted))
        status.addView(labels, LinearLayout.LayoutParams(0, -2, 1f))
        body.addView(status, LinearLayout.LayoutParams(dp(STATUS_WIDTH_DP), -1))
        fun verticalLine() = View(context).apply {
            setBackgroundColor(divider)
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
        }
        body.addView(verticalLine(), LinearLayout.LayoutParams(dp(1), dp(25)))
        val actionRow = LinearLayout(context).apply { gravity = Gravity.CENTER_VERTICAL }
        val scroll = HorizontalScrollView(context).apply {
            isFillViewport = true
            isHorizontalScrollBarEnabled = false
            overScrollMode = View.OVER_SCROLL_NEVER
            addView(actionRow, android.widget.FrameLayout.LayoutParams(-2, -1))
        }
        body.addView(scroll, LinearLayout.LayoutParams(0, -1, 1f))
        actions.forEach { action ->
            val color = if (!action.enabled) disabled else if (action.accent) focus else ink
            val cell = LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER
                isEnabled = action.enabled
                isFocusable = action.enabled
                contentDescription = action.label
                // No tile background. Only the transient press feedback is shared with the main toolbar.
                background = JianChromeStyle.background(context)
                setOnClickListener {
                    if (action.enabled) {
                        if (action.accent) JianFeedback.tick(this)
                        action.run()
                    }
                }
            }
            cell.addView(ImageView(context).apply {
                setImageResource(action.icon); imageTintList = ColorStateList.valueOf(color)
                importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
            }, LinearLayout.LayoutParams(dp(20), dp(20)))
            cell.addView(label(action.label, 10.5f, color, action.accent),
                LinearLayout.LayoutParams(-2, -2).apply { topMargin = dp(2) })
            actionRow.addView(cell, LinearLayout.LayoutParams(dp(MIN_ACTION_WIDTH_DP), -1, 1f))
        }
        body.addView(verticalLine(), LinearLayout.LayoutParams(dp(1), dp(25)))
        body.addView(JianChromeStyle.icon(context, R.drawable.jian_chrome_close, closeLabel, iconSize = 14) {
            onClose()
        }.apply {
            minimumWidth = dp(CLOSE_WIDTH_DP)
            minimumHeight = 0
            setPadding(dp(6), 0, dp(6), 0)
        }, LinearLayout.LayoutParams(dp(CLOSE_WIDTH_DP), -1))
        root.addView(horizontalLine(), LinearLayout.LayoutParams(-1, dp(1)))
        return root
    }
}
