// SPDX-License-Identifier: Apache-2.0
package com.cookiejarapps.android.smartcookieweb.browser.tabs

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow

/** Process-local protection distinct from the persistent keep-running preferences. Main-thread writes. */
internal object JianFloatingTabProtection {
    private val state = MutableStateFlow<String?>(null)
    val changes = state.asStateFlow()
    val ids: Set<String> get() = setOfNotNull(state.value)
    // Native window routing may read this value from a different dispatcher.
    @Volatile var visibleId: String? = null
        private set
    private var owner: Any? = null

    fun claim(requester: Any, id: String) {
        owner = requester
        visibleId = null
        state.value = id
    }

    fun markVisible(requester: Any, id: String) {
        if (owner === requester && state.value == id) visibleId = id
    }

    fun markHidden(requester: Any) {
        if (owner === requester) visibleId = null
    }

    fun release(requester: Any) {
        if (owner !== requester) return
        owner = null
        visibleId = null
        state.value = null
    }
}
