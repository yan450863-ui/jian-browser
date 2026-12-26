package com.cookiejarapps.android.smartcookieweb.downloads

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.os.Environment
import android.os.SystemClock
import android.widget.LinearLayout
import com.cookiejarapps.android.smartcookieweb.R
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
    private val accent = context.getColor(R.color.jian_browser_focus)
    private val density = resources.displayMetrics.density
    private var fraction = 0f
    private var parts = 0
    private var verified = 0
    private var active = false
    private var taskId = ""
    private var animation: android.animation.ValueAnimator? = null

    fun progress(id: String, target: Float, time: TransferTime?, transferring: Boolean) {
        parts = time?.parts ?: 0
        verified = time?.verified ?: 0
        active = transferring
        animation?.cancel()
        if (id == taskId && active && target > fraction && android.animation.ValueAnimator.areAnimatorsEnabled()) {
            animation = android.animation.ValueAnimator.ofFloat(fraction, target).apply {
                duration = 360
                addUpdateListener { fraction = it.animatedValue as Float; invalidate() }
                start()
            }
        } else fraction = target
        taskId = id
        invalidate()
    }

    override fun dispatchDraw(canvas: Canvas) {
        paint.color = context.getColor(R.color.jian_browser_menu_divider)
        canvas.drawRect(0f, height - 1f, width.toFloat(), height.toFloat(), paint)
        if (!isSelected && fraction > 0f) {
            paint.color = accent
            paint.alpha = if (active) 36 else 12
            canvas.drawRect(0f, 0f, width * fraction, height.toFloat(), paint)
        }
        if (active) {
            val y = height - 3 * density
            paint.color = accent
            paint.alpha = 42
            canvas.drawRect(0f, y, width.toFloat(), height.toFloat(), paint)
            paint.color = accent
            val end = if (parts > 0) verified.toFloat() / parts else fraction
            canvas.drawRect(0f, y, width * end, height.toFloat(), paint)
            if (parts > 1) {
                paint.color = context.getColor(R.color.jian_browser_surface)
                val stride = kotlin.math.ceil(parts * density * 5 / width.coerceAtLeast(1)).toInt().coerceAtLeast(1)
                for (i in stride until parts step stride) {
                    val x = width.toFloat() * i / parts
                    canvas.drawRect(x, y, x + density, height.toFloat(), paint)
                }
            }
        }
        super.dispatchDraw(canvas)
    }
}
