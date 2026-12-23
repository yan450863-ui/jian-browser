package com.cookiejarapps.android.smartcookieweb.media

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class HlsDownloadPolicyTest {
    @Test fun clearEndedPlaylistIsNotBlocked() {
        val clear = "#EXTM3U\n#EXT-X-KEY:METHOD=NONE\n#EXTINF:4,\nclip.ts\n#EXT-X-ENDLIST"
        assertEquals(null, HlsDownloadPolicy.inspect(clear).issue)
        assertEquals(HlsDownloadIssue.INCOMPLETE, HlsDownloadPolicy.inspect(clear.substringBefore("#EXT-X-ENDLIST")).issue)
    }

    @Test fun encryptedOrSessionKeyPlaylistIsBlocked() {
        val encrypted = "#EXTM3U\n#EXT-X-KEY:METHOD=AES-128,URI=\"key\"\n#EXTINF:4,\nclip.ts\n#EXT-X-ENDLIST"
        assertEquals(HlsDownloadIssue.ENCRYPTED, HlsDownloadPolicy.inspect(encrypted).issue)
        val master = HlsDownloadPolicy.inspect("#EXTM3U\n#EXT-X-SESSION-KEY:METHOD=SAMPLE-AES,URI=\"key\"")
        assertEquals(HlsDownloadIssue.ENCRYPTED, master.issue)
        assertTrue(master.sessionKey)
    }

    @Test fun separateAudioIsPerVariantAndOnlyAllExternalDisablesWholeMaster() {
        val master = """#EXTM3U
            #EXT-X-MEDIA:TYPE=AUDIO,GROUP-ID="audio",URI="audio.m3u8?name=a,b"
            #EXT-X-STREAM-INF:BANDWIDTH=1000,RESOLUTION=1920x1080,AUDIO="audio"
            hi.m3u8
            #EXT-X-STREAM-INF:BANDWIDTH=500,RESOLUTION=1280x720
            lo.m3u8""".trimIndent()
        val mixed = HlsDownloadPolicy.inspect(master)
        assertEquals(null, mixed.issue)
        assertEquals(setOf("hi.m3u8"), mixed.externalAudioPaths)
        assertEquals(HlsDownloadIssue.SEPARATE_AUDIO, HlsDownloadPolicy.inspect(master.substringBefore("#EXT-X-STREAM-INF:BANDWIDTH=500")).issue)
    }
}
