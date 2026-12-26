// SPDX-License-Identifier: Apache-2.0
package com.cookiejarapps.android.smartcookieweb.browser

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SheetGestureTest {
    private fun opens(start: Int, end: Int, velocity: Float = 0f) =
        sheetShouldExpand(400, 800, start, end, velocity, flingSpeed = 550, distance = 40)

    @Test fun shortFlingUsesReleaseDirection() {
        assertTrue(opens(400, 418, 700f))
        assertFalse(opens(800, 781, -570f))
        assertFalse(opens(400, 418, 125f))
        assertTrue(opens(800, 781, -60f))
    }

    @Test fun slowIntentionalDragAndReversal() {
        assertTrue(opens(400, 455))
        assertFalse(opens(800, 740))
        assertFalse(opens(400, 650, -800f))
        assertTrue(opens(800, 500, 900f))
    }

    @Test fun shortTravelAndInterruptedAnimation() {
        assertTrue(sheetShouldExpand(400, 427, 400, 412, 0f, 550, 40))
        assertFalse(opens(550, 545))
        assertTrue(opens(675, 675))
    }
}
