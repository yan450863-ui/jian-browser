// SPDX-License-Identifier: Apache-2.0
package com.cookiejarapps.android.smartcookieweb.offline;

import static org.junit.Assert.*;
import org.junit.Test;

public class OfflineArticleHtmlTest {
    private static final String BODY = "A saved article contains meaningful paragraphs that must remain usable with no network. "
        + "The reader can also display headings, lists, tables and already captured images.";

    @Test public void keepsReadableFormattingAndInlinePhoto() {
        String html = OfflineArticleHtml.sanitize("<h2>Notes</h2><p>" + BODY
            + "</p><ul><li>First step</li></ul><img src='data:image/jpeg;base64,/9j/2Q==' alt='Map'>");
        assertNotNull(html);
        assertTrue(html.contains("<h2>Notes</h2>"));
        assertTrue(html.contains("<li>First step</li>"));
        assertTrue(html.contains("data:image/jpeg;base64,/9j/2Q=="));
    }

    @Test public void dropsActiveMarkupAndExternalResources() {
        String html = OfflineArticleHtml.sanitize("<p style='color:red' onclick='alert(1)'>" + BODY + "</p>"
            + "<script>active</script><iframe src='https://example.test/'></iframe>"
            + "<img src='https://example.test/image.png' alt='External image'>"
            + "<img src='data:image/svg+xml;base64,AAAA' alt='Other image'>"
            + "<a href='https://example.test/'>Link label</a><form><input value='private'></form>");
        assertNotNull(html);
        assertTrue(html.contains("External image"));
        assertTrue(html.contains("Other image"));
        assertTrue(html.contains("Link label"));
        for (String token : new String[]{"<script", "<iframe", "<form", "onclick", "style=", "https://", "<input", "data:image/svg"}) {
            assertFalse(token, html.contains(token));
        }
    }

    @Test public void linksOnlySameOriginAndAcceptsShortIndex() {
        String source = "https://docs.example.test/guide/";
        String html = OfflineArticleHtml.sanitizeWithLinks(
            "<a href='step1'>First setup chapter</a> <a href='/step2'>Second setup chapter</a>"
            + "<a href='https://other.test/a'>External</a><a href='/login'>Login</a>"
            + "<a href='jian-offline://page/fake'>Forged</a>", source);
        assertNotNull(html);
        var links = org.jsoup.Jsoup.parseBodyFragment(html).select("a[href]");
        assertEquals(2, links.size());
        assertEquals(source + "step1", OfflinePackUrls.decodeOfflineLink(links.get(0).attr("href")));
        assertEquals("https://docs.example.test/step2", OfflinePackUrls.decodeOfflineLink(links.get(1).attr("href")));
        assertFalse(html.contains("other.test"));
        assertFalse(html.contains("page/fake"));
    }

    @Test public void rejectsShortOrOversizeContent() {
        assertNull(OfflineArticleHtml.sanitize("<p>Tiny</p>"));
        assertNull(OfflineArticleHtml.sanitize("字".repeat(OfflineArticleHtml.MAX_BYTES / 2)));
    }

    @Test public void matchesNightPaletteWithoutExternalResources() {
        String html = OfflineArticleHtml.document("夜读", "https://example.test", "<p>正文</p>", true);
        assertTrue(html.contains("color-scheme:dark"));
        assertTrue(html.contains("background:var(--paper)"));
        assertTrue(html.contains("default-src 'none'; img-src data:"));
        assertFalse(html.contains("<script"));
    }

    @Test public void enclosesDocumentInOfflinePolicyAndEscapesLabels() {
        String html = OfflineArticleHtml.document("Title <strong>", "https://example.test/?q=<b>", "<p>Body</p>");
        assertTrue(html.contains("default-src 'none'; img-src data:"));
        assertTrue(html.contains("Title &lt;strong&gt;"));
        assertTrue(html.contains("?q=&lt;b&gt;"));
        assertTrue(html.contains("<p>Body</p>"));
    }
}
