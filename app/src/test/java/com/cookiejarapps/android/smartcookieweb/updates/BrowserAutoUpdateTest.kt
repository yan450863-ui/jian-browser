package com.cookiejarapps.android.smartcookieweb.updates

import java.util.concurrent.TimeUnit
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class BrowserAutoUpdateTest {
    private val now = TimeUnit.HOURS.toMillis(1)

    @Test fun coldLaunchChecksWithoutAnAttemptInThisProcess() {
        assertTrue(browserUpdateCheckDue(now, null))
    }

    @Test fun repeatedFocusAndResumesShareTheShortBackoff() {
        assertFalse(browserUpdateCheckDue(now, now))
        assertFalse(browserUpdateCheckDue(now, now - TimeUnit.MINUTES.toMillis(14)))
        assertTrue(browserUpdateCheckDue(now, now - TimeUnit.MINUTES.toMillis(15)))
    }
}
