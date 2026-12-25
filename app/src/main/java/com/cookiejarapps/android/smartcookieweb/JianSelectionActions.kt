package com.cookiejarapps.android.smartcookieweb

import android.annotation.SuppressLint
import android.net.Uri
import android.util.Patterns
import android.view.ViewGroup
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.appcompat.app.AlertDialog
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.cookiejarapps.android.smartcookieweb.ext.components
import mozilla.components.concept.engine.selection.SelectionActionDelegate

internal class JianSelectionActions(
    private val activity: BrowserActivity,
    private val standard: SelectionActionDelegate,
) : SelectionActionDelegate by standard {
    private val translate = "jian.translate"
    private val open = "jian.openTab"
    private val background = "jian.background"
    private var translationDialog: AlertDialog? = null

    private fun link(text: String): String? {
        val value = text.trim()
        if (value.length !in 3..4096 || value.any { it.isWhitespace() || it.isISOControl() }) return null
        val url = if ("://" in value) value else "https://$value"
        val parsed = Uri.parse(url)
        if (parsed.scheme?.lowercase() !in listOf("http", "https") || parsed.userInfo != null ||
            !Patterns.WEB_URL.matcher(url).matches()) return null
        return url
    }

    private fun usefulStandard(id: String): Boolean {
        val title = standard.getActionTitle(id)?.toString()?.lowercase().orEmpty()
        return listOf("复制", "copy", "分享", "share").any(title::contains)
    }

    override fun getAllActions() = standard.getAllActions().filter(::usefulStandard).toTypedArray() +
        arrayOf(open, translate, background)

    override fun sortedActions(actions: Array<String>): Array<String> {
        val base = standard.sortedActions(actions.filter { it !in setOf(open, translate, background) && usefulStandard(it) }.toTypedArray()).toMutableList()
        base.addAll(minOf(1, base.size), listOf(translate, open, background))
        return base.toTypedArray()
    }

    override fun isActionAvailable(id: String, selectedText: String) = when (id) {
        translate -> selectedText.isNotBlank() && selectedText.length <= 5000
        open, background -> link(selectedText) != null
        else -> usefulStandard(id) && standard.isActionAvailable(id, selectedText)
    }

    override fun getActionTitle(id: String): CharSequence? = when (id) {
        translate -> "翻译"
        open -> "新标签打开"
        background -> "后台打开"
        else -> standard.getActionTitle(id)?.takeIf { usefulStandard(id) }
    }

    override fun performAction(id: String, selectedText: String): Boolean {
        when (id) {
            translate -> showTranslation(selectedText.trim())
            open -> activity.openJianPage(link(selectedText) ?: return false, true)
            background -> activity.components.tabsUseCases.addTab(
                link(selectedText) ?: return false,
                selectTab = false,
                private = activity.isJianPrivateMode,
            )
            else -> return usefulStandard(id) && standard.performAction(id, selectedText)
        }
        return true
    }

    @SuppressLint("SetJavaScriptEnabled")
    private fun showTranslation(text: String) {
        translationDialog?.dismiss()
        val web = WebView(activity).apply {
            layoutParams = ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
            settings.javaScriptEnabled = true
            settings.domStorageEnabled = true
            settings.allowFileAccess = false
            settings.allowContentAccess = false
            settings.javaScriptCanOpenWindowsAutomatically = false
            settings.setSupportMultipleWindows(false)
        }
        var provider = 0
        fun google() = "https://translate.google.com/?sl=auto&tl=zh-CN&op=translate&text=${Uri.encode(text)}"
        fun bing() = "https://www.bing.com/translator?from=auto&to=zh-Hans&text=${Uri.encode(text)}"
        web.webViewClient = object : WebViewClient() {
            private fun handle(url: String?): Boolean {
                if (url == null || Uri.parse(url).scheme !in listOf("http", "https")) return true
                return false
            }
            override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean = handle(request.url.toString())
            @Deprecated("Deprecated in Android API")
            override fun shouldOverrideUrlLoading(view: WebView, url: String): Boolean = handle(url)
            override fun onReceivedError(view: WebView, request: WebResourceRequest, error: android.webkit.WebResourceError) {
                if (request.isForMainFrame && provider == 0 && translationDialog?.isShowing == true) {
                    provider = 1
                    view.post { view.loadUrl(bing()) }
                }
            }
            override fun onReceivedHttpError(view: WebView, request: WebResourceRequest, response: android.webkit.WebResourceResponse) {
                if (request.isForMainFrame && response.statusCode >= 500 && provider == 0 && translationDialog?.isShowing == true) {
                    provider = 1
                    view.post { view.loadUrl(bing()) }
                }
            }
        }
        translationDialog = MaterialAlertDialogBuilder(activity)
            .setTitle("翻译所选文字")
            .setView(web, 0, 0, 0, 0)
            .setNegativeButton("关闭", null)
            .setNeutralButton("切换翻译源", null)
            .create().also { dialog ->
                dialog.setOnDismissListener { web.stopLoading(); web.destroy(); if (translationDialog === dialog) translationDialog = null }
                dialog.setOnShowListener {
                    dialog.window?.setLayout((activity.resources.displayMetrics.widthPixels * 0.92f).toInt(),
                        (activity.resources.displayMetrics.heightPixels * 0.78f).toInt())
                    dialog.getButton(AlertDialog.BUTTON_NEUTRAL).setOnClickListener {
                        provider = 1 - provider
                        web.loadUrl(if (provider == 0) google() else bing())
                    }
                }
                dialog.show()
                web.loadUrl(google())
            }
    }
}
