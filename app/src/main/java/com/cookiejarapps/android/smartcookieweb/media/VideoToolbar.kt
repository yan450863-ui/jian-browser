// SPDX-License-Identifier: Apache-2.0
package com.cookiejarapps.android.smartcookieweb.media

import android.app.Dialog
import android.widget.Toast
import androidx.core.view.isVisible
import androidx.preference.PreferenceManager
import com.cookiejarapps.android.smartcookieweb.R
import com.cookiejarapps.android.smartcookieweb.components.toolbar.JianCompactFeatureBar
import com.cookiejarapps.android.smartcookieweb.components.toolbar.JianSecondaryBar
import com.cookiejarapps.android.smartcookieweb.downloads.JianDownloadHandoff
import com.cookiejarapps.android.smartcookieweb.downloads.showDownloadConfirmation
import com.cookiejarapps.android.smartcookieweb.ext.components
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import mozilla.components.browser.state.state.TabSessionState
import mozilla.components.browser.toolbar.BrowserToolbar

/** Each toolbar only accepts video events belonging to its current ordinary tab. */
internal class VideoToolbar(private val toolbar: BrowserToolbar, private val pages: Flow<TabSessionState?>,
    private val secondaryBar: JianSecondaryBar = JianSecondaryBar(toolbar),
    private val openMore: () -> Unit = {},
    private val current: () -> TabSessionState?) {
    private val context get() = toolbar.context
    private val media get() = context.components.mediaSniffer
    private val shortcuts get() = PreferenceManager.getDefaultSharedPreferences(context)
        .getBoolean("jian_video_shortcuts", true)
    private var active: CoroutineScope? = null
    private var scan: Job? = null
    private var scanPage: TabSessionState? = null
    private var pendingRefresh = false
    private var action: Job? = null
    private var dialog: Dialog? = null
    private var count = 0
    private var playingCount = 0
    private var playableCount = 0
    private var downloadableResources = false
    internal enum class DetectionPhase { SCANNING, READY, PROTECTED, UNAVAILABLE }
    internal data class Detection(val page: TabSessionState, val phase: DetectionPhase, val count: Int = 0, val playingCount: Int = 0)
    private val detection = MutableStateFlow<Detection?>(null)
    val detectionState = detection.asStateFlow()
    fun detectionFor(tab: TabSessionState?): Detection? = detection.value?.takeIf {
        MediaSniffer.matches(it.page, tab)
    }
    private var hiddenPage: Pair<String, String>? = null

    private fun clearRow() { secondaryBar.setAutomatic(null) }

    private fun update(value: Int, playing: Int = 0, playable: Int = 0, downloadable: Boolean = false) {
        if (count == value && playingCount == playing && playableCount == playable &&
            downloadableResources == downloadable) return
        count = value
        playingCount = playing
        playableCount = playable
        downloadableResources = downloadable
        clearRow()
        if (!media.enabled.value || value == 0 || !PreferenceManager.getDefaultSharedPreferences(context).getBoolean("jian_video_row", true)) return
        val tab = current() ?: return
        val page = tab.id to tab.content.url
        if (hiddenPage == page) return
        fun valid() = current()?.let { MediaSniffer.matches(tab, it) } == true && media.enabled.value
        fun action(label: Int, icon: Int, enabled: Boolean = true, accent: Boolean = false, run: () -> Unit) =
            JianCompactFeatureBar.Action(context.getString(label), icon, enabled, accent) { if (valid() && enabled) run() }
        val strip = JianCompactFeatureBar.create(context, R.drawable.jian_chrome_advanced_video,
            context.getString(if (playable > 0) R.string.jian_secondary_video else R.string.jian_secondary_media),
            context.getString(if (playing > 0) R.string.jian_secondary_video_playing else R.string.jian_secondary_video_count, value),
            listOf(
                action(R.string.jian_secondary_play, R.drawable.jian_chrome_secondary_play, enabled = playable > 0, accent = true) {
                    if (playing > 0) openPlaying() else open()
                },
                action(R.string.jian_secondary_download, R.drawable.jian_chrome_download,
                    enabled = downloadable && MediaDownloads.canSave(context)) { openDownload() },
                action(R.string.jian_secondary_resources, R.drawable.jian_chrome_folder) { open() },
                action(R.string.jian_secondary_more, R.drawable.jian_chrome_more) { openMore() }),
            context.getString(R.string.jian_hide_video_row),
            onStatus = { if (valid()) open() }) {
                hiddenPage = page
                clearRow()
            }
        secondaryBar.setAutomatic(strip)
    }

    private fun refresh(tab: TabSessionState) {
        if (media.foreground.value == null) return
        if (scan?.isActive == true && scanPage?.let { MediaSniffer.matches(it, tab) } == true) {
            pendingRefresh = true
            return
        }
        scan?.cancel()
        scanPage = tab
        pendingRefresh = false
        if (detectionFor(tab) == null) detection.value = Detection(tab, DetectionPhase.SCANNING)
        val foreground = media.foreground.value
        val full = media.enabled.value
        scan = active?.launch {
            fun currentScan() = media.foreground.value == foreground && media.enabled.value == full &&
                MediaSniffer.matches(tab, current())
            do {
                pendingRefresh = false
                delay(120)
                var result = media.snapshot(tab, current, shortcuts = shortcuts && full)
                // Native content/background ports can connect in either order at startup.
                // Retry only this still-current foreground document, never network crawling.
                for (attempt in 1..2) {
                    if (result != null || !currentScan()) break
                    delay(240L * attempt)
                    if (currentScan()) result = media.snapshot(tab, current, shortcuts = shortcuts && full)
                }
                if (!currentScan()) return@launch
                val phase = when {
                    result == null -> DetectionPhase.UNAVAILABLE
                    result.protected -> DetectionPhase.PROTECTED
                    else -> DetectionPhase.READY
                }
                val candidates = if (phase == DetectionPhase.READY) independentVideos(result) else emptyList()
                detection.value = Detection(tab, phase, candidates.size, candidates.count { it.playing })
                val mediaCount = if (full && phase == DetectionPhase.READY)
                    result?.media.orEmpty().size + result?.pieces.orEmpty().size else 0
                val downloadable = full && phase == DetectionPhase.READY && result?.media.orEmpty().any {
                    it.kind in setOf(MediaSniffer.Kind.Video, MediaSniffer.Kind.HLS, MediaSniffer.Kind.Audio) &&
                        JianDownloadHandoff.publicUrl(it.url, false) != null
                }
                update(mediaCount, candidates.count { it.playing }, candidates.size, downloadable)
            } while (pendingRefresh && currentScan())
        }
    }

    fun start(scope: CoroutineScope) {
        active = scope
        scope.launch {
            media.enabled.collect { _ ->
                hiddenPage = null
                scan?.cancel()
                detection.value = null
                dismiss()
                update(0)
                current()?.takeIf(MediaSniffer::canOpen)?.let(::refresh)
            }
        }
        scope.launch {
            media.foreground.collect { foreground ->
                scan?.cancel()
                detection.value = null
                update(0)
                if (foreground != null) current()?.takeIf(MediaSniffer::canOpen)?.let(::refresh)
            }
        }
        scope.launch {
            pages.map { tab -> tab?.takeIf(MediaSniffer::canOpen) }
                .distinctUntilChanged { old, new -> old == null && new == null || old != null &&
                    MediaSniffer.matches(old, new) && old.content.loading == new?.content?.loading }
                .collect { tab ->
                    scan?.cancel()
                    detection.value = null
                    if (tab == null || hiddenPage != (tab.id to tab.content.url)) hiddenPage = null
                    update(0)
                    if (tab != null) refresh(tab)
                }
        }
        scope.launch {
            media.videoEvents.collect { event ->
                val tab = current()?.takeIf(MediaSniffer::canOpen) ?: return@collect
                if (event.session !== tab.engineState.engineSession || event.url != tab.content.url) return@collect
                if (event.action == "toolbox") return@collect
                if (event.action == "changed") refresh(tab)
                else if (media.enabled.value && shortcuts && toolbar.hasWindowFocus() && action?.isActive != true && dialog?.isShowing != true) {
                    action = scope.launch { quick(tab, event) }
                }
            }
        }
    }

    fun dismiss() {
        action?.cancel()
        dialog?.dismiss()
        dialog = null
    }

    fun stop() {
        active = null
        scan?.cancel()
        detection.value = null
        dismiss()
        update(0)
    }

    fun toggle(showFeedback: Boolean = true) {
        media.setActive(!media.enabled.value)
        if (showFeedback) {
            Toast.makeText(context, if (media.enabled.value) "完整嗅探跟随当前普通标签，应用退到后台后关闭" else "完整嗅探已关闭，保留轻量检测", Toast.LENGTH_LONG).show()
        }
    }

    fun open() {
        val tab = current()?.takeIf(MediaSniffer::canOpen) ?: return
        val scope = active ?: return
        dialog?.dismiss()
        dialog = MediaSnifferDialog.show(context, scope, media, tab, webControls = if (media.enabled.value) ({
            if (MediaSniffer.matches(tab, current())) {
                dialog = WebPlaybackDialog.show(context, scope, media, tab, pages, current)
            }
        }) else null, current = current)
    }

    private fun openDownload() {
        val tab = current()?.takeIf(MediaSniffer::canOpen) ?: return
        val scope = active ?: return
        if (!media.enabled.value || !MediaDownloads.canSave(context) || action?.isActive == true) return
        action = scope.launch {
            fun valid() = active === scope && media.enabled.value && MediaSniffer.matches(tab, current())
            val item = uniquePlayingVideo(independentVideos(media.snapshot(tab, current)))
            if (item == null || !valid()) { if (valid()) open(); return@launch }
            val matching = media.playbackChoices(tab, current)?.players.orEmpty().filter { it.video && it.playing }
                .mapNotNull { player ->
                    media.playback(tab, current, player, "downloadSource")?.takeIf {
                        it.error == null && it.downloadUrl == item.url && player.sameTarget(it.player)
                    }?.player
                }
            val target = matching.singleOrNull()
            if (target == null || !valid()) { if (valid()) open(); return@launch }
            dialog?.dismiss()
            dialog = MediaSnifferDialog.show(context, scope, media, tab,
                playbackDownload = MediaSnifferDialog.PlaybackDownload(item.url) {
                    valid() && media.playback(tab, current, target, "downloadSource")?.let {
                        it.error == null && it.downloadUrl == item.url && target.sameTarget(it.player)
                    } == true
                }, current = current)
        }
    }

    private fun independentVideos(snapshot: MediaSniffer.Snapshot?): List<MediaSniffer.Candidate> =
        snapshot?.takeUnless { it.protected }?.media.orEmpty().filter {
            it.kind in setOf(MediaSniffer.Kind.Video, MediaSniffer.Kind.HLS) &&
                JianDownloadHandoff.publicUrl(it.url, false) != null
        }

    /** One tap transfers the uniquely identified playing video, not a guessed resource. */
    fun openPlaying() {
        val tab = current()?.takeIf(MediaSniffer::canOpen) ?: return
        val scope = active ?: return
        if (media.foreground.value == null || action?.isActive == true || !toolbar.hasWindowFocus()) return
        action = scope.launch {
            fun valid() = active === scope && MediaSniffer.matches(tab, current()) && media.foreground.value != null
            fun choose() { if (valid() && toolbar.hasWindowFocus()) open() }
            val resources = independentVideos(media.snapshot(tab, current))
            val item = uniquePlayingVideo(resources) ?: return@launch choose()
            val started = handoffVideo(media, tab, current, item, requirePlaying = true,
                canLaunch = { valid() && toolbar.hasWindowFocus() }) { position ->
                    HlsPlaybackActivity.open(context, item, tab.content.title, position, resources)
                }
            if (!started) choose()
        }
    }

    // A webpage shortcut may only act on the video under the trusted tap. Never guess from list order.
    private suspend fun quick(tab: TabSessionState, event: MediaSniffer.VideoEvent) {
        val scope = active ?: return
        fun valid() = media.enabled.value && MediaSniffer.matches(tab, current()) && active === scope && shortcuts
        fun choose() { if (valid()) open() }
        val url = event.source?.let { JianDownloadHandoff.publicUrl(it, false) } ?: return choose()
        val player = media.playbackChoices(tab, current)?.players?.firstOrNull {
            it.video && it.frameId == "0" && it.id == event.playerId
        } ?: return choose()
        suspend fun checked() = media.playback(tab, current, player, "downloadSource")
            ?.takeIf { it.error == null && it.downloadUrl == url }?.player
        suspend fun candidate() = media.snapshot(tab, current, url)?.media?.singleOrNull {
            it.url == url && it.kind in setOf(MediaSniffer.Kind.Video, MediaSniffer.Kind.HLS)
        }
        val item = candidate() ?: return choose()
        val target = checked() ?: return choose()
        if (!valid() || !toolbar.hasWindowFocus()) return
        if (event.action == "preview") {
            val started = handoffVideo(media, tab, current, item, preferred = target,
                canLaunch = { valid() && toolbar.hasWindowFocus() }) { position ->
                    HlsPlaybackActivity.open(context, item, tab.content.title, position, listOf(item))
                }
            if (!started) choose()
            return
        }
        if (!MediaDownloads.canSave(context)) return choose()
        var saving = false
        dialog = showDownloadConfirmation(context, MediaDownloads.proposal(context, item, tab.content.title, tab.id),
            valid = ::valid, local = { named, prompt ->
                if (!saving) {
                    saving = true
                    scope.launch {
                        val same = candidate()?.kind == item.kind && checked() != null
                        if (!prompt.isShowing) return@launch
                        if (same && valid()) MediaDownloads.enqueue(context, named, item.kind)
                        else Toast.makeText(context, R.string.jian_sniffer_row_changed, Toast.LENGTH_SHORT).show()
                        prompt.dismiss()
                    }
                }
            }, host = null)
    }
}

/** Multiple playing video sources require the existing resource chooser, never a guessed one. */
internal fun uniquePlayingVideo(resources: List<MediaSniffer.Candidate>): MediaSniffer.Candidate? =
    resources.singleOrNull { it.playing }
