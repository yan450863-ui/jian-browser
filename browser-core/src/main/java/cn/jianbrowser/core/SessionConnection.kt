// SPDX-License-Identifier: Apache-2.0
package cn.jianbrowser.core

import mozilla.components.browser.state.state.SecurityInfo
import mozilla.components.browser.state.state.SessionState

fun SessionState.siteConnection() = SiteConnection.forPage(
    content.url, content.securityInfo.host,
    when (content.securityInfo) {
        is SecurityInfo.Secure -> true
        is SecurityInfo.Insecure -> false
        SecurityInfo.Unknown -> null
    }, content.loading,
)
