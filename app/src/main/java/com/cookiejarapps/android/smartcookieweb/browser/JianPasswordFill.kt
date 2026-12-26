package com.cookiejarapps.android.smartcookieweb.browser

import cn.jianbrowser.core.SiteConnection
import java.util.Collections
import java.util.UUID
import java.util.WeakHashMap
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import mozilla.components.browser.state.state.SecurityInfo
import mozilla.components.browser.state.state.TabSessionState
import mozilla.components.browser.state.store.BrowserStore
import mozilla.components.concept.engine.Engine
import mozilla.components.concept.engine.EngineSession
import mozilla.components.concept.engine.webextension.MessageHandler
import mozilla.components.concept.engine.webextension.Port
import mozilla.components.concept.engine.webextension.WebExtension
import mozilla.components.lib.state.ext.flow
import org.json.JSONObject

internal class JianPasswordFill(private val scope: CoroutineScope, private val passwords: JianPasswords) {
    class Click(
        val port: Port,
        val url: String,
        val token: String,
        val x: Float,
        val y: Float,
        val bottom: Float,
        val scale: Float,
    )
    val clicks = kotlinx.coroutines.flow.MutableSharedFlow<Click>(extraBufferCapacity = 1)
    var latest: Click? = null
        private set
    enum class Result { FILLED, NO_FORM, UNAVAILABLE }

    private class Request(val id: String, val url: String, val session: EngineSession, val isCurrent: () -> Boolean) {
        val prepared = CompletableDeferred<Boolean>()
        val applied = CompletableDeferred<Boolean>()
    }

    private var installed: CompletableDeferred<WebExtension?>? = null
    private var pending: Request? = null
    private val attached = Collections.newSetFromMap(WeakHashMap<EngineSession, Boolean>())
    private val messages = object : MessageHandler {
        override fun onPortMessage(message: Any, port: Port) {
            val data = message as? JSONObject ?: return
            scope.launch {
                if (data.optString("phase") == "choose") {
                    val url = data.optString("url")
                    val token = data.optString("token")
                    // Gecko wraps the native port again for each message. Keep the stable
                    // connection from the extension so a reconnect invalidates this click.
                    val session = port.engineSession ?: return@launch
                    val connected = installed?.await()?.getConnectedPort(PORT, session) ?: return@launch
                    if (token.length == 36 && matchesFillDocument(url, port.senderUrl(), url) &&
                        matchesFillDocument(url, connected.senderUrl(), url)) {
                        val click = Click(
                            port = connected,
                            url = url,
                            token = token,
                            x = data.optDouble("x", 0.0).toFloat(),
                            y = data.optDouble("y", 0.0).toFloat(),
                            bottom = data.optDouble("bottom", 0.0).toFloat(),
                            scale = data.optDouble("scale", 1.0).toFloat(),
                        )
                        latest = click
                        clicks.tryEmit(click)
                    }
                    return@launch
                }
                val request = pending ?: return@launch
                if (!request.isCurrent() || port.engineSession !== request.session || data.optString("id") != request.id ||
                    !matchesFillDocument(request.url, port.senderUrl(), data.optString("url"))) return@launch
                when (data.optString("phase")) {
                    "prepared" -> request.prepared.complete(data.optBoolean("ok"))
                    "applied" -> request.applied.complete(data.optBoolean("ok"))
                }
            }
        }
    }

    fun start(engine: Engine, store: BrowserStore) {
        if (installed != null) return
        val ready = CompletableDeferred<WebExtension?>()
        installed = ready
        engine.installBuiltInWebExtension("jian-password-fill@jianbrowser.app",
            "resource://android/assets/extensions/jian-password-fill/", { ready.complete(it) }, { ready.complete(null) })
        scope.launch {
            val extension = ready.await() ?: return@launch
            store.flow().map { state ->
                state.tabs.filter { !it.content.private && it.contextId == null }.mapNotNull { it.engineState.engineSession }
            }.distinctUntilChanged().collect { sessions ->
                sessions.forEach { session ->
                    if (attached.add(session)) extension.registerContentMessageHandler(session, PORT, messages)
                }
            }
        }
    }

    suspend fun fill(page: TabSessionState, accountId: String, click: Click, current: () -> TabSessionState?): Result {
        val site = passwordFillSite(page) ?: return Result.UNAVAILABLE
        val session = page.engineState.engineSession ?: return Result.UNAVAILABLE
        val extension = installed?.await() ?: return Result.UNAVAILABLE
        val port = click.port
        if (pending != null || port.engineSession !== session) return Result.UNAVAILABLE
        val url = page.content.url
        fun isCurrent(): Boolean = current()?.let {
            it.id == page.id && it.engineState.engineSession === session && it.content.url == url &&
                it.content.loadRequest == page.content.loadRequest && passwordFillSite(it) == site &&
                latest === click && extension.getConnectedPort(PORT, session) === port &&
                matchesFillDocument(url, port.senderUrl(), click.url)
        } == true

        if (!isCurrent()) return Result.UNAVAILABLE
        val request = Request(UUID.randomUUID().toString(), url, session, ::isCurrent)
        pending = request
        try {
            port.postMessage(JSONObject().put("phase", "prepare").put("token", click.token).put("id", request.id).put("url", url))
            val prepared = withTimeoutOrNull(1_500) { request.prepared.await() } ?: return Result.UNAVAILABLE
            if (!prepared) return Result.NO_FORM
            if (!isCurrent()) return Result.UNAVAILABLE
            val login = withTimeoutOrNull(2_000) { passwords.accountForFill(accountId, site) } ?: return Result.UNAVAILABLE
            if (!isCurrent()) return Result.UNAVAILABLE
            port.postMessage(JSONObject().put("phase", "apply").put("token", click.token).put("id", request.id).put("url", url)
                .put("username", login.username).put("password", login.password))
            return when (withTimeoutOrNull(1_500) { request.applied.await() }) {
                true -> Result.FILLED
                false -> Result.NO_FORM
                null -> Result.UNAVAILABLE
            }
        } finally {
            pending = null
        }
    }

    private companion object {
        const val PORT = "jianPasswordFill"
    }
}

internal fun passwordFillSite(page: TabSessionState): String? {
    if (page.content.private || page.contextId != null || page.engineState.crashed || page.content.loading ||
        page.readerState.active || page.content.isPdf) return null
    val security = page.content.securityInfo as? SecurityInfo.Secure ?: return null
    val url = page.content.url
    if (SiteConnection.forPage(url, security.host, true, false).status != SiteConnection.Status.VERIFIED) return null
    return passwordOrigin(url)
}

internal fun matchesFillDocument(expected: String, sender: String, document: String): Boolean =
    passwordOrigin(expected) != null && expected == document && expected.substringBefore('#') == sender.substringBefore('#')
