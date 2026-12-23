package com.cookiejarapps.android.smartcookieweb.updates

import android.content.Context
import android.os.Build
import androidx.core.content.pm.PackageInfoCompat
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import java.io.IOException
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

private fun elapsed(now: Long, previous: Long, interval: Long): Boolean =
    previous <= 0 || now < previous || now - previous >= interval

internal fun browserUpdateCheckDue(now: Long, lastSuccess: Long, lastAttempt: Long = 0): Boolean =
    elapsed(now, lastSuccess, TimeUnit.DAYS.toMillis(1)) &&
        elapsed(now, lastAttempt, TimeUnit.MINUTES.toMillis(15))

internal object BrowserAutoUpdate {
    private val checking = AtomicBoolean(false)
    internal val isChecking: Boolean get() = checking.get()

    fun check(activity: FragmentActivity, onFinished: () -> Unit = {}, canPrompt: () -> Boolean) {
        if (!canPrompt() || !checking.compareAndSet(false, true)) return
        val preferences = activity.getSharedPreferences("browser-update", Context.MODE_PRIVATE)
        val now = System.currentTimeMillis()
        // The legacy "last-check" recorded attempts, even failures. Start with separate timestamps.
        if (!browserUpdateCheckDue(now, preferences.getLong("last-successful-check", 0),
                preferences.getLong("last-attempt", 0))) {
            checking.set(false)
            return
        }
        preferences.edit().putLong("last-attempt", now).apply()
        activity.lifecycleScope.launch {
            try {
                val feed = withTimeoutOrNull(15_000) { BrowserUpdater.check() } ?: return@launch
                val installed = activity.packageManager.getPackageInfo(activity.packageName, 0)
                val hasUpdate = feed.versionCode > PackageInfoCompat.getLongVersionCode(installed) &&
                    feed.assetFor(Build.SUPPORTED_ABIS.toList()) != null
                if (hasUpdate) {
                    // If we could not actually present the update, retry after the short interval.
                    if (!activity.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED) ||
                        !canPrompt() || activity.isFinishing || activity.supportFragmentManager.isStateSaved) return@launch
                    BrowserUpdateDialog.show(activity, feed)
                }
                preferences.edit().putLong("last-successful-check", System.currentTimeMillis()).apply()
            } catch (_: IOException) {
                // Retain the shorter last-attempt backoff after a failed request.
            }
        }.invokeOnCompletion {
            checking.set(false)
            activity.lifecycleScope.launch { onFinished() }
        }
    }
}
