package com.cookiejarapps.android.smartcookieweb.history

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import com.cookiejarapps.android.smartcookieweb.utils.withScaledPreview
import java.io.File
import java.util.UUID

/** One pair per regular page. Keep addresses out of filenames and backups. */
internal object HistoryImages {
    private fun dir(c: Context) = File(c.cacheDir, "history-images")
    private fun key(url: String) = UUID.nameUUIDFromBytes(url.toByteArray()).toString()
    private fun prefs(c: Context) = c.getSharedPreferences("history_images", Context.MODE_PRIVATE)
    fun limit(c: Context) = prefs(c).getInt("limit", 50)
    @Volatile var epoch = 0L
        private set

    @Synchronized fun setLimit(c: Context, count: Int) {
        prefs(c).edit().putInt("limit", count).apply()
        trim(c)
    }

    private fun trim(c: Context) {
        val entries = dir(c).listFiles()?.groupBy { it.nameWithoutExtension } ?: return
        val count = limit(c)
        if (entries.size > count) entries.values.sortedByDescending { pair -> pair.maxOf { it.lastModified() } }
            .drop(count).forEach { pair -> pair.forEach { it.delete() } }
    }

    @Synchronized fun save(c: Context, url: String, bitmap: Bitmap, token: Long, icon: Boolean = false) {
        if (token != epoch || bitmap.isRecycled || limit(c) == 0) return
        if (!icon && minOf(bitmap.width, bitmap.height) < 64) return
        val folder = dir(c).apply { mkdirs() }
        val dst = File(folder, key(url) + if (icon) ".png" else ".jpg")
        val tmp = File(folder, "pending.tmp")
        try {
            val height = if (icon) bitmap.height else minOf(bitmap.height, bitmap.width * 2 / 3)
            withScaledPreview(bitmap, height, if (icon) 96 else 800) { scaled ->
                val format = if (icon) Bitmap.CompressFormat.PNG else Bitmap.CompressFormat.JPEG
                if (tmp.outputStream().use { scaled.compress(format, 82, it) } && tmp.renameTo(dst)) trim(c)
            }
        } catch (_: java.io.IOException) {
            // Retain the previous capture when storage is full.
        } finally { tmp.delete() }
    }

    fun load(c: Context, url: String, icon: Boolean = false): Bitmap? {
        val file = File(dir(c), key(url) + if (icon) ".png" else ".jpg")
        return if (file.isFile) BitmapFactory.decodeFile(file.path) else null
    }

    @Synchronized fun clear(c: Context, url: String? = null, since: Long = 0L): Boolean {
        epoch++
        val id = url?.let(::key)
        val folder = dir(c)
        val files = folder.listFiles() ?: return !folder.exists()
        var cleared = true
        for (file in files) {
            if ((id == null || file.nameWithoutExtension == id) && file.lastModified() >= since && !file.delete()) cleared = false
        }
        return cleared
    }
}
