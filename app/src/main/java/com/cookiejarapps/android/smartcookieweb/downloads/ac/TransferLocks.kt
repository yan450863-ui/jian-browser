// SPDX-License-Identifier: Apache-2.0
package com.cookiejarapps.android.smartcookieweb.downloads.ac

/** A transfer may hold its lock throughout network I/O. Unrelated files must never share it. */
internal class TransferLocks {
    private class Entry(var users: Int = 0)
    private val active = mutableMapOf<String, Entry>()

    fun <T> exclusive(key: String, block: () -> T): T {
        val entry = synchronized(active) {
            // Count waiters as well as the owner so a third caller cannot acquire a new lock.
            active.getOrPut(key) { Entry() }.also { it.users++ }
        }
        try {
            return synchronized(entry, block)
        } finally {
            synchronized(active) {
                if (--entry.users == 0) active.remove(key)
            }
        }
    }
}
