package com.cookiejarapps.android.smartcookieweb.media

import android.net.Uri
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import mozilla.components.browser.state.selector.selectedTab
import mozilla.components.browser.state.state.TabSessionState
import mozilla.components.browser.state.store.BrowserStore
import mozilla.components.concept.engine.Engine
import mozilla.components.concept.engine.EngineSession
import mozilla.components.concept.engine.webextension.MessageHandler
import mozilla.components.concept.engine.webextension.Port
import mozilla.components.concept.engine.webextension.WebExtension
import mozilla.components.lib.state.ext.flow
import org.json.JSONArray
import org.json.JSONObject
import java.net.URI
import java.util.Collections
import java.util.UUID
import java.util.WeakHashMap

internal class MediaSniffer(private val scope: CoroutineScope, private val context: android.content.Context) {
    enum class Kind { HLS, DASH, Video, Audio, Segment }

    data class Candidate(val url: String, val kind: Kind, val playing: Boolean,
        val fileName: String? = null, val contentType: String? = null, val referrerUrl: String? = null,
        val height: Int = 0, val seconds: Long = 0, val bytes: Long = 0, val title: String? = null)

    data class Snapshot(
        val media: List<Candidate>,
        val pieces: List<Candidate>,
        val blob: Boolean,
        val protected: Boolean,
        val hasPlayback: Boolean,
    )

    data class Player(
        val frameId: String,
        val id: String,
        val playing: Boolean,
        val rate: Double,
        val seekable: Boolean,
        val position: Double?,
        val duration: Double?,
        val video: Boolean,
        val quality: Int?,
        val qualities: List<Int>,
        val muted: Boolean?,
        val liveLag: Double?,
    ) {
        fun sameTarget(other: Player?) = other?.id == id && other.frameId == frameId
    }
    data class Playback(val player: Player?, val error: String?, val downloadUrl: String? = null)
    data class PlaybackChoices(val players: List<Player>, val error: String?)
    data class VideoEvent(val session: EngineSession, val url: String, val action: String,
        val playerId: String, val source: String?)
    val videoEvents = MutableSharedFlow<VideoEvent>(extraBufferCapacity = 8)

    private data class Request(
        val session: EngineSession,
        val url: String,
        val reply: CompletableDeferred<JSONObject?>,
    )

    // Full request sniffing remains opt-in. The lightweight DOM status path is foreground-only.
    val enabled = kotlinx.coroutines.flow.MutableStateFlow(false)
    private val _foreground = kotlinx.coroutines.flow.MutableStateFlow<String?>(null)
    val foreground = _foreground
    private var browserStore: BrowserStore? = null
    private var appForeground = false
    private var scopeTab: List<Any?>? = null
    private var attachmentKey: Pair<String, EngineSession>? = null
    private var attachmentToken = ""
    private var control: Port? = null
    private var liveExtension: WebExtension? = null
    private data class LightTarget(val source: String, val expiresAt: Long, val pauseRequested: Boolean = false)
    private val lightTargets = mutableMapOf<Pair<String, String>, LightTarget>()

    private fun syncForeground() {
        val selected = if (appForeground) browserStore?.state?.selectedTab?.takeIf(::canOpen) else null
        val session = selected?.engineState?.engineSession
        val previous = scopeTab
        if (selected == null && previous == null) return
        if (selected != null && previous != null && previous[0] == selected.id &&
            previous[1] === session && previous[2] == selected.content.url &&
            previous[3] == selected.content.loadRequest) return
        // Only this session is allowed to publish events. Background pages attach on selection.
        if (session != null) liveExtension?.let { attach(it, session) }
        val identity = session?.let { selected.id to it }
        val target = session?.let { listOf(selected.id, it, selected.content.url, selected.content.loadRequest) }
        if (attachmentKey != identity) {
            attachmentKey = identity
            attachmentToken = identity?.let { UUID.randomUUID().toString() }.orEmpty()
        }
        scopeTab = target
        _foreground.value = target?.let { UUID.randomUUID().toString() }
        lightTargets.clear()
        pending.values.forEach { it.reply.complete(null) }
        syncControl()
    }

    fun setAppForeground(value: Boolean) {
        if (appForeground == value) return
        appForeground = value
        syncForeground()
        if (!value) setActive(false)
    }
    fun syncControl() {
        try { control?.postMessage(JSONObject().put("enabled", enabled.value).put("scope", _foreground.value ?: "").put("attachment", attachmentToken).put("page", scopeTab?.getOrNull(2) as? String ?: "")
            .put("night", com.cookiejarapps.android.smartcookieweb.settings.JianNightMode.dark(context) &&
                com.cookiejarapps.android.smartcookieweb.preferences.UserPreferences(context).darkenLightPages)
            .put("guardVideo", androidx.preference.PreferenceManager.getDefaultSharedPreferences(context)
                .getBoolean("jian_guard_video", true))) }
        catch (_: IllegalStateException) { control = null }
    }
    fun setActive(value: Boolean) {
        lightTargets.clear()
        enabled.value = value
        syncControl()
        if (!value) pending.values.forEach { it.reply.complete(null) }
    }

    private val installed = CompletableDeferred<WebExtension?>()
    private var started = false
    private val attached = Collections.newSetFromMap(WeakHashMap<EngineSession, Boolean>())
    private val pending = mutableMapOf<String, Request>()
    private val messages = object : MessageHandler {
        override fun onPortMessage(message: Any, port: Port) {
            val data = message as? JSONObject ?: return
            scope.launch {
                if (data.has("event")) {
                    val session = port.engineSession ?: return@launch
                    val url = data.optString("url")
                    val event = data.optString("event")
                    val selected = browserStore?.state?.selectedTab ?: return@launch
                    if (!appForeground || !canOpen(selected) || selected.engineState.engineSession !== session ||
                        selected.content.url != url || (!enabled.value && event !in setOf("toolbox", "changed"))) return@launch
                    if (event !in setOf("toolbox", "changed", "preview", "download", "choose") || !isHttp(url) ||
                        !sameOrigin(port.senderUrl(), url)) return@launch
                    videoEvents.tryEmit(VideoEvent(session, url, event, data.optString("playerId").take(64),
                        data.optString("source").takeIf(::isHttp)))
                    return@launch
                }
                val task = pending[data.optString("id")] ?: return@launch
                if (port.engineSession !== task.session || data.optString("url") != task.url ||
                    !sameOrigin(port.senderUrl(), task.url)) return@launch
                task.reply.complete(data.optJSONObject("result"))
            }
        }
    }

    fun start(engine: Engine, store: BrowserStore) {
        if (started) return
        started = true
        browserStore = store
        syncForeground()
        engine.installBuiltInWebExtension("jian-media-sniffer@jianbrowser.app",
            "resource://android/assets/extensions/jian-media-sniffer/",
            { installed.complete(it) }, { installed.complete(null) })
        scope.launch {
            val extension = installed.await() ?: return@launch
            liveExtension = extension
            attachmentKey?.second?.let { attach(extension, it) }
            extension.registerBackgroundMessageHandler("jianSnifferControl", object : MessageHandler {
                override fun onPortConnected(port: Port) {
                    scope.launch {
                        control = port
                        // Background process reconnect invalidates its remembered foreground tab.
                        // Publish a new scope so the current toolbar immediately resamples.
                        if (scopeTab != null) {
                            _foreground.value = UUID.randomUUID().toString()
                            lightTargets.clear()
                            pending.values.forEach { it.reply.complete(null) }
                        }
                        syncControl()
                    }
                }
                override fun onPortDisconnected(port: Port) {
                    scope.launch { if (control === port) control = null }
                }
            })
            store.flow().collect { if (appForeground) syncForeground() }
        }
    }

    private fun attach(extension: WebExtension, session: EngineSession) {
        if (attached.add(session)) extension.registerContentMessageHandler(session, PORT, messages)
    }

    suspend fun snapshot(tab: TabSessionState, current: () -> TabSessionState?, focusUrl: String? = null,
        shortcuts: Boolean? = null): Snapshot? =
        request(tab, current, JSONObject().put("action", "snapshot").put("focusUrl", focusUrl)
            .put("shortcuts", shortcuts))?.let { result ->
            val protected = result.optBoolean("protected")
            val items = if (protected) emptyList() else parse(result.optJSONArray("media"), 20)
            val videos = items.filter { it.kind == Kind.HLS || it.kind == Kind.Video || it.kind == Kind.DASH }
            val pageTitle = cleanVideoTitle(result.optString("pageTitle")) ?: cleanVideoTitle(current()?.content?.title)
            Snapshot(
                items.map { item ->
                    if (item.title == null && item in videos && (videos.size == 1 || item.playing))
                        item.copy(title = pageTitle) else item
                },
                if (protected) emptyList() else parse(result.optJSONArray("pieces"), 8),
                result.optBoolean("blob"), protected, result.optBoolean("hasPlayback"),
            )
        }

    suspend fun playbackChoices(tab: TabSessionState, current: () -> TabSessionState?): PlaybackChoices? {
        val result = request(tab, current, JSONObject().put("action", "queryPlayback")) ?: return null
        val choices = result.optJSONArray("players")?.let { players ->
            List(minOf(8, players.length())) { index -> parsePlayer(players.optJSONObject(index)) }
                .filterNotNull().distinctBy { it.frameId to it.id }
        } ?: listOfNotNull(parsePlayer(result.optJSONObject("player")))
        return PlaybackChoices(choices, result.optString("error").ifEmpty { null })
    }

    suspend fun playback(
        tab: TabSessionState,
        current: () -> TabSessionState?,
        player: Player,
        command: String,
        value: Double? = null,
    ): Playback? {
        val key = player.frameId to player.id
        val light = !enabled.value
        lightTargets.entries.removeAll { it.value.expiresAt < android.os.SystemClock.elapsedRealtime() }
        fun authorization() = lightTargets[key]?.takeIf { it.expiresAt >= android.os.SystemClock.elapsedRealtime() }
        if (light) {
            if (!player.video || command !in setOf("downloadSource", "pause", "play")) return null
            val authorized = authorization()
            if (command == "pause") {
                if (!player.playing || authorized == null || authorized.pauseRequested) return null
                lightTargets[key] = authorized.copy(pauseRequested = true)
            } else if (command == "play" && authorized?.pauseRequested != true) return null
            else if (command == "downloadSource" && !player.playing && authorized?.pauseRequested != true) return null
        }
        val message = JSONObject()
            .put("action", "controlPlayback").put("frameId", player.frameId).put("playerId", player.id)
            .put("command", command).put("value", value)
        val result = request(tab, current, message) ?: return null
        val updated = parsePlayer(result.optJSONObject("player"))
        if (updated != null) {
            val sameTarget = if (command == "qualityStatus") {
                updated.frameId == player.frameId && updated.id != player.id && result.optString("previousPlayerId") == player.id
            } else player.sameTarget(updated)
            if (!sameTarget) return Playback(null, "changed")
        }
        val downloadUrl = result.optString("downloadUrl").takeIf { command == "downloadSource" && updated != null && isHttp(it) }
        val error = result.optString("error").ifEmpty { null }
        if (light && command == "downloadSource" && error == null && downloadUrl != null) {
            val existing = authorization()
            if (updated?.playing == true && existing?.pauseRequested != true) {
                lightTargets[key] = LightTarget(downloadUrl, android.os.SystemClock.elapsedRealtime() + 15_000)
            } else if (existing?.source != downloadUrl) return Playback(null, "changed")
        }
        if (light && command == "play") lightTargets.remove(key)
        return Playback(updated, error, downloadUrl)
    }

    fun releaseHandoffAuthorization(player: Player) {
        lightTargets.remove(player.frameId to player.id)
    }

    suspend fun awaitPlaybackQuality(tab: TabSessionState, current: () -> TabSessionState?, player: Player): Playback {
        val result = withTimeoutOrNull(10_000) {
            var update: Playback?
            do {
                delay(300)
                update = playback(tab, current, player, "qualityStatus")
            } while (update?.error == "qualityPending")
            update
        }
        return result ?: Playback(null, "qualityFailed")
    }

    private fun parsePlayer(value: JSONObject?): Player? {
        if (value == null) return null
        val frameId = value.optString("frameId")
        val id = value.optString("id")
        val rate = value.optDouble("rate")
        if (frameId.toLongOrNull()?.let { it in 0..9_007_199_254_740_991L } != true ||
            id.length !in 1..64 || !rate.isFinite() || rate <= 0) return null
        val qualities = value.optJSONArray("qualities")?.let { array ->
            List(minOf(8, array.length())) { array.optInt(it) }.filter { it in 144..4320 }.distinct()
        }.orEmpty()
        return Player(frameId, id, value.optBoolean("playing"), rate, value.optBoolean("seekable"),
            value.optDouble("position").takeIf { it.isFinite() && it >= 0 },
            value.optDouble("duration").takeIf { it.isFinite() && it > 0 }, value.optBoolean("video"),
            value.optInt("quality").takeIf { it in 144..4320 }, qualities, value.opt("muted") as? Boolean,
            value.optDouble("liveLag").takeIf { it.isFinite() && it >= 0 })
    }

    suspend fun markAd(tab: TabSessionState, current: () -> TabSessionState?) =
        request(tab, current, JSONObject().put("action", "markAd"))?.optBoolean("ok") == true

    private suspend fun request(tab: TabSessionState, current: () -> TabSessionState?, message: JSONObject): JSONObject? {
        syncForeground()
        val token = _foreground.value ?: return null
        val full = enabled.value
        val action = message.optString("action")
        if (!full && action !in setOf("snapshot", "queryPlayback", "controlPlayback", "markAd")) return null
        if (!full && action == "snapshot") message.put("shortcuts", false)
        fun allowed() = appForeground && _foreground.value == token && enabled.value == full &&
            matches(tab, current()) && matches(tab, browserStore?.state?.selectedTab)
        if (!allowed()) return null
        val session = tab.engineState.engineSession ?: return null
        val extension = withTimeoutOrNull(2500) { installed.await() } ?: return null
        if (!allowed()) return null
        attach(extension, session)
        val port = withTimeoutOrNull(1400) {
            var connection = extension.getConnectedPort(PORT, session)
            while (connection == null && matches(tab, current())) {
                delay(70)
                connection = extension.getConnectedPort(PORT, session)
            }
            connection
        } ?: return null
        if (!allowed()) return null
        val requestId = UUID.randomUUID().toString()
        val task = Request(session, tab.content.url, CompletableDeferred())
        pending[requestId] = task
        return try {
            try {
                port.postMessage(message.put("id", requestId).put("url", task.url).put("scope", token))
            } catch (_: IllegalStateException) {
                return null
            }
            val result = withTimeoutOrNull(1600) { task.reply.await() }
            result.takeIf { allowed() }
        } finally {
            pending.remove(requestId)
        }
    }

    private fun parse(values: JSONArray?, limit: Int): List<Candidate> = buildList {
        if (values == null) return@buildList
        for (index in 0 until minOf(limit, values.length())) {
            val item = values.optJSONObject(index) ?: continue
            val url = item.optString("url")
            val kind = Kind.entries.firstOrNull { it.name == item.optString("kind") } ?: continue
            if (isHttp(url)) add(Candidate(url, kind, item.optBoolean("playing"),
                item.optString("fileName").takeIf { it.isNotBlank() && it.length <= 4096 },
                item.optString("contentType").takeIf { it.matches(Regex("[a-z0-9!#\\$&^_.+-]+/[a-z0-9!#\\$&^_.+-]+")) },
                item.optString("referrerUrl").takeIf(::isHttp), item.optInt("height"),
                item.optLong("duration"), item.optLong("bytes"), cleanVideoTitle(item.optString("title"))))
        }
    }

    companion object {
        private const val PORT = "jianMediaSniffer"

        private fun sameOrigin(first: String, second: String): Boolean {
            val source = runCatching { URI(first) }.getOrNull() ?: return false
            val page = runCatching { URI(second) }.getOrNull() ?: return false
            fun port(url: URI) = if (url.port >= 0) url.port else if (url.scheme.equals("https", true)) 443 else 80
            return source.host != null && source.host.equals(page.host, true) &&
                source.scheme.equals(page.scheme, true) && port(source) == port(page)
        }

        private fun isHttp(url: String): Boolean {
            if (url.length !in 1..4096 || url.any { it <= ' ' }) return false
            val uri = Uri.parse(url)
            return uri.scheme in listOf("https", "http") && !uri.host.isNullOrBlank() && uri.userInfo == null
        }

        fun canOpen(tab: TabSessionState): Boolean = !tab.content.private && tab.contextId == null && !tab.engineState.crashed && !tab.readerState.active &&
            tab.engineState.engineSession != null && isHttp(tab.content.url)

        fun matches(tab: TabSessionState, current: TabSessionState?): Boolean = current != null &&
            canOpen(current) && tab.id == current.id && tab.content.url == current.content.url &&
            tab.content.loadRequest == current.content.loadRequest &&
            tab.engineState.engineSession === current.engineState.engineSession
    }
}

internal fun cleanVideoTitle(raw: String?): String? = raw?.take(512)?.replace(Regex("\\s+"), " ")
    ?.filterNot { it.isISOControl() || Character.getType(it) == Character.FORMAT.toInt() }
    ?.trim()?.take(160)?.trimEnd { it.isHighSurrogate() }?.takeUnless {
        it.isBlank() || it.contains("://") || it.startsWith("blob:") || it.startsWith("about:") ||
            it.lowercase() in setOf("null", "video", "video player", "play", "视频", "播放器", "master.m3u8", "index.m3u8")
    }

internal fun MediaSniffer.Candidate.displayName(): String = title ?: cleanVideoTitle(fileName)
    ?: cleanVideoTitle(Uri.parse(url).lastPathSegment) ?: when (kind) {
        MediaSniffer.Kind.Audio -> "音频"
        MediaSniffer.Kind.Segment -> "媒体片段"
        else -> "视频"
    }
