// SPDX-License-Identifier: Apache-2.0
package com.cookiejarapps.android.smartcookieweb.ecosystem

/** Tracks ordinary-space task tabs until an asynchronous removal has safely reached disk snapshots. */
internal class TaskSnapshotExclusions {
    private val active = mutableSetOf<String>()
    private val pendingRemoval = mutableMapOf<String, Boolean>()

    @Synchronized fun opened(id: String) { active.add(id) }

    @Synchronized fun released(id: String, remove: Boolean) {
        if (active.remove(id) && remove) pendingRemoval[id] = false
    }

    @Synchronized fun removalCompleted(id: String) {
        if (id in pendingRemoval) pendingRemoval[id] = true
    }

    // Called only by serialized session writes, with the exact captured state IDs.
    @Synchronized fun excluded(capturedIds: Set<String>): Set<String> {
        pendingRemoval.entries.removeAll { it.value && it.key !in capturedIds }
        return active + pendingRemoval.keys
    }
}
