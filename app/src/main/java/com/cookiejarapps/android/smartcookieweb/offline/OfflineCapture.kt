// SPDX-License-Identifier: Apache-2.0
package com.cookiejarapps.android.smartcookieweb.offline

import android.net.Uri
import android.content.Context
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import mozilla.components.browser.state.state.TabSessionState
import mozilla.components.browser.state.store.BrowserStore
import mozilla.components.concept.engine.Engine
import mozilla.components.concept.engine.EngineSession
import mozilla.components.concept.engine.webextension.MessageHandler
import mozilla.components.concept.engine.webextension.Port
import mozilla.components.concept.engine.webextension.WebExtension
import mozilla.components.lib.state.ext.flow
import org.json.JSONObject
import java.util.Collections
import java.util.UUID
import java.util.WeakHashMap

internal class OfflineCapture(private val scope: CoroutineScope, private val library: OfflineLibrary, private val context: Context) {
    sealed interface Result {
        data class Saved(val id: Long) : Result
        enum class Failure : Result { NO_ARTICLE, UNAVAILABLE, PAGE_CHANGED, FULL, BUSY }
    }

    private data class Payload(val title: String, val html: String)
    private data class Request(
        val id: String, val url: String, val session: EngineSession, val reply: CompletableDeferred<Payload?>,
    )

    private val siteChanges = MutableStateFlow(0L)
    val siteState = siteChanges.asStateFlow()
    internal var siteBridge: OfflineSiteBridge? = null
        private set
    private var installed: CompletableDeferred<WebExtension?>? = null
    private val siteReady = CompletableDeferred<WebExtension?>()
    private var pending: Request? = null
    private val attached = Collections.newSetFromMap(WeakHashMap<EngineSession, Boolean>())
    private val messages = object : MessageHandler {
        override fun onPortMessage(message: Any, port: Port) {
            val data = message as? JSONObject ?: return
            scope.launch {
                val task = pending ?: return@launch
                if (port.engineSession !== task.session || data.optString("id") != task.id ||
                    port.senderUrl().substringBefore('#') != task.url.substringBefore('#') ||
                    data.optString("url") != task.url) return@launch
                val html = data.optString("html")
                task.reply.complete(if (data.optBoolean("ok") && html.length in 1..OfflineArticleHtml.MAX_BYTES) {
                    Payload(data.optString("title").take(300), html)
                } else null)
            }
        }
    }

    fun start(engine: Engine, store: BrowserStore) {
        if (installed != null) return
        val ready = CompletableDeferred<WebExtension?>()
        installed = ready
        engine.installBuiltInWebExtension("jian-offline@jianbrowser.app",
            "resource://android/assets/extensions/jian-offline/", { ready.complete(it) }, { ready.complete(null) })
        scope.launch {
            val extension = ready.await() ?: run { siteReady.complete(null); return@launch }
            try {
                siteBridge = OfflineSiteBridge(context, scope, library, this@OfflineCapture, store, extension) {
                    siteChanges.value++
                }.also { it.register() }
                siteReady.complete(extension)
                siteChanges.value++
            } catch (e: kotlinx.coroutines.CancellationException) { siteReady.cancel(e); throw e }
            catch (_: Exception) { siteReady.complete(null) }
            store.flow().map { it.tabs }.distinctUntilChanged { previous, current -> previous === current }.map { tabs ->
                tabs.asSequence().filterNot { it.content.private }.mapNotNull { tab ->
                    tab.engineState.engineSession?.let { it to (tab.contextId == null) }
                }.toList()
            }.distinctUntilChanged().collect { sessions ->
                sessions.forEach { (session, regular) -> attach(extension, session, regular) }
            }
        }
    }

    suspend fun siteUrl(packId: Long?, articleId: Long?): String? {
        val extension = withTimeoutOrNull(4000) { siteReady.await() } ?: return null
        return OfflineSiteBridge.viewerUrl(extension, packId, articleId)
    }

    private fun attach(extension: WebExtension, session: EngineSession, regular: Boolean) {
        if (attached.add(session)) extension.registerContentMessageHandler(session, PORT, messages)
        if (regular) siteBridge?.attachSession(session)
    }

    suspend fun save(tab: TabSessionState, packId: Long? = null, automatic: Boolean = false,
                     refresh: OfflineLibrary.Entry? = null,
                     current: () -> TabSessionState?): Result {
        if (pending != null) return Result.Failure.BUSY
        if (!canSave(tab)) return Result.Failure.UNAVAILABLE
        val session = tab.engineState.engineSession ?: return Result.Failure.UNAVAILABLE
        val url = tab.content.url
        if (packId != null && (tab.contextId != null || !OfflinePackUrls.safeForCollection(url))) {
            return Result.Failure.UNAVAILABLE
        }
        if (automatic && packId == null && refresh == null) return Result.Failure.UNAVAILABLE
        fun isCurrent(): Boolean = current()?.let {
            canSave(it) && it.id == tab.id && it.content.url == url && it.engineState.engineSession === session &&
                it.content.loadRequest == tab.content.loadRequest && (packId == null || it.contextId == null)
        } == true

        val request = Request(UUID.randomUUID().toString(), url, session, CompletableDeferred())
        pending = request
        try {
            val extension = withTimeoutOrNull(4000) { installed?.await() } ?: return Result.Failure.UNAVAILABLE
            if (!isCurrent()) return Result.Failure.PAGE_CHANGED
            attach(extension, session, tab.contextId == null)
            val port = withTimeoutOrNull(2500) {
                var connection = extension.getConnectedPort(PORT, session)
                while (connection == null && isCurrent()) {
                    delay(75)
                    connection = extension.getConnectedPort(PORT, session)
                }
                connection
            } ?: return if (isCurrent()) Result.Failure.UNAVAILABLE else Result.Failure.PAGE_CHANGED
            if (!isCurrent()) return Result.Failure.PAGE_CHANGED
            port.postMessage(JSONObject().put("action", "capture").put("id", request.id)
                .put("url", url).put("automatic", automatic))
            val reply = withTimeoutOrNull(5500) { request.reply.await() to true }
            if (!isCurrent()) return Result.Failure.PAGE_CHANGED
            if (reply == null) return Result.Failure.UNAVAILABLE
            val data = reply.first ?: return Result.Failure.NO_ARTICLE
            return when (val saved = library.save(url, data.title.ifBlank { tab.content.title }, data.html, packId, refresh)) {
                is OfflineLibrary.Saved.ArticleId -> Result.Saved(saved.id)
                OfflineLibrary.Saved.Empty -> Result.Failure.NO_ARTICLE
                OfflineLibrary.Saved.SpaceLimit -> Result.Failure.FULL
                OfflineLibrary.Saved.PackUnavailable -> Result.Failure.UNAVAILABLE
            }
        } finally {
            pending = null
        }
    }

    companion object {
        private const val PORT = "jianOffline"

        fun canSave(tab: TabSessionState): Boolean {
            if (tab.content.private || tab.content.loading || tab.readerState.active ||
                tab.engineState.engineSession == null || tab.content.url.length !in 1..4096) return false
            val uri = Uri.parse(tab.content.url)
            return (uri.scheme == "https" || uri.scheme == "http") && !uri.host.isNullOrBlank() && uri.userInfo == null
        }
    }
}
