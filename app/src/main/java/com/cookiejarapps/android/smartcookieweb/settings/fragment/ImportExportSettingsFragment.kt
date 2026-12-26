package com.cookiejarapps.android.smartcookieweb.settings.fragment

import android.app.Activity
import android.content.ActivityNotFoundException
import android.os.Bundle
import android.view.View
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AlertDialog
import androidx.fragment.app.viewModels
import androidx.preference.Preference
import com.cookiejarapps.android.smartcookieweb.R
import com.cookiejarapps.android.smartcookieweb.browser.bookmark.repository.BookmarkManager
import com.google.android.material.dialog.MaterialAlertDialogBuilder


class ImportExportSettingsFragment : BaseSettingsFragment() {
    private val transfer: ImportExportViewModel by viewModels()
    private val htmlImport = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        uri?.let { transfer.importBookmarks(it, allowBackup = false) }
    }
    private val htmlExport = registerForActivityResult(ActivityResultContracts.CreateDocument("text/html")) { uri ->
        uri?.let { transfer.export(it, html = true) }
    }
    private val backupImport = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        uri?.let { transfer.importBookmarks(it, allowBackup = true) }
    }
    private val backupExport = registerForActivityResult(ActivityResultContracts.CreateDocument("text/plain")) { uri ->
        uri?.let { transfer.export(it, html = false) }
    }

    private val settingsImport = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        uri?.let { transfer.importSettings(it) }
    }
    private val settingsExport = registerForActivityResult(ActivityResultContracts.CreateDocument("text/plain")) { uri ->
        uri?.let { transfer.exportSettings(it) }
    }

    override fun onCreatePreferences(savedInstanceState: Bundle?, s: String?) {
        addPreferencesFromResource(R.xml.preferences_import_export)

        findPreference<Preference>("bookmarks_busy")?.isVisible = false
        clickablePreference("import_html_bookmarks") {
            openPicker { htmlImport.launch(arrayOf("*/*")) }
        }
        clickablePreference("export_html_bookmarks") { requestExport(html = true) }
        clickablePreference(getString(R.string.key_import_bookmarks)) {
            MaterialAlertDialogBuilder(requireContext())
                .setTitle(R.string.import_backup)
                .setMessage(R.string.jian_bookmarks_restore_confirm)
                .setNegativeButton(R.string.cancel, null)
                .setPositiveButton(R.string.jian_browser_ok) { _, _ ->
                    openPicker { backupImport.launch(arrayOf("*/*")) }
                }.show()
        }
        clickablePreference(getString(R.string.key_export_bookmarks)) { requestExport(html = false) }

        clickablePreference(
            preference = requireContext().resources.getString(R.string.key_clear_bookmarks),
            onClick = { clearBookmarks() }
        )

        clickablePreference(
            preference = requireContext().resources.getString(R.string.key_import_settings),
            onClick = { openPicker { settingsImport.launch(arrayOf("text/*", "application/json")) } }
        )

        clickablePreference(
            preference = requireContext().resources.getString(R.string.key_export_settings),
            onClick = { openPicker { settingsExport.launch("SettingsExport.txt") } }
        )

        clickablePreference(
            preference = requireContext().resources.getString(R.string.key_clear_settings),
            onClick = { clearSettings() }
        )
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        transfer.busy.observe(viewLifecycleOwner) { busy ->
            findPreference<Preference>("bookmarks_busy")?.apply {
                isVisible = busy != null
                if (busy != null) setTitle(busy)
            }
            preferenceScreen.isEnabled = busy == null
        }
    }

    private fun openPicker(launch: () -> Unit) {
        try {
            launch()
        } catch (_: ActivityNotFoundException) {
            Toast.makeText(requireContext(), R.string.jian_bookmarks_no_picker, Toast.LENGTH_LONG).show()
        }
    }

    private fun requestExport(html: Boolean) {
        if (BookmarkManager.getInstance(requireContext()).root.itemList.isEmpty()) {
            Toast.makeText(requireContext(), R.string.jian_html_no_export, Toast.LENGTH_SHORT).show()
            return
        }
        openPicker {
            if (html) htmlExport.launch("bookmarks.html") else backupExport.launch("BookmarkExport.txt")
        }
    }

    private fun clearBookmarks() {
        val builder = MaterialAlertDialogBuilder(activity as Activity)
        builder.setTitle(getString(R.string.clear_bookmarks))
        builder.setMessage(getString(R.string.clear_bookmarks_confirm))

        builder.setPositiveButton(R.string.jian_browser_ok) { _, _ -> transfer.clearBookmarks() }
        builder.setNegativeButton(resources.getString(R.string.cancel)) { dialogInterface, which ->

        }
        val alertDialog: AlertDialog = builder.create()
        alertDialog.setCancelable(true)
        alertDialog.show()
    }

    private fun clearSettings() {
        MaterialAlertDialogBuilder(requireContext())
            .setTitle(R.string.clear_settings)
            .setMessage(R.string.jian_settings_scope)
            .setPositiveButton(R.string.jian_browser_ok) { _, _ -> transfer.clearSettings() }
            .setNegativeButton(R.string.cancel, null)
            .show()
    }
}
