package com.cookiejarapps.android.smartcookieweb.updates

import java.util.concurrent.TimeUnit
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class BrowserAutoUpdateTest {
    private val now = TimeUnit.DAYS.toMillis(100)

    @Test fun firstLaunchCanCheck() {
        assertTrue(browserUpdateCheckDue(now, 0))
    }

    @Test fun repeatedResumesAndRestartsWaitOneDay() {
        assertFalse(browserUpdateCheckDue(now, now))
        assertFalse(browserUpdateCheckDue(now, now - TimeUnit.HOURS.toMillis(23)))
    }

    @Test fun aDayLaterCanCheckAgain() {
        assertTrue(browserUpdateCheckDue(now, now - TimeUnit.DAYS.toMillis(1)))
    }

    @Test fun aResetClockDoesNotDisableFutureChecks() {
        assertTrue(browserUpdateCheckDue(now, now + TimeUnit.HOURS.toMillis(1)))
    }

    @Test fun failedCheckCanRetryAfterFifteenMinutesInsteadOfOneDay() {
        assertFalse(browserUpdateCheckDue(now, 0, now - TimeUnit.MINUTES.toMillis(14)))
        assertTrue(browserUpdateCheckDue(now, 0, now - TimeUnit.MINUTES.toMillis(15)))
    }

    @Test fun recentSuccessStillWaitsOneDayEvenAfterAttemptBackoff() {
        assertFalse(browserUpdateCheckDue(now, now - TimeUnit.HOURS.toMillis(23),
            now - TimeUnit.MINUTES.toMillis(15)))
    }

    @Test fun failedAttemptAfterOldSuccessStillBacksOff() {
        val previous = now - TimeUnit.DAYS.toMillis(2)
        assertFalse(browserUpdateCheckDue(now, previous, now - TimeUnit.MINUTES.toMillis(1)))
        assertTrue(browserUpdateCheckDue(now, previous, now - TimeUnit.MINUTES.toMillis(15)))
    }

    @Test fun resetClockDoesNotBlockRetryButRecentNewAttemptDoes() {
        val future = now + TimeUnit.HOURS.toMillis(1)
        assertTrue(browserUpdateCheckDue(now, future, future))
        assertFalse(browserUpdateCheckDue(now, future, now))
    }
}
