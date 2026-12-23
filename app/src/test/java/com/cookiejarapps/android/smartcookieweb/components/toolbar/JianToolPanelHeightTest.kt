package com.cookiejarapps.android.smartcookieweb.components.toolbar

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class JianToolPanelHeightTest {
    @Test fun footerUsesFourFixedTouchTargetsOnPhoneAndTwoOnVeryNarrowWindows() {
        assertEquals(4, menuFooterColumns(360, 48))
        assertEquals(4, menuFooterColumns(192, 48))
        assertEquals(2, menuFooterColumns(191, 48))
        assertEquals(2, menuFooterColumns(144, 48))
        assertEquals(4, menuFooterColumns(384, 96))
    }

    @Test fun centeredNavigationHasAdjacent48dpTargetsAndSymmetricSideSpacing() {
        for (width in listOf(192, 240, 320, 360, 408)) {
            val touch = 48
            val edge = menuFooterEdgeWidth(width, touch, 72)
            val remaining = width - 2 * edge - 2 * touch
            org.junit.Assert.assertTrue(edge >= touch)
            org.junit.Assert.assertTrue(remaining >= 0)
            // Two equal weighted spaces share the remaining width, keeping the pair centered.
            val pairStart = edge + remaining / 2
            assertEquals(width / 2, pairStart + touch)
        }
        assertEquals(48, menuFooterEdgeWidth(192, 48, 72))
        assertEquals(72, menuFooterEdgeWidth(360, 48, 72))
    }

    @Test fun prefersAFullTouchTargetOverTheSoftHeightCap() {
        assertEquals(48, singleColumnMenuHeight(48, 15, 36, 80))
    }

    @Test fun leavesPartOfTheNextItemVisibleWhenThereIsRoom() {
        assertEquals(66, singleColumnMenuHeight(48, 15, 66, 110))
    }

    @Test fun doesNotExceedEitherTheActualWindowOrTheContent() {
        assertEquals(40, singleColumnMenuHeight(48, 15, 36, 40))
        assertEquals(48, singleColumnMenuHeight(48, 1, 110, 120))
    }

    @Test fun compactGridAddsASecondRowOnlyAfterReservingTheFooter() {
        assertEquals(1, compactMenuRows(rowHeight = 48, fixedHeight = 49, preferredHeight = 144))
        assertEquals(2, compactMenuRows(rowHeight = 48, fixedHeight = 49, preferredHeight = 145))
    }

    @Test fun compactGridKeepsOneFullRowAndAccountsForLargerText() {
        assertEquals(1, compactMenuRows(rowHeight = 48, fixedHeight = 49, preferredHeight = 70))
        assertEquals(1, compactMenuRows(rowHeight = 56, fixedHeight = 49, preferredHeight = 154))
        assertEquals(2, compactMenuRows(rowHeight = 56, fixedHeight = 49, preferredHeight = 240))
    }

    @Test fun wideMenuUsesAllSafeRowsWhenItsItemsFit() {
        assertEquals(4, wideMenuRows(count = 13, columns = 4, rowHeight = 76, fixedHeight = 67, available = 400))
        assertEquals(2, wideMenuRows(count = 4, columns = 3, rowHeight = 76, fixedHeight = 67, available = 220))
    }

    @Test fun wideMenuKeepsPagingWhenFullHeightCannotFitAllItems() {
        assertNull(wideMenuRows(count = 14, columns = 3, rowHeight = 76, fixedHeight = 67, available = 400))
        assertNull(wideMenuRows(count = 0, columns = 4, rowHeight = 76, fixedHeight = 67, available = 400))
    }
}
