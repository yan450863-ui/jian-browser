package com.cookiejarapps.android.smartcookieweb.updates

import android.content.Context
import android.os.Build
import android.os.SystemClock
import androidx.core.content.pm.PackageInfoCompat
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import java.io.IOException
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

private const val RETRY_INTERVAL_MS = 15 * 60 * 1000L

internal fun browserUpdateCheckDue(now: Long, lastAttempt: Long?): Boolean =
    lastAttempt == null || now - lastAttempt >= RETRY_INTERVAL_MS

internal object BrowserAutoUpdate {
    private const val SKIPPED_VERSION = "skipped-version"
    private var lastAttempt: Long? = null
    private var pending: BrowserUpdateFeed? = null
    var isChecking = false
        private set

    private fun preferences(context: Context) =
        context.getSharedPreferences("browser-update", Context.MODE_PRIVATE)

    fun skip(context: Context, versionCode: Long) {
        preferences(context).edit().putLong(SKIPPED_VERSION, versionCode).apply()
    }

    fun check(activity: FragmentActivity, onFinished: () -> Unit = {}, canPrompt: () -> Boolean) {
        if (isChecking || !canPrompt() || activity.isFinishing ||
            !activity.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED) ||
            activity.supportFragmentManager.isStateSaved) return
        BrowserUpdateDownloadService.resume(activity)
        when (BrowserUpdateDownloadService.state.value) {
            is BrowserUpdateDownloadService.State.Downloading, is BrowserUpdateDownloadService.State.Ready -> {
                pending = null
                return
            }
            else -> Unit
        }
        pending?.let { feed ->
            if (preferences(activity).getLong(SKIPPED_VERSION, 0) == feed.versionCode ||
                BrowserUpdateDialog.show(activity, feed)) pending = null
            return
        }
        val now = SystemClock.elapsedRealtime()
        if (!browserUpdateCheckDue(now, lastAttempt)) return
        // Keep the backoff in this process so a fresh launch checks even after a recent success.
        lastAttempt = now
        isChecking = true
        activity.lifecycleScope.launch {
            try {
                val feed = withTimeoutOrNull(15_000) { BrowserUpdater.check() } ?: return@launch
                val installed = activity.packageManager.getPackageInfo(activity.packageName, 0)
                if (feed.versionCode > PackageInfoCompat.getLongVersionCode(installed) &&
                    preferences(activity).getLong(SKIPPED_VERSION, 0) != feed.versionCode &&
                    feed.assetFor(Build.SUPPORTED_ABIS.toList()) != null) {
                    pending = feed
                }
            } catch (_: IOException) {
                // A failed automatic check should not interrupt browsing.
            } finally {
                isChecking = false
                if (activity.isDestroyed) {
                    lastAttempt = null
                } else {
                    check(activity, onFinished, canPrompt)
                    onFinished()
                }
            }
        }
    }
}
