package com.cookiejarapps.android.smartcookieweb.components.toolbar

import org.junit.Assert.assertEquals
import org.junit.Test

class JianAdvancedSignalTest {
    @Test fun idleAlwaysShowsNeutralAdvancedIconRatherThanPromotingOfflineCollection() {
        assertEquals(AdvancedQuickAction.PANEL, advancedQuickAction(false, false, false, false))
    }

    @Test fun playingVideoTakesPriorityWithoutChoosingAResourceFromItsList() {
        assertEquals(AdvancedQuickAction.VIDEO, advancedQuickAction(true, false, false, false))
        assertEquals(AdvancedQuickAction.VIDEO, advancedQuickAction(true, true, true, true))
    }

    @Test fun readerIsDirectAndToggleable() {
        assertEquals(AdvancedQuickAction.READER_ENTER, advancedQuickAction(false, false, true, false))
        assertEquals(AdvancedQuickAction.READER_EXIT, advancedQuickAction(false, true, true, false))
    }

    @Test fun offlineSiteOpensItsOwnSecondaryBarBeforeReaderOrCollector() {
        assertEquals(AdvancedQuickAction.OFFLINE_SITE, advancedQuickAction(false, false, true, true, offlineSite = true))
        assertEquals(AdvancedQuickAction.OFFLINE_SITE, advancedQuickAction(false, true, true, false, offlineSite = true))
    }

    @Test fun playingVideoRemainsAPriorityInsideOnlineOfflineSite() {
        assertEquals(AdvancedQuickAction.VIDEO, advancedQuickAction(true, false, true, false, offlineSite = true))
    }

    @Test fun runningOfflineCollectionCanBeStoppedEvenOnReadablePages() {
        assertEquals(AdvancedQuickAction.OFFLINE_STOP, advancedQuickAction(false, false, true, true))
        assertEquals(AdvancedQuickAction.READER_EXIT, advancedQuickAction(false, true, true, true))
    }
}
