package com.cookiejarapps.android.smartcookieweb.components

import android.content.Context
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Shader
import androidx.core.graphics.ColorUtils
import androidx.recyclerview.widget.RecyclerView
import com.cookiejarapps.android.smartcookieweb.R

/** Soften the leading edge without changing row positions or obscuring the first item at rest. */
internal class ListTopFade(context: Context) : RecyclerView.ItemDecoration() {
    private val density = context.resources.displayMetrics.density
    private val height = 14f * density
    private val paint = Paint().apply {
        val surface = context.getColor(R.color.jian_browser_surface)
        shader = LinearGradient(
            0f, density, 0f, height, surface, ColorUtils.setAlphaComponent(surface, 0), Shader.TileMode.CLAMP,
        )
    }

    override fun onDrawOver(canvas: Canvas, parent: RecyclerView, state: RecyclerView.State) {
        if (parent.canScrollVertically(-1)) {
            canvas.drawRect(0f, 0f, parent.width.toFloat(), height, paint)
        }
    }
}
