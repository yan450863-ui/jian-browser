// SPDX-License-Identifier: Apache-2.0
package com.cookiejarapps.android.smartcookieweb.offline

import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import com.cookiejarapps.android.smartcookieweb.BrowserActivity
import com.cookiejarapps.android.smartcookieweb.R
import com.cookiejarapps.android.smartcookieweb.components.toolbar.JianChromeStyle
import com.google.android.material.snackbar.Snackbar
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChangedBy
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import mozilla.components.browser.state.selector.selectedTab
import mozilla.components.browser.state.state.TabSessionState
import mozilla.components.browser.state.store.BrowserStore
import mozilla.components.lib.state.ext.flow

/**
 * User-initiated, foreground-only collection. Reuses the live page and OfflineCapture;
 * never schedules network requests, opens links, creates another EngineView or crawls a site.
 * A destroyed Activity ends collection but keeps the pages already saved on disk.
 */
internal class OfflinePackCollector(
    private val library: OfflineLibrary,
    private val capture: OfflineCapture,
) {
    enum class Phase { WAITING, SAVING, COLLECTING, OUTSIDE, PAUSED, FULL, UNAVAILABLE }
    data class Progress(val pack: OfflineLibrary.Pack, val count: Int, val phase: Phase)

    private val progress = MutableStateFlow<Progress?>(null)
    val state = progress.asStateFlow()
    private var collectionJob: Job? = null
    private var overlayJob: Job? = null
    private var overlay: View? = null
    private var secondaryOwner: Any? = null
    private var starting = false
    private var generation = 0L

    fun canStart(tab: TabSessionState?, taskTabId: String?): Boolean =
        tab != null && canCollect(tab, taskTabId) && OfflineCapture.canSave(tab) &&
            OfflinePackUrls.safeForCollection(tab.content.url)

    suspend fun packsFor(url: String): List<OfflineLibrary.Pack> {
        val origin = OfflinePackUrls.origin(url) ?: return emptyList()
        return library.packs().filter { it.origin == origin }
    }

    fun activePackFor(tab: TabSessionState): Long? {
        val active = state.value ?: return null
        return active.pack.id.takeIf {
            tab.contextId == null && !tab.content.private &&
                OfflinePackUrls.safeForCollection(tab.content.url) &&
                OfflinePackUrls.origin(tab.content.url) == active.pack.origin
        }
    }

    suspend fun start(
        activity: BrowserActivity,
        store: BrowserStore,
        initial: TabSessionState,
        taskTabId: () -> String?,
        existingPackId: Long? = null,
    ): Boolean {
        if (starting || state.value != null || !canStart(initial, taskTabId()) ||
            !activity.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) return false
        starting = true
        try {
            val pack = if (existingPackId == null) library.createPack(initial.content.title, initial.content.url)
                else library.pack(existingPackId)
            if (pack == null) return false
            val live = store.state.selectedTab
            if (activity.isFinishing || activity.isDestroyed || live == null || live.id != initial.id ||
                live.content.url != initial.content.url || !canStart(live, taskTabId()) ||
                OfflinePackUrls.origin(live.content.url) != pack.origin) {
                if (existingPackId == null && pack.count == 0) library.deletePack(pack.id)
                return false
            }

            val token = ++generation
            progress.value = Progress(pack, pack.count, Phase.WAITING)
            attachOverlay(activity, pack.id)
            collectionJob = activity.lifecycleScope.launch {
                try {
                    activity.repeatOnLifecycle(Lifecycle.State.RESUMED) {
                        store.flow().map { it.selectedTab }
                            .distinctUntilChangedBy { candidateKey(it) }
                            .collectLatest { tab -> collectPage(activity, store, pack, tab, taskTabId, token) }
                    }
                } finally {
                    if (generation == token && progress.value?.pack?.id == pack.id) clearOverlayAndState()
                }
            }
            return true
        } finally {
            starting = false
        }
    }

    private fun candidateKey(tab: TabSessionState?) = tab?.let {
        listOf(it.id, it.content.url, it.contextId, it.content.private, it.content.loading,
            it.content.firstContentfulPaint, it.content.hasFormData, it.readerState.active,
            it.engineState.engineSession, it.engineState.crashed, it.content.loadRequest)
    }

    private fun canCollect(tab: TabSessionState, taskTabId: String?): Boolean =
        !tab.content.private && tab.contextId == null && tab.id != taskTabId &&
            !tab.engineState.crashed && !tab.readerState.active && !tab.content.hasFormData

    private suspend fun collectPage(
        activity: BrowserActivity,
        store: BrowserStore,
        pack: OfflineLibrary.Pack,
        tab: TabSessionState?,
        taskTabId: () -> String?,
        token: Long,
    ) {
        if (generation != token || state.value?.pack?.id != pack.id) return
        if (tab?.content?.private == true || activity.isJianPrivateMode) {
            // The regular collection must not follow a user into private browsing.
            stop(activity, notify = false)
            return
        }
        if (state.value?.phase == Phase.FULL) return
        if (tab == null || !canCollect(tab, taskTabId())) {
            setPhase(pack.id, Phase.PAUSED)
            return
        }
        if (OfflinePackUrls.origin(tab.content.url) != pack.origin) {
            setPhase(pack.id, Phase.OUTSIDE)
            return
        }
        if (!OfflinePackUrls.safeForCollection(tab.content.url)) {
            setPhase(pack.id, Phase.PAUSED)
            return
        }
        if (tab.content.loading || !tab.content.firstContentfulPaint || !OfflineCapture.canSave(tab)) {
            setPhase(pack.id, Phase.WAITING)
            return
        }
        val key = candidateKey(tab)
        fun current(): TabSessionState? = store.state.selectedTab?.takeIf {
            activity.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED) && !activity.isJianPrivateMode &&
                generation == token && state.value?.pack?.id == pack.id && candidateKey(it) == key &&
                canCollect(it, taskTabId()) && OfflinePackUrls.origin(it.content.url) == pack.origin
        }
        try {
            // Wait for the actual foreground page to settle, cancel on navigation.
            delay(650)
            if (current() == null) return
            if (library.findByPageKey(tab.content.url, pack.id) != null) {
                updateCount(pack.id, Phase.COLLECTING)
                return
            }
            setPhase(pack.id, Phase.SAVING)
            var result = capture.save(tab, packId = pack.id, automatic = true, current = ::current)
            if (result == OfflineCapture.Result.Failure.BUSY) {
                delay(450)
                if (current() == null) return
                result = capture.save(tab, packId = pack.id, automatic = true, current = ::current)
            }
            when (result) {
                is OfflineCapture.Result.Saved -> updateCount(pack.id, Phase.COLLECTING)
                OfflineCapture.Result.Failure.FULL -> setPhase(pack.id, Phase.FULL)
                OfflineCapture.Result.Failure.PAGE_CHANGED -> setPhase(pack.id, Phase.WAITING)
                else -> setPhase(pack.id, Phase.UNAVAILABLE)
            }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            setPhase(pack.id, Phase.UNAVAILABLE)
        }
    }

    private fun setPhase(id: Long, phase: Phase) {
        val active = state.value ?: return
        if (active.pack.id == id) progress.value = active.copy(phase = phase)
    }

    private suspend fun updateCount(id: Long, phase: Phase) {
        val pack = library.pack(id) ?: return
        val active = state.value ?: return
        if (active.pack.id == id) progress.value = Progress(pack, pack.count, phase)
    }

    suspend fun refreshActiveCount() {
        val active = state.value ?: return
        updateCount(active.pack.id, active.phase)
    }

    fun stop(activity: BrowserActivity, notify: Boolean = true) {
        val active = state.value ?: return
        generation++
        val job = collectionJob
        collectionJob = null
        clearOverlayAndState()
        job?.cancel()
        if (!notify || activity.isFinishing || activity.isDestroyed) return
        activity.lifecycleScope.launch {
            job?.join()
            val finished = try { library.pack(active.pack.id) } catch (_: Exception) { null }
            val count = finished?.count ?: active.count
            if (!activity.isFinishing && !activity.isDestroyed) {
                Snackbar.make(activity.binding.root, activity.getString(R.string.jian_offline_pack_finished, count),
                    Snackbar.LENGTH_LONG).setAction(R.string.jian_offline_pack_open) {
                    if (!activity.isJianPrivateMode) activity.startActivity(
                        OfflineLibraryActivity.packIntent(activity, active.pack.id))
                }.show()
            }
        }
    }

    /** Keep the original draggable mini status as a fallback when the attached compact bar is hidden. */
    fun setSecondaryVisible(owner: Any, visible: Boolean) {
        if (visible) secondaryOwner = owner
        else if (secondaryOwner === owner) secondaryOwner = null
        overlay?.visibility = if (secondaryOwner != null) View.GONE else View.VISIBLE
    }

    private fun clearOverlayAndState() {
        progress.value = null
        secondaryOwner = null
        overlayJob?.cancel()
        overlayJob = null
        overlay?.let { (it.parent as? FrameLayout)?.removeView(it) }
        overlay = null
    }

    /** A tiny, draggable status panel — not a web view and not a second browser process. */
    private fun attachOverlay(activity: BrowserActivity, id: Long) {
        val root = activity.binding.root
        val panel = LinearLayout(activity).apply {
            gravity = Gravity.CENTER_VERTICAL
            orientation = LinearLayout.HORIZONTAL
            elevation = dp(activity, 10).toFloat()
            background = JianChromeStyle.shape(activity, activity.getColor(R.color.jian_browser_library_fill), 16)
            setPadding(dp(activity, 10), 0, dp(activity, 4), 0)
            isClickable = true
        }
        val label = TextView(activity).apply {
            textSize = 13f
            setTextColor(activity.getColor(R.color.jian_browser_library_ink))
            maxLines = 2
            accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE
            minimumHeight = dp(activity, 44)
            gravity = Gravity.CENTER_VERTICAL
        }
        val stopButton = TextView(activity).apply {
            setText(R.string.jian_offline_pack_stop_short)
            background = JianChromeStyle.shape(activity, activity.getColor(R.color.jian_browser_surface), 9)
            textSize = 13f
            gravity = Gravity.CENTER
            setTextColor(activity.getColor(R.color.jian_browser_library_ink))
            contentDescription = activity.getString(R.string.jian_offline_pack_stop)
            setOnClickListener { stop(activity) }
        }
        panel.addView(label, LinearLayout.LayoutParams(-2, -2))
        panel.addView(stopButton, LinearLayout.LayoutParams(dp(activity, 48), dp(activity, 40)).apply { marginStart = dp(activity, 6) })
        root.addView(panel, FrameLayout.LayoutParams(-2, -2, Gravity.TOP or Gravity.END).apply {
            topMargin = dp(activity, 12)
            marginEnd = dp(activity, 12)
        })
        var startX = 0f; var startY = 0f
        var oldX = 0f; var oldY = 0f
        label.setOnTouchListener { view, event ->
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    startX = event.rawX; startY = event.rawY
                    oldX = panel.translationX; oldY = panel.translationY
                    view.parent?.requestDisallowInterceptTouchEvent(true)
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    val minX = (root.paddingLeft - panel.left).toFloat()
                    val maxX = (root.width - root.paddingRight - panel.right).toFloat()
                    val minY = (root.paddingTop - panel.top).toFloat()
                    val maxY = (root.height - root.paddingBottom - panel.bottom).toFloat()
                    panel.translationX = (oldX + event.rawX - startX).coerceIn(minX, maxOf(minX, maxX))
                    panel.translationY = (oldY + event.rawY - startY).coerceIn(minY, maxOf(minY, maxY))
                    true
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    view.parent?.requestDisallowInterceptTouchEvent(false)
                    view.performClick()
                    true
                }
                else -> false
            }
        }
        overlay = panel
        panel.visibility = if (secondaryOwner != null) View.GONE else View.VISIBLE
        overlayJob = activity.lifecycleScope.launch {
            state.collect { active ->
                if (active == null || active.pack.id != id) return@collect
                val text = active.phase.messageRes()
                label.text = activity.getString(text, active.count)
            }
        }
    }

    private fun dp(activity: BrowserActivity, value: Int) = JianChromeStyle.dp(activity, value)
}

internal fun OfflinePackCollector.Phase.messageRes(): Int = when (this) {
    OfflinePackCollector.Phase.WAITING -> R.string.jian_offline_pack_waiting
    OfflinePackCollector.Phase.SAVING -> R.string.jian_offline_pack_saving
    OfflinePackCollector.Phase.COLLECTING -> R.string.jian_offline_pack_collecting
    OfflinePackCollector.Phase.OUTSIDE -> R.string.jian_offline_pack_outside
    OfflinePackCollector.Phase.PAUSED -> R.string.jian_offline_pack_paused
    OfflinePackCollector.Phase.FULL -> R.string.jian_offline_pack_full
    OfflinePackCollector.Phase.UNAVAILABLE -> R.string.jian_offline_pack_unavailable
}
