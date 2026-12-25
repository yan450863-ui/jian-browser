// SPDX-License-Identifier: Apache-2.0
package com.cookiejarapps.android.smartcookieweb

import android.content.Intent
import android.net.Uri
import android.util.Patterns
import androidx.appcompat.app.AlertDialog
import com.cookiejarapps.android.smartcookieweb.ext.components
import mozilla.components.browser.state.state.SessionState
import mozilla.components.browser.state.state.selectedOrDefaultSearchEngine
import mozilla.components.concept.engine.selection.SelectionActionDelegate
import org.mozilla.geckoview.GeckoSession.SelectionActionDelegate as GeckoAction

internal class JianSelectionActions(private val activity: BrowserActivity) : SelectionActionDelegate {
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

    // Gecko adds its own actions before sorting. Keep the order stable because menu IDs
    // are array indices. Never include Android's PROCESS_TEXT provider list.
    override fun getAllActions() = arrayOf(OPEN, NEW_TAB, BACKGROUND, TRANSLATE, SEARCH, SHARE)

    override fun sortedActions(actions: Array<String>) =
        titles.keys.filter { it in actions }.toTypedArray()

    override fun getActionTitle(id: String): CharSequence? = titles[id]

    // Returning false for native actions defers availability and execution to the active
    // Gecko selection, including empty fields, read-only text and protected input.
    override fun isActionAvailable(id: String, selectedText: String) = when (id) {
        OPEN, NEW_TAB, BACKGROUND -> link(selectedText) != null
        TRANSLATE -> selectedText.isNotBlank() && selectedText.length <= 5000
        SEARCH -> selectedText.isNotBlank() && selectedText.length <= 5000 && link(selectedText) == null &&
            activity.components.store.state.search.selectedOrDefaultSearchEngine(activity.isJianPrivateMode) != null
        SHARE -> selectedText.isNotBlank()
        else -> false
    }

    override fun performAction(id: String, selectedText: String): Boolean {
        if (!isActionAvailable(id, selectedText)) return false
        when (id) {
            TRANSLATE -> {
                translationDialog?.dismiss()
                translationDialog = JianSelectionTranslation(activity, selectedText.trim()).show { dismissed ->
                    if (translationDialog === dismissed) translationDialog = null
                }
            }
            OPEN, NEW_TAB -> activity.openJianPage(link(selectedText) ?: return false, id == NEW_TAB)
            BACKGROUND -> activity.components.tabsUseCases.addTab(
                link(selectedText) ?: return false,
                selectTab = false,
                private = activity.isJianPrivateMode,
            )
            SEARCH -> {
                val privateMode = activity.isJianPrivateMode
                val engine = activity.components.store.state.search.selectedOrDefaultSearchEngine(privateMode) ?: return false
                val searches = activity.components.searchUseCases
                val search = if (privateMode) searches.newPrivateTabSearch else searches.newTabSearch
                search.invoke(selectedText.trim(), SessionState.Source.Internal.UserEntered, true, searchEngine = engine)
            }
            SHARE -> {
                val send = Intent(Intent.ACTION_SEND).apply {
                    type = "text/plain"
                    putExtra(Intent.EXTRA_TEXT, selectedText)
                }
                activity.startActivity(Intent.createChooser(send, "分享"))
            }
            else -> return false
        }
        return true
    }

    private companion object {
        const val OPEN = "jian.open"
        const val NEW_TAB = "jian.openTab"
        const val BACKGROUND = "jian.background"
        const val TRANSLATE = "jian.translate"
        const val SEARCH = "jian.search"
        const val SHARE = "jian.share"
        val titles = linkedMapOf(
            OPEN to "打开链接", NEW_TAB to "新标签打开", BACKGROUND to "后台打开",
            GeckoAction.ACTION_CUT to "剪切",
            GeckoAction.ACTION_COPY to "复制",
            GeckoAction.ACTION_PASTE to "粘贴",
            GeckoAction.ACTION_SELECT_ALL to "全选",
            TRANSLATE to "翻译", SEARCH to "搜索", SHARE to "分享",
            GeckoAction.ACTION_PASTE_AS_PLAIN_TEXT to "粘贴为纯文本",
        )
    }
}
