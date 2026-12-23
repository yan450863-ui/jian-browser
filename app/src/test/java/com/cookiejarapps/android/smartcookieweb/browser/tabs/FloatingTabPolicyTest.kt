package com.cookiejarapps.android.smartcookieweb.browser.tabs

import mozilla.components.browser.state.state.ContentState
import mozilla.components.browser.state.state.TabSessionState
import org.junit.Assert.*
import org.junit.Test

class FloatingTabPolicyTest {
    private val tab = TabSessionState(id = "floating", content = ContentState("https://example.test"))

    @Test fun ordinaryUnselectedPageCanBeFloated() {
        assertTrue(FloatingTabPolicy.canFloat(tab, null))
        assertTrue(FloatingTabPolicy.mayBind(tab, "main", null, mainOwnsEngine = false))
    }

    @Test fun noDuplicateBindingEvenBeforeMainPresenterReleasesOldSession() {
        assertFalse(FloatingTabPolicy.mayBind(tab, "main", null, mainOwnsEngine = true))
        assertFalse(FloatingTabPolicy.mayBind(tab, tab.id, null, mainOwnsEngine = false))
        assertFalse(FloatingTabPolicy.mayBind(tab, null, null, mainOwnsEngine = false))
    }

    @Test fun neverFloatsPrivateInternalIsolatedOrTaskPages() {
        listOf(
            tab.copy(content = tab.content.copy(private = true)),
            tab.copy(content = tab.content.copy(url = "about:homepage")),
            tab.copy(content = tab.content.copy(url = "https://example.test@evil.test")),
            tab.copy(contextId = "sandbox"),
        ).forEach { assertFalse(FloatingTabPolicy.canFloat(it, null)) }
        assertFalse(FloatingTabPolicy.canFloat(tab, tab.id))
    }

    @Test fun fullScreenOrPictureInPictureMustReturnToMainTab() {
        listOf(
            tab.copy(content = tab.content.copy(fullScreen = true)),
            tab.copy(content = tab.content.copy(pictureInPictureEnabled = true)),
        ).forEach {
            assertTrue(FloatingTabPolicy.needsMainTab(it))
            assertFalse(FloatingTabPolicy.canFloat(it, null))
        }
        assertFalse(FloatingTabPolicy.needsMainTab(tab))
    }

    @Test fun crashedEngineIsNotBound() {
        assertFalse(FloatingTabPolicy.canFloat(tab.copy(engineState = tab.engineState.copy(crashed = true)), null))
    }
    @Test fun protectionAndVisibleStateReplaceAndReleaseIndependently() {
        val old = Any(); val current = Any()
        val marker = JianFloatingTabProtection
        try {
            marker.claim(old, "one")
            assertEquals(setOf("one"), marker.ids)
            assertNull(marker.visibleId)
            marker.markVisible(old, "one")
            assertEquals("one", marker.visibleId)
            marker.markHidden(old)
            assertNull(marker.visibleId)
            assertEquals(setOf("one"), marker.ids)
            marker.claim(current, "two")
            marker.markVisible(current, "two")
            marker.release(old)
            marker.markHidden(old)
            assertEquals(setOf("two"), marker.ids)
            assertEquals("two", marker.visibleId)
            marker.release(current)
            assertTrue(marker.ids.isEmpty())
            assertNull(marker.visibleId)
        } finally {
            marker.release(old)
            marker.release(current)
        }
    }
}
