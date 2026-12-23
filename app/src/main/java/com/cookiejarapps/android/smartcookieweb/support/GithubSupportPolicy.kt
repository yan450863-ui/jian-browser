package com.cookiejarapps.android.smartcookieweb.support

// Local, app-level usage only. No URLs, history, identifiers or network requests.
internal data class GithubSupportState(
    val firstActiveDay: Long = 0,
    val lastActiveDay: Long = 0,
    val activeDays: Int = 0,
    val lastShownDay: Long = 0,
    val shownCount: Int = 0,
    val optedOut: Boolean = false,
) {
    fun recordDay(day: Long): GithubSupportState {
        if (optedOut || shownCount >= MAX_PROMPTS || day <= 0 || day <= lastActiveDay) return this
        return copy(
            firstActiveDay = if (firstActiveDay > 0) firstActiveDay else day,
            lastActiveDay = day,
            activeDays = (activeDays.coerceIn(0, REQUIRED_ACTIVE_DAYS) + 1).coerceAtMost(REQUIRED_ACTIVE_DAYS),
        )
    }

    fun isDue(day: Long): Boolean =
        !optedOut && shownCount < MAX_PROMPTS &&
            firstActiveDay > 0 && day >= lastActiveDay && activeDays >= REQUIRED_ACTIVE_DAYS &&
            day - firstActiveDay >= MIN_AGE_DAYS &&
            (shownCount == 0 || (lastShownDay > 0 && day - lastShownDay >= COOLDOWN_DAYS))

    fun shown(day: Long): GithubSupportState =
        if (isDue(day)) copy(lastShownDay = day, shownCount = shownCount + 1) else this

    fun stop(): GithubSupportState = copy(optedOut = true)

    companion object {
        internal const val REQUIRED_ACTIVE_DAYS = 5
        internal const val MIN_AGE_DAYS = 7L
        internal const val COOLDOWN_DAYS = 30L
        internal const val MAX_PROMPTS = 2
    }
}

internal fun supportEpochDay(nowMillis: Long): Long = nowMillis / 86_400_000L
