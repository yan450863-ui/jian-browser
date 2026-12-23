// SPDX-License-Identifier: Apache-2.0
package com.cookiejarapps.android.smartcookieweb.media

import android.graphics.drawable.GradientDrawable
import android.view.View

import com.cookiejarapps.android.smartcookieweb.R

internal fun com.google.android.material.button.MaterialButton.mediaStyle(primary: Boolean = false) {
    strokeWidth = 0
    cornerRadius = (22 * resources.displayMetrics.density).toInt()
    backgroundTintList = android.content.res.ColorStateList.valueOf(context.getColor(if (primary) R.color.jian_browser_focus else R.color.jian_browser_address))
    setTextColor(android.content.res.ColorStateList(arrayOf(intArrayOf(-android.R.attr.state_enabled), intArrayOf()),
        intArrayOf(context.getColor(R.color.jian_browser_disabled), if (primary) context.getColor(R.color.jian_browser_surface) else context.getColor(R.color.jian_browser_ink))))
    iconTint = textColors
    textSize = 14f
    letterSpacing = 0f
}
internal fun View.tile(color: Int, radius: Int = 16) {
    background = GradientDrawable().apply {
        setColor(color)
        cornerRadius = radius * resources.displayMetrics.density
    }
}
