// SPDX-License-Identifier: MPL-2.0
package cn.jianbrowser.core

import android.content.Context
import java.io.IOException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import mozilla.components.browser.session.storage.AutoSave
import mozilla.components.browser.session.storage.RecoverableBrowserState
import mozilla.components.browser.session.storage.SessionStorage
import mozilla.components.browser.state.action.RestoreCompleteAction
import mozilla.components.browser.state.action.TabListAction.RestoreAction.RestoreLocation
import mozilla.components.browser.state.state.BrowserState
import mozilla.components.browser.state.store.BrowserStore
import mozilla.components.concept.engine.Engine
import mozilla.components.feature.tabs.TabsUseCases
import mozilla.components.lib.state.ext.flow

/**
 * Application-scoped connection between Android Components' store, tabs and disk session storage.
 *
 * Use one instance per host browser store. [applicationScope] must outlive Activities; the host
 * owns its cancellation and AutoSave lifecycle triggers. Providers are lazy and must always
 * identify the same engine/store/tab use cases, preserving host startup order.
 *
 * [excludedTabId] and [excludedTabIds] let the host omit transient task tabs without app-specific policy
 * into the library. [restoreTransform] can validate/sanitize old engine history snapshots.
 * Optional [saveTransform] receives a privacy-filtered state. Both transforms run off the main
 * thread and must be fast, deterministic, and free of UI calls. Private tabs are never
 * persisted or restored by this coordinator, including after a host transform.
 */
class BrowserSessionCoordinator(
    context: Context,
    engine: () -> Engine,
    store: () -> BrowserStore,
    tabs: () -> TabsUseCases,
    private val applicationScope: CoroutineScope,
    private val excludedTabId: () -> String? = { null },
    private val restoreTransform: (RecoverableBrowserState) -> RecoverableBrowserState = { it },
    private val saveTransform: ((BrowserState) -> BrowserState)? = null,
    private val excludedTabIds: (BrowserState) -> Set<String> = { emptySet() },
) {
    private val applicationContext = context.applicationContext
    private val browserStore by lazy(store)
    private val tabUseCases by lazy(tabs)
    private val sessionStorage by lazy {
        SessionStorage(applicationContext, engine(), applicationScope = applicationScope)
    }
    private val restoreMutex = Mutex()
    private var restoreEnqueued = false

    // Read the newest state only after entering the same lock for autosave and checkpoints.
    private val checkpoint = LatestSessionCheckpoint(
        readLatest = { browserStore.state },
        canSave = { it.restoreComplete },
        write = { current ->
            val excluded = excludedTabIds(current) + setOfNotNull(excludedTabId())
            val filtered = current.forCoreSessionSnapshot(excluded)
            val transformed = saveTransform?.invoke(filtered)?.forCoreSessionSnapshot(excluded)
            sessionStorage.save(transformed ?: filtered)
        },
    )
    private val latestSnapshot = object : AutoSave.Storage {
        override fun save(state: BrowserState): Boolean = checkpoint.saveLatest()
    }

    /**
     * Restore once per store, then wait for the actual AC restore-complete state. Call from
     * the host's normal application/UI scope. Reading disk and transforming snapshots runs on IO.
     */
    suspend fun restoreSessions() = restoreMutex.withLock {
        if (browserStore.state.restoreComplete) return@withLock
        if (!restoreEnqueued) {
            val snapshot = withContext(Dispatchers.IO) {
                sessionStorage.restore()
                    ?.withoutPrivateTabs()
                    ?.let(restoreTransform)
                    ?.withoutPrivateTabs()
            }
            if (snapshot != null) tabUseCases.restore(snapshot, RestoreLocation.BEGINNING)
            browserStore.dispatch(RestoreCompleteAction)
            // A cancelled waiter must not replay an already queued restoration.
            restoreEnqueued = true
        }
        browserStore.flow().first { it.restoreComplete }
        Unit
    }

    /** Configure the existing Mozilla AutoSave lifecycle triggers once in the host application. */
    fun autoSaveSessions(): AutoSave = AutoSave(
        browserStore,
        latestSnapshot,
        AutoSave.DEFAULT_INTERVAL_MILLISECONDS,
        applicationScope,
    )

    /** Save the latest state on IO. Callback is delivered on the application's scope. */
    fun checkpointSessions(onFailure: () -> Unit = {}) {
        applicationScope.launch {
            val saved = withContext(Dispatchers.IO) { checkpoint.saveLatest() }
            if (!saved) onFailure()
        }
    }
}


internal fun RecoverableBrowserState.withoutPrivateTabs(): RecoverableBrowserState {
    if (tabs.none { it.state.private }) return this
    val normal = tabs.filterNot { it.state.private }
    val selection = selectedTabId?.takeIf { selected -> normal.any { it.state.id == selected } }
        ?: normal.maxByOrNull { it.state.lastAccess }?.state?.id
    return copy(tabs = normal, selectedTabId = selection)
}

/** Read-after-lock protects against a queued autosave overwriting a newer snapshot. */
internal class LatestSessionCheckpoint<State>(
    private val readLatest: () -> State,
    private val canSave: (State) -> Boolean,
    private val write: (State) -> Boolean,
) {
    private val writeLock = Any()

    fun saveLatest(): Boolean = synchronized(writeLock) {
        val current = readLatest()
        if (!canSave(current)) return@synchronized true
        try {
            write(current)
        } catch (_: IOException) {
            false
        }
    }
}
