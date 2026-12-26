// SPDX-License-Identifier: Apache-2.0
package com.cookiejarapps.android.smartcookieweb.offline

import android.content.Context
import android.net.Uri
import android.widget.Toast
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeoutOrNull
import mozilla.components.browser.state.selector.selectedTab
import mozilla.components.browser.state.state.TabSessionState
import mozilla.components.browser.state.store.BrowserStore
import mozilla.components.concept.engine.EngineSession
import mozilla.components.concept.engine.webextension.MessageHandler
import mozilla.components.concept.engine.webextension.Port
import mozilla.components.concept.engine.webextension.WebExtension
import mozilla.components.lib.state.ext.flow
import org.json.JSONObject
import java.util.Collections
import java.util.WeakHashMap

/** First-party extension page only. No offline data or native commands exposed to ordinary pages. */
internal class OfflineSiteBridge(
    private val context: Context, private val scope: CoroutineScope, private val library: OfflineLibrary,
    private val capture: OfflineCapture, private val store: BrowserStore, private val extension: WebExtension,
    private val changed: () -> Unit,
) {
    private data class Route(val packId: Long?, val articleId: Long?)
    data class Site(val packId: Long?, val articleId: Long?, val online: Boolean)
    private data class Binding(val packId: Long?, val articleId: Long?, val origin: String)
    data class Page(val id: Long, val title: String, val detail: String, val path: String)
    private val bindingPrefs = context.getSharedPreferences("jian_offline_site_tabs", Context.MODE_PRIVATE)
    private val bindings = mutableMapOf<String, Binding>().apply {
        try {
            val saved = JSONObject(bindingPrefs.getString("bindings", "{}") ?: "{}")
            saved.keys().asSequence().take(200).forEach { id ->
                val row = saved.optJSONObject(id) ?: return@forEach
                val origin = row.optString("origin")
                val articleId = row.optLong("article").takeIf { it > 0 }
                val packId = row.optLong("pack").takeIf { it > 0 }
                if (id.isNotBlank() && (articleId != null || packId != null) && OfflinePackUrls.origin(origin) == origin) {
                    put(id, Binding(packId, articleId, origin))
                }
            }
        } catch (_: Exception) { /* stale or corrupt local state */ }
    }
    private fun bindingChanged() {
        bindingPrefs.edit().putString("bindings", JSONObject().apply {
            bindings.forEach { (id, binding) ->
                put(id, JSONObject().put("pack", binding.packId ?: 0L)
                    .put("article", binding.articleId ?: 0L).put("origin", binding.origin))
            }
        }.toString()).apply()
        changed()
    }
    private val saving = mutableSetOf<String>()

    private var returnTarget: String? = null

    fun rememberHub(tabId: String) { returnTarget = tabId }

    fun takeHub(tab: TabSessionState?): Boolean {
        if (tab == null || tab.id != returnTarget || tab.content.private || tab.contextId != null) return false
        returnTarget = null
        return siteFor(tab)?.online == false
    }

    fun siteFor(tab: TabSessionState?): Site? {
        if (tab == null || tab.content.private || tab.contextId != null || tab.engineState.crashed) return null
        route(tab.content.url)?.let { return Site(it.packId, it.articleId, false) }
        val binding = bindings[tab.id] ?: return null
        if (OfflinePackUrls.origin(tab.content.url) != binding.origin) return null
        return Site(binding.packId, binding.articleId, true)
    }

    fun isSaving(tab: TabSessionState?) = tab?.id in saving

    private fun live(shown: TabSessionState): TabSessionState? = store.state.selectedTab?.takeIf {
        it.id == shown.id && it.content.url == shown.content.url && it.content.loadRequest == shown.content.loadRequest &&
            it.engineState.engineSession === shown.engineState.engineSession && siteFor(it) != null
    }

    private fun bind(tab: TabSessionState, packId: Long?, entry: OfflineLibrary.Entry) {
        val origin = OfflinePackUrls.origin(entry.url) ?: return
        val value = Binding(packId, entry.id, origin)
        if (bindings.put(tab.id, value) != value) bindingChanged()
    }

    private suspend fun activeEntry(tab: TabSessionState, site: Site): OfflineLibrary.Entry? {
        if (!site.online) return currentEntry(Route(site.packId, site.articleId))
        val id = library.findByPageKey(tab.content.url, site.packId) ?: return null
        return library.entry(id, site.packId)
    }

    /** Switch the actual selected engine session between the local copy and the live page.
     * Updating/saving is a separate explicit action and never navigates away. */
    suspend fun toggle(shown: TabSessionState) {
        val tab = live(shown) ?: return
        val site = siteFor(tab) ?: return
        val entry = activeEntry(tab, site)
        if (entry == null) {
            if (!site.online && site.articleId == null && site.packId != null) {
                val pack = library.pack(site.packId)
                val current = live(shown) ?: return
                if (pack != null && OfflinePackUrls.safeForCollection(pack.rootUrl)) {
                    val binding = Binding(pack.id, null, pack.origin)
                    if (bindings.put(current.id, binding) != binding) bindingChanged()
                    current.engineState.engineSession?.loadUrl(pack.rootUrl)
                    return
                }
            }
            notice("本页尚未保存，请先保存离线副本"); return
        }
        val current = live(shown) ?: return
        val session = current.engineState.engineSession ?: return
        bind(current, site.packId, entry)
        val target = if (site.online) viewerUrl(extension, site.packId, entry.id) else entry.url
        if (target != null) session.loadUrl(target)
    }

    suspend fun saveOnline(shown: TabSessionState) {
        val tab = live(shown) ?: return
        val site = siteFor(tab)?.takeIf { it.online } ?: return
        if (!OfflineCapture.canSave(tab) || !OfflinePackUrls.safeForCollection(tab.content.url)) {
            notice("该网页暂不可保存，请等待加载完成"); return
        }
        if (!saving.add(tab.id)) return
        changed()
        try {
            val entry = activeEntry(tab, site)
            if (live(shown) == null) return
            val result = capture.save(tab, packId = site.packId, automatic = site.packId != null || entry != null,
                refresh = entry, current = { live(shown) })
            when (result) {
                is OfflineCapture.Result.Saved -> {
                    library.entry(result.id, site.packId)?.let {
                        live(shown)?.let { current -> bind(current, site.packId, it) }
                    }
                    notice(if (entry == null) "已保存本页" else "已更新本页离线副本")
                }
                OfflineCapture.Result.Failure.FULL -> notice("离线库已满，原副本已保留")
                else -> notice("未能保存本页，原副本已保留")
            }
        } catch (e: CancellationException) { throw e }
        catch (_: Exception) { notice("未能保存本页，原副本已保留") }
        finally { saving.remove(tab.id); changed() }
    }

    suspend fun pages(shown: TabSessionState, history: Boolean): List<Page> {
        val tab = live(shown) ?: return emptyList()
        val site = siteFor(tab) ?: return emptyList()
        val origin = if (site.online) OfflinePackUrls.origin(tab.content.url)
            else activeEntry(tab, site)?.let { OfflinePackUrls.origin(it.url) }
        val entries = library.entries("", site.packId).filter {
            site.packId != null || (origin != null && OfflinePackUrls.origin(it.url) == origin)
        }
        if (!history) return entries.map { Page(it.id, it.title, it.url, it.packPath ?: OfflinePackUrls.directoryGroup(it.url)) }
        val allowed = entries.associateBy { it.id }
        return library.visits(site.packId).mapNotNull {
            allowed[it.id]?.let { entry ->
                Page(entry.id, entry.title, java.text.DateFormat.getDateTimeInstance().format(java.util.Date(it.visited)), entry.packPath ?: OfflinePackUrls.directoryGroup(entry.url))
            }
        }
    }

    suspend fun openPage(shown: TabSessionState, articleId: Long) {
        val tab = live(shown) ?: return
        val site = siteFor(tab) ?: return
        val entry = library.entry(articleId, site.packId) ?: return
        if (site.packId == null) {
            val originUrl = if (site.online) tab.content.url else activeEntry(tab, site)?.url ?: return
            if (!OfflinePackUrls.sameOrigin(originUrl, entry.url)) return
        }
        val current = live(shown) ?: return
        bind(current, site.packId, entry)
        val target = if (site.online) entry.url else viewerUrl(extension, site.packId, articleId)
        if (target != null) current.engineState.engineSession?.loadUrl(target)
    }

    private fun notice(message: String) = Toast.makeText(context, message, Toast.LENGTH_SHORT).show()

    fun register() {
        scope.launch {
            store.flow().map { state ->
                if (state.restoreComplete) state.tabs.map { it.id }.toSet() else null
            }.distinctUntilChanged().collect { ids ->
                if (ids != null && bindings.keys.retainAll(ids)) bindingChanged()
            }
        }
        scope.launch {
            // Track visited saved pages in either mode; unsaved network pages remain in normal browser history.
            store.flow().map { state ->
                state.selectedTab?.takeIf { !it.content.loading && it.content.firstContentfulPaint &&
                    siteFor(it)?.online == true }
            }.distinctUntilChanged { a, b -> a?.id == b?.id && a?.content?.url == b?.content?.url }
                .collect { tab ->
                    if (tab != null) try {
                        val site = siteFor(tab) ?: return@collect
                        val entry = activeEntry(tab, site) ?: return@collect
                        if (live(tab) != null) {
                            bind(tab, site.packId, entry)
                            library.recordVisit(site.packId, entry.id)
                        }
                    } catch (e: CancellationException) { throw e }
                    catch (_: Exception) { /* history never blocks navigation */ }
                }
        }
    }

    private val viewerSessions = Collections.newSetFromMap(WeakHashMap<EngineSession, Boolean>())

    /** A moz-extension document opened in a Gecko tab has a session dispatcher, not a
     * background dispatcher. Register its actual native app name on each regular session.
     * Gecko queues early connections until this per-session delegate is registered. */
    fun attachSession(session: EngineSession) {
        if (viewerSessions.add(session)) extension.registerContentMessageHandler(session, VIEWER_PORT, viewerMessages)
    }

    private fun matchingViewer(session: EngineSession, expected: Route): TabSessionState? =
        store.state.tabs.firstOrNull {
            !it.content.private && it.contextId == null && !it.engineState.crashed &&
                it.engineState.engineSession === session && route(it.content.url) == expected
        }

    private val viewerMessages = object : MessageHandler {
        override fun onPortMessage(message: Any, port: Port) {
            val data = message as? JSONObject ?: return
            val id = data.optString("id").takeIf { it.length in 1..80 } ?: return
            // Trust only Gecko's native sender and exact ordinary tab session, never a page-supplied URL.
            val session = port.engineSession
            val senderRoute = route(port.senderUrl())
            if (session == null || senderRoute == null) {
                reply(port, JSONObject().put("id", id).put("error", "无效的离线网站连接"))
                return
            }
            scope.launch {
                try {
                    // LocationChange and the first script message can arrive in either order.
                    val tab = matchingViewer(session, senderRoute) ?: withTimeoutOrNull(1200) {
                        store.flow().first { matchingViewer(session, senderRoute) != null }
                        matchingViewer(session, senderRoute)
                    }
                    if (tab == null) {
                        reply(port, JSONObject().put("id", id).put("error", "离线标签页已变化，请刷新"))
                        return@launch
                    }
                    val response = when (data.optString("action")) {
                        "read" -> read(senderRoute) { entry ->
                            matchingViewer(session, senderRoute)?.let { bind(it, senderRoute.packId, entry) }
                        }
                        "follow" -> {
                            val entry = currentEntry(senderRoute)
                            if (entry == null) JSONObject().put("error", "当前网页不可用")
                            else {
                                val result = follow(senderRoute, entry, data.optString("link"))
                                matchingViewer(session, senderRoute)?.let { bind(it, senderRoute.packId, entry) }
                                result
                            }
                        }
                        "position" -> position(senderRoute, data)
                        else -> JSONObject().put("error", "不支持的操作")
                    }
                    if (matchingViewer(session, senderRoute) != null) reply(port, response.put("id", id))
                    else reply(port, JSONObject().put("id", id).put("error", "离线标签页已变化，请刷新"))
                } catch (e: CancellationException) { throw e }
                catch (_: Exception) { reply(port, JSONObject().put("id", id).put("error", "暂时无法读取离线网站")) }
            }
        }
    }

    private fun reply(port: Port, json: JSONObject) {
        try { port.postMessage(json) } catch (_: Exception) { /* tab navigated or closed */ }
    }

    private fun route(sender: String): Route? {
        if (sender.length > 512) return null
        val base = viewerUrl(extension, null, null) ?: return null
        val uri = Uri.parse(sender)
        if (sender.substringBefore('?').substringBefore('#') != base || uri.fragment != null) return null
        if (uri.queryParameterNames.any { it != "pack" && it != "page" }) return null
        if (uri.getQueryParameters("pack").size > 1 || uri.getQueryParameters("page").size > 1) return null
        val pack = uri.getQueryParameter("pack")
        val page = uri.getQueryParameter("page")
        val packId = pack?.toLongOrNull()?.takeIf { it > 0 }
        val articleId = page?.toLongOrNull()?.takeIf { it > 0 }
        if ((pack != null && packId == null) || (page != null && articleId == null) ||
            (packId == null && articleId == null)) return null
        return Route(packId, articleId)
    }

    private fun rootPage(pack: OfflineLibrary.Pack, pages: List<OfflineLibrary.Entry>) =
        pages.firstOrNull { OfflinePackUrls.pageKey(it.url) == pack.rootUrl } ?: pages.firstOrNull()

    private suspend fun currentEntry(route: Route): OfflineLibrary.Entry? {
        route.articleId?.let { return library.entry(it, route.packId) }
        val pack = route.packId?.let { library.pack(it) } ?: return null
        return rootPage(pack, library.entries("", pack.id))
    }

    private fun entryJson(entry: OfflineLibrary.Entry) = JSONObject()
        .put("id", entry.id.toString()).put("title", entry.title).put("url", entry.url)
        .put("position", entry.position).put("revision", entry.revision.toString())
        .put("saved", entry.revision).put("directory", entry.packPath ?: "/")

    private suspend fun read(route: Route, onRead: (OfflineLibrary.Entry) -> Unit): JSONObject {
        val pack = route.packId?.let { library.pack(it) ?: return JSONObject().put("error", "离线网站已移除") }
        val pages = if (pack == null) emptyList() else library.entries("", pack.id)
        val id = route.articleId ?: pack?.let { rootPage(it, pages)?.id }
        // Load exactly once, rechecking membership in the same query as the content read.
        val article = id?.let { library.load(it, route.packId) }
        val result = JSONObject().put("title", pack?.title ?: article?.entry?.title ?: "离线网站")
        if (pack != null) result.put("count", pages.size)
        if (article != null) {
            try { library.recordVisit(route.packId, article.entry.id) }
            catch (e: CancellationException) { throw e }
            catch (_: Exception) { /* history never blocks viewing */ }
            onRead(article.entry)
            result.put("article", entryJson(article.entry).put("html", article.html))
            // Neighbours are drawn only from this pack, in collection order, never from global history.
            val index = pages.indexOfFirst { it.id == article.entry.id }
            if (pack != null && index >= 0) {
                result.put("index", index + 1)
                fun link(key: String, page: OfflineLibrary.Entry?) {
                    if (page == null) return
                    val local = viewerUrl(extension, pack.id, page.id) ?: return
                    result.put(key, JSONObject().put("title", page.title).put("local", local))
                }
                link("previous", pages.getOrNull(index - 1))
                link("next", pages.getOrNull(index + 1))
            }
        } else if (route.articleId != null) result.put("error", "此离线网页已移除")
        return result
    }

    private suspend fun follow(route: Route, entry: OfflineLibrary.Entry, link: String): JSONObject {
        val target = OfflinePackUrls.decodeOfflineLink(link)
            ?.takeIf { OfflinePackUrls.sameOrigin(entry.url, it) }
            ?: return JSONObject().put("error", "无效的站内链接")
        val found = library.findByPageKey(target, route.packId)
        return if (found != null) JSONObject().put("local", viewerUrl(extension, route.packId, found))
        else JSONObject().put("online", target)
    }

    private suspend fun position(route: Route, data: JSONObject): JSONObject {
        // An explicit page is already identified by the verified sender URL. Avoid reloading
        // a full article or its whole directory for each scroll. Check membership on write.
        val id = route.articleId ?: currentEntry(route)?.id
        val article = data.optString("articleId").toLongOrNull()
        val revision = data.optString("revision").toLongOrNull()
        val value = data.optInt("position", -1)
        if (id == null || article != id || revision == null || value !in 0..10000 ||
            library.savePosition(id, revision, value, route.packId) != 1) {
            return JSONObject().put("error", "离线网页已变化，未保存进度")
        }
        return JSONObject()
    }

    companion object {
        private const val VIEWER_PORT = "jianOfflineSite"
        fun viewerUrl(extension: WebExtension, packId: Long?, articleId: Long?): String? {
            val base = extension.getMetadata()?.baseUrl?.let(Uri::parse)?.takeIf {
                it.scheme == "moz-extension" && !it.host.isNullOrBlank() && it.userInfo == null && it.port == -1
            } ?: return null
            val uri = Uri.withAppendedPath(base, "site.html").buildUpon()
            packId?.let { uri.appendQueryParameter("pack", it.toString()) }
            articleId?.let { uri.appendQueryParameter("page", it.toString()) }
            return uri.build().toString()
        }
    }
}
