// SPDX-License-Identifier: Apache-2.0
package com.cookiejarapps.android.smartcookieweb.browser.tabs

import android.content.res.ColorStateList
import android.graphics.drawable.GradientDrawable
import android.text.TextUtils
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.widget.AppCompatImageButton
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import com.cookiejarapps.android.smartcookieweb.BrowserActivity
import com.cookiejarapps.android.smartcookieweb.R
import java.util.IdentityHashMap
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import mozilla.components.browser.state.action.EngineAction
import mozilla.components.browser.state.action.LastAccessAction
import mozilla.components.browser.state.selector.findTab
import mozilla.components.browser.state.selector.selectedTab
import mozilla.components.browser.state.state.TabSessionState
import mozilla.components.browser.state.store.BrowserStore
import mozilla.components.concept.engine.Engine
import mozilla.components.concept.engine.EngineSession
import mozilla.components.concept.engine.EngineView
import mozilla.components.lib.state.ext.flow
import org.mozilla.geckoview.GeckoView
import kotlin.math.roundToInt

/**
 * A single in-app floating view of an ordinary tab. No cloned sessions or new navigations.
 * The primary presenter calls [guardMainView] before it renders, so the temporary display
 * is synchronously released before Gecko attaches that same session to the main view.
 */
internal class JianFloatingTabController(
    private val activity: BrowserActivity,
    private val root: FrameLayout,
    private val store: BrowserStore,
    private val engine: Engine,
    private val taskTabId: () -> String?,
    private val displayAllowed: () -> Boolean,
    private val expandTab: (String) -> Unit,
) {
    var tabId: String? = null
        private set
    private var movingFromMain = false
    private var restoredRequest: String? = null
    private var resumed = false
    private var engineRequest: String? = null
    private var requestTimeout: Job? = null
    private val primarySessions = IdentityHashMap<EngineView, EngineSession>()

    private var panel: LinearLayout? = null
    private var pageContainer: FrameLayout? = null
    private var title: TextView? = null
    private var hint: TextView? = null
    private var floatingView: EngineView? = null
    private var floatingSession: EngineSession? = null
    private var position: Pair<Int, Int>? = null

    init {
        activity.lifecycleScope.launch {
            activity.repeatOnLifecycle(Lifecycle.State.STARTED) {
                store.flow(activity).collect { refresh() }
            }
        }
        root.addOnLayoutChangeListener { _, l, t, r, b, oldL, oldT, oldR, oldB ->
            if (r - l != oldR - oldL || b - t != oldB - oldT) {
                panel?.let { resizePanel(it) }
                refresh()
            }
        }
    }

    fun open(id: String, movingFromMain: Boolean) {
        close()
        tabId = id
        this.movingFromMain = movingFromMain
        JianFloatingTabProtection.claim(this, id)
        refresh()
    }

    fun finishMoveFromMain() {
        if (!movingFromMain) return
        movingFromMain = false
        if (store.state.selectedTabId == tabId) failed() else refresh()
    }

    fun restore(id: String?) {
        restoredRequest = id
        refresh()
    }

    fun resume() {
        resumed = true
        refresh()
    }

    fun pause() {
        resumed = false
        hide()
    }

    fun expand() {
        val id = tabId ?: return
        close()
        if (store.state.findTab(id)?.content?.private == false) expandTab(id)
    }

    fun closeIfPresent(): Boolean {
        if (tabId == null) return false
        close()
        return true
    }

    fun close() {
        // Clear request first: removing GeckoView can synchronously emit store callbacks.
        tabId = null
        restoredRequest = null
        movingFromMain = false
        engineRequest = null
        requestTimeout?.cancel()
        requestTimeout = null
        JianFloatingTabProtection.release(this)
        hide()
        position = null
    }

    private fun failed() {
        close()
        if (resumed && !activity.isFinishing) {
            Toast.makeText(activity, R.string.jian_floating_tab_failed, Toast.LENGTH_SHORT).show()
        }
    }

    fun guardMainView(view: EngineView): EngineView = object : EngineView by view {
        override fun asView(): View = view.asView()

        override fun render(session: EngineSession) {
            // The primary presenter may react to a native tab selection before our store
            // observer. Release synchronously, not by hoping a coroutine runs first.
            if (floatingSession === session) close()
            primarySessions[view] = session
            view.render(session)
            refresh()
        }

        override fun release() {
            view.release()
            primarySessions.remove(view)
            refresh()
        }
    }

    fun refresh() {
        val state = store.state
        restoredRequest?.let { restored ->
            if (!state.restoreComplete) return
            restoredRequest = null
            val tab = state.findTab(restored)
            if (tab != null && state.selectedTab?.content?.private == false &&
                state.selectedTabId != restored && FloatingTabPolicy.canFloat(tab, taskTabId())) {
                open(restored, movingFromMain = false)
                return
            }
        }
        val id = tabId ?: return
        val tab = state.findTab(id)
        val main = state.selectedTab
        if (tab == null || tab.content.private || main == null || main.content.private ||
            id == taskTabId() || tab.contextId != null) {
            close()
            return
        }
        if (main.id == id) {
            if (!movingFromMain) close()
            return
        }
        movingFromMain = false
        if (FloatingTabPolicy.needsMainTab(tab)) {
            // Expand for permission prompts, downloads or full screen instead of sending
            // them to the wrong selected tab. If paused, wait until the activity resumes.
            hide()
            if (resumed && displayAllowed()) expand()
            return
        }
        if (!FloatingTabPolicy.canFloat(tab, taskTabId())) {
            close()
            return
        }
        if (!resumed || !displayAllowed() || root.width <= 0 || root.height <= 0) {
            hide()
            return
        }
        val session = tab.engineState.engineSession
        if (!FloatingTabPolicy.mayBind(tab, main.id, taskTabId(),
                session != null && primarySessions.values.any { it === session })) {
            hide()
            return
        }

        showPanel(tab)
        if (session == null) {
            releaseView()
            hint?.visibility = View.VISIBLE
            if (engineRequest != id) {
                engineRequest = id
                store.dispatch(EngineAction.CreateEngineSessionAction(id))
                requestTimeout?.cancel()
                requestTimeout = activity.lifecycleScope.launch {
                    delay(10_000)
                    if (tabId == id && store.state.findTab(id)?.engineState?.engineSession == null) failed()
                }
            }
            return
        }
        engineRequest = null
        requestTimeout?.cancel()
        requestTimeout = null
        if (session === floatingSession) return
        releaseView()
        try {
            val view = engine.createView(activity)
            // GeckoView's default SurfaceView would intersect the main page surface.
            // A TextureView is intentionally used only for this small, draggable window.
            val frame = view.asView() as? ViewGroup ?: error("Engine view is not a container")
            val gecko = (0 until frame.childCount).map(frame::getChildAt)
                .filterIsInstance<GeckoView>().single()
            gecko.setViewBackend(GeckoView.BACKEND_TEXTURE_VIEW)
            floatingView = view
            floatingSession = session
            view.onCreate()
            view.setActivityContext(activity)
            view.asView().visibility = View.VISIBLE
            view.onStart()
            view.onResume()
            pageContainer?.addView(view.asView(), FrameLayout.LayoutParams(-1, -1))
            view.render(session)
            JianFloatingTabProtection.markVisible(this, id)
            hint?.visibility = View.GONE
            // Opening an interactive floating tab is an actual access, not merely
            // a card preview; let the same recency clock update the tab tray.
            store.dispatch(LastAccessAction.UpdateLastAccessAction(id, System.currentTimeMillis()))
        } catch (_: RuntimeException) {
            failed()
        }
    }

    private fun releaseView() {
        JianFloatingTabProtection.markHidden(this)
        val view = floatingView ?: return
        floatingView = null
        floatingSession = null
        runCatching { view.onPause() }
        // Release explicitly before detaching to preserve the native session.
        runCatching { view.release() }
        (view.asView().parent as? ViewGroup)?.removeView(view.asView())
        runCatching { view.onStop() }
        runCatching { view.setActivityContext(null) }
        runCatching { view.onDestroy() }
    }

    private fun hide() {
        releaseView()
        panel?.let { root.removeView(it) }
        panel = null
        pageContainer = null
        title = null
        hint = null
    }

    private fun dp(n: Int) = (n * activity.resources.displayMetrics.density).roundToInt()

    private fun showPanel(tab: TabSessionState) {
        if (panel == null) {
            val surface = activity.getColor(R.color.jian_browser_surface)
            val ink = activity.getColor(R.color.jian_browser_ink)
            val card = LinearLayout(activity).apply {
                orientation = LinearLayout.VERTICAL
                background = GradientDrawable().apply {
                    setColor(surface)
                    cornerRadius = dp(12).toFloat()
                    setStroke(dp(1), activity.getColor(R.color.jian_browser_focus))
                }
                elevation = dp(12).toFloat()
                clipToOutline = true
                isClickable = true
            }
            val bar = LinearLayout(activity).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setBackgroundColor(surface)
            }
            val name = TextView(activity).apply {
                gravity = Gravity.CENTER_VERTICAL
                setPadding(dp(10), 0, dp(4), 0)
                setTextColor(ink)
                textSize = 13f
                maxLines = 1
                ellipsize = TextUtils.TruncateAt.END
            }
            bar.addView(name, LinearLayout.LayoutParams(0, -1, 1f))
            fun action(icon: Int, label: Int, execute: () -> Unit) =
                AppCompatImageButton(activity).apply {
                    setImageResource(icon)
                    imageTintList = ColorStateList.valueOf(ink)
                    contentDescription = activity.getString(label)
                    tooltipText = contentDescription
                    val typed = android.util.TypedValue()
                    if (activity.theme.resolveAttribute(android.R.attr.selectableItemBackgroundBorderless, typed, true)) {
                        setBackgroundResource(typed.resourceId)
                    }
                    setOnClickListener { execute() }
                }
            bar.addView(action(R.drawable.jian_chrome_fullscreen, R.string.jian_floating_tab_expand, ::expand),
                LinearLayout.LayoutParams(dp(44), -1))
            bar.addView(action(R.drawable.jian_chrome_close, R.string.jian_floating_tab_close, ::close),
                LinearLayout.LayoutParams(dp(44), -1))
            card.addView(bar, LinearLayout.LayoutParams(-1, dp(48)))
            val page = FrameLayout(activity)
            val loading = TextView(activity).apply {
                text = activity.getString(R.string.jian_floating_tab_loading)
                setTextColor(ink)
                gravity = Gravity.CENTER
            }
            page.addView(loading, FrameLayout.LayoutParams(-1, -1))
            card.addView(page, LinearLayout.LayoutParams(-1, 0, 1f))
            title = name
            hint = loading
            pageContainer = page
            panel = card
            root.addView(card, FrameLayout.LayoutParams(dp(280), dp(320)))
            resizePanel(card)
            setDrag(name, card)
        }
        title?.text = tab.content.title.takeIf { it.isNotBlank() } ?: tab.content.url
    }

    private fun resizePanel(card: LinearLayout) {
        val margin = dp(8)
        val availableWidth = (root.width - root.paddingLeft - root.paddingRight).coerceAtLeast(1)
        val availableHeight = (root.height - root.paddingTop - root.paddingBottom).coerceAtLeast(1)
        val width = (availableWidth * .73f).roundToInt().coerceAtLeast(dp(180)).coerceAtMost(dp(400))
            .coerceAtMost((availableWidth - margin * 2).coerceAtLeast(1))
        val height = (availableHeight * .50f).roundToInt().coerceAtLeast(dp(140)).coerceAtMost(dp(460))
            .coerceAtMost((availableHeight - margin * 2).coerceAtLeast(1))
        val maxX = (availableWidth - width - margin).coerceAtLeast(0)
        val maxY = (availableHeight - height - margin).coerceAtLeast(0)
        val (x, y) = position ?: (maxX to (maxY - dp(58)).coerceAtLeast(0))
        val left = x.coerceIn(0, maxX)
        val top = y.coerceIn(0, maxY)
        card.layoutParams = FrameLayout.LayoutParams(width, height, Gravity.TOP or Gravity.LEFT).apply {
            leftMargin = left
            topMargin = top
        }
        position = left to top
    }

    private fun setDrag(handle: View, card: LinearLayout) {
        var originX = 0f
        var originY = 0f
        var startX = 0
        var startY = 0
        handle.setOnTouchListener { v, event ->
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    originX = event.rawX
                    originY = event.rawY
                    val params = card.layoutParams as FrameLayout.LayoutParams
                    startX = params.leftMargin
                    startY = params.topMargin
                    v.parent?.requestDisallowInterceptTouchEvent(true)
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    position = (startX + (event.rawX - originX).roundToInt()) to
                        (startY + (event.rawY - originY).roundToInt())
                    resizePanel(card)
                    true
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    v.parent?.requestDisallowInterceptTouchEvent(false)
                    if (event.actionMasked == MotionEvent.ACTION_UP &&
                        kotlin.math.abs(event.rawX - originX) < dp(4) && kotlin.math.abs(event.rawY - originY) < dp(4)) {
                        v.performClick()
                    }
                    true
                }
                else -> false
            }
        }
    }
}
