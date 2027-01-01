package com.cookiejarapps.android.smartcookieweb.updates

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.IBinder
import android.text.format.Formatter
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import com.cookiejarapps.android.smartcookieweb.R
import com.cookiejarapps.android.smartcookieweb.settings.activity.SettingsActivity
import java.io.File
import java.io.IOException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import com.cookiejarapps.android.smartcookieweb.updates.BrowserUpdateTaskStore.Phase
import com.cookiejarapps.android.smartcookieweb.updates.BrowserUpdateTaskStore.Task

internal class BrowserUpdateDownloadService : Service() {
    sealed interface State {
        data object Idle : State
        data class Downloading(
            val feed: BrowserUpdateFeed,
            val asset: BrowserUpdateFeed.Asset,
            val downloaded: Long = 0,
        ) : State {
            val percent: Int get() = (downloaded * 100 / asset.size).toInt()

            fun progressText(context: Context): String = if (downloaded == asset.size) {
                context.getString(R.string.jian_update_verifying)
            } else {
                context.getString(
                    R.string.jian_update_progress,
                    Formatter.formatShortFileSize(context, downloaded),
                    Formatter.formatShortFileSize(context, asset.size),
                    percent,
                )
            }
        }
        data class Ready(val feed: BrowserUpdateFeed, val asset: BrowserUpdateFeed.Asset, val file: File) : State
        data class Failed(
            val feed: BrowserUpdateFeed,
            val asset: BrowserUpdateFeed.Asset,
            val invalidApk: Boolean = false,
        ) : State
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var transfer: Job? = null
    private var activeTask: Task? = null
    private val notifications get() = getSystemService(NotificationManager::class.java)

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (transfer?.isActive == true) return START_STICKY
        val task = BrowserUpdateTaskStore.read(this)?.takeIf { it.phase == Phase.DOWNLOADING }
        if (task == null) {
            stopSelf(startId)
            return START_NOT_STICKY
        }
        val request = progress(this, task)
        mutableState.value = request
        try {
            notifications.createNotificationChannel(
                NotificationChannel(CHANNEL, getString(R.string.jian_update_notification_channel),
                    NotificationManager.IMPORTANCE_LOW),
            )
            startForeground(NOTIFICATION_ID, progressNotification(request))
        } catch (_: SecurityException) {
            failed(this, task)
            stopSelf(startId)
            return START_NOT_STICKY
        } catch (_: IllegalStateException) {
            failed(this, task)
            stopSelf(startId)
            return START_NOT_STICKY
        }
        activeTask = task
        transfer = scope.launch {
            try {
                val apk = BrowserUpdater.download(applicationContext, request.feed, request.asset) { copied ->
                    withContext(Dispatchers.Main.immediate) {
                        val progress = request.copy(downloaded = copied)
                        mutableState.value = progress
                        notifyUpdate(progressNotification(progress))
                    }
                }
                BrowserUpdateTaskStore.write(this@BrowserUpdateDownloadService, task.copy(phase = Phase.READY))
                mutableState.value = State.Ready(request.feed, request.asset, apk)
            } catch (error: IOException) {
                failed(this@BrowserUpdateDownloadService, task, error is BrowserUpdater.InvalidApk)
            } finally {
                activeTask = null
                stopForeground(STOP_FOREGROUND_REMOVE)
                when (val result = state.value) {
                    is State.Ready -> notifyUpdate(notification(
                        getString(R.string.jian_update_ready, result.feed.versionName),
                        getString(R.string.jian_update_ready_message),
                    ).setAutoCancel(true).build())
                    is State.Failed -> notifyUpdate(notification(
                        getString(R.string.jian_update_found, result.feed.versionName),
                        getString(if (result.invalidApk) R.string.jian_update_invalid_apk else R.string.jian_update_download_failed),
                    ).setAutoCancel(true).build())
                    else -> Unit
                }
                stopSelf()
            }
        }
        return START_STICKY
    }

    override fun onTimeout(startId: Int, fgsType: Int) {
        stopSelf()
    }

    override fun onDestroy() {
        activeTask?.let { failed(this, it) }
        scope.cancel()
        super.onDestroy()
    }

    private fun progressNotification(progress: State.Downloading): Notification =
        notification(getString(R.string.jian_update_downloading_title, progress.feed.versionName),
            progress.progressText(this))
            .setOngoing(true)
            .setProgress(100, progress.percent, progress.downloaded == progress.asset.size)
            .build()

    private fun notification(title: String, detail: String): NotificationCompat.Builder =
        NotificationCompat.Builder(this, CHANNEL)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(title)
            .setContentText(detail)
            .setOnlyAlertOnce(true)
            .setContentIntent(PendingIntent.getActivity(
                this, NOTIFICATION_ID, SettingsActivity.updateIntent(this), PendingIntent.FLAG_IMMUTABLE,
            ))

    private fun notifyUpdate(notification: Notification) {
        if (Build.VERSION.SDK_INT >= 33 &&
            checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) return
        notifications.notify(NOTIFICATION_ID, notification)
    }

    companion object {
        private const val CHANNEL = "jian_browser_updates"
        private const val NOTIFICATION_ID = 26861
        private val restoration = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
        private val mutableState = MutableStateFlow<State>(State.Idle)
        val state = mutableState.asStateFlow()

        fun start(context: Context, feed: BrowserUpdateFeed, asset: BrowserUpdateFeed.Asset) {
            val current = state.value
            if (current is State.Downloading ||
                (current is State.Ready && current.asset == asset && current.file.isFile)) return
            val task = Task(feed, asset, Phase.DOWNLOADING)
            if (!BrowserUpdateTaskStore.write(context, task)) {
                mutableState.value = State.Failed(feed, asset)
                return
            }
            launchTransfer(context, task)
        }

        fun resume(context: Context) {
            if (state.value != State.Idle) return
            val application = context.applicationContext
            val task = BrowserUpdateTaskStore.read(application) ?: return
            when (task.phase) {
                Phase.DOWNLOADING -> launchTransfer(application, task)
                Phase.FAILED, Phase.INVALID ->
                    mutableState.value = State.Failed(task.feed, task.asset, task.phase == Phase.INVALID)
                Phase.READY -> {
                    mutableState.value = State.Downloading(task.feed, task.asset, task.asset.size)
                    restoration.launch {
                        try {
                            val apk = BrowserUpdater.restoreVerified(application, task.feed, task.asset)
                            mutableState.value = State.Ready(task.feed, task.asset, apk)
                        } catch (error: IOException) {
                            if (error is BrowserUpdater.InvalidApk) BrowserUpdateTaskStore.apk(application, task.asset).delete()
                            failed(application, task, error is BrowserUpdater.InvalidApk)
                        }
                    }
                }
            }
        }

        fun notificationsEnabled(context: Context): Boolean {
            val manager = context.getSystemService(NotificationManager::class.java)
            return manager.areNotificationsEnabled() &&
                manager.getNotificationChannel(CHANNEL)?.importance != NotificationManager.IMPORTANCE_NONE
        }

        private fun progress(context: Context, task: Task): State.Downloading {
            val copied = BrowserUpdateTaskStore.partial(context, task.asset).length().coerceAtMost(task.asset.size)
            return State.Downloading(task.feed, task.asset, copied)
        }

        private fun launchTransfer(context: Context, task: Task) {
            mutableState.value = progress(context, task)
            try {
                ContextCompat.startForegroundService(context, Intent(context, BrowserUpdateDownloadService::class.java))
            } catch (_: IllegalStateException) {
                failed(context, task)
            } catch (_: SecurityException) {
                failed(context, task)
            }
        }

        private fun failed(context: Context, task: Task, invalid: Boolean = false) {
            BrowserUpdateTaskStore.write(context, task.copy(phase = if (invalid) Phase.INVALID else Phase.FAILED))
            mutableState.value = State.Failed(task.feed, task.asset, invalid)
        }
    }
}
