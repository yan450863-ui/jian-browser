package com.cookiejarapps.android.smartcookieweb.browser.tabs

import java.util.concurrent.ConcurrentHashMap
import java.net.URI
import mozilla.components.browser.state.state.BrowserState

/** Runtime-only protection for native opener/child pairs while the child remains open. */
internal object JianNativeWindowProtection {
    private val windows = ConcurrentHashMap<String, String>()

    fun register(child: String, opener: String) {
        if (child != opener) windows[child] = opener
    }

    fun unregister(child: String) {
        windows.remove(child)
    }

    // Only the browser-created child may navigate back to the exact opener origin.
    // This avoids disabling the global automatic cross-site jump protection for SSO.
    fun isReturnNavigation(state: BrowserState, childId: String, destination: String): Boolean {
        val openerId = windows[childId] ?: return false
        val child = state.tabs.firstOrNull { it.id == childId } ?: return false
        val opener = state.tabs.firstOrNull { it.id == openerId } ?: return false
        if (child.parentId != openerId || child.content.private != opener.content.private ||
            child.contextId != opener.contextId) return false
        val expected = secureOrigin(opener.content.url) ?: return false
        return secureOrigin(destination) == expected
    }

    private fun secureOrigin(url: String): Pair<String, Int>? {
        val parsed = try { URI(url) } catch (_: java.net.URISyntaxException) { return null }
        val host = parsed.host?.lowercase(java.util.Locale.ROOT) ?: return null
        if (!parsed.scheme.equals("https", true) || parsed.rawUserInfo != null) return null
        return host to if (parsed.port == -1) 443 else parsed.port
    }

    fun ids(state: BrowserState): Set<String> {
        val live = state.tabs.associateBy { it.id }
        val protected = mutableSetOf<String>()
        for ((childId, openerId) in windows) {
            val child = live[childId]
            val opener = live[openerId]
            if (child == null || opener == null || child.parentId != openerId ||
                child.content.private != opener.content.private || child.contextId != opener.contextId) {
                windows.remove(childId, openerId)
                continue
            }
            protected += childId
            protected += openerId
        }
        return protected
    }
}
