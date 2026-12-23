package com.cookiejarapps.android.smartcookieweb.support

import org.junit.Assert.*
import org.junit.Test

class GithubSupportPolicyTest {
    private fun usage(vararg days: Long) = days.fold(GithubSupportState()) { state, day -> state.recordDay(day) }

    @Test fun firstUseAndSameDayFocusCannotPrompt() {
        val state = usage(100, 100, 100, 100, 100)
        assertEquals(1, state.activeDays)
        assertFalse(state.isDue(107))
    }

    @Test fun requiresFiveDistinctDaysAndAWeek() {
        assertFalse(usage(100, 101, 102, 103, 104).isDue(106))
        assertFalse(usage(100, 101, 102, 107).isDue(107))
        assertTrue(usage(100, 101, 102, 103, 107).isDue(107))
    }

    @Test fun laterOrBackHasThirtyDayCooldownAndAtMostTwoPrompts() {
        val first = usage(100, 101, 102, 103, 107).shown(107)
        assertFalse(first.isDue(107))
        assertFalse(first.isDue(136))
        assertTrue(first.isDue(137))
        val second = first.shown(137)
        assertFalse(second.isDue(1000))
        assertEquals(2, second.shownCount)
    }

    @Test fun optOutOrOpeningGithubStopsPermanently() {
        val stopped = usage(100, 101, 102, 103, 107).shown(107).stop()
        assertFalse(stopped.isDue(1000))
        assertEquals(stopped, stopped.recordDay(1000))
    }

    @Test fun backwardsClockDoesNotCountOrPrompt() {
        val state = usage(100, 101, 102, 103, 107)
        assertEquals(state, state.recordDay(106))
        assertFalse(state.isDue(106))
    }

    @Test fun invalidClockDoesNotRecordUsage() {
        assertEquals(GithubSupportState(), usage(0, -1))
        assertEquals(1L, supportEpochDay(86_400_000L))
    }

    @Test fun attemptsBeforeDueDoNotConsumePrompt() {
        val state = usage(100, 101)
        assertEquals(state, state.shown(101))
    }
}
