package com.cookiejarapps.android.smartcookieweb.utils

import android.graphics.Bitmap

internal inline fun <R> withScaledPreview(
    source: Bitmap, cropHeight: Int, maxWidth: Int, consume: (Bitmap) -> R
): R = withDerivedPreview(source,
    crop = { Bitmap.createBitmap(it, 0, 0, it.width, cropHeight) },
    resize = {
        val width = minOf(maxWidth, it.width)
        Bitmap.createScaledBitmap(it, width, (it.height * width / it.width).coerceAtLeast(1), true)
    },
    release = { it.recycle() },
    consume = consume
)

internal suspend fun awaitPreviewBitmap(request: ((Bitmap?) -> Unit) -> Unit): Bitmap? =
    awaitOwnedPreview(request) { it.recycle() }
