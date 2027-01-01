package com.cookiejarapps.android.smartcookieweb.browser.bookmark.ui

import android.content.Context
import android.graphics.Typeface
import android.net.Uri
import android.view.Gravity
import android.view.View
import android.widget.ImageView
import android.widget.TextView
import androidx.core.view.isVisible
import com.cookiejarapps.android.smartcookieweb.R
import com.cookiejarapps.android.smartcookieweb.components.toolbar.JianChromeStyle
import com.cookiejarapps.android.smartcookieweb.components.toolbar.JianFeedback
import com.cookiejarapps.android.smartcookieweb.history.HistoryImages
import kotlinx.coroutines.*

internal fun TextView.bindDensity(preview: Boolean, allowed: () -> Boolean = { true }, change: (Boolean) -> Unit) {
    gravity = Gravity.CENTER
    textSize = 14f
    isFocusable = true
    setSingleLine()
    setTextColor(context.getColor(R.color.jian_browser_muted))
    background = JianChromeStyle.background(context, 14)
    fun show(value: Boolean) {
        text = if (value) "预览  ⇅" else "紧凑  ⇅"
        contentDescription = if (value) "切换到紧凑" else "切换到预览"
        isSelected = value
    }
    show(preview)
    setOnClickListener {
        if (!allowed()) return@setOnClickListener
        JianFeedback.tick(this)
        show(!isSelected)
        JianFeedback.reveal(this)
        change(isSelected)
    }
}

internal fun ImageView.bindSiteIcon(scope: CoroutineScope, url: String, history: Boolean, load: Boolean = true): Job? {
    val favicon = BookmarkLibrary.iconUrl(url)
    val domain = Uri.parse(url).host.orEmpty().lowercase().removePrefix("www.")
    setImageDrawable(context.siteBadge(domain))
    if (!load || favicon == null) return null
    val token = BookmarkLibrary.generation
    val epoch = HistoryImages.epoch
    return scope.launch {
        val bitmap = if (history) withContext(Dispatchers.IO) {
            HistoryImages.load(context, url, icon = true) ?: BookmarkLibrary.loadIcon(context, favicon, token)
        } else BookmarkIcons.load(context, favicon, token)
        if (bitmap != null && token == BookmarkLibrary.generation && (!history || epoch == HistoryImages.epoch)) setImageBitmap(bitmap)
    }
}

internal fun <T> View.bindPreviewImage(scope: CoroutineScope, url: String, expanded: MutableSet<T>, key: T,
    history: Boolean, load: Boolean = true): Job? {
    val image = findViewById<ImageView>(R.id.sitePreview)
    val expand = findViewById<View>(R.id.expandPreview)
    image.setImageDrawable(null)
    image.background = android.graphics.drawable.GradientDrawable(android.graphics.drawable.GradientDrawable.Orientation.TL_BR,
        intArrayOf(0xff989898.toInt(),0xff343434.toInt()))
    expand.isVisible = false
    fun resize() {
        val big = key in expanded
        layoutParams = layoutParams.apply { height = JianChromeStyle.dp(context, if (big) 230 else 146) }
        expand.contentDescription = if (big) "收起预览" else "放大预览"
    }
    resize()
    expand.setOnClickListener {
        if (!expanded.add(key)) expanded.remove(key)
        resize()
        JianFeedback.tick(it)
        JianFeedback.reveal(it)
    }
    if (!load) return null
    val epoch = HistoryImages.epoch
    val token = BookmarkLibrary.generation
    return scope.launch {
        val bitmap = withContext(Dispatchers.IO) {
            if (history) HistoryImages.load(context, url) ?: BookmarkLibrary.load(context, url) else BookmarkLibrary.load(context, url)
        }
        if (token != BookmarkLibrary.generation || history && epoch != HistoryImages.epoch) return@launch
        image.setImageBitmap(bitmap)
        expand.isVisible = bitmap != null
    }
}

private fun Context.siteBadge(domain: String): android.graphics.drawable.Drawable {
    val colors = intArrayOf(0xff444444.toInt(), 0xff444444.toInt(), 0xff444444.toInt(), 0xff444444.toInt())
    val glyph = domain.firstOrNull { it.isLetterOrDigit() }?.uppercaseChar()?.toString() ?: "•"
    val bitmap = android.graphics.Bitmap.createBitmap(80, 80, android.graphics.Bitmap.Config.ARGB_8888)
    val paint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
        color = colors[(domain.hashCode() and Int.MAX_VALUE) % colors.size]
        textSize = 62f
        textAlign = android.graphics.Paint.Align.CENTER
        typeface = Typeface.DEFAULT_BOLD
    }
    android.graphics.Canvas(bitmap).drawText(glyph, 40f, 40f - (paint.ascent() + paint.descent()) / 2, paint)
    return android.graphics.drawable.BitmapDrawable(resources, bitmap)
}
