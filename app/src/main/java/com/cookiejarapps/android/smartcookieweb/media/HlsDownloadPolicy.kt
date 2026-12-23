// SPDX-License-Identifier: Apache-2.0
package com.cookiejarapps.android.smartcookieweb.media

/** Conservative UI preflight; the downloader still verifies the actual chosen manifest. */
internal enum class HlsDownloadIssue { ENCRYPTED, INCOMPLETE, SEPARATE_AUDIO }

internal object HlsDownloadPolicy {
    data class Findings(
        val issue: HlsDownloadIssue?,
        val externalAudioPaths: Set<String>,
        val sessionKey: Boolean,
    )

    // Split attribute lists only outside quotes, e.g. URI="audio?x=1,AUDIO=bogus".
    private fun attributes(line: String): Map<String, String> {
        val values = mutableMapOf<String, String>()
        val input = line.substringAfter(':')
        var start = 0
        var quoted = false
        for (index in 0..input.length) {
            if (index < input.length && input[index] == '"') quoted = !quoted
            if (index == input.length || input[index] == ',' && !quoted) {
                val pair = input.substring(start, index).trim()
                val key = pair.substringBefore('=', "").trim()
                if (key.isNotEmpty()) values[key] = pair.substringAfter('=').trim().removeSurrounding("\"")
                start = index + 1
            }
        }
        return values
    }

    fun inspect(text: String): Findings {
        val lines = text.lineSequence().map(String::trim).filter(String::isNotEmpty).toList()
        val sessionKey = lines.any { it.startsWith("#EXT-X-SESSION-KEY:") }
        val encrypted = sessionKey || lines.any {
            it.startsWith("#EXT-X-KEY:") && attributes(it)["METHOD"] != "NONE"
        }
        val externalGroups = lines.filter { it.startsWith("#EXT-X-MEDIA:") }
            .map(::attributes).filter { it["TYPE"] == "AUDIO" && !it["URI"].isNullOrEmpty() }
            .mapNotNull { it["GROUP-ID"] }.toSet()
        val variants = mutableListOf<Pair<String, Boolean>>()
        var pending: Map<String, String>? = null
        for (line in lines) {
            if (line.startsWith("#EXT-X-STREAM-INF:")) pending = attributes(line)
            else if (!line.startsWith("#") && pending != null) {
                variants += line to (pending["AUDIO"]?.let(externalGroups::contains) == true)
                pending = null
            }
        }
        val allExternal = variants.isNotEmpty() && variants.all { it.second }
        val issue = when {
            encrypted -> HlsDownloadIssue.ENCRYPTED
            allExternal -> HlsDownloadIssue.SEPARATE_AUDIO
            lines.any { it.startsWith("#EXTINF:") } && "#EXT-X-ENDLIST" !in lines -> HlsDownloadIssue.INCOMPLETE
            else -> null
        }
        return Findings(issue, variants.filter { it.second }.map { it.first }.toSet(), sessionKey)
    }
}
