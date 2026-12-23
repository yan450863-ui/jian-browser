// SPDX-License-Identifier: Apache-2.0
package com.cookiejarapps.android.smartcookieweb.offline;

import java.net.URI;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.Locale;
import java.util.Set;
import java.util.HashSet;
import java.util.Arrays;

/** Exact-origin collection scope and offline-only link encoding. No network access. */
final class OfflinePackUrls {
    private static final String OFFLINE_PREFIX = "jian-offline://page/";
    private static final Set<String> SENSITIVE = new HashSet<>(Arrays.asList("login", "log-in", "signin", "sign-in",
        "signup", "sign-up", "register", "logout", "log-out", "signout", "sign-out", "auth", "oauth",
        "oauth2", "authorize", "sso", "password", "reset-password", "account", "checkout", "payment"));
    private static final Set<String> PRIVATE_QUERY = new HashSet<>(Arrays.asList("token", "access_token", "id_token", "refresh_token",
        "password", "passwd", "secret", "session", "session_id", "sessionid", "auth", "auth_token",
        "code", "state", "signature", "sig", "key", "api_key", "apikey"));

    private static URI web(String raw) {
        if (raw == null || raw.length() > 4096 || raw.trim().isEmpty()) return null;
        try {
            URI u = new URI(raw).normalize();
            String scheme = u.getScheme();
            if (scheme == null || !(scheme.equalsIgnoreCase("http") || scheme.equalsIgnoreCase("https"))
                || u.getHost() == null || u.getRawUserInfo() != null || u.getPort() > 65535
                || u.getPort() == 0 || u.getRawAuthority() == null) return null;
            return u;
        } catch (IllegalArgumentException | java.net.URISyntaxException e) { return null; }
    }

    static String origin(String raw) {
        URI u = web(raw);
        if (u == null) return null;
        String scheme = u.getScheme().toLowerCase(Locale.ROOT);
        int port = u.getPort();
        if ((scheme.equals("https") && port == 443) || (scheme.equals("http") && port == 80)) port = -1;
        return scheme + "://" + u.getHost().toLowerCase(Locale.ROOT) + (port == -1 ? "" : ":" + port);
    }

    static boolean sameOrigin(String a, String b) {
        String origin = origin(a);
        return origin != null && origin.equals(origin(b));
    }

    /** Keep queries and hash-router routes, but deduplicate ordinary in-page anchors. */
    static String pageKey(String raw) {
        URI u = web(raw);
        if (u == null) return null;
        String path = u.getRawPath();
        String fragment = u.getRawFragment();
        String value = origin(raw) + (path == null || path.isEmpty() ? "/" : path);
        if (u.getRawQuery() != null) value += "?" + u.getRawQuery();
        if (fragment != null && (fragment.startsWith("/") || fragment.startsWith("!"))) value += "#" + fragment;
        return value.length() <= 4096 ? value : null;
    }

    static boolean safeForCollection(String raw) {
        URI u = web(raw);
        if (u == null) return false;
        for (String segment : u.getPath().toLowerCase(Locale.ROOT).split("/")) {
            if (SENSITIVE.contains(segment)) return false;
        }
        String fragment = u.getFragment();
        if (fragment != null && (fragment.startsWith("/") || fragment.startsWith("!"))) {
            for (String segment : fragment.toLowerCase(Locale.ROOT).split("[!/?#]")) {
                if (SENSITIVE.contains(segment)) return false;
            }
        }
        if (containsPrivateQuery(u.getRawQuery())) return false;
        String rawFragment = u.getRawFragment();
        if (rawFragment == null) return true;
        int queryAt = rawFragment.indexOf('?');
        if (queryAt >= 0 && containsPrivateQuery(rawFragment.substring(queryAt + 1))) return false;
        return !containsPrivateQuery(rawFragment);
    }

    private static boolean containsPrivateQuery(String query) {
        if (query != null) for (String field : query.split("[&;]")) {
            try {
                String key = URLDecoder.decode(field.split("=", 2)[0], StandardCharsets.UTF_8.name()).toLowerCase(Locale.ROOT);
                if (PRIVATE_QUERY.contains(key)) return true;
            } catch (Exception e) { return true; }
        }
        return false;
    }

    /** Group by the directory path (two levels maximum), including hash-router paths. */
    static String directoryGroup(String raw) {
        URI u = web(raw);
        if (u == null) return "/";
        String path = u.getPath();
        String hash = u.getFragment();
        if (hash != null && (hash.startsWith("/") || hash.startsWith("!/"))) {
            path = hash.startsWith("!") ? hash.substring(1) : hash;
            int query = path.indexOf('?');
            if (query >= 0) path = path.substring(0, query);
        }
        String[] segments = path == null ? new String[0] : path.split("/");
        java.util.ArrayList<String> parts = new java.util.ArrayList<>();
        for (String segment : segments) if (!segment.isEmpty()) parts.add(segment);
        int directoryLength = path != null && path.endsWith("/") ? parts.size() : Math.max(0, parts.size() - 1);
        StringBuilder result = new StringBuilder();
        for (int i = 0; i < Math.min(2, directoryLength); i++) {
            String part = parts.get(i).replaceAll("[\\p{Cntrl}]", "");
            if (!part.isEmpty()) result.append('/').append(part.substring(0, Math.min(80, part.length())));
        }
        return result.length() == 0 ? "/" : result.toString();
    }

    static String offlineLink(String source, String target) {
        String key = pageKey(target);
        if (key == null || key.equals(pageKey(source)) || !sameOrigin(source, key) || !safeForCollection(target) || !safeForCollection(key)) return null;
        String link = OFFLINE_PREFIX + Base64.getUrlEncoder().withoutPadding().encodeToString(key.getBytes(StandardCharsets.UTF_8));
        return link.length() <= 6000 ? link : null;
    }

    static String decodeOfflineLink(String raw) {
        if (raw == null || !raw.startsWith(OFFLINE_PREFIX) || raw.length() > 6000) return null;
        try {
            String token = raw.substring(OFFLINE_PREFIX.length());
            if (token.isEmpty() || !token.matches("[A-Za-z0-9_-]+")) return null;
            String decoded = new String(Base64.getUrlDecoder().decode(token), StandardCharsets.UTF_8);
            String key = pageKey(decoded);
            return key != null && key.equals(decoded) && safeForCollection(key) ? key : null;
        } catch (IllegalArgumentException e) { return null; }
    }

    private OfflinePackUrls() {}
}
