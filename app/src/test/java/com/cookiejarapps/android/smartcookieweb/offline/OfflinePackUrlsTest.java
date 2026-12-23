// SPDX-License-Identifier: Apache-2.0
package com.cookiejarapps.android.smartcookieweb.offline;

import static org.junit.Assert.*;
import org.junit.Test;

public class OfflinePackUrlsTest {
    private static final String ROOT = "https://docs.example.test/";
    @Test public void acceptsOnlyExactOrigin() {
        assertTrue(OfflinePackUrls.sameOrigin(ROOT, "HTTPS://DOCS.EXAMPLE.TEST:443/guide"));
        for (String url : new String[]{"http://docs.example.test/", "https://docs.example.test:444/",
            "https://a.docs.example.test/", "https://docs.example.test.evil/", "https://user@docs.example.test/"})
            assertFalse(url, OfflinePackUrls.sameOrigin(ROOT, url));
    }
    @Test public void deduplicatesAnchorsButKeepsDifferentPages() {
        assertEquals(ROOT + "docs/a?q=1", OfflinePackUrls.pageKey(ROOT + "docs/a?q=1#intro"));
        assertEquals(ROOT + "#/guide", OfflinePackUrls.pageKey(ROOT + "#/guide"));
        assertNotEquals(OfflinePackUrls.pageKey(ROOT + "#/a"), OfflinePackUrls.pageKey(ROOT + "#/b"));
        assertNotEquals(OfflinePackUrls.pageKey(ROOT + "?q=1"), OfflinePackUrls.pageKey(ROOT + "?q=2"));
    }
    @Test public void rejectsSensitiveNavigation() {
        for (String suffix : new String[]{"login", "auth/continue", "%6Cogin", "#/login", "?%74oken=abc",
            "#access_token=abc", "#/docs?code=abc", "docs?session_id=x"})
            assertFalse(suffix, OfflinePackUrls.safeForCollection(ROOT + suffix));
        assertTrue(OfflinePackUrls.safeForCollection(ROOT + "docs/search?q=manual"));
        assertNull(OfflinePackUrls.offlineLink(ROOT, ROOT + "docs#access_token=abc"));
    }
    @Test public void localLinkRoundTripsOnlyWithinOrigin() {
        String link=OfflinePackUrls.offlineLink(ROOT, ROOT + "guide/page#intro");
        assertNotNull(link);
        assertEquals(ROOT + "guide/page", OfflinePackUrls.decodeOfflineLink(link));
        assertNull(OfflinePackUrls.offlineLink(ROOT, "https://other.test/a"));
        assertNull(OfflinePackUrls.offlineLink(ROOT, ROOT + "#intro"));
        assertNull(OfflinePackUrls.decodeOfflineLink("https://docs.example.test/a"));
        assertNull(OfflinePackUrls.decodeOfflineLink("jian-offline://page/%%%"));
    }
    @Test public void groupsByPathsAndHashRoutes() {
        assertEquals("/", OfflinePackUrls.directoryGroup(ROOT));
        assertEquals("/docs/api", OfflinePackUrls.directoryGroup(ROOT + "docs/api/v1/page"));
        assertEquals("/docs/api", OfflinePackUrls.directoryGroup(ROOT + "#/docs/api/page?x=1"));
    }
}
