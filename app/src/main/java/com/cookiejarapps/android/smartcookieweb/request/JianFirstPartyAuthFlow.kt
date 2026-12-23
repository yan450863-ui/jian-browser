// SPDX-License-Identifier: Apache-2.0
package com.cookiejarapps.android.smartcookieweb.request

import java.net.URI
import java.util.Locale
import java.util.WeakHashMap

/**
 * A narrow, runtime-only exception for ChatGPT's first-party sign-in handoff.
 * Only exact HTTPS origins are eligible; never authorize an arbitrary identity provider,
 * replay a navigation, change cookie policy, or bypass Gecko popup/safety decisions.
 */
internal class JianFirstPartyAuthFlow(private val ttlMillis: Long = 15 * 60_000L) {
    private val active = WeakHashMap<Any, Long>()
    private enum class Origin { RP, AUTH }
    private data class Page(val origin: Origin, val loginPath: Boolean)

    private fun page(raw: String?): Page? {
        if (raw == null) return null
        val u = try { URI(raw) } catch (_: java.net.URISyntaxException) { return null }
        if (!u.scheme.equals("https", ignoreCase = true) || u.rawUserInfo != null ||
            (u.port != -1 && u.port != 443)) return null
        val origin = when (u.host?.lowercase(Locale.ROOT)) {
            "chatgpt.com", "chat.openai.com" -> Origin.RP
            "auth.openai.com", "auth0.openai.com" -> Origin.AUTH
            else -> return null
        }
        val p = u.rawPath.orEmpty()
        val login = !p.contains('%') && !p.contains('\\') && u.normalize().rawPath == p &&
            (p == "/auth" || p.startsWith("/auth/"))
        return Page(origin, login)
    }

    /** Only call on top-level requests; true is an exception to the cross-site guard. */
    @Synchronized
    fun allows(session: Any, source: String?, target: String, userGesture: Boolean,
               direct: Boolean, safe: Boolean, now: Long): Boolean {
        val from = page(source)
        val to = page(target)
        // Leaving the approved first-party origins or entering safety mode expires the chain.
        if (safe || to == null) { active.remove(session); return false }
        val entering = to.origin == Origin.AUTH || to.loginPath
        var begun = active[session]?.let { now >= it && now - it <= ttlMillis } ?: false
        if (!begun || (direct && !entering)) {
            active.remove(session)
            begun = false
        }
        if ((userGesture || direct) && entering) {
            active[session] = now
            begun = true
        }
        // The visible first-party sign-in route may hand off asynchronously without a Gecko gesture.
        val firstPartyHandoff = from?.origin == Origin.RP && from.loginPath && to.origin == Origin.AUTH
        if (firstPartyHandoff) { active[session] = now; begun = true }
        val result = firstPartyHandoff || (begun && from?.origin == Origin.AUTH)
        if (to.origin == Origin.RP && !to.loginPath) active.remove(session)
        return result
    }
}
