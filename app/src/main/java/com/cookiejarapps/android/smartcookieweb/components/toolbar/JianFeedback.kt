// SPDX-License-Identifier: Apache-2.0
package com.cookiejarapps.android.smartcookieweb.components.toolbar

import android.animation.ValueAnimator
import android.app.Activity
import android.os.Build
import android.os.SystemClock
import android.view.HapticFeedbackConstants
import android.view.View
import android.view.Window
import android.view.animation.PathInterpolator
import com.cookiejarapps.android.smartcookieweb.R

/** Call only from accepted actions. Views already handle long presses through the framework. */
internal object JianFeedback {
    private var lastTick = -100L

    fun tick(view: View) = pulse(view, if (Build.VERSION.SDK_INT >= 34)
        HapticFeedbackConstants.SEGMENT_TICK else HapticFeedbackConstants.CLOCK_TICK)

    fun boundary(view: View) = pulse(view, if (Build.VERSION.SDK_INT >= 34)
        HapticFeedbackConstants.GESTURE_THRESHOLD_ACTIVATE else HapticFeedbackConstants.CLOCK_TICK)

    fun confirm(view: View) = pulse(view, if (Build.VERSION.SDK_INT >= 30)
        HapticFeedbackConstants.CONFIRM else HapticFeedbackConstants.VIRTUAL_KEY)

    private fun pulse(view: View, effect: Int) {
        if (!view.isAttachedToWindow || !view.isShown || !view.isEnabled || !view.isHapticFeedbackEnabled) return
        val now = SystemClock.uptimeMillis()
        if (now - lastTick < 90L) return
        if (view.performHapticFeedback(effect)) lastTick = now
    }

    val ease = PathInterpolator(0.2f, 0f, 0f, 1f)

    fun panel(window: Window?) {
        if (window == null || window.context.resources.getBoolean(R.bool.jian_wide_window)) return
        window.setWindowAnimations(if (ValueAnimator.areAnimatorsEnabled()) R.style.JianPanelMotion else 0)
    }

    @Suppress("DEPRECATION")
    fun page(activity: Activity, closing: Boolean = false) {
        val enabled = ValueAnimator.areAnimatorsEnabled()
        val enter = if (enabled) R.anim.jian_panel_enter else 0
        val exit = if (enabled) R.anim.jian_panel_exit else 0
        val hold = if (enabled) R.anim.jian_panel_hold else 0
        if (Build.VERSION.SDK_INT >= 34) {
            if (!closing) {
                activity.overrideActivityTransition(Activity.OVERRIDE_TRANSITION_OPEN, enter, hold)
                activity.overrideActivityTransition(Activity.OVERRIDE_TRANSITION_CLOSE, hold, exit)
            }
        } else if (closing) activity.overridePendingTransition(hold, exit)
        else activity.overridePendingTransition(enter, hold)
    }

    /** A tiny lift for a deliberate change of layout. Never transform scrolling content. */
    fun reveal(view: View) {
        view.animate().cancel()
        view.alpha = 1f
        view.translationY = 0f
        if (!ValueAnimator.areAnimatorsEnabled() || !view.isLaidOut) return
        view.alpha = 0.74f
        view.translationY = 4f * view.resources.displayMetrics.density
        view.animate().alpha(1f).translationY(0f).setDuration(155L).setInterpolator(ease).start()
    }
}
