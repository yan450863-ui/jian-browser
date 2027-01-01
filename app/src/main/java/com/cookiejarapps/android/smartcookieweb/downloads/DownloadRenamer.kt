// SPDX-License-Identifier: Apache-2.0
package com.cookiejarapps.android.smartcookieweb.downloads

import android.app.NotificationManager
import android.content.ContentValues
import android.content.Context
import android.media.MediaScannerConnection
import android.provider.DocumentsContract
import android.provider.MediaStore
import android.provider.OpenableColumns
import android.net.Uri
import java.io.File
import java.io.IOException
import java.nio.file.Files
import java.security.MessageDigest
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import mozilla.components.browser.state.action.DownloadAction
import mozilla.components.browser.state.state.content.DownloadState
import mozilla.components.browser.state.store.BrowserStore
import mozilla.components.support.utils.DownloadFileUtils
import mozilla.components.feature.downloads.DownloadStorage

internal enum class DownloadRenameResult { Done, Invalid, Missing, Exists, Failed }

internal fun renameCompletedDownload(download: DownloadState, requested: String, exists: (String) -> Boolean,
    rename: (String, String) -> String?, commit: (String) -> Unit): DownloadRenameResult {
    val oldName = download.fileName?.let(DownloadNames::valid) ?: return DownloadRenameResult.Missing
    if (download.status != DownloadState.Status.COMPLETED) return DownloadRenameResult.Failed
    val name = DownloadNames.edited(requested, oldName) ?: return DownloadRenameResult.Invalid
    if (!exists(oldName)) return DownloadRenameResult.Missing
    if (name == oldName) return DownloadRenameResult.Done
    if (exists(name)) return DownloadRenameResult.Exists
    val actualName = rename(oldName, name) ?: return DownloadRenameResult.Failed
    commit(actualName)
    return DownloadRenameResult.Done
}

internal object DownloadRenamer {
    private val lock = Mutex()

    // Never delete by path or by name alone. Require a single app-owned MediaStore item.
    suspend fun deleteOwned(context: Context, store: BrowserStore, files: DownloadFileUtils,
        task: DownloadState): Boolean = withContext(Dispatchers.IO) {
        lock.withLock {
            if (android.os.Build.VERSION.SDK_INT < 29 || task.status != DownloadState.Status.COMPLETED) return@withLock false
            runCatching {
                val name = requireNotNull(task.fileName)
                require(DownloadNames.valid(name) == name)
                val size = requireNotNull(task.contentLength?.takeIf { it > 0 } ?: task.currentBytesCopied.takeIf { it > 0 })
                val uri = requireNotNull(files.localUri(context, name, task.directoryPath))
                require(uri.scheme == "content" && uri.authority == MediaStore.AUTHORITY)
                val id = android.content.ContentUris.parseId(uri)
                require(id > 0 && uri.pathSegments.size == 3 && uri.pathSegments[1] in setOf("downloads", "file"))
                val resolver = context.contentResolver
                val columns = arrayOf(MediaStore.MediaColumns.OWNER_PACKAGE_NAME, MediaStore.MediaColumns.DISPLAY_NAME,
                    MediaStore.MediaColumns.SIZE, MediaStore.MediaColumns.RELATIVE_PATH, MediaStore.MediaColumns.IS_PENDING,
                    MediaStore.MediaColumns.DATE_ADDED, MediaStore.MediaColumns.MIME_TYPE)
                val args = arrayOf(context.packageName, name, size.toString(), File(task.directoryPath).name + "/", "0")
                require(resolver.query(uri, columns, null, null, null)?.use { cursor ->
                    cursor.count == 1 && cursor.moveToFirst() && args.indices.all { cursor.getString(it) == args[it] } &&
                        cursor.getLong(5) >= task.createdTime / 1000 &&
                        cursor.getString(6) != DocumentsContract.Document.MIME_TYPE_DIR
                } == true)
                val all = store.state.downloads
                require(all[task.id] == task && all.values.none { it.id != task.id && it.fileName == name &&
                    it.directoryPath == task.directoryPath && it.status == DownloadState.Status.COMPLETED })
                resolver.delete(uri, columns.take(args.size).joinToString(" AND ") { "$it = ?" }, args) == 1
            }.getOrDefault(false)
        }
    }

    suspend fun move(context: Context, store: BrowserStore, files: DownloadFileUtils,
        task: DownloadState, folder: String): Boolean = withContext(NonCancellable + Dispatchers.IO) {
        lock.withLock {
            runCatching {
                require(task.status == DownloadState.Status.COMPLETED && store.state.downloads[task.id] == task)
                val name = requireNotNull(task.fileName)
                val destination = publicPath(folder)
                require(files.localUri(context, name, destination) == null)
                val uri = requireNotNull(files.localUri(context, name, task.directoryPath))
                val resolver = context.contentResolver
                require(uri.authority == MediaStore.AUTHORITY)
                val row = android.content.ContentUris.withAppendedId(
                    MediaStore.Files.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY), android.content.ContentUris.parseId(uri))
                val where = "owner_package_name = ? AND _display_name = ? AND relative_path = ? AND is_pending = 0"
                val args = arrayOf(context.packageName, name, File(task.directoryPath).name + "/")
                val values = ContentValues().apply { put(MediaStore.MediaColumns.RELATIVE_PATH, "$folder/") }
                require(resolver.update(row, values, where, args) == 1)
                val actual = requireNotNull(displayName(context, row))
                val updated = task.copy(directoryPath = destination, fileName = actual)
                if (!task.private) DownloadStorage(context).update(updated)
                store.dispatch(DownloadAction.UpdateDownloadAction(updated))
                true
            }.getOrDefault(false)
        }
    }

    suspend fun rename(context: Context, store: BrowserStore, files: DownloadFileUtils,
        shown: DownloadState, requested: String): DownloadRenameResult = withContext(NonCancellable + Dispatchers.IO) {
        lock.withLock {
            val live = store.state.downloads[shown.id]
            if (live == null || live.status != DownloadState.Status.COMPLETED || live.fileName != shown.fileName ||
                live.directoryPath != shown.directoryPath || live.private != shown.private) return@withLock DownloadRenameResult.Failed
            try {
                val journal = DownloadRenameJournal.create(context)
                var renamed: String? = null
                val result = renameCompletedDownload(live, requested,
                    exists = { files.localUri(context, it, live.directoryPath) != null },
                    rename = { old, new ->
                        val uri = files.localUri(context, old, live.directoryPath)
                        if (uri == null || !live.private && !journal.begin(live, new, uri.toString(), fileDigest(context, uri))) null
                        else renameFile(context, files, live.directoryPath, old, new)
                    },
                    commit = { renamed = it })
                renamed?.let { name ->
                    val updated = live.copy(fileName = name)
                    // Persist before returning, keeping the intent until next process restoration.
                    // If killed anywhere in between, recovery validates the actual file before adopting its name.
                    // A failed database write must not leave the visible record pointing to the old file.
                    // The already durable intent remains available to recover it on the next startup.
                    if (!live.private) runCatching { DownloadStorage(context).update(updated) }
                    store.dispatch(DownloadAction.UpdateDownloadAction(updated))
                    live.notificationId?.let { id -> runCatching {
                        context.getSystemService(NotificationManager::class.java)?.cancel(id)
                    } }
                }
                result
            } catch (_: IOException) { DownloadRenameResult.Failed
            } catch (_: SecurityException) { DownloadRenameResult.Failed
            } catch (_: IllegalArgumentException) { DownloadRenameResult.Failed
            } catch (_: IllegalStateException) { DownloadRenameResult.Failed }
        }
    }

    suspend fun recover(context: Context, files: DownloadFileUtils, stored: DownloadState): DownloadState = lock.withLock {
        val journal = DownloadRenameJournal.create(context)
        val entry = journal.entry(stored) ?: return@withLock stored
        val sourceUri = runCatching { Uri.parse(entry.sourceUri) }.getOrNull()
        val actual = sourceUri?.let { displayName(context, it) }
        val name = recoveredDownloadName(stored, entry, actual) { candidate ->
            runCatching {
                val uri = files.localUri(context, candidate, stored.directoryPath) ?: return@runCatching false
                fileDigest(context, uri) == entry.sha256
            }.getOrDefault(false)
        } ?: return@withLock stored
        val recovered = stored.copy(fileName = name)
        if (stored.fileName != name) DownloadStorage(context).update(recovered)
        journal.remove(stored.id)
        recovered
    }

    private fun fileDigest(context: Context, uri: Uri): String {
        val digest = MessageDigest.getInstance("SHA-256")
        val stream = if (uri.scheme == "file") File(requireNotNull(uri.path)).inputStream()
            else context.contentResolver.openInputStream(uri) ?: throw IOException("Missing file")
        stream.use { input ->
            val buffer = ByteArray(128 * 1024)
            while (true) {
                val count = input.read(buffer)
                if (count < 0) break
                digest.update(buffer, 0, count)
            }
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }

    private fun displayName(context: Context, uri: Uri): String? = runCatching {
        if (uri.scheme == "file") return@runCatching File(requireNotNull(uri.path)).takeIf { it.isFile }?.name
        context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use {
            if (it.moveToFirst()) it.getString(0) else null
        }
    }.getOrNull()

    private fun renameFile(context: Context, files: DownloadFileUtils, directory: String, old: String, name: String): String? {
        val uri = files.localUri(context, old, directory) ?: return null
        if (uri.scheme == "file") {
            val parent = File(directory).canonicalFile
            val from = File(parent, old).canonicalFile
            val to = File(parent, name).canonicalFile
            if (from.parentFile != parent || to.parentFile != parent || !from.isFile) return null
            Files.move(from.toPath(), to.toPath())
            runCatching { MediaScannerConnection.scanFile(context, arrayOf(from.path, to.path), null, null) }
            return name
        }
        val resolver = context.contentResolver
        val renamed = when {
            DocumentsContract.isDocumentUri(context, uri) -> DocumentsContract.renameDocument(resolver, uri, name) ?: return null
            uri.authority == MediaStore.AUTHORITY -> {
                if (resolver.update(uri, ContentValues().apply { put(MediaStore.MediaColumns.DISPLAY_NAME, name) }, null, null) != 1) return null
                uri
            }
            else -> return null
        }
        return runCatching {
            resolver.query(renamed, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use {
                if (it.moveToFirst()) it.getString(0) else null
            }
        }.getOrNull() ?: name
    }
}
