package com.cookiejarapps.android.smartcookieweb.media

import com.simpleplayer.app.PlaybackRules
import com.simpleplayer.app.ZoomState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test

class HlsDoubleTapSeekTest {
    @Test fun doubleTapUsesThreeZones() {
        assertEquals(PlaybackRules.LEFT, PlaybackRules.zone(99f, 300))
        assertEquals(PlaybackRules.CENTER, PlaybackRules.zone(100f, 300))
        assertEquals(PlaybackRules.CENTER, PlaybackRules.zone(199f, 300))
        assertEquals(PlaybackRules.RIGHT, PlaybackRules.zone(200f, 300))
    }

    @Test fun scrubClampsAndUsesLimitedSpan() {
        assertEquals(0, PlaybackRules.scrubPosition(50, -300f, 500, 8000))
        assertEquals(8000, PlaybackRules.scrubPosition(7900, 300f, 500, 8000))
        assertEquals(1800, PlaybackRules.scrubPosition(1000, 250f, 500, 8000))
        assertEquals(61000, PlaybackRules.scrubPosition(1000, 250f, 500, 3600000))
        assertEquals(1000, PlaybackRules.scrubPosition(1000, 250f, 0, 8000))
    }

    @Test fun holdAndJumpRespectBounds() {
        assertEquals(0, PlaybackRules.rewindPosition(1200, 800, 2f))
        assertEquals(800, PlaybackRules.rewindPosition(2400, 800, 2f))
        assertEquals(10, PlaybackRules.validJump(15))
        assertEquals(60, PlaybackRules.validJump(60))
    }

    @Test fun verticalSwipeClampsToValidLevel() {
        assertEquals(1f, PlaybackRules.slideLevel(.5f, -500f, 500), 0f)
        assertEquals(0f, PlaybackRules.slideLevel(.5f, 500f, 500), 0f)
    }

    @Test fun pinchTranslationIsClampedAndResettable() {
        val zoom = ZoomState()
        zoom.update(8f, 0f, 0f, 3000f, -3000f)
        zoom.clamp(100f, 50f, 200f, 100f)
        assertEquals(4f, zoom.scale, 0f)
        assertEquals(100f, zoom.x, 0f)
        assertEquals(-50f, zoom.y, 0f)
        zoom.reset()
        assertFalse(zoom.isTransformed)
    }
}
