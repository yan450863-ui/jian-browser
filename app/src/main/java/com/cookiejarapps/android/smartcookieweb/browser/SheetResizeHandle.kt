// SPDX-License-Identifier: Apache-2.0
package com.cookiejarapps.android.smartcookieweb.browser

import android.animation.ValueAnimator
import android.content.Context
import android.util.AttributeSet
import android.view.MotionEvent
import android.view.ViewConfiguration
import android.view.animation.DecelerateInterpolator
import androidx.appcompat.widget.AppCompatImageButton
import com.cookiejarapps.android.smartcookieweb.R
import com.cookiejarapps.android.smartcookieweb.components.toolbar.JianChromeStyle
import kotlin.math.abs
import kotlin.math.roundToInt

/** Only touches starting on this strip can resize the sheet. */
class SheetResizeHandle(context: Context, attrs: AttributeSet?) : AppCompatImageButton(context, attrs) {
    private val slop = ViewConfiguration.get(context).scaledTouchSlop
    private var minimum = 0
    private var maximum = 0
    private var current = 0
    private var downY = 0f
    private var startHeight = 0
    private var touching = false
    private var dragging = false
    private var animator: ValueAnimator? = null
    internal var onResize: ((Int) -> Unit)? = null
    internal var expanded = false
        private set

    init {
        background = JianChromeStyle.background(context)
        setOnClickListener { settle(!expanded) }
    }

    internal fun configure(min: Int, max: Int, open: Boolean): Int {
        if (minimum == min && maximum != max && touching && expanded == open) {
            // Newly revealed rows can be taller with large text. Keep following the same finger.
            maximum = max
            current = current.coerceIn(min, max)
        } else if (minimum != min || maximum != max || expanded != open) {
            cancelMotion()
            minimum = min
            maximum = max
            updateExpansion(open)
            current = if (open) max else min
        }
        return current
    }

    private fun updateExpansion(open: Boolean) {
        expanded = open
        contentDescription = context.getText(if (open) R.string.jian_sheet_shrink else R.string.jian_sheet_expand)
    }

    private fun resize(height: Int) {
        if (height == current) return
        current = height
        onResize?.invoke(height)
    }

    private fun settle(open: Boolean) {
        animator?.cancel()
        updateExpansion(open)
        val target = if (open) maximum else minimum
        if (target == current) return
        animator = ValueAnimator.ofInt(current, target).apply {
            duration = 110L + 110L * abs(target - current) / (maximum - minimum).coerceAtLeast(1)
            interpolator = DecelerateInterpolator()
            addUpdateListener { resize(it.animatedValue as Int) }
            start()
        }
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (!isEnabled || maximum <= minimum) return false
        if (!touching && event.actionMasked != MotionEvent.ACTION_DOWN) return true
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                cancelMotion()
                touching = true
                parent.requestDisallowInterceptTouchEvent(true)
                downY = event.rawY
                startHeight = current
                isPressed = true
            }
            MotionEvent.ACTION_MOVE -> {
                // Local y changes as the handle moves. Screen coordinates keep the grip under the finger.
                val distance = (downY - event.rawY).roundToInt()
                if (!dragging && abs(distance) <= slop) return true
                dragging = true
                isPressed = false
                resize((startHeight + distance).coerceIn(minimum, maximum))
            }
            MotionEvent.ACTION_UP -> {
                touching = false
                isPressed = false
                if (!dragging) {
                    performClick()
                } else {
                    val delta = current - startHeight
                    val threshold = minOf(JianChromeStyle.dp(context, 40), (maximum - minimum) / 3)
                    settle(if (abs(delta) > threshold) delta > 0 else current - minimum >= maximum - current)
                }
                dragging = false
            }
            MotionEvent.ACTION_POINTER_DOWN, MotionEvent.ACTION_CANCEL -> {
                cancelMotion()
                settle(expanded)
            }
        }
        return true
    }

    internal fun cancelMotion() {
        animator?.cancel()
        animator = null
        touching = false
        isPressed = false
        dragging = false
    }

    override fun onDetachedFromWindow() {
        cancelMotion()
        super.onDetachedFromWindow()
    }
}
