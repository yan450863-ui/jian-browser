// SPDX-License-Identifier: Apache-2.0
package com.cookiejarapps.android.smartcookieweb.ecosystem

import org.junit.Assert.*
import org.junit.Test

class TaskSnapshotExclusionsTest {
    @Test fun capturedTabStillExcludedAfterAsynchronousRemovalCompletes() {
        val exclusions = TaskSnapshotExclusions()
        exclusions.opened("one")
        val captured = setOf("normal", "one")
        exclusions.released("one", remove = true)
        exclusions.removalCompleted("one")
        assertEquals(setOf("one"), exclusions.excluded(captured))
        assertTrue(exclusions.excluded(setOf("normal")).isEmpty())
    }
    @Test fun checkpointCapturedBeforeCreationMustNotClearQueuedRemoval() {
        val exclusions = TaskSnapshotExclusions()
        val older = setOf("normal")
        exclusions.opened("one")
        exclusions.released("one", remove = true)
        assertEquals(setOf("one"), exclusions.excluded(older))
        assertEquals(setOf("one"), exclusions.excluded(setOf("normal", "one")))
        exclusions.removalCompleted("one")
        assertTrue(exclusions.excluded(older).isEmpty())
    }
    @Test fun takeoverDoesNotPermanentlyHideAUserTabAndNewTaskRemainsExcluded() {
        val exclusions = TaskSnapshotExclusions()
        exclusions.opened("closed")
        exclusions.released("closed", remove = true)
        exclusions.opened("takeover")
        exclusions.released("takeover", remove = false)
        exclusions.opened("new")
        assertEquals(setOf("closed", "new"), exclusions.excluded(setOf("normal", "closed", "takeover", "new")))
    }
}
