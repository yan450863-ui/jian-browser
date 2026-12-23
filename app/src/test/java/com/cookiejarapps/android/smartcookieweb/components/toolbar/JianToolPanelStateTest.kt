package com.cookiejarapps.android.smartcookieweb.components.toolbar

import org.junit.Assert.*
import org.junit.Test

class JianToolPanelStateTest {
    private val off = JianToolPanel.Tool(
        key = "translate", label = "翻译", icon = 1, toggle = true,
        layoutLabel = "自动翻译", keepOpenOnToggle = true, action = {},
    )

    @Test fun stateLabelIconAndLongActionChangeUsePayloadNotLayout() {
        val on = off.copy(label = "自动翻译", icon = 2, selected = true, longAction = {}, longActionLabel = 3)
        assertFalse(menuToolStructureChanged(off, on))
        assertTrue(menuToolStateChanged(off, on))
        assertTrue(menuToolShouldAnimate(off, on))
        assertFalse(menuToolClickStillMatches(off, on))
        assertTrue(menuToolClickStillMatches(on, on.copy(action = {})))
    }

    @Test fun stateAndAccessibilityChangesDoNotRebuildWithoutVisualAnimation() {
        val next = off.copy(stateDescription = 5, longAction = {}, longActionLabel = 7)
        assertFalse(menuToolStructureChanged(off, next))
        assertTrue(menuToolStateChanged(off, next))
        assertFalse(menuToolShouldAnimate(off, next))
    }

    @Test fun layoutOnlyChangesForKeyPageOrWidthEnvelope() {
        assertFalse(menuToolStructureChanged(off, off.copy(label = "关闭")))
        assertTrue(menuToolStructureChanged(off, off.copy(page = 2)))
        assertTrue(menuToolStructureChanged(off, off.copy(key = "reader")))
        assertTrue(menuToolStructureChanged(off, off.copy(layoutLabel = "另一个更长标签")))
    }

    @Test fun disabledAndStaleButtonsNeverActOrAnimate() {
        val disabled = off.copy(enabled = false, selected = true, icon = 2)
        assertFalse(menuToolClickStillMatches(off, disabled))
        assertFalse(menuToolShouldAnimate(off, disabled))
        assertFalse(menuToolShouldAnimate(disabled, off))
        assertFalse(menuToolClickStillMatches(off, off.copy(icon = 2)))
        assertFalse(menuToolClickStillMatches(off, off.copy(selected = true)))
    }

    @Test fun navigationAndDialogActionsDismissUnlessTrueToggleOptsIn() {
        assertTrue(menuToolShouldKeepOpen(off))
        assertFalse(menuToolShouldKeepOpen(off.copy(keepOpenOnToggle = false)))
        assertFalse(menuToolShouldKeepOpen(off.copy(toggle = false)))
    }

    @Test fun footerRefreshChangesToStopAndRejectsAStaleClick() {
        val reload = off.copy(key = "reload", label = "刷新网页", icon = 10)
        val stop = reload.copy(label = "停止加载", icon = 11, selected = true)
        assertTrue(menuToolShouldKeepOpen(reload))
        assertTrue(menuToolShouldKeepOpen(stop))
        assertTrue(menuToolShouldAnimate(reload, stop))
        assertFalse(menuToolClickStillMatches(reload, stop))
        assertTrue(menuToolClickStillMatches(stop, stop))
    }

    @Test fun footerForwardDisablesWithoutHistoryAndPreservesLongAction() {
        val forward = off.copy(key = "forward", label = "前进", icon = 12, toggle = false,
            keepOpenOnToggle = false, longAction = {}, longActionLabel = 3)
        assertFalse(menuToolShouldKeepOpen(forward))
        assertFalse(menuToolClickStillMatches(forward, forward.copy(enabled = false)))
        assertTrue(menuToolClickStillMatches(forward, forward))
    }

    @Test fun rapidKeepOpenClicksWaitOnlyForTheTransitionWindow() {
        assertFalse(menuToolClickWithinTransition(null, 1000))
        assertTrue(menuToolClickWithinTransition(1000, 1100))
        assertFalse(menuToolClickWithinTransition(1000, 1180))
        assertFalse(menuToolClickWithinTransition(1000, 900))
    }
}
