package cn.jianbrowser.core

import mozilla.components.concept.engine.mediaquery.PreferredColorScheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class BrowserEngineSettingsTest {
    @Test
    fun safetyModeAlwaysOverridesUserPreference() {
        assertTrue(browserJavaScriptEnabled(userEnabled = true, safetyModeActive = false))
        assertFalse(browserJavaScriptEnabled(userEnabled = true, safetyModeActive = true))
        assertFalse(browserJavaScriptEnabled(userEnabled = false, safetyModeActive = false))
        assertFalse(browserJavaScriptEnabled(userEnabled = false, safetyModeActive = true))
    }

    @Test
    fun settingsApplyHostConfigurationAndActualPreferences() {
        var configured = false
        val settings = createBrowserEngineSettings(
            BrowserEngineOptions(
                remoteDebugging = true,
                trustThirdPartyCerts = true,
                customFontSizeFactor = 1.25f,
                preferredColorScheme = PreferredColorScheme.Dark,
                userJavaScriptEnabled = true,
                safetyModeActive = true,
            ),
        ) {
            configured = true
            // Even a host-supplied setting cannot accidentally bypass the startup safety flag.
            javascriptEnabled = true
        }
        assertTrue(configured)
        assertEquals(true, settings.remoteDebuggingEnabled)
        assertEquals(true, settings.enterpriseRootsEnabled)
        assertEquals(true, settings.supportMultipleWindows)
        assertEquals(false, settings.automaticFontSizeAdjustment)
        assertEquals(1.25f, settings.fontSizeFactor)
        assertEquals(PreferredColorScheme.Dark, settings.preferredColorScheme)
        assertEquals(false, settings.javascriptEnabled)
    }

    @Test
    fun defaultFontBehaviorIsNotOverriddenByAHostUsingAutomaticSizing() {
        val original = mozilla.components.concept.engine.DefaultSettings()
        val settings = createBrowserEngineSettings(
            BrowserEngineOptions(
                remoteDebugging = false,
                trustThirdPartyCerts = false,
                customFontSizeFactor = null,
                preferredColorScheme = PreferredColorScheme.Light,
                userJavaScriptEnabled = false,
                safetyModeActive = false,
            ),
        )
        assertEquals(original.automaticFontSizeAdjustment, settings.automaticFontSizeAdjustment)
        assertEquals(original.fontSizeFactor, settings.fontSizeFactor)
        assertEquals(false, settings.javascriptEnabled)
    }
}
