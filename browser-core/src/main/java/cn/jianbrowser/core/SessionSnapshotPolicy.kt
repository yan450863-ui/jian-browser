// SPDX-License-Identifier: Apache-2.0
package cn.jianbrowser.core

import mozilla.components.browser.state.selector.selectedTab
import mozilla.components.browser.state.state.BrowserState

/**
 * Produces a session snapshot without private pages or the host's temporary task tab.
 * Preserves the live store; if the selected tab is excluded selects the last-accessed
 * remaining normal tab. Returns the original state if no changes are needed.
 */
fun BrowserState.forCoreSessionSnapshot(excludeTabId: String? = null): BrowserState =
    forCoreSessionSnapshot(setOfNotNull(excludeTabId))

/** Filter the host's complete transient ID set against the captured state. */
fun BrowserState.forCoreSessionSnapshot(excludeTabIds: Set<String>): BrowserState {
    val normal = tabs.filterNot { it.content.private || it.id in excludeTabIds }
    val selection = selectedTab?.takeIf { it in normal } ?: normal.maxByOrNull { it.lastAccess }
    return if (normal.size == tabs.size && selectedTabId == selection?.id) this
    else copy(tabs = normal, selectedTabId = selection?.id)
}
