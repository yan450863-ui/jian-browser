package com.cookiejarapps.android.smartcookieweb.browser.bookmark.ui

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class BookmarkPreviewCacheTest {
    @get:Rule val temporary = TemporaryFolder()

    @Test fun missingOrEmptyCacheIsNotComplete() {
        assertFalse(completePreviewJpeg(temporary.root.resolve("missing.jpg")))
        assertFalse(completePreviewJpeg(temporary.newFile()))
    }

    @Test fun incompleteJpegIsRejected() {
        val file = temporary.newFile()
        file.writeBytes(byteArrayOf(0xff.toByte(), 0xd8.toByte(), 0x01, 0x02))
        assertFalse(completePreviewJpeg(file))
    }

    @Test fun dataWithJpegEndMarkerButNoHeaderIsRejected() {
        val file = temporary.newFile()
        file.writeBytes(byteArrayOf(0x01, 0x02, 0xff.toByte(), 0xd9.toByte()))
        assertFalse(completePreviewJpeg(file))
    }

    @Test fun jpegWithBothMarkersCanProceedToDecoderValidation() {
        val file = temporary.newFile()
        file.writeBytes(byteArrayOf(0xff.toByte(), 0xd8.toByte(), 0x01, 0x02, 0xff.toByte(), 0xd9.toByte()))
        assertTrue(completePreviewJpeg(file))
    }
}
