package com.cookiejarapps.android.smartcookieweb.browser

import android.content.Context
import com.cookiejarapps.android.smartcookieweb.R
import android.view.Gravity
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.appcompat.app.AlertDialog
import com.cookiejarapps.android.smartcookieweb.components.toolbar.JianChromeStyle
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import mozilla.components.browser.state.search.SearchEngine

internal fun SearchEngine.displayLabel() = when(id) {
    "jian-baidu" -> "百度"
    "jian-bing" -> "必应国内"
    "jian-global-bing" -> "必应国际"
    CUSTOM_SEARCH_ID -> "自定义"
    else -> name
}

internal fun engineChooser(context: Context, title: Int, ids: List<String>, labels: List<String>, selected: Int,
                           choose: (AlertDialog,Int) -> Unit): AlertDialog {
    fun dp(n: Int) = JianChromeStyle.dp(context,n)
    val body = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(18),dp(10),dp(18),0) }
    val dialog = MaterialAlertDialogBuilder(context).setTitle(title).setView(ScrollView(context).apply { addView(body) })
        .setNegativeButton(android.R.string.cancel,null).create()
    val grouped = ids.indices.groupBy { when(ids[it]) {
        "jian-baidu", "jian-bing", "jian-sogou", "jian-so" -> "国内"
        CUSTOM_SEARCH_ID -> "自定义"
        else -> "国际"
    } }
    for (section in listOf("国内","国际","自定义")) {
        val indices = grouped[section] ?: continue
        body.addView(TextView(context).apply {
            text = section
            textSize = 13f
            setTextColor(context.getColor(R.color.jian_browser_muted))
            setPadding(dp(6),dp(10),0,dp(4))
        })
        for (pair in indices.chunked(2)) {
            val row = LinearLayout(context)
            body.addView(row)
            for (index in pair) {
                val active = index == selected
                val button = TextView(context).apply {
                    text = labels[index]
                    textSize = 14f
                    gravity = Gravity.CENTER
                    minHeight = dp(46)
                    setPadding(dp(3),dp(6),dp(3),dp(6))
                    setTextColor(context.getColor(if (active) R.color.jian_browser_focus else R.color.jian_browser_ink))
                    background = JianChromeStyle.shape(context,context.getColor(if (active) R.color.jian_browser_selected else R.color.jian_browser_address),14)
                    isSelected = active
                    isFocusable = true
                    setOnClickListener { choose(dialog,index) }
                }
                row.addView(button,LinearLayout.LayoutParams(0,-2,1f).apply { setMargins(dp(3),dp(3),dp(3),dp(3)) })
            }
        }
    }
    return dialog
}
