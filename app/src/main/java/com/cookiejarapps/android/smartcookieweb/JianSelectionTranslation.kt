// SPDX-License-Identifier: Apache-2.0
package com.cookiejarapps.android.smartcookieweb

import android.annotation.SuppressLint
import android.content.ClipData
import android.content.ClipboardManager
import android.graphics.Typeface
import android.net.Uri
import android.text.TextUtils
import android.view.Gravity
import android.view.View
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.LifecycleOwner
import com.cookiejarapps.android.smartcookieweb.components.toolbar.JianChromeStyle as Style
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import org.json.JSONTokener

/** Read the two existing translation pages without navigating a browser tab. */
internal class JianSelectionTranslation(
    private val activity: BrowserActivity,
    private val original: String,
) : DefaultLifecycleObserver {
    private enum class Source(val label: String, val host: String, val path: String, val readResult: String) {
        GOOGLE("Google", "translate.google.com", "/?sl=auto&tl=zh-CN&op=translate&text=", """
            (() => {
              const parts = document.querySelectorAll('span.ryNqvb');
              if (parts.length) return Array.from(parts, e => e.innerText).join('');
              return document.querySelector('.result-container, [jsname="W297wb"]')?.innerText || '';
            })()
        """),
        BING("Bing", "www.bing.com", "/translator?from=auto&to=zh-Hans&text=", """
            (() => {
              const output = document.querySelector('#tta_output_ta');
              return output?.value || output?.innerText || '';
            })()
        """);

        fun accepts(uri: Uri) = uri.scheme == "https" && uri.port in listOf(-1, 443) &&
            (uri.host == host || (this == BING && uri.host == "cn.bing.com"))
    }

    private fun dp(value: Int) = Style.dp(activity, value)
    private fun color(id: Int) = Style.color(activity, id)
    private fun label(value: String, size: Float, ink: Int = R.color.jian_browser_ink) = TextView(activity).apply {
        text = value
        textSize = size
        setTextColor(color(ink))
        gravity = Gravity.CENTER_VERTICAL
    }
    private fun button(value: String, action: () -> Unit) = label(value, 15f).apply {
        gravity = Gravity.CENTER
        minHeight = dp(46)
        setPadding(dp(10), 0, dp(10), 0)
        background = Style.background(activity)
        isFocusable = true
        setOnClickListener { action() }
    }

    private val privateMode = activity.isJianPrivateMode
    private var source = Source.GOOGLE
    private var page: WebView? = null
    private val result = label("", 19f).apply {
        setLineSpacing(0f, 1.15f)
        setPadding(0, dp(14), 0, dp(14))
        accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE
    }
    private val viewport = object : ScrollView(activity) {
        override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
            val limit = (activity.window.decorView.height * 0.38f).toInt()
            super.onMeasure(widthMeasureSpec, MeasureSpec.makeMeasureSpec(limit, MeasureSpec.AT_MOST))
        }
    }
    private val sources = Source.entries.associateWith { option ->
        button(option.label) { start(option, fallback = false) }
    }
    private val retry = button("重试") { start(source, fallback = false) }
    private val copy = button("复制译文") {
        activity.getSystemService(ClipboardManager::class.java)?.setPrimaryClip(ClipData.newPlainText("译文", result.text))
        if (android.os.Build.VERSION.SDK_INT < 33) Toast.makeText(activity, "已复制译文", Toast.LENGTH_SHORT).show()
    }
    private lateinit var dialog: AlertDialog

    fun show(onDismiss: (AlertDialog) -> Unit): AlertDialog {
        val panel = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(10), dp(20), dp(12))
        }
        val header = LinearLayout(activity).apply {
            gravity = Gravity.CENTER_VERTICAL
            addView(label("翻译", 20f).apply { setTypeface(null, Typeface.BOLD) }, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
            addView(Style.icon(activity, R.drawable.jian_chrome_close, "关闭翻译") { dialog.dismiss() })
        }
        panel.addView(header, MATCH_PARENT, WRAP_CONTENT)
        panel.addView(label("自动检测  →  简体中文", 13f, R.color.jian_browser_focus))
        panel.addView(label(original, 15f, R.color.jian_browser_muted).apply {
            maxLines = if (activity.resources.configuration.screenHeightDp < 480) 1 else 3
            ellipsize = TextUtils.TruncateAt.END
            setPadding(0, dp(10), 0, dp(12))
        }, MATCH_PARENT, WRAP_CONTENT)
        panel.addView(View(activity).apply { setBackgroundColor(color(R.color.jian_browser_menu_divider)) }, MATCH_PARENT, dp(1))
        viewport.addView(result, MATCH_PARENT, WRAP_CONTENT)
        panel.addView(viewport, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT, 1f))
        panel.addView(LinearLayout(activity).apply {
            gravity = Gravity.CENTER_VERTICAL
            sources.values.forEach { addView(it) }
            addView(View(activity), LinearLayout.LayoutParams(0, 0, 1f))
            addView(copy)
            addView(retry)
        }, MATCH_PARENT, WRAP_CONTENT)
        dialog = MaterialAlertDialogBuilder(activity).setView(panel).create()
        if (privateMode) dialog.window?.addFlags(android.view.WindowManager.LayoutParams.FLAG_SECURE)
        dialog.setOnDismissListener {
            stop()
            activity.lifecycle.removeObserver(this)
            onDismiss(dialog)
        }
        dialog.show()
        activity.lifecycle.addObserver(this)
        start(Source.GOOGLE, fallback = true)
        return dialog
    }

    override fun onDestroy(owner: LifecycleOwner) {
        stop()
        dialog.dismiss()
    }

    private fun stop() {
        val old = page
        page = null
        result.removeCallbacks(timeout)
        result.removeCallbacks(poll)
        old?.stopLoading()
        old?.destroy()
    }

    private var autoFallback = false
    private val timeout = Runnable { failed() }
    private val poll = object : Runnable {
        override fun run() {
            val current = page ?: return
            current.evaluateJavascript(source.readResult) { raw ->
                if (page !== current || !dialog.isShowing) return@evaluateJavascript
                val text = runCatching { JSONTokener(raw).nextValue() as? String }.getOrNull()?.trim()
                if (text.isNullOrEmpty() || text in listOf("...", "…", "Translating...", "正在翻译…")) {
                    result.postDelayed(this, 300L)
                } else {
                    stop()
                    result.text = text
                    result.setTextColor(color(R.color.jian_browser_ink))
                    copy.visibility = View.VISIBLE
                }
            }
        }
    }

    private fun failed() {
        if (page == null || !dialog.isShowing) return
        if (autoFallback) {
            start(Source.BING, fallback = false)
        } else {
            stop()
            result.text = "暂时无法翻译，请检查网络后重试，或切换翻译源。"
            retry.visibility = View.VISIBLE
        }
    }

    @SuppressLint("SetJavaScriptEnabled")
    private fun start(next: Source, fallback: Boolean) {
        stop()
        source = next
        autoFallback = fallback
        sources.forEach { (option, view) ->
            view.isSelected = option == next
            view.setTextColor(color(if (view.isSelected) R.color.jian_browser_focus else R.color.jian_browser_muted))
        }
        copy.visibility = View.GONE
        retry.visibility = View.GONE
        viewport.scrollTo(0, 0)
        result.setTextColor(color(R.color.jian_browser_muted))
        result.text = "正在用 ${next.label} 翻译…"
        val web = WebView(activity)
        page = web
        if (privateMode) {
            web.importantForAutofill = View.IMPORTANT_FOR_AUTOFILL_NO_EXCLUDE_DESCENDANTS
            android.webkit.CookieManager.getInstance().setAcceptThirdPartyCookies(web, false)
        }
        web.settings.apply {
            javaScriptEnabled = true
            domStorageEnabled = !privateMode
            allowFileAccess = false
            allowContentAccess = false
            javaScriptCanOpenWindowsAutomatically = false
            cacheMode = android.webkit.WebSettings.LOAD_NO_CACHE
        }
        web.webViewClient = object : WebViewClient() {
            override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean =
                !next.accepts(request.url)

            private fun failCurrent() {
                result.post { if (page === web) failed() }
            }

            override fun onReceivedError(view: WebView, request: WebResourceRequest, error: WebResourceError) {
                if (request.isForMainFrame) failCurrent()
            }

            override fun onReceivedHttpError(view: WebView, request: WebResourceRequest, response: WebResourceResponse) {
                if (request.isForMainFrame) failCurrent()
            }

            override fun onPageFinished(view: WebView, url: String) {
                if (page !== view || !next.accepts(Uri.parse(url))) return
                result.removeCallbacks(poll)
                result.post(poll)
            }
        }
        result.postDelayed(timeout, if (fallback) 8000L else 12000L)
        web.loadUrl("https://${next.host}${next.path}${Uri.encode(original)}")
    }
}
