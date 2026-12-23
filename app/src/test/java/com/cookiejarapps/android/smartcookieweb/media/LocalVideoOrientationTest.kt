package com.cookiejarapps.android.smartcookieweb.media

import org.junit.Assert.*
import org.junit.Test

class LocalVideoOrientationTest {
    @Test fun downloadEntryUsesInternalPlayerOnlyForNonPrivateContentVideo() {
        assertTrue(useInternalVideoPlayer("video/mp4", "movie", false, "content"))
        assertTrue(useInternalVideoPlayer("application/octet-stream", "video.MKV", false, "content"))
        assertTrue(useInternalVideoPlayer(null, "movie.3gp", false, "content"))
        assertTrue(useInternalVideoPlayer("video/mp2t", "movie.ts", false, "content"))
        assertFalse(useInternalVideoPlayer("video/mp4", "movie.mp4", true, "content"))
        assertFalse(useInternalVideoPlayer("video/mp4", "movie.mp4", false, "file"))
        assertFalse(useInternalVideoPlayer("application/octet-stream", "code.ts", false, "content"))
        assertFalse(useInternalVideoPlayer("audio/3gpp", "voice.3gp", false, "content"))
        assertFalse(useInternalVideoPlayer("application/pdf", "report.pdf", false, "content"))
    }

    @Test fun unknownSizeDoesNotLockOrientationAndLateSizeChooses() {
        val policy = LocalVideoOrientationPolicy()
        assertNull(policy.resolve(hlsDisplayAspect(0, 0, 1f)))
        assertNull(policy.resolve(Double.NaN))
        assertEquals(LocalVideoOrientation.Landscape, policy.resolve(hlsDisplayAspect(1920, 1080, 1f)))
        assertEquals(LocalVideoOrientation.Landscape, policy.resolve(hlsDisplayAspect(1080, 1920, 1f)))
    }

    @Test fun correctedDisplaySizeFromRotatedVideoIsNotSwappedAgain() {
        // Media3 reports screen-oriented dimensions and pixel ratio for 90/270° metadata.
        assertEquals(LocalVideoOrientation.Portrait,
            LocalVideoOrientationPolicy().resolve(hlsDisplayAspect(1080, 1920, 1f)))
        assertEquals(LocalVideoOrientation.Landscape,
            LocalVideoOrientationPolicy().resolve(hlsDisplayAspect(1920, 1080, 1f)))
        assertEquals(LocalVideoOrientation.Portrait,
            LocalVideoOrientationPolicy().resolve(hlsDisplayAspect(720, 720, 1f)))
        // Anamorphic displayed shape follows the corrected per-pixel aspect, not the encoded ratio.
        assertEquals(LocalVideoOrientation.Landscape,
            LocalVideoOrientationPolicy().resolve(hlsDisplayAspect(720, 1080, 2f)))
    }

    @Test fun manualAndSavedChoicesOutrankAnyAutomaticResolution() {
        val policy = LocalVideoOrientationPolicy()
        policy.manual(LocalVideoOrientation.Portrait)
        assertEquals(LocalVideoOrientation.Portrait, policy.resolve(2.0))
        policy.manual(LocalVideoOrientation.Landscape)
        assertEquals(LocalVideoOrientation.Landscape, policy.resolve(0.5))
        assertEquals(LocalVideoOrientation.Landscape, LocalVideoOrientationPolicy(policy.choice).resolve(null))
    }

    @Test fun portraitStageUsesRealAspectAndLeavesRoomBelowVideo() {
        assertEquals(405, localPortraitStageHeight(720, 1280, null))
        assertEquals(853, localPortraitStageHeight(720, 1280, 9.0 / 16))
        assertEquals(720, localPortraitStageHeight(720, 1280, 1.0))
        assertEquals(405, localPortraitStageHeight(720, 1280, 16.0 / 9))
        assertEquals(0, localPortraitStageHeight(0, 1280, 1.0))
    }

    @Test fun resumeDialogWaitingPreservesOriginalPlayIntentAndPosition() {
        assertEquals(HlsPlaybackSnapshot(5000, true),
            hlsPlaybackSnapshot(true, 5000, true, 0, false, false))
        assertEquals(HlsPlaybackSnapshot(7000, false),
            hlsPlaybackSnapshot(false, 5000, true, 7000, false, false))
        assertEquals(HlsPlaybackSnapshot(0, true),
            hlsPlaybackSnapshot(false, 5000, false, 7000, true, true))
        assertFalse(hlsShouldSaveProgress(false, true, false, false, true))
        assertFalse(hlsShouldSaveProgress(false, false, true, false, true))
        assertFalse(hlsShouldSaveProgress(false, false, false, false, false))
        assertFalse(hlsShouldSaveProgress(true, false, false, false, true))
        assertFalse(hlsShouldSaveProgress(false, false, false, true, true))
        assertTrue(hlsShouldSaveProgress(false, false, false, false, true))
    }
}
