// SPDX-License-Identifier: Apache-2.0
package com.cookiejarapps.android.smartcookieweb.downloads.ac

import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import org.junit.Assert.*
import org.junit.Test

class TransferLocksTest {
    @Test fun collidingKeysRunIndependentlyWhileTheSameFileStaysExclusive() {
        val first = "00000000-0000-0000-0000-0000000000aa"
        val second = first.dropLast(2) + "cc"
        assertEquals(first.hashCode() and 63, second.hashCode() and 63)
        val locks = TransferLocks()
        val executor = Executors.newFixedThreadPool(2)
        val waiting = CountDownLatch(1)
        val order = java.util.concurrent.ConcurrentLinkedQueue<String>()
        try {
            val same = locks.exclusive(first) {
                val queued = executor.submit {
                    waiting.countDown()
                    locks.exclusive(first) { order.add("same") }
                }
                assertTrue(waiting.await(3, TimeUnit.SECONDS))
                executor.submit { locks.exclusive(second) { order.add("other") } }.get(3, TimeUnit.SECONDS)
                order.add("release")
                queued
            }
            same.get(3, TimeUnit.SECONDS)
            assertEquals(listOf("other", "release", "same"), order.toList())
        } finally {
            executor.shutdownNow()
        }
    }
}
