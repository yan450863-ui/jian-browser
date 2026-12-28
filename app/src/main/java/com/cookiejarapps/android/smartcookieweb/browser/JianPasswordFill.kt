package com.cookiejarapps.android.smartcookieweb.browser

import android.util.Log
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
import mozilla.components.concept.storage.Login
import mozilla.components.lib.state.ext.flow
import org.json.JSONObject

/** Binds a native account selection to the top-level form across device verification. */
internal class JianPasswordFill(private val scope: CoroutineScope) {
    class Form internal constructor(
        val port: Port,
        val session: EngineSession,
        val url: String,
        val id: String = UUID.randomUUID().toString(),
    )

    private class Check(
        val form: Form,
        val phase: String,
        val result: CompletableDeferred<Boolean> = CompletableDeferred(),
    )

    private var installed: CompletableDeferred<WebExtension?>? = null
    private var pending: Check? = null
    private val attached = Collections.newSetFromMap(WeakHashMap<EngineSession, Boolean>())
    private val messages = object : MessageHandler {
        override fun onPortMessage(message: Any, port: Port) {
            val data = message as? JSONObject ?: return
            scope.launch {
                val check = pending ?: return@launch
                val form = check.form
                if (port.engineSession === form.session && port.senderUrl() == form.port.senderUrl() &&
                    data.optString("id") == form.id && data.optString("phase") == check.phase &&
                    data.optString("url") == form.url
                ) check.result.complete(data.optBoolean("ok"))
            }
        }
    }

    fun start(engine: Engine, store: BrowserStore) {
        if (installed != null) return
        val ready = CompletableDeferred<WebExtension?>()
        installed = ready
        engine.installBuiltInWebExtension("jian-password-fill@jianbrowser.app",
            "resource://android/assets/extensions/jian-password-fill/", { ready.complete(it) }, {
                Log.w("JianPasswordFill", "Built-in form validation extension unavailable")
                ready.complete(null)
            })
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

    suspend fun prepareForm(page: TabSessionState, isCurrent: () -> Boolean): Form? {
        val site = passwordFillSite(page) ?: return null
        val session = page.engineState.engineSession ?: return null
        val extension = withTimeoutOrNull(1_000) { installed?.await() } ?: return null
        val port = extension.getConnectedPort(PORT, session)
        if (port == null || passwordOrigin(port.senderUrl()) != site) {
            Log.d(TAG, "Form bridge unavailable for current page")
            return null
        }
        val form = Form(port, session, page.content.url)
        return form.takeIf { exchange(form, "prepare", JSONObject(), isCurrent) }
    }

    suspend fun fill(form: Form, login: Login, isCurrent: () -> Boolean): Boolean {
        val data = JSONObject().put("username", login.username).put("password", login.password)
        return exchange(form, "apply", data, isCurrent).also {
            if (it) Log.d(TAG, "Selected login filled")
        }
    }

    private suspend fun exchange(form: Form, phase: String, data: JSONObject, isCurrent: () -> Boolean): Boolean {
        val extension = installed?.await() ?: return false
        fun connected() = extension.getConnectedPort(PORT, form.session) === form.port
        if (pending != null || !isCurrent() || !connected()) {
            Log.d(TAG, "Form $phase skipped for inactive page or connection")
            return false
        }
        val check = Check(form, phase)
        pending = check
        try {
            form.port.postMessage(data.put("id", form.id).put("url", form.url).put("phase", phase))
            val result = withTimeoutOrNull(1_000) { check.result.await() }
            when (result) {
                null -> Log.d(TAG, "Form $phase timed out")
                false -> Log.d(TAG, "Form $phase rejected")
                true -> Unit
            }
            return result == true && connected() && isCurrent()
        } finally {
            pending = null
        }
    }

    private companion object {
        const val TAG = "JianPasswordFill"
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
