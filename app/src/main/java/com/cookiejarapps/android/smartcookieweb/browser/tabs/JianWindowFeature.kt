/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at http://mozilla.org/MPL/2.0/. */
package com.cookiejarapps.android.smartcookieweb.browser.tabs

import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.mapNotNull
import mozilla.components.browser.state.action.ContentAction
import mozilla.components.browser.state.selector.findTab
import mozilla.components.browser.state.store.BrowserStore
import mozilla.components.concept.engine.window.WindowRequest
import mozilla.components.feature.tabs.TabsUseCases
import mozilla.components.lib.state.ext.flowScoped
import mozilla.components.support.base.feature.LifecycleAwareFeature
import mozilla.components.support.ktx.kotlinx.coroutines.flow.filterChanged

/**
 * Adapted from Android Components 161.0 feature-tabs WindowFeature (MPL).
 * Keep the native Gecko window and opener; do not reload its URL as a new GET.
 */
internal class JianWindowFeature(
    private val store: BrowserStore,
    private val tabsUseCases: TabsUseCases,
    private val mainDispatcher: CoroutineDispatcher = Dispatchers.Main,
    private val onForegroundWindowOpened: (String) -> Unit = {},
) : LifecycleAwareFeature {
    private var scope: CoroutineScope? = null

    override fun start() {
        if (scope != null) return
        scope = store.flowScoped(dispatcher = mainDispatcher) { flow ->
            flow.mapNotNull { it.tabs }.filterChanged { it.content.windowRequest }.collect { tab ->
                val request = tab.content.windowRequest ?: return@collect
                val live = store.state.findTab(tab.id) ?: return@collect
                if (live.content.windowRequest !== request) return@collect
                when (request.type) {
                    WindowRequest.Type.OPEN -> {
                        val foreground = store.state.selectedTabId == live.id ||
                            JianFloatingTabProtection.visibleId == live.id
                        val child = tabsUseCases.addTab(
                            selectTab = foreground,
                            parentId = live.id,
                            contextId = live.contextId,
                            engineSession = request.prepare(),
                            private = live.content.private,
                        )
                        JianNativeWindowProtection.register(child, live.id)
                        request.start()
                        if (foreground) onForegroundWindowOpened(child)
                    }
                    WindowRequest.Type.CLOSE -> {
                        val closingEngine = request.prepare()
                        val closing = store.state.tabs.find { it.engineState.engineSession === closingEngine }
                        if (closing != null) {
                            val parent = closing.parentId?.let { store.state.findTab(it) }
                            val returnToParent = store.state.selectedTabId == closing.id &&
                                parent != null && parent.content.private == closing.content.private &&
                                parent.contextId == closing.contextId
                            tabsUseCases.removeTab(closing.id, selectParentIfExists = returnToParent)
                            JianNativeWindowProtection.unregister(closing.id)
                        }
                    }
                }
                store.dispatch(ContentAction.ConsumeWindowRequestAction(tab.id))
            }
        }
    }

    override fun stop() {
        scope?.cancel()
        scope = null
    }
}
