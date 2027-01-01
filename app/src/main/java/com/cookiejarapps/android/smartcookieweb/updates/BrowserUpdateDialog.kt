package com.cookiejarapps.android.smartcookieweb.updates

import android.Manifest
import android.app.Dialog
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.text.format.Formatter
import android.view.View
import android.widget.ProgressBar
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AlertDialog
import androidx.core.content.pm.PackageInfoCompat
import androidx.fragment.app.DialogFragment
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import com.cookiejarapps.android.smartcookieweb.R
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import java.io.File
import java.io.IOException
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

internal class BrowserUpdateDialog : DialogFragment() {
    private var offered: BrowserUpdateFeed? = null
    private var operation: Job? = null
    private var started = false
    private lateinit var progressBar: ProgressBar
    private val allowInstall = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) {
        if (isAdded && requireContext().packageManager.canRequestPackageInstalls()) openInstaller()
    }
    private val requestNotifications = registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        val download = BrowserUpdateDownloadService.state.value
        if (granted && download is BrowserUpdateDownloadService.State.Downloading) dismissAllowingStateLoss()
        else if (isAdded) renderDownload(download)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                BrowserUpdateDownloadService.state.collect(::renderDownload)
            }
        }
    }

    override fun onCreateDialog(savedInstanceState: Bundle?): Dialog {
        val content = layoutInflater.inflate(R.layout.jian_update_progress, null)
        progressBar = content.findViewById(R.id.jian_update_progress)
        return MaterialAlertDialogBuilder(requireContext())
            .setTitle(R.string.jian_update_check)
            .setMessage(R.string.jian_update_checking)
            .setView(content)
            .setNegativeButton(R.string.jian_update_close, null)
            .setNeutralButton(R.string.jian_update_github, null)
            .setPositiveButton(R.string.jian_update_download, null)
            .create()
    }

    override fun onResume() {
        super.onResume()
        BrowserUpdateDownloadService.resume(requireContext())
        val download = BrowserUpdateDownloadService.state.value
        if (download != BrowserUpdateDownloadService.State.Idle) {
            renderDownload(download)
            return
        }
        if (started) return
        started = true
        state(getString(R.string.jian_update_check), getString(R.string.jian_update_checking))
        val feed = offered
        if (feed != null) available(feed) else check()
    }

    private fun check() {
        operation = lifecycleScope.launch {
            try {
                val feed = BrowserUpdater.check()
                val info = requireContext().packageManager.getPackageInfo(requireContext().packageName, 0)
                when {
                    feed.versionCode <= PackageInfoCompat.getLongVersionCode(info) ->
                        state(getString(R.string.jian_update_check), getString(R.string.jian_update_latest))
                    else -> available(feed)
                }
            } catch (_: IOException) {
                state(getString(R.string.jian_update_check), getString(R.string.jian_update_check_failed))
            }
        }
    }

    private fun available(feed: BrowserUpdateFeed) {
        offered = feed
        val asset = feed.assetFor(Build.SUPPORTED_ABIS.toList())
        if (asset == null) {
            state(getString(R.string.jian_update_found, feed.versionName), getString(R.string.jian_update_no_abi))
            return
        }
        state(
            getString(R.string.jian_update_found, feed.versionName),
            getString(R.string.jian_update_size, Formatter.formatShortFileSize(requireContext(), asset.size)),
            R.string.jian_update_download,
            negativeButton = R.string.jian_update_skip,
            onNegative = {
                BrowserAutoUpdate.skip(requireContext(), feed.versionCode)
                dismiss()
            },
        ) { startDownload(feed, asset) }
    }

    private fun startDownload(feed: BrowserUpdateFeed, asset: BrowserUpdateFeed.Asset) {
        BrowserUpdateDownloadService.start(requireContext(), feed, asset)
    }

    private fun renderDownload(download: BrowserUpdateDownloadService.State) {
        if (download != BrowserUpdateDownloadService.State.Idle) operation?.cancel()
        when (download) {
            BrowserUpdateDownloadService.State.Idle -> Unit
            is BrowserUpdateDownloadService.State.Downloading -> {
                offered = download.feed
                val notificationsOff = !BrowserUpdateDownloadService.notificationsEnabled(requireContext())
                val progressText = download.progressText(requireContext())
                state(
                    getString(R.string.jian_update_downloading_title, download.feed.versionName),
                    if (notificationsOff) "$progressText\n${getString(R.string.jian_update_notifications_off)}" else progressText,
                    negativeButton = R.string.jian_update_background,
                    onNegative = ::backgroundDownload,
                    progress = download.percent,
                    notificationSettings = notificationsOff,
                )
            }
            is BrowserUpdateDownloadService.State.Ready -> {
                offered = download.feed
                if (!download.file.isFile) {
                    renderDownload(BrowserUpdateDownloadService.State.Failed(download.feed, download.asset))
                    return
                }
                state(getString(R.string.jian_update_ready, download.feed.versionName),
                    getString(R.string.jian_update_ready_message), R.string.jian_update_install, action = ::requestInstall)
            }
            is BrowserUpdateDownloadService.State.Failed -> {
                offered = download.feed
                val message = if (download.invalidApk) R.string.jian_update_invalid_apk else R.string.jian_update_download_failed
                state(getString(R.string.jian_update_found, download.feed.versionName), getString(message),
                    R.string.jian_update_retry) { startDownload(download.feed, download.asset) }
            }
        }
    }

    private fun backgroundDownload() {
        val context = requireContext()
        val preferences = context.getSharedPreferences("browser-update", Context.MODE_PRIVATE)
        if (Build.VERSION.SDK_INT >= 33 &&
            context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED &&
            !preferences.getBoolean(ASKED_NOTIFICATIONS, false)) {
            preferences.edit().putBoolean(ASKED_NOTIFICATIONS, true).apply()
            requestNotifications.launch(Manifest.permission.POST_NOTIFICATIONS)
        } else {
            dismiss()
        }
    }

    private fun openNotificationSettings() {
        try {
            startActivity(Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                .putExtra(Settings.EXTRA_APP_PACKAGE, requireContext().packageName))
        } catch (_: ActivityNotFoundException) {
        } catch (_: SecurityException) {
        }
    }

    private fun openRelease() {
        try {
            startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(offered?.releaseUrl ?: BrowserUpdateFeed.RELEASES_URL)))
        } catch (_: ActivityNotFoundException) {
        } catch (_: SecurityException) {
        }
        dismiss()
    }

    private fun requestInstall() {
        if (requireContext().packageManager.canRequestPackageInstalls()) {
            openInstaller()
            return
        }
        state(getString(R.string.jian_update_install), getString(R.string.jian_update_allow_install),
            R.string.jian_update_install, action = ::requestInstall)
        try {
            allowInstall.launch(Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                Uri.fromParts("package", requireContext().packageName, null)))
        } catch (_: ActivityNotFoundException) {
            installFailed()
        } catch (_: SecurityException) {
            installFailed()
        }
    }

    private fun openInstaller() {
        val ready = BrowserUpdateDownloadService.state.value as? BrowserUpdateDownloadService.State.Ready
        val apk = ready?.file?.takeIf(File::isFile) ?: run {
            installFailed()
            return
        }
        try {
            startActivity(BrowserUpdater.installIntent(requireContext(), apk))
        } catch (_: ActivityNotFoundException) {
            installFailed()
        } catch (_: SecurityException) {
            installFailed()
        }
    }

    private fun installFailed() = state(getString(R.string.jian_update_install),
        getString(R.string.jian_update_install_failed), R.string.jian_update_install, action = ::requestInstall)

    private fun state(
        title: String,
        message: String?,
        button: Int? = null,
        negativeButton: Int = R.string.jian_update_close,
        onNegative: (() -> Unit)? = null,
        progress: Int? = null,
        notificationSettings: Boolean = false,
        action: (() -> Unit)? = null,
    ) {
        val alert = dialog as? AlertDialog ?: return
        alert.setTitle(title)
        alert.setMessage(message)
        (progressBar.parent as View).visibility = if (progress == null) View.GONE else View.VISIBLE
        if (progress != null) progressBar.progress = progress
        alert.getButton(AlertDialog.BUTTON_NEGATIVE)?.apply {
            setText(negativeButton)
            setOnClickListener {
                if (onNegative == null) dismiss() else onNegative()
            }
        }
        alert.getButton(AlertDialog.BUTTON_NEUTRAL)?.apply {
            visibility = if (notificationSettings || progress == null) View.VISIBLE else View.GONE
            setText(if (notificationSettings) R.string.jian_update_notifications_settings else R.string.jian_update_github)
            setOnClickListener { if (notificationSettings) openNotificationSettings() else openRelease() }
        }
        alert.getButton(AlertDialog.BUTTON_POSITIVE)?.apply {
            visibility = if (button == null) View.GONE else View.VISIBLE
            if (button != null) setText(button)
            setOnClickListener { action?.invoke() }
        }
    }

    override fun onDismiss(dialog: android.content.DialogInterface) {
        operation?.cancel()
        super.onDismiss(dialog)
    }

    companion object {
        private const val TAG = "jian-browser-update"
        private const val ASKED_NOTIFICATIONS = "asked_update_notifications"

        fun show(activity: FragmentActivity, feed: BrowserUpdateFeed? = null): Boolean {
            val fragments = activity.supportFragmentManager
            if (activity.isFinishing || fragments.isStateSaved || fragments.findFragmentByTag(TAG) != null) return false
            BrowserUpdateDialog().apply { offered = feed }.showNow(fragments, TAG)
            return true
        }
    }
}
