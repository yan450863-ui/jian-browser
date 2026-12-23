// SPDX-License-Identifier: Apache-2.0
package com.cookiejarapps.android.smartcookieweb.components.toolbar

import android.content.Context
import android.graphics.Canvas
import android.graphics.ColorFilter
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.RectF
import android.graphics.Typeface
import android.graphics.drawable.Drawable
import android.view.View
import com.cookiejarapps.android.smartcookieweb.R
import kotlin.math.ceil

/** Count overlay avoids tinting the text with the toolbar icon or changing its touch target. */
internal class JianCountBadge(context: Context) : Drawable() {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val fill = context.getColor(R.color.jian_browser_focus)
    private val ink = context.getColor(R.color.jian_browser_surface)
    private val height = JianChromeStyle.dp(context, 16)
    private val inset = JianChromeStyle.dp(context, 2)
    private val horizontalPadding = JianChromeStyle.dp(context, 4)
    private val rectangle = RectF()
    private var label: String? = null
    private var paintAlpha = 255

    init {
        paint.textSize = JianChromeStyle.dp(context, 10).toFloat()
        paint.typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
        paint.textAlign = Paint.Align.CENTER
    }

    fun update(view: View, count: Int?) {
        val next = count?.coerceAtLeast(0)?.let { if (it > 999) "999+" else it.toString() }
        val changed = next != label
        label = next
        if (next == null || view.width <= 0 || view.height <= 0) {
            setVisible(false, false)
            if (changed) view.invalidate()
            return
        }
        val width = (ceil(paint.measureText(next)).toInt() + horizontalPadding * 2)
            .coerceAtLeast(height).coerceAtMost((view.width - inset * 2).coerceAtLeast(1))
        val left = if (view.layoutDirection == View.LAYOUT_DIRECTION_RTL) inset else view.width - width - inset
        setBounds(left, inset, left + width, inset + height)
        setVisible(true, false)
        if (changed) invalidateSelf()
        view.invalidate()
    }

    override fun draw(canvas: Canvas) {
        val text = label ?: return
        if (!isVisible || bounds.isEmpty) return
        rectangle.set(bounds)
        paint.color = fill
        paint.alpha = paintAlpha
        val radius = rectangle.height() / 2
        canvas.drawRoundRect(rectangle, radius, radius, paint)
        paint.color = ink
        paint.alpha = paintAlpha
        val y = rectangle.centerY() - (paint.ascent() + paint.descent()) / 2
        canvas.drawText(text, rectangle.centerX(), y, paint)
    }

    override fun setAlpha(alpha: Int) { paintAlpha = alpha.coerceIn(0, 255); invalidateSelf() }
    override fun setColorFilter(colorFilter: ColorFilter?) { paint.colorFilter = colorFilter; invalidateSelf() }
    @Deprecated("Deprecated in Java")
    override fun getOpacity(): Int = PixelFormat.TRANSLUCENT
}
