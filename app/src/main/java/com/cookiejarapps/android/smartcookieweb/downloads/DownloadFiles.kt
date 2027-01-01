// SPDX-License-Identifier: Apache-2.0
package com.cookiejarapps.android.smartcookieweb.downloads

import android.content.ContentUris
import android.content.Context
import android.net.Uri
import android.os.Environment
import android.provider.MediaStore
import mozilla.components.support.utils.DownloadFileUtils

internal val publicFolders = listOf(Environment.DIRECTORY_DOWNLOADS, Environment.DIRECTORY_DOCUMENTS,
    Environment.DIRECTORY_PICTURES, Environment.DIRECTORY_MOVIES, Environment.DIRECTORY_MUSIC)

internal fun publicPath(folder: String) = Environment.getExternalStoragePublicDirectory(folder).absolutePath

// DefaultDownloadFileUtils treats every other directory as a SAF tree.
internal fun DownloadFileUtils.localUri(context: Context, name: String?, directory: String): Uri? {
    if (name == null) return null
    val folder = publicFolders.drop(1).find { publicPath(it) == directory }
        ?: return findDownloadFileUri(name, directory)
    val files = MediaStore.Files.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
    return context.contentResolver.query(files, arrayOf(MediaStore.MediaColumns._ID),
        "relative_path = ? AND _display_name = ? AND owner_package_name = ? AND is_pending = 0",
        arrayOf("$folder/", name, context.packageName), null)?.use {
        if (it.moveToFirst()) ContentUris.withAppendedId(files, it.getLong(0)) else null
    }
}
