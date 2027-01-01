package com.cookiejarapps.android.smartcookieweb.browser.tabs

import java.net.URI
import java.net.URISyntaxException
import mozilla.components.browser.state.state.TabSessionState
import mozilla.components.browser.state.state.recover.RecoverableTab

internal fun TabSessionState.displayTitle(home: String): String {
    if (content.url == "about:homepage") return home
    val history = content.history
    val current = history.items.getOrNull(history.currentIndex)?.takeIf { it.uri == content.url }
    return pageTitle(content.url, content.title, current?.title)
}

internal fun pageTitle(url: String, title: String?, navigationTitle: String? = null): String {
    val address = runCatching { URI(url) }.getOrNull()
    val host = address?.host?.lowercase()?.removePrefix("www.")
    for (candidate in listOfNotNull(title, navigationTitle)) {
        val name = candidate.trim()
        if (name.isNotEmpty() && name != url && !name.startsWith("https://", true) && !name.startsWith("http://", true) &&
            !name.removePrefix("www.").trimEnd('/').equals(host, true) && name != url.substringAfter("://")) return name
    }
    if (host == null) return url
    val leaf = address.path.orEmpty().trimEnd('/').substringAfterLast('/').substringBeforeLast(".html").trim()
    return leaf.takeUnless { it.isBlank() || it.equals("index", true) }?.replace('-', ' ')?.replace('_', ' ') ?: host
}

internal fun tabSiteLabels(visibleTabs: List<TabSessionState>): Map<String, String> =
    siteLabels(visibleTabs, { it.id }, { it.displayTitle("") }, { it.content.url })

internal fun recentlyClosedSiteLabels(tabs: List<RecoverableTab>): Map<String, String> =
    siteLabels(tabs, { it.state.id }, { pageTitle(it.state.url, it.state.title) }, { it.state.url })

private fun <Tab> siteLabels(
    tabs: List<Tab>,
    id: (Tab) -> String,
    title: (Tab) -> String,
    url: (Tab) -> String,
): Map<String, String> = buildMap {
    val byTitle = tabs.filter { title(it).isNotBlank() }.groupBy { title(it).trim().lowercase() }
    for (group in byTitle.values) {
        if (group.size < 2) continue
        val sites = group.mapNotNull { tab -> tabHost(url(tab))?.let { id(tab) to it } }
        if (sites.map { it.second }.distinct().size > 1) putAll(sites)
    }
}

private fun tabHost(url: String): String? {
    val address = try {
        URI(url)
    } catch (_: URISyntaxException) {
        return null
    }
    if (!address.scheme.equals("http", ignoreCase = true) && !address.scheme.equals("https", ignoreCase = true)) return null
    return address.host?.lowercase()
}
