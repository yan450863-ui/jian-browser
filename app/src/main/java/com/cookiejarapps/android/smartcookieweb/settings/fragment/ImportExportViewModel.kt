package com.cookiejarapps.android.smartcookieweb.settings.fragment

import android.app.Application
import android.content.Context
import android.net.Uri
import android.widget.Toast
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.MutableLiveData
import androidx.lifecycle.viewModelScope
import com.cookiejarapps.android.smartcookieweb.R
import com.cookiejarapps.android.smartcookieweb.browser.bookmark.BookmarkHtml
import com.cookiejarapps.android.smartcookieweb.browser.bookmark.BookmarkImport
import com.cookiejarapps.android.smartcookieweb.browser.bookmark.repository.BookmarkManager
import com.cookiejarapps.android.smartcookieweb.browser.bookmark.ui.BookmarkLibrary
import com.cookiejarapps.android.smartcookieweb.preferences.UserPreferences
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okio.buffer
import okio.source

internal class ImportExportViewModel(private val app: Application) : AndroidViewModel(app) {
    val busy = MutableLiveData<Int?>(null)
    private val manager by lazy { BookmarkManager.getInstance(app) }
    private val settings by lazy { app.getSharedPreferences(UserPreferences.SCW_PREFERENCES, Context.MODE_PRIVATE) }

    fun importSettings(uri: Uri) = runTransfer(R.string.jian_settings_import_failed, R.string.jian_settings_busy) {
        withContext(Dispatchers.IO) {
            val bytes = checkNotNull(app.contentResolver.openInputStream(uri)).source().buffer().use { input ->
                if (input.request(MAX_SETTINGS_BYTES + 1L)) return@withContext app.getString(R.string.jian_settings_large)
                input.readByteArray()
            }
            val values = BackupSettings.decode(bytes.decodeToString(throwOnInvalidSequence = true))
            val editor = settings.edit()
            for ((key, value) in values) {
                when (value) {
                    is Boolean -> editor.putBoolean(key, value)
                    is Int -> editor.putInt(key, value)
                    is Long -> editor.putLong(key, value)
                    is Float -> editor.putFloat(key, value)
                    is String -> editor.putString(key, value)
                    is Set<*> -> editor.putStringSet(key, value.mapTo(linkedSetOf()) { it as String })
                    else -> error("Unsupported preference")
                }
            }
            ensureActive()
            app.getString(if (editor.commit()) R.string.app_restart else R.string.jian_settings_write_failed)
        }
    }

    fun exportSettings(uri: Uri) = runTransfer(R.string.jian_settings_export_failed, R.string.jian_settings_busy) {
        withContext(Dispatchers.IO) {
            val bytes = BackupSettings.encode(settings.all).encodeToByteArray()
            if (bytes.size > MAX_SETTINGS_BYTES) return@withContext app.getString(R.string.jian_settings_large)
            ensureActive()
            checkNotNull(app.contentResolver.openOutputStream(uri, "wt")).use { it.write(bytes) }
            app.getString(R.string.jian_settings_exported)
        }
    }

    fun clearSettings() = runTransfer(R.string.jian_settings_write_failed, R.string.jian_settings_busy) {
        withContext(Dispatchers.IO) {
            check(settings.edit().clear().commit())
            app.getString(R.string.app_restart)
        }
    }

    fun clearBookmarks() = runTransfer(R.string.jian_bookmark_delete_failed) {
        // Once confirmed, leaving Settings must not interrupt cleanup after the atomic rename.
        val complete = withContext(NonCancellable) {
            check(manager.clearAndSave())
            withContext(Dispatchers.IO) {
                val images = runCatching { BookmarkLibrary.clearSince(app, 0L) }.getOrDefault(false)
                val metadata = runCatching { BookmarkLibrary.prefs(app).edit().clear().commit() }.getOrDefault(false)
                images && metadata
            }
        }
        app.getString(if (complete) R.string.successful else R.string.jian_bookmarks_partial_cleanup)
    }

    fun importBookmarks(uri: Uri, allowBackup: Boolean) = runTransfer(R.string.jian_bookmarks_import_failed) {
        var counts: BookmarkHtml.Counts? = null
        manager.importBookmarks { snapshot ->
            checkNotNull(app.contentResolver.openInputStream(uri)).use { input ->
                counts = BookmarkImport.read(input, snapshot, allowBackup)
            }
            counts?.added != 0 // A null result means a validated native backup.
        }
        val result = counts ?: return@runTransfer app.getString(R.string.successful)
        if (result.added == 0 && result.duplicates == 0) app.getString(R.string.jian_html_empty)
        else app.getString(R.string.jian_html_imported, result.added, result.duplicates, result.skipped)
    }

    fun export(uri: Uri, html: Boolean) = runTransfer(R.string.jian_bookmarks_export_failed) {
        withContext(Dispatchers.IO) {
            val resolver = app.contentResolver
            if (html) {
                val snapshot = manager.readSaved()
                val counts = checkNotNull(resolver.openOutputStream(uri, "wt")).bufferedWriter(Charsets.UTF_8).use {
                    BookmarkHtml.write(snapshot, it)
                }
                app.getString(R.string.jian_html_exported, counts.added, counts.skipped)
            } else {
                manager.file.inputStream().use { input ->
                    checkNotNull(resolver.openOutputStream(uri, "wt")).use { input.copyTo(it) }
                }
                app.getString(R.string.successful)
            }
        }
    }

    private fun runTransfer(failure: Int, title: Int = R.string.jian_bookmarks_busy, operation: suspend () -> String) {
        if (busy.value != null) return
        busy.value = title
        viewModelScope.launch {
            val message = try {
                operation()
            } catch (e: CancellationException) {
                throw e
            } catch (_: BookmarkImport.FileTooLarge) {
                app.getString(R.string.jian_bookmarks_large)
            } catch (_: Exception) {
                app.getString(failure)
            } finally {
                busy.value = null
            }
            Toast.makeText(app, message, Toast.LENGTH_LONG).show()
        }
    }
}

private const val MAX_SETTINGS_BYTES = 8 * 1024 * 1024
