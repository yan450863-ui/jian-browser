// SPDX-License-Identifier: Apache-2.0
package com.cookiejarapps.android.smartcookieweb.browser

import com.cookiejarapps.android.smartcookieweb.components.toolbar.JianFeedback

import android.animation.ValueAnimator
import android.content.Context
import android.util.AttributeSet
import android.view.MotionEvent
import android.view.ViewConfiguration
import android.view.VelocityTracker
import androidx.appcompat.widget.AppCompatImageButton
import com.cookiejarapps.android.smartcookieweb.R
import com.cookiejarapps.android.smartcookieweb.components.toolbar.JianChromeStyle
import kotlin.math.abs
import kotlin.math.roundToInt

/** Only touches starting on this strip can resize the sheet. */
class SheetResizeHandle(context: Context, attrs: AttributeSet?) : AppCompatImageButton(context, attrs) {
    private val config = ViewConfiguration.get(context)
    private val slop = config.scaledTouchSlop
    private val flingSpeed = maxOf(config.scaledMinimumFlingVelocity, JianChromeStyle.dp(context, 550))
    private var tracker: VelocityTracker? = null
    private var lastEdge = 0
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
        setOnClickListener {
            JianFeedback.tick(this)
            settle(!expanded)
        }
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

    private fun settle(open: Boolean, speed: Float = 0f) {
        animator?.cancel()
        updateExpansion(open)
        val target = if (open) maximum else minimum
        if (target == current) return
        animator = ValueAnimator.ofInt(current, target).apply {
            val distance = abs(target - current)
            val normal = 105L + 105L * distance / (maximum - minimum).coerceAtLeast(1)
            duration = if (abs(speed) >= flingSpeed) {
                (1500f * distance / abs(speed)).toLong().coerceIn(85L, normal)
            } else normal
            interpolator = JianFeedback.ease
            addUpdateListener { resize(it.animatedValue as Int) }
            start()
        }
    }

    // VelocityTracker sees local coordinates. Shift the entire sample (including its history)
    // to screen space because this view moves during the gesture.
    private fun track(event: MotionEvent) {
        val velocity = tracker ?: return
        val raw = MotionEvent.obtain(event)
        raw.offsetLocation(event.rawX - event.x, event.rawY - event.y)
        velocity.addMovement(raw)
        raw.recycle()
    }

    private fun follow(event: MotionEvent) {
        track(event)
        val distance = (downY - event.rawY).roundToInt()
        if (!dragging && abs(distance) <= slop) return
        dragging = true
        resize((startHeight + distance).coerceIn(minimum, maximum))
        val edge = when (current) {
            maximum -> 1
            minimum -> -1
            else -> 0
        }
        if (edge != 0 && lastEdge != edge) {
            JianFeedback.boundary(this)
            lastEdge = edge
        } else if (current > minimum + slop && current < maximum - slop) lastEdge = 0
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (!isEnabled || maximum <= minimum) return false
        if (!touching && event.actionMasked != MotionEvent.ACTION_DOWN) return true
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                cancelMotion()
                touching = true
                tracker = VelocityTracker.obtain()
                track(event)
                lastEdge = if (current == maximum) 1 else if (current == minimum) -1 else 0
                parent.requestDisallowInterceptTouchEvent(true)
                downY = event.rawY
                startHeight = current
                isPressed = true
            }
            MotionEvent.ACTION_MOVE -> follow(event)
            MotionEvent.ACTION_UP -> {
                follow(event)
                val wasDrag = dragging
                val speed = tracker?.run {
                    computeCurrentVelocity(1000, config.scaledMaximumFlingVelocity.toFloat())
                    -yVelocity
                } ?: 0f
                cancelMotion()
                if (wasDrag) {
                    val open = sheetShouldExpand(minimum, maximum, startHeight, current, speed,
                        flingSpeed, JianChromeStyle.dp(context, 40))
                    // A short flick can settle without ever reaching either edge under the finger.
                    if (open != expanded && lastEdge == 0) JianFeedback.tick(this)
                    settle(open, speed)
                } else performClick()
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
        tracker?.recycle()
        tracker = null
        touching = false
        isPressed = false
        dragging = false
    }

    override fun onDetachedFromWindow() {
        cancelMotion()
        super.onDetachedFromWindow()
    }
}

internal fun sheetShouldExpand(min: Int, max: Int, start: Int, current: Int, speed: Float,
    flingSpeed: Int, distance: Int): Boolean {
    if (abs(speed) >= flingSpeed) return speed > 0
    val delta = current - start
    val threshold = minOf(distance, (max - min) / 3)
    return if (abs(delta) > threshold) delta > 0 else current - min >= max - current
}
