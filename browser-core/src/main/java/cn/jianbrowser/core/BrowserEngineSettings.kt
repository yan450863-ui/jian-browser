// SPDX-License-Identifier: MPL-2.0
package cn.jianbrowser.core

import mozilla.components.concept.engine.DefaultSettings
import mozilla.components.concept.engine.mediaquery.PreferredColorScheme

/** Product preferences, without a dependency on any app's UI or preference store. */
data class BrowserEngineOptions(
    val remoteDebugging: Boolean,
    val trustThirdPartyCerts: Boolean,
    val customFontSizeFactor: Float?,
    val preferredColorScheme: PreferredColorScheme,
    val userJavaScriptEnabled: Boolean,
    val safetyModeActive: Boolean,
)

/** Safety mode always takes priority, both at startup and on live preference changes. */
fun browserJavaScriptEnabled(userEnabled: Boolean, safetyModeActive: Boolean): Boolean =
    userEnabled && !safetyModeActive

/**
 * Use upstream AC Settings directly. The host supplies history/download/request delegates
 * rather than the shared base depending on any particular app.
 */
fun createBrowserEngineSettings(
    options: BrowserEngineOptions,
    configureHost: DefaultSettings.() -> Unit = {},
): DefaultSettings = DefaultSettings().apply {
    configureHost()
    remoteDebuggingEnabled = options.remoteDebugging
    supportMultipleWindows = true
    enterpriseRootsEnabled = options.trustThirdPartyCerts
    options.customFontSizeFactor?.let {
        fontSizeFactor = it
        automaticFontSizeAdjustment = false
    }
    preferredColorScheme = options.preferredColorScheme
    javascriptEnabled = browserJavaScriptEnabled(options.userJavaScriptEnabled, options.safetyModeActive)
}
