package com.cookiejarapps.android.smartcookieweb.media

import org.junit.Assert.assertEquals
import org.junit.Test

class PlaybackResumePolicyTest {
    @Test fun rewindingBelowMinimumClearsAnOldResumePoint() {
        assertEquals(PlaybackResumeUpdate.CLEAR, playbackResumeUpdate(0L, 90_000L))
        assertEquals(PlaybackResumeUpdate.CLEAR, playbackResumeUpdate(29_999L, 90_000L))
        assertEquals(PlaybackResumeUpdate.SAVE, playbackResumeUpdate(30_000L, 90_000L))
    }

    @Test fun completedVideoDoesNotRetainResumePoint() {
        assertEquals(PlaybackResumeUpdate.SAVE, playbackResumeUpdate(87_999L, 100_000L))
        assertEquals(PlaybackResumeUpdate.CLEAR, playbackResumeUpdate(88_000L, 100_000L))
        assertEquals(PlaybackResumeUpdate.CLEAR, playbackResumeUpdate(100_001L, 100_000L))
    }

    @Test fun unknownDurationAndInvalidPositionDoNotInventAnEnd() {
        assertEquals(PlaybackResumeUpdate.SAVE, playbackResumeUpdate(50_000L, -1L))
        assertEquals(PlaybackResumeUpdate.KEEP, playbackResumeUpdate(-1L, 90_000L))
    }
}
