package com.cookiejarapps.android.smartcookieweb.request

import org.junit.Assert.*
import org.junit.Test

class JianFirstPartyAuthFlowTest {
    private val rp = "https://chatgpt.com/auth/login"
    private val auth = "https://auth.openai.com/authorize"
    private fun JianFirstPartyAuthFlow.hop(s: Any, from: String?, to: String,
        gesture: Boolean = false, direct: Boolean = false, safe: Boolean = false, now: Long = 1L) =
        allows(s, from, to, gesture, direct, safe, now)

    @Test fun trustedAsyncHandoffAndSingleSessionReturn() {
        val f = JianFirstPartyAuthFlow(); val a = Any(); val b = Any()
        assertTrue(f.hop(a, rp, auth))
        assertFalse(f.hop(b, auth, "https://chatgpt.com/"))
        assertTrue(f.hop(a, auth, "https://auth0.openai.com/authorize"))
        assertTrue(f.hop(a, auth, "https://chatgpt.com/"))
        assertFalse(f.hop(a, auth, "https://chatgpt.com/"))
    }

    @Test fun noOtherSitesOrFakeHosts() {
        val f = JianFirstPartyAuthFlow(); val s = Any()
        listOf("https://auth.openai.com.evil.test/", "https://auth.openai.com@evil.test/",
            "http://auth.openai.com/", "https://auth.openai.com:444/",
            "https://evil.test/oauth/authorize?redirect_uri=https://chatgpt.com/",
            "https://user@auth.openai.com/", "https://auth.openai.com./").forEach {
            assertFalse(it, f.hop(s, rp, it))
        }
        assertFalse(f.hop(s, "https://evil.test/auth/login", auth))
        assertFalse(f.hop(s, "https://chatgpt.com/share/example", auth))
        assertFalse(f.hop(s, "https://chatgpt.com/auth/../share/example", auth))
        assertFalse(f.hop(s, "https://chatgpt.com/auth/%2e%2e/share/example", auth))
    }

    @Test fun safetyModeExpiryAndDirectDeparture() {
        val f = JianFirstPartyAuthFlow(10); val s = Any()
        assertFalse(f.hop(s, rp, auth, safe = true))
        assertTrue(f.hop(s, rp, auth, now = 1))
        assertFalse(f.hop(s, auth, "https://chatgpt.com/", now = 12))
        assertTrue(f.hop(s, rp, auth, now = 13))
        assertFalse(f.hop(s, auth, "https://evil.test/", direct = true, now = 14))
        assertFalse(f.hop(s, auth, "https://chatgpt.com/", now = 15))
    }

    @Test fun anUntrustedAutomaticDepartureDoesNotLeaveAnOpenException() {
        val f = JianFirstPartyAuthFlow(); val s = Any()
        assertTrue(f.hop(s, rp, auth))
        assertFalse(f.hop(s, auth, "https://other.example/"))
        assertFalse(f.hop(s, auth, "https://chatgpt.com/"))
    }

    @Test fun explicitAuthStartKeepsOnlyItsOwnFirstPartyReturn() {
        val f = JianFirstPartyAuthFlow(); val s = Any()
        f.hop(s, null, auth, direct = true)
        assertTrue(f.hop(s, auth, "https://chatgpt.com/auth/callback"))
        assertTrue(f.hop(s, auth, "https://chatgpt.com/"))
        assertFalse(f.hop(s, auth, "https://chatgpt.com/"))
    }
}
