package com.cookiejarapps.android.smartcookieweb.media

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class WebPlaybackHandoffTest {
    private val playing = MediaSniffer.Player("0", "video", true, 1.0, true,
        20.0, 100.0, true, null, emptyList(), false, null)

    @Test fun onlyConfirmedPauseOfSamePlayerAllowsHandoff() {
        assertTrue(webPreviewPauseConfirmed(playing, MediaSniffer.Playback(playing.copy(playing = false), null)))
        assertFalse(webPreviewPauseConfirmed(playing, null))
        assertFalse(webPreviewPauseConfirmed(playing, MediaSniffer.Playback(null, null)))
        assertFalse(webPreviewPauseConfirmed(playing, MediaSniffer.Playback(playing, null)))
        assertFalse(webPreviewPauseConfirmed(playing, MediaSniffer.Playback(playing.copy(id = "other", playing = false), null)))
        assertFalse(webPreviewPauseConfirmed(playing, MediaSniffer.Playback(playing.copy(frameId = "1", playing = false), null)))
        assertFalse(webPreviewPauseConfirmed(playing, MediaSniffer.Playback(playing.copy(playing = false), "unsupported")))
    }
}
