// SPDX-License-Identifier: Apache-2.0
package com.cookiejarapps.android.smartcookieweb.downloads

import android.app.Activity
import android.app.Dialog
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.text.TextUtils
import android.view.Gravity
import android.view.View
import android.view.Window
import android.view.WindowManager
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.PopupWindow
import android.widget.ScrollView
import android.widget.TextView
import com.cookiejarapps.android.smartcookieweb.R
import kotlin.math.roundToInt

internal const val INK = 0xff1a232c.toInt()
internal const val MUTED = 0xff687583.toInt()
internal const val BLUE = 0xff175da4.toInt()
internal const val RED = 0xffb53934.toInt()
internal const val LINE = 0xffedf0f3.toInt()

internal class DownloadViews(val activity: Activity) {
    fun dp(n: Int) = (activity.resources.displayMetrics.density * n).roundToInt()
    fun box(vertical: Boolean = false) = LinearLayout(activity).apply {
        orientation = if (vertical) LinearLayout.VERTICAL else LinearLayout.HORIZONTAL
        if (!vertical) gravity = Gravity.CENTER_VERTICAL
    }
    fun text(caption: CharSequence, size: Float = 14f, color: Int = INK) = TextView(activity).apply {
        text = caption
        textSize = size
        includeFontPadding = false
        setTextColor(color)
        gravity = Gravity.CENTER_VERTICAL
    }
    fun icon(res: Int, description: String, color: Int = INK) = ImageView(activity).apply {
        setImageResource(res)
        imageTintList = ColorStateList.valueOf(color)
        scaleType = ImageView.ScaleType.CENTER_INSIDE
        contentDescription = description
    }
    fun line(parent: LinearLayout) {
        parent.addView(View(activity).apply { setBackgroundColor(LINE) },
            LinearLayout.LayoutParams(-1, dp(1)).apply { setMargins(dp(8), dp(4), dp(8), dp(4)) })
    }
    fun choice(label: String, image: Int, tail: String = "", color: Int = INK, action: () -> Unit) =
        box().apply {
            minimumHeight = dp(41)
            setPadding(dp(2), 0, dp(2), 0)
            addView(icon(image, label, if (color == INK) 0xff47586a.toInt() else color).apply {
                scaleType = ImageView.ScaleType.FIT_CENTER
                importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
            }, LinearLayout.LayoutParams(dp(18), dp(18)).apply { marginEnd = dp(13) })
            addView(text(label, 14f, color))
            addView(text(tail, 12f, MUTED).apply {
                gravity = Gravity.END or Gravity.CENTER_VERTICAL
                maxLines = 1
                ellipsize = TextUtils.TruncateAt.START
            }, LinearLayout.LayoutParams(0, -2, 1f))
            setOnClickListener { action() }
        }
    private fun paper(radius: Int) = GradientDrawable().apply {
        setColor(Color.WHITE)
        cornerRadius = dp(radius).toFloat()
    }

    inner class Menu {
        private val body = box(true).apply { setPadding(dp(6), dp(6), dp(6), dp(6)) }
        private val popup = PopupWindow(ScrollView(activity).apply { addView(body) }, dp(171), -2, true).apply {
            setBackgroundDrawable(paper(8))
            elevation = dp(8).toFloat()
            isOutsideTouchable = true
        }
        fun divider() = line(body)
        fun item(label: String, image: Int, danger: Boolean = false, enabled: Boolean = true, action: () -> Unit) {
            body.addView(choice(label, image, color = if (danger) RED else INK) {
                popup.dismiss()
                action()
            }.apply {
                setPadding(dp(12), 0, dp(12), 0)
                minimumHeight = dp(40)
                isEnabled = enabled
                if (!enabled) alpha = .5f
            })
        }
        fun show(anchor: View, row: Boolean = false) {
            val root = activity.window.decorView
            val insets = IntArray(2)
            root.getLocationOnScreen(insets)
            val area = android.graphics.Rect()
            root.getWindowVisibleDisplayFrame(area)
            val pos = IntArray(2)
            anchor.getLocationOnScreen(pos)
            body.measure(View.MeasureSpec.makeMeasureSpec(popup.width, View.MeasureSpec.EXACTLY), 0)
            popup.height = minOf(body.measuredHeight, area.height() - dp(12))
            val x = if (row) pos[0] - dp(6) else area.right - dp(12) - popup.width
            val y = pos[1] + if (row) 0 else anchor.height
            popup.showAtLocation(root, Gravity.TOP or Gravity.LEFT,
                x.coerceAtLeast(area.left) - insets[0],
                y.coerceIn(area.top + dp(4), area.bottom - popup.height - dp(4)) - insets[1])
        }
    }

    inner class Modal(title: String? = null) : Dialog(activity) {
        val body = box(true).apply { setPadding(dp(22), dp(21), dp(22), dp(12)) }
        private val buttons = box().apply { gravity = Gravity.END or Gravity.CENTER_VERTICAL }
        init {
            requestWindowFeature(Window.FEATURE_NO_TITLE)
            setContentView(ScrollView(activity).apply { addView(body) })
            window?.apply {
                setBackgroundDrawable(paper(12))
                setDimAmount(.30f)
                setGravity(Gravity.CENTER)
                if (activity.window.attributes.flags and WindowManager.LayoutParams.FLAG_SECURE != 0)
                    addFlags(WindowManager.LayoutParams.FLAG_SECURE)
            }
            if (title != null) body.addView(text(title, 18f).apply {
                setTypeface(null, Typeface.BOLD)
                setPadding(0, 0, 0, dp(14))
            })
            setCanceledOnTouchOutside(true)
        }
        fun note(message: String, color: Int = MUTED, size: Float = 13f) = text(message, size, color).also {
            it.setLineSpacing(0f, 1.35f)
            it.setPadding(0, dp(6), 0, dp(9))
            body.addView(it)
        }
        fun pair(label: String, value: String): TextView {
            val row = box().apply { minimumHeight = dp(33) }
            row.addView(text(label, 13f, MUTED).apply { setPadding(0, 0, dp(10), 0) })
            val info = text(value, 13f).apply { gravity = Gravity.END or Gravity.CENTER_VERTICAL }
            row.addView(info, LinearLayout.LayoutParams(0, -2, 1f))
            body.addView(row)
            return info
        }
        fun button(label: String, color: Int = MUTED, action: () -> Unit = {}): TextView =
            text(label, 14f, color).apply {
                setPadding(dp(3), 0, dp(3), 0)
                gravity = Gravity.CENTER
                setOnClickListener { dismiss(); action() }
                buttons.addView(this, LinearLayout.LayoutParams(-2, dp(42)).apply {
                    if (buttons.childCount > 0) marginStart = dp(22)
                })
            }
        override fun show() {
            if (buttons.childCount > 0 && buttons.parent == null)
                body.addView(buttons, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(15) })
            super.show()
            val root = activity.window.decorView
            window?.setLayout(minOf(dp(318), root.width - dp(24)), -2)
        }
    }
}
