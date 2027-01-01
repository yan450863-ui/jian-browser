// SPDX-License-Identifier: Apache-2.0
package com.cookiejarapps.android.smartcookieweb.ecosystem

import android.os.Bundle
import androidx.annotation.RequiresApi
import org.mozilla.geckoview.GeckoResult
import org.mozilla.geckoview.GeckoRuntime
import org.mozilla.geckoview.GeckoSession
import org.mozilla.geckoview.GeckoSessionSettings
import java.util.UUID

/** Manual pages have no automation grant or extension port. */
@RequiresApi(30)
internal class ManualBrowserPage(val uid: Int, runtime: GeckoRuntime, contextId: String, start: String) :
    GeckoSession.NavigationDelegate, GeckoSession.ContentDelegate {
    val token = UUID.randomUUID().toString()
    val surface = RemoteBrowserView()
    val session = GeckoSession(GeckoSessionSettings.Builder().contextId(contextId).build())
    private var url = start
    private var title = ""
    private var back = false
    private var forward = false

    init {
        session.navigationDelegate = this
        session.contentDelegate = this
        session.open(runtime)
        session.loadUri(start)
    }

    override fun onLoadRequest(session: GeckoSession, request: GeckoSession.NavigationDelegate.LoadRequest) =
        if (request.target == GeckoSession.NavigationDelegate.TARGET_WINDOW_NEW || backgroundOrigin(request.uri) == null)
            GeckoResult.deny() else GeckoResult.allow()

    override fun onLocationChange(session: GeckoSession, url: String?,
        permissions: List<GeckoSession.PermissionDelegate.ContentPermission>, hasUserGesture: Boolean) {
        if (url != null && backgroundOrigin(url) != null) this.url = url
    }
    override fun onTitleChange(session: GeckoSession, title: String?) { this.title = title.orEmpty().take(512) }
    override fun onCanGoBack(session: GeckoSession, canGoBack: Boolean) { back = canGoBack }
    override fun onCanGoForward(session: GeckoSession, canGoForward: Boolean) { forward = canGoForward }

    fun control(action: String?, target: String?): Bundle {
        when (action) {
            "state" -> Unit
            "load" -> if (target != null && backgroundOrigin(target) != null) session.loadUri(target) else return bridgeStatus("BAD_ARGS")
            "back" -> if (back) session.goBack()
            "forward" -> if (forward) session.goForward()
            "reload" -> session.reload()
            else -> return bridgeStatus("BAD_ARGS")
        }
        return bridgeStatus("OK").apply {
            putString("url", url)
            putString("title", title)
            putBoolean("canGoBack", back)
            putBoolean("canGoForward", forward)
        }
    }

    fun close() {
        surface.detach()
        session.close()
    }
}
