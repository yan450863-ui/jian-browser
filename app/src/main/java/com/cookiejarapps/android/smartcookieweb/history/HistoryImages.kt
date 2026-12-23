package com.cookiejarapps.android.smartcookieweb.history

import android.content.ComponentCallbacks2
import android.graphics.Bitmap
import com.cookiejarapps.android.smartcookieweb.utils.withScaledPreview
import android.graphics.BitmapFactory
import android.util.LruCache
import java.io.ByteArrayOutputStream

/** Recent normal tabs only. Never persist a second browsing history on disk. */
internal object HistoryImages {
    private val images = object : LruCache<String,ByteArray>(6 * 1024 * 1024) {
        override fun sizeOf(key: String, value: ByteArray) = value.size
    }
    @Volatile var epoch = 0L
        private set
    fun save(url: String, bitmap: Bitmap, token: Long) {
        if (epoch != token || bitmap.isRecycled || bitmap.width < 64 || bitmap.height < 64) return
        runCatching {
            withScaledPreview(bitmap, minOf(bitmap.height,bitmap.width/2), 640) { scaled ->
                val out = ByteArrayOutputStream()
                if (scaled.compress(Bitmap.CompressFormat.JPEG,75,out)) synchronized(this) {
                    if (epoch == token) images.put(url,out.toByteArray())
                }
            }
        }
    }
    fun load(url: String) = images.get(url)?.let { BitmapFactory.decodeByteArray(it,0,it.size) }
    /** Memory-only thumbnails; never remove the user's on-disk history or bookmark previews. */
    @Synchronized fun trimMemory(level: Int) {
        val target = when {
            level == ComponentCallbacks2.TRIM_MEMORY_UI_HIDDEN -> 3 * 1024 * 1024
            level >= ComponentCallbacks2.TRIM_MEMORY_RUNNING_LOW -> 0
            else -> return
        }
        epoch++
        images.trimToSize(target)
    }
    @Synchronized fun clear(url: String? = null) {
        epoch++
        if (url == null) images.evictAll() else images.remove(url)
    }
}
