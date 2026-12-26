package com.cookiejarapps.android.smartcookieweb.settings.fragment

import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.util.Log
import android.view.View
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AlertDialog
import androidx.fragment.app.viewModels
import androidx.preference.Preference
import com.cookiejarapps.android.smartcookieweb.R
import com.cookiejarapps.android.smartcookieweb.browser.bookmark.repository.BookmarkManager
import com.cookiejarapps.android.smartcookieweb.browser.bookmark.ui.BookmarkLibrary
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import org.json.JSONArray
import org.json.JSONObject
import java.io.*


class ImportExportSettingsFragment : BaseSettingsFragment() {
    private val transfer: BookmarkTransferViewModel by viewModels()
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
            onClick = { requestSettingsImport() }
        )

        clickablePreference(
            preference = requireContext().resources.getString(R.string.key_export_settings),
            onClick = { requestSettingsExport() }
        )

        clickablePreference(
            preference = requireContext().resources.getString(R.string.key_clear_settings),
            onClick = { clearSettings() }
        )
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        transfer.busy.observe(viewLifecycleOwner) { busy ->
            findPreference<Preference>("bookmarks_busy")?.isVisible = busy
            preferenceScreen.isEnabled = !busy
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

        builder.setPositiveButton(resources.getString(R.string.jian_browser_ok)) { dialogInterface, which ->
            val manager = BookmarkManager.getInstance(requireActivity())
            val deleted = !manager.file.exists() || manager.file.delete()
            val cleared = deleted && manager.initialize()
            if (cleared) {
                BookmarkLibrary.clearSince(requireContext(), 0L)
                BookmarkLibrary.prefs(requireContext()).edit().clear().apply()
                Toast.makeText(activity, R.string.successful, Toast.LENGTH_LONG).show()
            } else {
                Toast.makeText(activity, R.string.jian_bookmark_delete_failed, Toast.LENGTH_LONG).show()
            }
        }
        builder.setNegativeButton(resources.getString(R.string.cancel)) { dialogInterface, which ->

        }
        val alertDialog: AlertDialog = builder.create()
        alertDialog.setCancelable(true)
        alertDialog.show()
    }

    private fun requestSettingsImport() {
        val intent = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE)
            type = "text/*"
            putExtra("android.content.extra.SHOW_ADVANCED", true)
        }
        startActivityForResult(intent, IMPORT_SETTINGS)
    }

    private fun requestSettingsExport() {
        val intent = Intent(Intent.ACTION_CREATE_DOCUMENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE)
            type = "text/*"
            putExtra(Intent.EXTRA_TITLE, "SettingsExport.txt")
            putExtra("android.content.extra.SHOW_ADVANCED", true)
        }
        startActivityForResult(intent, EXPORT_SETTINGS)
    }

    private fun clearSettings() {
        val builder = MaterialAlertDialogBuilder(activity as Activity)
        builder.setTitle(getString(R.string.clear_settings))
        builder.setMessage(R.string.jian_settings_scope)

        builder.setPositiveButton(resources.getString(R.string.jian_browser_ok)) { dialogInterface, which ->
            Toast.makeText(
                activity,
                R.string.successful, Toast.LENGTH_LONG
            ).show()

            requireContext().getSharedPreferences(SCW_PREFERENCES, 0).edit().clear().apply()
            Toast.makeText(
                context,
                requireContext().resources.getText(R.string.app_restart),
                Toast.LENGTH_LONG
            ).show()
        }
        builder.setNegativeButton(resources.getString(R.string.cancel)) { dialogInterface, which ->

        }
        val alertDialog: AlertDialog = builder.create()
        alertDialog.setCancelable(true)
        alertDialog.show()
    }

    private fun encodeSettings(settings: Map<String, *>): JSONObject {
        val values = JSONObject()
        for ((key, value) in settings) {
            val item = JSONObject()
            when (value) {
                is Boolean -> item.put("type", "boolean").put("value", value)
                is Int -> item.put("type", "int").put("value", value)
                is Long -> item.put("type", "long").put("value", value)
                is Float -> item.put("type", "float").put("value", value.toDouble())
                is String -> item.put("type", "string").put("value", value)
                is Set<*> -> {
                    val set = org.json.JSONArray()
                    value.forEach { member ->
                        if (member !is String) throw IOException("Unsupported preference set")
                        set.put(member)
                    }
                    item.put("type", "string_set").put("value", set)
                }
                else -> throw IOException("Unsupported preference type")
            }
            values.put(key, item)
        }
        return JSONObject().put("format", 2).put("values", values)
    }

    private fun exportSettings(uri: Uri): Boolean {
        val document = encodeSettings(requireActivity().getSharedPreferences(SCW_PREFERENCES, 0).all)
        val output = requireActivity().contentResolver.openOutputStream(uri, "wt") ?: return false
        output.use {
            it.write(document.toString().toByteArray(Charsets.UTF_8))
            it.flush()
        }
        return true
    }

    private fun importSettings(uri: Uri): Boolean {
        val input = requireActivity().contentResolver.openInputStream(uri)
            ?: throw IOException("Unable to open settings backup")
        val content = input.use { stream ->
            InputStreamReader(stream, Charsets.UTF_8).use { reader -> reader.readText() }
        }

        val text = content.trim()
        val document = if (BackupSettings.isLegacy(text)) {
            encodeSettings(BackupSettings.readLegacy(text))
        } else JSONObject(text)
        if (document.optInt("format", -1) != 2) {
            throw IOException("Unsupported settings backup format")
        }
        val values = document.optJSONObject("values")
            ?: throw IOException("Settings backup has no values")
        val preferences = requireActivity().getSharedPreferences(SCW_PREFERENCES, 0)
        val editor = preferences.edit()
        val keys = values.keys()
        while (keys.hasNext()) {
            val key = keys.next()
            val item = values.optJSONObject(key)
                ?: throw IOException("Invalid settings entry: $key")
            if (!item.has("value")) {
                throw IOException("Settings entry has no value: $key")
            }
            val raw = item.get("value")
            val type = item.optString("type")
            val expected = BackupSettings.typeFor(key)
            if (expected != null && type != expected) throw IOException("Setting type mismatch")
            when (type) {
                "boolean" -> {
                    if (raw !is Boolean) throw IOException("Invalid boolean setting: $key")
                    editor.putBoolean(key, raw)
                }
                "int" -> editor.putInt(key, parseInt(raw, key))
                "long" -> editor.putLong(key, parseLong(raw, key))
                "float" -> editor.putFloat(key, parseFloat(raw, key))
                "string" -> {
                    if (raw !is String) throw IOException("Invalid string setting: $key")
                    editor.putString(key, raw)
                }
                "string_set" -> {
                    if (raw !is JSONArray) throw IOException("Invalid string set: $key")
                    val set = LinkedHashSet<String>(raw.length())
                    for (index in 0 until raw.length()) {
                        val member = raw.get(index)
                        if (member !is String) throw IOException("Invalid string set member: $key")
                        set.add(member)
                    }
                    editor.putStringSet(key, set)
                }
                else -> throw IOException("Unsupported setting type: $key")
            }
        }
        if (!editor.commit()) {
            throw IOException("Unable to save imported settings")
        }
        return true
    }

    private fun parseInt(raw: Any, key: String): Int {
        return numericText(raw).toIntOrNull()
            ?: throw IOException("Invalid integer setting: $key")
    }

    private fun parseLong(raw: Any, key: String): Long {
        return numericText(raw).toLongOrNull()
            ?: throw IOException("Invalid long setting: $key")
    }

    private fun parseFloat(raw: Any, key: String): Float {
        val value = numericText(raw).toFloatOrNull()
            ?: throw IOException("Invalid float setting: $key")
        if (!value.isFinite()) throw IOException("Invalid float setting: $key")
        return value
    }

    private fun numericText(raw: Any): String {
        return when (raw) {
            is Number -> raw.toString()
            is String -> raw
            else -> throw IOException("Invalid numeric setting")
        }
    }

    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        val uri: Uri? = data?.data
        if (requestCode == EXPORT_SETTINGS && resultCode == Activity.RESULT_OK) {
            if (uri != null) {
                try {
                    val success = exportSettings(uri)
                    Toast.makeText(
                        requireContext(),
                        if (success) R.string.jian_settings_exported else R.string.jian_settings_export_failed,
                        Toast.LENGTH_LONG
                    ).show()
                } catch (error: Exception) {
                    Log.e(TAG, "Failed to export settings", error)
                    Toast.makeText(requireContext(), R.string.jian_settings_export_failed, Toast.LENGTH_LONG).show()
                }
            }
        } else if (requestCode == IMPORT_SETTINGS && resultCode == Activity.RESULT_OK) {
            if (uri != null) {
                try {
                    if (importSettings(uri)) {
                        Toast.makeText(
                            requireContext(),
                            R.string.app_restart,
                            Toast.LENGTH_LONG
                        ).show()
                    }
                } catch (error: Exception) {
                    Log.e(TAG, "Failed to import settings", error)
                    Toast.makeText(requireContext(), R.string.jian_settings_import_failed, Toast.LENGTH_LONG).show()
                }
            }
        }
        super.onActivityResult(requestCode, resultCode, data)
    }

    companion object {
        const val EXPORT_SETTINGS = 2
        const val IMPORT_SETTINGS = 3

        const val SCW_PREFERENCES = "scw_preferences"
        private const val TAG = "ImportExportSettings"
    }
}
