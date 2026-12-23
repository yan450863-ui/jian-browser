// SPDX-License-Identifier: Apache-2.0
package com.cookiejarapps.android.smartcookieweb.media

import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext
import mozilla.components.browser.state.state.TabSessionState

/**
 * Shared independent-player handoff for toolbar, direct web controls and resource picker.
 * A source player's ID, frame, URL and paused state must all agree. Explicitly selected
 * network-only resources can start at zero without acting on an unrelated webpage player.
 */
internal suspend fun handoffVideo(
    media: MediaSniffer,
    tab: TabSessionState,
    current: () -> TabSessionState?,
    item: MediaSniffer.Candidate,
    preferred: MediaSniffer.Player? = null,
    requirePlaying: Boolean = false,
    canLaunch: () -> Boolean,
    launch: (Long) -> Boolean,
): Boolean {
    fun valid() = MediaSniffer.matches(tab, current())
    if (!valid() || !canLaunch()) return false
    val mustPlay = requirePlaying || !media.enabled.value
    val choices = if (preferred != null) listOf(preferred) else
        media.playbackChoices(tab, current)?.players ?: return false
    suspend fun verify(target: MediaSniffer.Player): MediaSniffer.Player? {
        if (!valid()) return null
        val result = media.playback(tab, current, target, "downloadSource") ?: return null
        return result.player?.takeIf { result.error == null && result.downloadUrl == item.url && target.sameTarget(it) }
    }
    val matching = mutableListOf<MediaSniffer.Player>()
    for (player in choices) {
        if (!valid() || !canLaunch()) return false
        if (!player.video || (mustPlay && !player.playing)) continue
        verify(player)?.takeIf { !mustPlay || it.playing }?.let(matching::add)
    }
    val playing = matching.filter { it.playing }
    val target = when {
        playing.size == 1 -> playing.single()
        playing.size > 1 -> return false
        mustPlay -> return false
        matching.size == 1 -> matching.single()
        matching.size > 1 || preferred != null -> return false
        else -> null
    }
    if (!valid() || !canLaunch()) return false
    if (target == null) return launch(0L)

    val checked = verify(target) ?: return false
    if ((mustPlay && !checked.playing) || !valid() || !canLaunch()) return false
    var pauseAttempted = false
    var launched = false
    try {
        val paused = if (checked.playing) {
            pauseAttempted = true
            val confirmation = media.playback(tab, current, checked, "pause")
            if (!webPreviewPauseConfirmed(checked, confirmation)) return false
            requireNotNull(confirmation?.player)
        } else checked
        // Revalidate the exact URL again after pausing; do not start a stale or protected resource.
        val verified = verify(paused) ?: return false
        if (verified.playing || !valid() || !canLaunch()) return false
        val position = verified.position?.takeIf { it >= 0 && it < (verified.duration ?: 0.0) } ?: 0.0
        launched = launch((position * 1000).toLong())
        return launched
    } finally {
        try {
            if (pauseAttempted && !launched) withContext(NonCancellable) {
                // A failed or cancelled request may have paused the player already. Recover only the
                // original still-current, same-URL player and never play an unrelated replacement.
                if (valid()) verify(checked)?.takeUnless { it.playing }?.let {
                    media.playback(tab, current, it, "play")
                }
            }
        } finally {
            media.releaseHandoffAuthorization(checked)
        }
    }
}
