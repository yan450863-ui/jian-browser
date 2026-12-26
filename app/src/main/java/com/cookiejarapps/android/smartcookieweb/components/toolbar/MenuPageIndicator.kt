// SPDX-License-Identifier: Apache-2.0
package com.cookiejarapps.android.smartcookieweb.components.toolbar

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.view.View
import androidx.core.graphics.ColorUtils
import com.cookiejarapps.android.smartcookieweb.R
import kotlin.math.abs

/** One canvas, constant total width. The active mark follows the pager even during a reversed drag. */
internal class MenuPageIndicator(context: Context) : View(context) {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val ink = context.getColor(R.color.jian_browser_focus)
    private val rest = context.getColor(R.color.jian_browser_menu_divider)
    private val unit = resources.displayMetrics.density
    private var count = 0
    private var progress = 0f

    fun show(pages: Int, position: Float) {
        val next = position.coerceIn(0f, (pages - 1).coerceAtLeast(0).toFloat())
        if (count == pages && progress == next) return
        count = pages
        progress = next
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        if (count < 2) return
        val rtl = layoutDirection == LAYOUT_DIRECTION_RTL
        val active = if (rtl) count - 1 - progress else progress
        val step = minOf(unit, width / (count * 11f + 4f))
        var left = (width - (count * 11f + 4f) * step) / 2f
        val cy = height / 2f
        val radius = unit * 1.5f
        repeat(count) { i ->
            val weight = (1f - abs(i - active)).coerceIn(0f, 1f)
            val right = left + (6f + 9f * weight) * step
            paint.color = ColorUtils.blendARGB(rest, ink, weight)
            canvas.drawRoundRect(left, cy - radius, right, cy + radius, radius, radius, paint)
            left = right + 5f * step
        }
    }
}
