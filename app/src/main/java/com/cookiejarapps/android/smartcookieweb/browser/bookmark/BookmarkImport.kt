package com.cookiejarapps.android.smartcookieweb.browser.bookmark

import com.cookiejarapps.android.smartcookieweb.browser.bookmark.items.BookmarkFolderItem
import com.cookiejarapps.android.smartcookieweb.browser.bookmark.items.BookmarkSiteItem
import com.cookiejarapps.android.smartcookieweb.utils.BookmarkUtils
import com.squareup.moshi.JsonReader
import okio.Buffer
import okio.ForwardingSource
import okio.buffer
import okio.source
import java.io.IOException
import java.io.InputStream

internal object BookmarkImport {
    class FileTooLarge : IOException()

    // Folder lookup and bookmark metadata share the same ID space across the whole tree.
    private fun validateFolder(folder: BookmarkFolderItem, ids: MutableSet<Long>) {
        for (item in folder.itemList) {
            require(ids.add(item.id))
            when (item) {
                is BookmarkFolderItem -> validateFolder(item, ids)
                is BookmarkSiteItem -> require(item.url.isNotBlank())
            }
        }
    }

    // A provider may label an HTML export as plain text or generic binary data. Detect the
    // two native backup formats only when the user explicitly chose the restore action.
    fun read(input: InputStream, root: BookmarkFolderItem, allowBackup: Boolean): BookmarkHtml.Counts? {
        val limited = object : ForwardingSource(input.source()) {
            var bytes = 0L
            override fun read(sink: Buffer, byteCount: Long): Long {
                val count = super.read(sink, byteCount)
                if (count > 0) bytes += count
                if (bytes > 32L * 1024 * 1024) throw FileTooLarge()
                return count
            }
        }
        limited.buffer().use { source ->
            if (allowBackup) {
                if (source.rangeEquals(0, okio.ByteString.of(0xef.toByte(), 0xbb.toByte(), 0xbf.toByte()))) source.skip(3)
                while (source.request(1) && source.buffer[0].toInt().toChar().isWhitespace()) source.skip(1)
                require(source.request(1))
                val replacement = BookmarkFolderItem(null, null, -1)
                when (source.buffer[0].toInt().toChar()) {
                    '[' -> {
                        val reader = JsonReader.of(source)
                        require(replacement.readForRoot(reader) && reader.peek() == JsonReader.Token.END_DOCUMENT)
                        validateFolder(replacement, HashSet())
                    }
                    '{' -> {
                        val folders = mutableMapOf<String, BookmarkFolderItem>()
                        while (!source.exhausted()) {
                            val line = source.readUtf8Line() ?: break
                            if (line.isBlank()) continue
                            val item = JsonReader.of(Buffer().writeUtf8(line)).use { reader ->
                                val fields = reader.readJsonValue() as Map<*, *>
                                require(reader.peek() == JsonReader.Token.END_DOCUMENT)
                                fields
                            }
                            val name = item["folder"] as String
                            val url = item["url"] as String
                            require(url.isNotBlank())
                            val folder = if (name.isEmpty()) replacement else folders.getOrPut(name) {
                                BookmarkFolderItem(name, replacement, BookmarkUtils.getNewId()).also(replacement::add)
                            }
                            folder.add(BookmarkSiteItem(item["title"] as String, url, BookmarkUtils.getNewId()))
                        }
                    }
                    else -> return BookmarkHtml.merge(source.inputStream(), root)
                }
                // An empty backup must never serve as a second "clear bookmarks" command.
                require(replacement.itemList.isNotEmpty())
                root.clear()
                for (child in replacement.itemList) {
                    if (child is BookmarkFolderItem) child.parent = root
                    root.add(child)
                }
                return null
            }
            return BookmarkHtml.merge(source.inputStream(), root)
        }
    }
}
