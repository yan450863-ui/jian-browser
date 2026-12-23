// SPDX-License-Identifier: Apache-2.0
package com.cookiejarapps.android.smartcookieweb.components.toolbar

import android.animation.ValueAnimator
import android.view.View
import android.view.ViewGroup
import android.view.ViewTreeObserver
import android.widget.FrameLayout
import mozilla.components.browser.toolbar.BrowserToolbar

/** Shared anchor/lifecycle for secondary feature strips. Explicit user-opened strips take
 * precedence over automatic discovery strips; both can never cover the same space. */
internal class JianSecondaryBar(private val toolbar: BrowserToolbar, private val onChanged: () -> Unit = {}) {
    private var automatic: View? = null
    private var manual: View? = null
    private var contextual: View? = null
    private var shownOwner = 0
    private var shown: View? = null
    private val position = IntArray(2)
    private val origin = IntArray(2)
    private val align = ViewTreeObserver.OnPreDrawListener {
        shown?.let { strip ->
            val host = strip.parent as? ViewGroup ?: return@let
            toolbar.getLocationInWindow(position)
            host.getLocationInWindow(origin)
            val y = position[1] - origin[1]
            strip.visibility = if (toolbar.isShown && y >= 0 && y + toolbar.height <= host.height + 1)
                View.VISIBLE else View.INVISIBLE
            strip.y = (if (y > host.height / 2) y - strip.height else y + toolbar.height).toFloat()
            strip.x = (position[0] - origin[0]).toFloat()
            if (toolbar.width > 0 && strip.layoutParams.width != toolbar.width)
                strip.layoutParams = strip.layoutParams.apply { width = toolbar.width }
        }
        true
    }
    fun setAutomatic(view: View?) { automatic = view; render() }
    fun setManual(view: View?) { manual = view; render() }
    fun setContextual(view: View?) { contextual = view; render() }
    val contextualVisible get() = contextual != null && shown === contextual
    fun clear() { manual = null; contextual = null; automatic = null; render() }

    private fun render() {
        val next = manual ?: contextual ?: automatic
        val owner = when { manual != null -> 3; contextual != null -> 2; automatic != null -> 1; else -> 0 }
        if (next === shown) return
        val animate = shownOwner != owner && ValueAnimator.areAnimatorsEnabled()
        shown?.let { strip ->
            strip.animate().cancel()
            if (strip.viewTreeObserver.isAlive) strip.viewTreeObserver.removeOnPreDrawListener(align)
            (strip.parent as? ViewGroup)?.removeView(strip)
        }
        shown = null
        shownOwner = 0
        if (next == null) { onChanged(); return }
        val host = toolbar.rootView.findViewById<FrameLayout>(android.R.id.content) ?: run { onChanged(); return }
        host.addView(next, FrameLayout.LayoutParams(toolbar.width, JianChromeStyle.dp(toolbar.context, JianCompactFeatureBar.HEIGHT_DP)))
        shown = next
        shownOwner = owner
        next.viewTreeObserver.addOnPreDrawListener(align)
        if (animate) {
            next.alpha = 0f
            next.animate().alpha(1f).setDuration(150).start()
        } else next.alpha = 1f
        onChanged()
    }
}
