// SPDX-License-Identifier: Apache-2.0
package com.cookiejarapps.android.smartcookieweb.browser.tabs

import mozilla.components.browser.state.action.TabListAction
import mozilla.components.browser.state.state.BrowserState
import mozilla.components.browser.state.state.ContentState
import mozilla.components.browser.state.state.TabSessionState
import mozilla.components.browser.state.store.BrowserStore
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class TabOrderTest {
    private fun tab(id: String, private: Boolean = false) =
        TabSessionState(id = id, content = ContentState("https://example.test/$id", private = private), createdAt = 0)

    @Test fun recencySortIsPresentationOnlyAndStableAtEqualTimes() {
        val newest = tab("recentAccess").copy(lastAccess = 90, createdAt = 10)
        val newlyCreated = tab("newTab").copy(lastAccess = 0, createdAt = 70)
        val firstTie = tab("firstTie").copy(lastAccess = 30, createdAt = 10)
        val secondTie = tab("secondTie").copy(lastAccess = 20, createdAt = 30)
        val original = listOf(newest, firstTie, newlyCreated, secondTie)
        assertEquals(listOf(firstTie, secondTie, newlyCreated, newest),
            tabsInDisplayOrder(original, manualOrder = false))
        assertSame(original, tabsInDisplayOrder(original, manualOrder = true))
        assertEquals(listOf("recentAccess", "firstTie", "newTab", "secondTie"), original.map { it.id })
    }

    @Test fun selectingAnOlderTabMovesItToTheBottomOfItsGroupOnly() {
        val old = tab("old").copy(lastAccess = 5, createdAt = 5)
        val recent = tab("recent").copy(lastAccess = 15, createdAt = 10)
        val private = tab("private", true).copy(lastAccess = 50)
        val state = listOf(recent, old, private)
        val before = tabsInDisplayOrder(state.filterNot { it.content.private }, false)
        assertEquals(listOf("old", "recent"), before.map { it.id })
        val after = tabsInDisplayOrder(state.map { if (it.id == old.id) old.copy(lastAccess = 55) else it }
            .filterNot { it.content.private }, false)
        assertEquals(listOf("recent", "old"), after.map { it.id })
        assertEquals(listOf("private"), tabsInDisplayOrder(state.filter { it.content.private }, false).map { it.id })
    }

    @Test fun switchingToManualStartsFromVisibleOrderAndDoesNotSelectAnotherTab() {
        val selected = tab("a")
        val store = BrowserStore(BrowserState(tabs = listOf(selected, tab("p", true), tab("b"), tab("c")),
            selectedTabId = selected.id))
        val order = TabOrder(listOf("a", "b", "c"), displayed = listOf("c", "b", "a"))
        assertTrue(order.move(2, 1))
        assertTrue(order.applyTo(store, privateGroup = false))
        assertEquals(listOf("c", "a", "b"), store.state.tabs.filterNot { it.content.private }.map { it.id })
        assertEquals("a", store.state.selectedTabId)
        assertEquals(listOf("p"), store.state.tabs.filter { it.content.private }.map { it.id })
    }

    @Test fun switchingWithoutDraggingCanCommitVisibleOrderButRejectsStaleStore() {
        val order = TabOrder(listOf("a", "b", "c"), displayed = listOf("b", "c", "a"))
        assertTrue(order.changed)
        val store = BrowserStore(BrowserState(tabs = listOf(tab("a"), tab("b"), tab("c")), selectedTabId = "a"))
        assertTrue(order.applyTo(store, privateGroup = false))
        assertEquals(listOf("b", "c", "a"), store.state.tabs.map { it.id })
        assertFalse(order.applyTo(store, privateGroup = false))
        assertEquals("a", store.state.selectedTabId)
    }

    @Test fun reordersThroughMozillaWithoutChangingSelectedSessionOrOtherGroupOrder() {
        val selected = tab("b")
        val store = BrowserStore(BrowserState(tabs = listOf(tab("a"), tab("p", true), selected,
            tab("q", true), tab("c"), tab("d")), selectedTabId = selected.id))
        val order = TabOrder(listOf("a", "b", "c", "d"))
        assertTrue(order.move(3, 0))
        assertTrue(order.move(2, 3))
        assertTrue(order.applyTo(store, privateGroup = false))
        assertEquals(listOf("d", "a", "c", "b"), store.state.tabs.filterNot { it.content.private }.map { it.id })
        assertEquals(listOf("p", "q"), store.state.tabs.filter { it.content.private }.map { it.id })
        assertEquals("b", store.state.selectedTabId)
        assertSame(selected, store.state.tabs.first { it.id == "b" })
    }

    @Test fun staleDialogCannotOverwriteNewTabsOrTheirOrder() {
        val store = BrowserStore(BrowserState(tabs = listOf(tab("a"), tab("b")), selectedTabId = "a"))
        val order = TabOrder(listOf("a", "b"))
        assertTrue(order.move(0, 1))
        store.dispatch(TabListAction.AddTabAction(tab("c")))
        val prior = store.state
        assertFalse(order.applyTo(store, privateGroup = false))
        assertSame(prior, store.state)
    }
}
