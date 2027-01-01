package com.cookiejarapps.android.smartcookieweb.downloads

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.os.Environment
import android.os.SystemClock
import android.widget.LinearLayout
import mozilla.components.browser.state.state.content.DownloadState
import mozilla.components.browser.state.state.content.DownloadState.Status

internal object DownloadFolder {
    private fun prefs(context: Context) = context.getSharedPreferences("download_location", Context.MODE_PRIVATE)
    fun custom(context: Context) = prefs(context).getString("tree", null)
    fun set(context: Context, tree: String?) = prefs(context).edit().putString("tree", tree).apply()
    fun label(context: Context): String {
        val tree = custom(context) ?: return "系统下载目录"
        return runCatching { android.provider.DocumentsContract.getTreeDocumentId(android.net.Uri.parse(tree)) }
            .getOrNull()?.takeIf { it.isNotBlank() } ?: "自选文件夹"
    }
    fun location(context: Context) = custom(context)
        ?: Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS).path
}

internal data class TransferTime(val elapsed: Long, val verified: Int = 0, val parts: Int = 0)

internal object TransferStats {
    private data class Clock(val started: Long, val previous: Long, var verified: Int = 0, var parts: Int = 0)
    private val running = mutableMapOf<String, Clock>()
    private val recent = linkedMapOf<String, TransferTime>()
    private fun prefs(context: Context) = context.getSharedPreferences("download_duration", Context.MODE_PRIVATE)

    @Synchronized fun status(context: Context, task: DownloadState, status: Status) {
        val id = task.id
        if (status == Status.DOWNLOADING) {
            val prior = recent.remove(id)?.elapsed ?: if (task.private) 0 else prefs(context).getLong(id, 0)
            running.getOrPut(id) { Clock(SystemClock.elapsedRealtime(), prior) }
        } else {
            val time = running.remove(id)?.snapshot() ?: return
            if (!task.private) prefs(context).edit().putLong(id, time.elapsed).apply()
            if (!task.private || status == Status.PAUSED) {
                recent[id] = time
                if (recent.size > 256) recent.remove(recent.keys.first())
            }
        }
    }

    @Synchronized fun parts(id: String, verified: Int, total: Int) {
        running[id]?.let { it.verified = verified; it.parts = total }
    }

    private fun Clock.snapshot() = TransferTime(previous + SystemClock.elapsedRealtime() - started, verified, parts)

    @Synchronized fun read(context: Context, id: String, privateMode: Boolean): TransferTime? =
        running[id]?.snapshot() ?: recent[id] ?: if (privateMode) null else
            prefs(context).getLong(id, -1).takeIf { it >= 0 }?.let { TransferTime(it) }

    @Synchronized fun forget(context: Context, id: String) {
        recent.remove(id)
        prefs(context).edit().remove(id).apply()
    }
}

internal fun transferFraction(bytes: Long, total: Long?, time: TransferTime?): Float? = when {
    total != null && total > 0 -> (bytes.toDouble() / total).toFloat().coerceIn(0f, 1f)
    time != null && time.parts > 0 -> (time.verified.toFloat() / time.parts).coerceIn(0f, 1f)
    else -> null
}

internal class TransferLayout(context: Context) : LinearLayout(context) {
    private val paint = Paint()
    private val density = resources.displayMetrics.density
    private var progress = 0f
    private var parts = 0
    private var verified = 0
    private var fill = 0
    var divider = 0

    fun progress(fraction: Float?, time: TransferTime?, status: Status, merging: Boolean) {
        progress = fraction ?: 0f
        parts = time?.parts ?: 0
        verified = time?.verified ?: 0
        fill = when {
            status == Status.PAUSED -> 0xffe9edf1.toInt()
            merging -> 0xffddf3e9.toInt()
            status == Status.DOWNLOADING -> 0xffd6eaff.toInt()
            else -> 0
        }
        invalidate()
    }

    override fun dispatchDraw(canvas: Canvas) {
        val w = width.toFloat()
        if (fill != 0) {
            paint.color = fill
            if (isSelected) paint.alpha = 153
            if (parts <= 1) {
                canvas.drawRect(0f, 0f, w * progress, height.toFloat(), paint)
            } else {
                // HLS verifies in order. Group only when individual pieces would be too narrow.
                val count = minOf(parts, (w / (8 * density)).toInt().coerceAtLeast(1))
                val gap = 4 * density
                val step = (w + gap) / count
                for (i in 0 until count) {
                    val first = i * parts / count
                    if (first >= verified) break
                    val end = (i + 1) * parts / count
                    val ratio = (minOf(verified, end) - first).toFloat() / (end - first)
                    val x = i * step
                    canvas.drawRect(x, 0f, x + (step - gap) * ratio, height.toFloat(), paint)
                }
            }
        }
        if (divider != 0) {
            paint.color = LINE
            val indent = divider == 1
            canvas.drawRect(if (indent) 55 * density else 0f, 0f,
                if (indent) w - 17 * density else w, density, paint)
        }
        super.dispatchDraw(canvas)
    }
}
