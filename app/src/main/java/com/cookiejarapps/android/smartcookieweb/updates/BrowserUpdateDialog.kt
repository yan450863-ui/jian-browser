package com.cookiejarapps.android.smartcookieweb.updates

import android.app.Dialog
import android.content.ActivityNotFoundException
import android.content.Intent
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
    private var verifiedApk: File? = null
    private var operation: Job? = null
    private var started = false
    private lateinit var progressBar: ProgressBar
    private val allowInstall = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) {
        if (isAdded && requireContext().packageManager.canRequestPackageInstalls()) openInstaller()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        verifiedApk = savedInstanceState?.getString(VERIFIED_APK_PATH)?.let(::File)?.takeIf(File::isFile)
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
            .setNeutralButton(R.string.jian_update_github) { _, _ ->
                try {
                    startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(offered?.releaseUrl ?: BrowserUpdateFeed.RELEASES_URL)))
                } catch (_: ActivityNotFoundException) {
                } catch (_: SecurityException) {
                }
            }
            .setPositiveButton(R.string.jian_update_download, null)
            .create()
    }

    override fun onStart() {
        super.onStart()
        if (started) return
        started = true
        val download = BrowserUpdateDownloadService.state.value
        if (download != BrowserUpdateDownloadService.State.Idle) {
            renderDownload(download)
            return
        }
        if (verifiedApk?.isFile == true) {
            state(getString(R.string.jian_update_install), getString(R.string.jian_update_restored),
                R.string.jian_update_install, action = ::requestInstall)
            return
        }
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
            onNegative = { BrowserAutoUpdate.skip(requireContext(), feed.versionCode) },
        ) { startDownload(feed, asset) }
    }

    private fun startDownload(feed: BrowserUpdateFeed, asset: BrowserUpdateFeed.Asset) {
        BrowserUpdateDownloadService.start(requireContext(), feed, asset)
    }

    private fun renderDownload(download: BrowserUpdateDownloadService.State) {
        when (download) {
            BrowserUpdateDownloadService.State.Idle -> Unit
            is BrowserUpdateDownloadService.State.Downloading -> {
                offered = download.feed
                verifiedApk = null
                state(
                    getString(R.string.jian_update_downloading_title, download.feed.versionName),
                    download.progressText(requireContext()),
                    negativeButton = R.string.jian_update_background,
                    progress = download.percent,
                )
            }
            is BrowserUpdateDownloadService.State.Ready -> {
                offered = download.feed
                verifiedApk = download.file.takeIf(File::isFile)
                if (verifiedApk == null) {
                    renderDownload(BrowserUpdateDownloadService.State.Failed(download.feed, download.asset))
                    return
                }
                state(getString(R.string.jian_update_ready, download.feed.versionName),
                    getString(R.string.jian_update_ready_message), R.string.jian_update_install, action = ::requestInstall)
            }
            is BrowserUpdateDownloadService.State.Failed -> {
                offered = download.feed
                verifiedApk = null
                val message = if (download.invalidApk) R.string.jian_update_invalid_apk else R.string.jian_update_download_failed
                state(getString(R.string.jian_update_found, download.feed.versionName), getString(message),
                    R.string.jian_update_retry) { startDownload(download.feed, download.asset) }
            }
        }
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
        val apk = verifiedApk?.takeIf(File::isFile) ?: run {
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

    override fun onSaveInstanceState(outState: Bundle) {
        verifiedApk?.takeIf(File::isFile)?.absolutePath?.let { outState.putString(VERIFIED_APK_PATH, it) }
        super.onSaveInstanceState(outState)
    }

    private fun state(
        title: String,
        message: String?,
        button: Int? = null,
        negativeButton: Int = R.string.jian_update_close,
        onNegative: (() -> Unit)? = null,
        progress: Int? = null,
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
                onNegative?.invoke()
                dismiss()
            }
        }
        alert.getButton(AlertDialog.BUTTON_NEUTRAL)?.visibility = if (progress == null) View.VISIBLE else View.GONE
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
        private const val VERIFIED_APK_PATH = "verified_apk_path"

        fun show(activity: FragmentActivity, feed: BrowserUpdateFeed? = null): Boolean {
            val fragments = activity.supportFragmentManager
            if (activity.isFinishing || fragments.isStateSaved || fragments.findFragmentByTag(TAG) != null) return false
            BrowserUpdateDialog().apply { offered = feed }.showNow(fragments, TAG)
            return true
        }
    }
}
