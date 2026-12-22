package com.cookiejarapps.android.smartcookieweb.history

import android.graphics.Bitmap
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
        if (bitmap.isRecycled || bitmap.width < 64 || bitmap.height < 64) return
        runCatching {
            val top = Bitmap.createBitmap(bitmap,0,0,bitmap.width,minOf(bitmap.height,bitmap.width/2))
            val w = minOf(top.width,640)
            val scaled = Bitmap.createScaledBitmap(top,w,(top.height*w/top.width).coerceAtLeast(1),true)
            val out = ByteArrayOutputStream()
            if (scaled.compress(Bitmap.CompressFormat.JPEG,75,out)) synchronized(this) {
                if (epoch == token) images.put(url,out.toByteArray())
            }
        }
    }
    fun load(url: String) = images.get(url)?.let { BitmapFactory.decodeByteArray(it,0,it.size) }
    @Synchronized fun clear(url: String? = null) {
        epoch++
        if (url == null) images.evictAll() else images.remove(url)
    }
}
