// SPDX-License-Identifier: Apache-2.0
package com.cookiejarapps.android.smartcookieweb.offline;

import java.nio.charset.StandardCharsets;
import java.util.regex.Pattern;
import org.jsoup.Jsoup;
import org.jsoup.nodes.Document;
import org.jsoup.nodes.Entities;
import org.jsoup.safety.Cleaner;
import org.jsoup.safety.Safelist;

final class OfflineArticleHtml {
    static final int MAX_BYTES = 1_400_000;
    private static final Pattern JPEG = Pattern.compile("data:image/jpeg;base64,[A-Za-z0-9+/]+={0,2}");
    private static final Safelist FORMATTING = new Safelist().addTags(
        "p", "div", "span", "section", "article", "h1", "h2", "h3", "h4", "h5", "h6", "br", "hr",
        "ul", "ol", "li", "dl", "dt", "dd", "blockquote", "pre", "code", "b", "strong", "em", "i", "s", "u",
        "sub", "sup", "figure", "figcaption", "img", "table", "thead", "tbody", "tr", "th", "td")
        .addAttributes("img", "src", "alt").addProtocols("img", "src", "data");

    static String sanitize(String html) {
        return sanitizeInternal(html, null);
    }

    /** Retain only same-origin navigation as an internal, offline-only link. */
    static String sanitizeWithLinks(String html, String source) {
        return sanitizeInternal(html, OfflinePackUrls.origin(source) == null ? null : source);
    }

    private static String sanitizeInternal(String html, String source) {
        if (html.length() > MAX_BYTES || html.getBytes(StandardCharsets.UTF_8).length > MAX_BYTES) return null;
        Safelist format = source == null ? FORMATTING : new Safelist(FORMATTING)
            .addTags("a").addAttributes("a", "href").addProtocols("a", "href", "http", "https");
        Document raw = source == null ? Jsoup.parseBodyFragment(html) : Jsoup.parseBodyFragment(html, source);
        Document cleaned = new Cleaner(format).clean(raw);
        cleaned.outputSettings().prettyPrint(false);
        int count = 0;
        for (var image : cleaned.select("img")) {
            String src = image.attr("src");
            if (count >= 6 || src.length() > 120_000 || !JPEG.matcher(src).matches()) {
                image.replaceWith(new org.jsoup.nodes.TextNode(image.attr("alt")));
            } else {
                count++;
            }
        }
        int links = 0;
        if (source != null) {
            for (var anchor : cleaned.select("a")) {
                String internal = links < 200 ? OfflinePackUrls.offlineLink(source, anchor.absUrl("href")) : null;
                if (internal == null || internal.length() > 6000 || anchor.text().trim().isEmpty()) {
                    anchor.unwrap();
                } else {
                    anchor.attr("href", internal);
                    links++;
                }
            }
        }
        int textLength = cleaned.body().text().trim().length();
        // Also preserve concise documentation indexes with usable local navigation.
        if (textLength < 80 && !(links >= 2 && textLength >= 20)) return null;
        String result = cleaned.body().html();
        return result.getBytes(StandardCharsets.UTF_8).length <= MAX_BYTES ? result : null;
    }

    static String document(String title, String source, String body) {
        return document(title, source, body, false);
    }

    static String document(String title, String source, String body, boolean dark) {
        String palette = dark
            ? "color-scheme:dark;--paper:#171819;--ink:#e6e7e9;--soft:#aeb1b6;--accent:#a2bddb;--rule:#3b3e42;--fill:#26282b"
            : "color-scheme:light;--paper:#fff;--ink:#222;--soft:#696969;--accent:#425f80;--rule:#e5e7e9;--fill:#f4f4f4";
        return "<!doctype html><html><head><meta charset='utf-8'>"
            + "<meta name='viewport' content='width=device-width,initial-scale=1'>"
            + "<meta http-equiv='Content-Security-Policy' content=\"default-src 'none'; img-src data:; style-src 'unsafe-inline'\">"
            + "<style>:root{" + palette + ";background:var(--paper);color:var(--ink)}"
            + "body{margin:0 auto;padding:1.5rem 1.125rem 3rem;max-width:40rem;"
            + "font:1.0625rem/1.78 system-ui,sans-serif;overflow-wrap:anywhere}"
            + "header{margin-bottom:1.4rem;border-bottom:1px solid var(--rule);padding-bottom:1rem}"
            + "header h1{margin:0 0 .5rem;font-size:1.55rem;line-height:1.35}"
            + "header small,figcaption{display:block;font-size:.85rem;line-height:1.5;color:var(--soft)}"
            + "main h1,main h2{font-size:1.25rem}main h3{font-size:1.125rem}main h4,main h5,main h6{font-size:1rem}"
            + "main :is(h1,h2,h3,h4,h5,h6){line-height:1.4;margin:1.35em 0 .5em}main p{margin:.85em 0}"
            + "img{max-width:100%;height:auto;border-radius:8px;vertical-align:middle}figure{margin:1.1em 0}figcaption{margin-top:.5em}"
            + "pre{white-space:pre-wrap;padding:.8rem;border-radius:8px;background:var(--fill);font-size:.9em}"
            + "a{color:var(--accent);text-decoration:underline;text-underline-offset:.16em}a:active{background:var(--fill)}"
            + "blockquote{border-inline-start:3px solid var(--accent);padding-inline-start:1em;margin-inline:0;color:var(--soft)}"
            + "table{border-collapse:collapse;display:block;overflow:auto}th,td{padding:.45em;border:1px solid var(--rule)}"
            + "th{background:var(--fill)}hr{border:0;border-top:1px solid var(--rule)}</style>"
            + "</head><body><header><h1 dir='auto'>" + Entities.escape(title) + "</h1><small dir='ltr'>" + Entities.escape(source)
            + "</small></header><main dir='auto'>" + body + "</main></body></html>";
    }

    private OfflineArticleHtml() {}
}
