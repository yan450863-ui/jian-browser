package com.cookiejarapps.android.smartcookieweb.browser.tabs

import mozilla.components.browser.state.state.BrowserState
import mozilla.components.browser.state.state.ContentState
import mozilla.components.browser.state.state.TabSessionState
import org.junit.Assert.*
import org.junit.Test

class JianNativeWindowProtectionTest {
    private fun tab(id: String, parentId: String? = null, private: Boolean = false, contextId: String? = null) =
        TabSessionState(id = id, parentId = parentId, contextId = contextId,
            content = ContentState("https://example.test/$id", private = private), createdAt = 0)

    @Test fun protectsOnlyLiveRelatedTabsUntilChildCloses() {
        val opener = tab("opener")
        val child = tab("child", parentId = opener.id)
        JianNativeWindowProtection.register(child.id, opener.id)
        try {
            assertEquals(setOf("opener", "child"), JianNativeWindowProtection.ids(
                BrowserState(tabs = listOf(opener, child, tab("other")))))
            assertTrue(JianNativeWindowProtection.ids(BrowserState(tabs = listOf(opener))).isEmpty())
        } finally {
            JianNativeWindowProtection.unregister(child.id)
        }
    }

    @Test fun invalidParentCannotProtectOrReturnAcrossPrivacyModes() {
        val opener = tab("opener2", private = true)
        val child = tab("child2", parentId = opener.id)
        JianNativeWindowProtection.register(child.id, opener.id)
        try {
            assertTrue(JianNativeWindowProtection.ids(BrowserState(tabs = listOf(opener, child))).isEmpty())
        } finally {
            JianNativeWindowProtection.unregister(child.id)
        }
    }

    @Test fun onlyLiveNativeChildMayReturnToExactHttpsOpenerOrigin() {
        val opener = tab("opener4").let { it.copy(content = it.content.copy(url = "https://shop.example:8443/cart")) }
        val child = tab("child4", parentId = opener.id)
        val state = BrowserState(tabs = listOf(opener, child, tab("ordinary")))
        JianNativeWindowProtection.register(child.id, opener.id)
        try {
            assertTrue(JianNativeWindowProtection.isReturnNavigation(state, child.id, "https://shop.example:8443/callback"))
            assertFalse(JianNativeWindowProtection.isReturnNavigation(state, child.id, "https://shop.example/callback"))
            assertFalse(JianNativeWindowProtection.isReturnNavigation(state, child.id, "https://shop.example.evil.test:8443/callback"))
            assertFalse(JianNativeWindowProtection.isReturnNavigation(state, child.id, "http://shop.example:8443/callback"))
            assertFalse(JianNativeWindowProtection.isReturnNavigation(state, "ordinary", "https://shop.example:8443/callback"))
        } finally {
            JianNativeWindowProtection.unregister(child.id)
        }
    }

    @Test fun explicitCloseRemovesProtectionEvenBeforeReducerRemovesTab() {
        val opener = tab("opener3")
        val child = tab("child3", parentId = opener.id)
        JianNativeWindowProtection.register(child.id, opener.id)
        JianNativeWindowProtection.unregister(child.id)
        assertTrue(JianNativeWindowProtection.ids(BrowserState(tabs = listOf(opener, child))).isEmpty())
    }
}
