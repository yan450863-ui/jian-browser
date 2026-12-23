package com.cookiejarapps.android.smartcookieweb

/** The waiting message is only for HTTP(S) documents that have not rendered content yet. */
internal object PageWaitPolicy {
    const val SHOW_DELAY_MS = 300L
    const val SLOW_DELAY_MS = 10_000L

    data class Target(val id: String, val url: String, val retry: Int)

    fun target(id: String, url: String, loading: Boolean, painted: Boolean,
               crashed: Boolean, suppressed: Boolean, retry: Int): Target? {
        if (!loading || painted || crashed || suppressed) return null
        if (!url.startsWith("https://", ignoreCase = true) &&
            !url.startsWith("http://", ignoreCase = true)) return null
        return Target(id, url, retry)
    }
}
