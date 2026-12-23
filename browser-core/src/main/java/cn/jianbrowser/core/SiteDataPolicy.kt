// SPDX-License-Identifier: Apache-2.0
package cn.jianbrowser.core

import java.net.URI
import java.net.URISyntaxException
import java.util.Locale
import mozilla.components.browser.state.state.SessionState

suspend fun siteDataDomains(
    pages: List<SessionState>,
    resolve: suspend (String) -> String?,
): List<String> = pages.asSequence()
    .mapNotNull { it.siteDataHost() }
    .distinct()
    .toList()
    .mapNotNull { resolve(it) }
    .distinct()
    .sorted()

fun SessionState.siteDataHost(): String? =
    if (content.private || contextId != null) null else siteDataHost(content.url)

fun siteDataHost(url: String): String? {
    val uri = try { URI(url) } catch (_: URISyntaxException) { return null }
    return siteDataHost(uri)
}

private fun siteDataHost(uri: URI): String? {
    if (!uri.scheme.equals("http", true) && !uri.scheme.equals("https", true)) return null
    if (uri.rawUserInfo != null) return null
    val host = uri.host?.trimEnd('.')?.lowercase(Locale.ROOT) ?: return null
    return host.takeIf { '.' in it && ':' !in it && it.substringAfterLast('.').any(Char::isLetter) }
}

private val bareSiteHost = Regex("[A-Za-z0-9.-]+")

fun siteDataInputHost(input: String): String? {
    val value = input.trim()
    if (value.length !in 1..4096) return null
    val url = if (bareSiteHost.matches(value)) "https://$value" else value
    val uri = try { URI(url) } catch (_: URISyntaxException) { return null }
    if (uri.port !in -1..65535 || uri.port == 0 || uri.rawAuthority?.endsWith(':') == true) return null
    return siteDataHost(uri)?.takeIf { it.length <= 253 }
}
