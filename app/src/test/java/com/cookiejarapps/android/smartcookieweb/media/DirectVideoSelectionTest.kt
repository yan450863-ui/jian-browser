package com.cookiejarapps.android.smartcookieweb.media

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class DirectVideoSelectionTest {
    private val playing = MediaSniffer.Candidate("https://example.test/a.mp4", MediaSniffer.Kind.Video, true)
    private val other = MediaSniffer.Candidate("https://example.test/b.m3u8", MediaSniffer.Kind.HLS, false)

    @Test fun picksOnlyCurrentPlayingResourceRatherThanFirstResource() {
        assertEquals(playing, uniquePlayingVideo(listOf(other, playing)))
    }

    @Test fun noPlayingResourceOrAmbiguousPlaybackMustNotGuess() {
        assertNull(uniquePlayingVideo(listOf(other)))
        assertNull(uniquePlayingVideo(listOf(playing, other.copy(playing = true))))
        assertNull(uniquePlayingVideo(emptyList()))
    }
}
