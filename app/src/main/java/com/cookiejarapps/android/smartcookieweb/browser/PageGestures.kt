// SPDX-License-Identifier: Apache-2.0
package com.cookiejarapps.android.smartcookieweb.browser

import android.graphics.Rect
import android.view.MotionEvent
import android.view.View
import com.cookiejarapps.android.smartcookieweb.components.Components
import com.cookiejarapps.android.smartcookieweb.components.toolbar.JianFeedback
import com.cookiejarapps.android.smartcookieweb.ext.isKeyboardVisible
import com.cookiejarapps.android.smartcookieweb.preferences.UserPreferences
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import mozilla.components.browser.state.selector.selectedTab
import mozilla.components.concept.engine.EngineSession
import mozilla.components.concept.engine.webextension.MessageHandler
import mozilla.components.concept.engine.webextension.Port
import mozilla.components.concept.engine.webextension.WebExtension
import mozilla.components.lib.state.ext.flow
import org.json.JSONObject
import java.util.Collections
import java.util.WeakHashMap
import kotlin.math.abs
import kotlin.math.min

/** Observe without intercepting Gecko's touch stream, including pinch and native scrolling. */
internal class PageGestures(private val app: Components) {
    private val channel = "jianGestures"
    private var extension: WebExtension? = null
    private val attached = Collections.newSetFromMap(WeakHashMap<EngineSession, Boolean>())
    private var feedback: ((String) -> Unit)? = null
    private var sequence = 0L
    private val handler = object : MessageHandler {
        override fun onPortMessage(message: Any, port: Port) {
            val data = message as? JSONObject ?: return
            app.applicationScope.launch {
                val tab = app.store.state.selectedTab ?: return@launch
                if (data.optLong("id") != sequence || port.engineSession !== tab.engineState.engineSession) return@launch
                val callback = feedback
                feedback = null
                callback?.invoke(data.optString("result"))
            }
        }
    }

    fun start() {
        app.engine.installBuiltInWebExtension("jian-gestures@jianbrowser.app",
            "resource://android/assets/extensions/jian-gestures/", { installed ->
                extension = installed
                app.applicationScope.launch {
                    app.store.flow().map { state ->
                        state.selectedTab?.takeUnless { it.content.private }?.engineState?.engineSession
                    }.distinctUntilChanged().collect { session ->
                        if (session != null && attached.add(session)) {
                            installed.registerContentMessageHandler(session, channel, handler)
                        }
                    }
                }
            }, { android.util.Log.w("PageGestures", "Gesture extension unavailable") })
    }

    inner class Touch(private val page: View, private val toolbar: View) {
        private val prefs = UserPreferences(page.context)
        private val density = page.resources.displayMetrics.density
        private val bounds = Rect()
        private var fingers = 0
        private val x = FloatArray(2)
        private val y = FloatArray(2)
        private var sourceId: String? = null
        private var sourceUrl = ""
        private var direction = 0

        fun observe(event: MotionEvent) {
            val action = event.actionMasked
            if (action == MotionEvent.ACTION_DOWN) {
                fingers = 0
                direction = 0
                feedback = null
                val tab = app.store.state.selectedTab ?: return
                if (!prefs.gesturesEnabled || prefs.pageGestureMode !in 0..2 || tab.content.private ||
                    !page.getGlobalVisibleRect(bounds) || !bounds.contains(event.rawX.toInt(), event.rawY.toInt()) ||
                    toolbar.getGlobalVisibleRect(bounds) && bounds.contains(event.rawX.toInt(), event.rawY.toInt()) ||
                    page.rootView.isKeyboardVisible()) return
                sourceId = tab.id
                sourceUrl = tab.content.url
                fingers = 1
                x[0] = event.x
                y[0] = event.y
                return
            }
            if (fingers == 0) return
            val elapsed = event.eventTime - event.downTime
            if (action == MotionEvent.ACTION_CANCEL || elapsed > 850 || event.pointerCount > 2) {
                fingers = 0
                return
            }
            if (action == MotionEvent.ACTION_POINTER_DOWN) {
                if (fingers != 1 || elapsed > 180 || prefs.pageGestureMode != 0) {
                    fingers = 0
                    return
                }
                fingers = 2
                for (i in 0..1) { x[i] = event.getX(i); y[i] = event.getY(i) }
                return
            }
            if (event.pointerCount == fingers) {
                val dx = event.x - x[0]
                val dy = event.y - y[0]
                if (abs(dy) > 34 * density && abs(dy) > abs(dx) || fingers == 2 &&
                    (abs(event.getX(1) - x[1] - dx) > 20 * density || abs(event.getY(1) - y[1] - dy) > 20 * density)) {
                    fingers = 0
                    return
                }
                if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_POINTER_UP) {
                    val threshold = min(90 * density, page.width * 0.23f)
                    if (abs(dx) >= threshold && abs(dx) > 2.4f * abs(dy)) direction = if (dx < 0) 1 else -1
                }
            }
            if (action == MotionEvent.ACTION_UP) {
                val count = fingers
                fingers = 0
                if (direction != 0 && elapsed >= 55) finish(count, direction)
            }
        }

        private fun finish(count: Int, step: Int) {
            val tab = app.store.state.selectedTab ?: return
            val session = tab.engineState.engineSession ?: return
            if (tab.id != sourceId || tab.content.url != sourceUrl || !page.hasWindowFocus()) return
            val mode = prefs.pageGestureMode
            val history = if (count == 2) mode == 0 else mode == 1
            val port = extension?.getConnectedPort(channel, session) ?: return
            val id = ++sequence
            feedback = response@{ result ->
                if (!page.isShown || !page.hasWindowFocus() || !prefs.gesturesEnabled || prefs.pageGestureMode != mode) return@response
                if (history && result == "history" && app.store.state.selectedTab?.content?.url == tab.content.url) {
                    when {
                        step < 0 && tab.content.canGoBack -> app.sessionUseCases.goBack(tab.id)
                        step > 0 && tab.content.canGoForward -> app.sessionUseCases.goForward(tab.id)
                        else -> { JianFeedback.boundary(page); return@response }
                    }
                    JianFeedback.tick(page)
                } else if (result == "changed") JianFeedback.tick(page)
                else if (result == "edge") JianFeedback.boundary(page)
            }
            page.postDelayed({ if (sequence == id) feedback = null }, 650)
            port.postMessage(JSONObject().put("id", id).put("url", sourceUrl).put("step", step).put("history", history))
        }
    }
}
