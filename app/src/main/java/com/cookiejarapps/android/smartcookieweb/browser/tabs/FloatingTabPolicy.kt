// SPDX-License-Identifier: Apache-2.0
package com.cookiejarapps.android.smartcookieweb.browser.tabs

import cn.jianbrowser.core.TabSleepPolicy
import mozilla.components.browser.state.state.TabSessionState

internal object FloatingTabPolicy {
    fun canFloat(tab: TabSessionState, taskTabId: String?): Boolean =
        tab.id != taskTabId && !tab.content.private && tab.contextId == null &&
            !tab.engineState.crashed && TabSleepPolicy.isWebPage(tab.content.url) &&
            !tab.content.fullScreen && !tab.content.pictureInPictureEnabled

    // A Gecko display belongs to exactly one view. A selected tab, a still-bound
    // main engine, or a task/private context must never be rendered by the window.
    fun mayBind(tab: TabSessionState, selectedTabId: String?, taskTabId: String?, mainOwnsEngine: Boolean): Boolean =
        canFloat(tab, taskTabId) && selectedTabId != null && selectedTabId != tab.id && !mainOwnsEngine

    // Sensitive/request-based browser features belong to the regular selected tab presenter.
    fun needsMainTab(tab: TabSessionState): Boolean = tab.content.promptRequests.isNotEmpty() ||
        tab.content.permissionRequestsList.isNotEmpty() || tab.content.appPermissionRequestsList.isNotEmpty() ||
        tab.content.download != null || tab.content.share != null || tab.content.appIntent != null ||
        tab.content.fullScreen || tab.content.pictureInPictureEnabled
}
