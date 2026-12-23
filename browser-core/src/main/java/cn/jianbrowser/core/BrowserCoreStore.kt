// SPDX-License-Identifier: MPL-2.0
package cn.jianbrowser.core

import kotlinx.coroutines.CoroutineScope
import mozilla.components.browser.state.action.BrowserAction
import mozilla.components.browser.state.engine.EngineMiddleware
import mozilla.components.browser.state.state.BrowserState
import mozilla.components.browser.state.store.BrowserStore
import mozilla.components.concept.engine.Engine
import mozilla.components.feature.session.SessionUseCases
import mozilla.components.feature.tabs.CustomTabsUseCases
import mozilla.components.feature.tabs.TabsUseCases
import mozilla.components.lib.state.Middleware

/**
 * One host-owned BrowserStore and its upstream use cases. No additional coroutine scopes,
 * stores or engines are created for the host.
 *
 * [middleware] is evaluated lazily and kept in the exact order provided by the host, before
 * the engine middleware. The same [applicationScope] drives engine middleware for this store.
 * Leave [trimMemoryAutomatically] disabled when the host manages tab sleeping/eviction itself.
 *
 * [onReady] runs once after a successful store construction and before the store is returned.
 * Initialisation callbacks must use the supplied store rather than looking up this class's
 * store or use cases during initialisation. The engine and policy providers must not depend
 * on this store either. A recursive access fails clearly instead of creating multiple stores.
 *
 * Create a separate instance for each isolated profile if needed, with its own providers
 * and scope; this class does not change profile or storage isolation.
 */
class BrowserCoreStore(
    private val initialState: () -> BrowserState = { BrowserState() },
    private val middleware: () -> List<Middleware<BrowserState, BrowserAction>> = { emptyList() },
    private val engine: () -> Engine,
    private val applicationScope: CoroutineScope,
    private val trimMemoryAutomatically: Boolean = false,
    private val onReady: (BrowserStore) -> Unit = {},
) {
    // Accessed only inside the synchronized lazy initialiser.
    private var initializing = false

    val store: BrowserStore by lazy {
        check(!initializing) { "BrowserCoreStore initialisation must not access its own store or use cases" }
        initializing = true
        try {
            BrowserStore(
                initialState = initialState(),
                middleware = middleware() + EngineMiddleware.create(
                    engine(),
                    scope = applicationScope,
                    trimMemoryAutomatically = trimMemoryAutomatically,
                ),
            ).also(onReady)
        } finally {
            initializing = false
        }
    }

    val sessionUseCases: SessionUseCases by lazy { SessionUseCases(store) }

    val tabsUseCases: TabsUseCases by lazy { TabsUseCases(store) }

    val customTabsUseCases: CustomTabsUseCases by lazy {
        CustomTabsUseCases(store, sessionUseCases.loadUrl)
    }
}
