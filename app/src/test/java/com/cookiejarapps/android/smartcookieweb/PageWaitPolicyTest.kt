package com.cookiejarapps.android.smartcookieweb

import org.junit.Assert.*
import org.junit.Test

class PageWaitPolicyTest {
    private fun target(id: String = "a", url: String = "https://example.org", loading: Boolean = true,
                       painted: Boolean = false, crashed: Boolean = false, suppressed: Boolean = false,
                       retry: Int = 0) = PageWaitPolicy.target(id, url, loading, painted, crashed, suppressed, retry)

    @Test fun waitsForAnUnpaintedHttpPage() {
        assertNotNull(target())
        assertNotNull(target(url = "http://example.org"))
        assertNotNull(target(url = "HTTPS://example.org"))
    }

    @Test fun alreadyPaintedPageNeverShowsWaitIndicator() {
        assertNull(target(painted = true))
    }

    @Test fun stopsWhenLoadingEndsOrFails() {
        assertNull(target(loading = false))
        assertNull(target(crashed = true))
    }

    @Test fun hidesInFullscreenAndPictureInPicture() {
        assertNull(target(suppressed = true))
    }

    @Test fun ignoresInternalPageUrls() {
        for (url in listOf("about:blank", "about:homepage", "resource://android/error.html",
            "file:///tmp/test.html", "data:text/plain,test", "javascript:void(0)")) {
            assertNull(target(url = url))
        }
    }

    @Test fun tabNavigationAndManualRetryResetWaitTimer() {
        assertNotEquals(target(), target(id = "b"))
        assertNotEquals(target(), target(url = "https://example.org/next"))
        assertNotEquals(target(), target(retry = 1))
        assertEquals(target(), target())
    }

    @Test fun initialDelayAndSlowDelayAreBounded() {
        assertEquals(300L, PageWaitPolicy.SHOW_DELAY_MS)
        assertEquals(10_000L, PageWaitPolicy.SLOW_DELAY_MS)
    }
}
