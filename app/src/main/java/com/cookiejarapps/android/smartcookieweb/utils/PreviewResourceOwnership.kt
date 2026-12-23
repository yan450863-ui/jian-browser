package com.cookiejarapps.android.smartcookieweb.utils

import kotlinx.coroutines.suspendCancellableCoroutine

/** The source stays with its caller; transforms may return the same instance. */
internal inline fun <T : Any, R> withDerivedPreview(
    source: T, crop: (T) -> T, resize: (T) -> T, release: (T) -> Unit, consume: (T) -> R
): R {
    val cropped = crop(source)
    try {
        val scaled = resize(cropped)
        try {
            return consume(scaled)
        } finally {
            if (scaled !== cropped && scaled !== source) release(scaled)
        }
    } finally {
        if (cropped !== source) release(cropped)
    }
}

/** One-shot engine callback. Release a delivered image if cancellation prevents ownership transfer. */
internal suspend fun <T : Any> awaitOwnedPreview(
    request: ((T?) -> Unit) -> Unit, release: (T) -> Unit
): T? = suspendCancellableCoroutine { continuation ->
    request { value ->
        continuation.resume(value) { _, dropped, _ -> dropped?.let(release) }
    }
}
