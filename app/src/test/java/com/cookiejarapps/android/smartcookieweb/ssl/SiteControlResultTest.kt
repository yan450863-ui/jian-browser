// SPDX-License-Identifier: Apache-2.0
package com.cookiejarapps.android.smartcookieweb.ssl

import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class SiteControlResultTest {
    @Test fun timeoutDoesNotConfirmThatCleanupCompleted() = runBlocking {
        assertNull(siteControlResult { withTimeout(0) { Unit } })
        assertEquals(Unit, siteControlResult { Unit })
    }
}
