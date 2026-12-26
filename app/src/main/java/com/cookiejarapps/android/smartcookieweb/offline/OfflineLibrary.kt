// SPDX-License-Identifier: Apache-2.0
package com.cookiejarapps.android.smartcookieweb.offline

import android.content.ContentValues
import android.content.Context
import android.database.DatabaseUtils
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.Locale

private const val ARTICLE_REVISION_MATCH = "id = ? AND saved = ?"

internal class OfflineLibrary(context: Context) : SQLiteOpenHelper(context, "jian_offline.db", null, 4) {
    data class Entry(val id: Long, val url: String, val title: String, val position: Int, val revision: Long,
                     val packPath: String? = null)
    data class Article(val entry: Entry, val html: String)
    data class Pack(val id: Long, val title: String, val rootUrl: String, val origin: String,
                    val updated: Long, val count: Int)
    private val readingIo = Dispatchers.IO.limitedParallelism(1)
    sealed interface Saved {
        data class ArticleId(val id: Long) : Saved
        data object Empty : Saved
        data object SpaceLimit : Saved
        data object PackUnavailable : Saved
    }

    override fun onConfigure(db: SQLiteDatabase) {
        db.setForeignKeyConstraintsEnabled(true)
    }

    private fun createPackTables(db: SQLiteDatabase) {
        db.execSQL("CREATE TABLE offline_pack (id INTEGER PRIMARY KEY AUTOINCREMENT, title TEXT NOT NULL, " +
            "root_url TEXT NOT NULL, origin TEXT NOT NULL, created INTEGER NOT NULL, updated INTEGER NOT NULL)")
        db.execSQL("CREATE TABLE offline_pack_page (pack_id INTEGER NOT NULL REFERENCES offline_pack(id) ON DELETE CASCADE, " +
            "article_id INTEGER NOT NULL REFERENCES article(id) ON DELETE CASCADE, page_key TEXT NOT NULL, added INTEGER NOT NULL, " +
            "PRIMARY KEY(pack_id, page_key), UNIQUE(pack_id, article_id))")
        db.execSQL("CREATE INDEX offline_pack_page_article ON offline_pack_page(article_id)")
    }

    private fun createVisitTable(db: SQLiteDatabase) {
        db.execSQL("CREATE TABLE offline_visit (id INTEGER PRIMARY KEY AUTOINCREMENT, " +
            "pack_id INTEGER REFERENCES offline_pack(id) ON DELETE CASCADE, article_id INTEGER NOT NULL " +
            "REFERENCES article(id) ON DELETE CASCADE, visited INTEGER NOT NULL)")
        db.execSQL("CREATE UNIQUE INDEX offline_visit_pack_page ON offline_visit(COALESCE(pack_id,0),article_id)")
        db.execSQL("CREATE INDEX offline_visit_recent ON offline_visit(pack_id,visited DESC)")
    }

    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL("CREATE TABLE article (id INTEGER PRIMARY KEY AUTOINCREMENT, url TEXT NOT NULL UNIQUE, " +
            "title TEXT NOT NULL, html TEXT NOT NULL, saved INTEGER NOT NULL, bytes INTEGER NOT NULL, " +
            "reading_position INTEGER NOT NULL DEFAULT 0)")
        createPackTables(db)
        createVisitTable(db)
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
        if (oldVersion < 2) db.execSQL("ALTER TABLE article ADD COLUMN reading_position INTEGER NOT NULL DEFAULT 0")
        if (oldVersion < 3) createPackTables(db)
        if (oldVersion < 4) createVisitTable(db)
    }

    suspend fun save(url: String, title: String, html: String, packId: Long? = null, refresh: Entry? = null): Saved = withContext(Dispatchers.IO) {
        val content = OfflineArticleHtml.sanitizeWithLinks(html, url) ?: return@withContext Saved.Empty
        val pageKey = if (packId != null) OfflinePackUrls.pageKey(url) else null
        val length = content.toByteArray(Charsets.UTF_8).size
        val db = writableDatabase
        db.beginTransaction()
        try {
            if (refresh != null) {
                if (!OfflinePackUrls.safeForCollection(url) ||
                    OfflinePackUrls.pageKey(refresh.url) != OfflinePackUrls.pageKey(url)) return@withContext Saved.PackUnavailable
                val current = db.rawQuery("SELECT saved FROM article WHERE id=? AND url=?",
                    arrayOf(refresh.id.toString(), refresh.url)).use { if (it.moveToFirst()) it.getLong(0) else null }
                if (current != refresh.revision) return@withContext Saved.PackUnavailable
            }
            if (packId != null) {
                if (pageKey == null || !OfflinePackUrls.safeForCollection(url)) return@withContext Saved.PackUnavailable
                val origin = db.rawQuery("SELECT origin FROM offline_pack WHERE id = ?", arrayOf(packId.toString()))
                    .use { row -> if (row.moveToFirst()) row.getString(0) else null }
                if (origin == null || origin != OfflinePackUrls.origin(url)) return@withContext Saved.PackUnavailable
                val existing = db.rawQuery("SELECT article_id FROM offline_pack_page WHERE pack_id = ? AND page_key = ?",
                    arrayOf(packId.toString(), pageKey)).use { row -> if (row.moveToFirst()) row.getLong(0) else null }
                // A revisit does not overwrite the offline version or its reading progress.
                if (refresh == null && existing != null) return@withContext Saved.ArticleId(existing)
                if (refresh != null && existing != refresh.id) return@withContext Saved.PackUnavailable
                // One article can belong to several packs. Adding a membership is not a refresh.
                if (refresh == null) {
                    val shared = db.rawQuery("SELECT id FROM article WHERE url=?", arrayOf(url))
                        .use { if (it.moveToFirst()) it.getLong(0) else null }
                    if (shared != null) {
                        linkPage(db, packId, pageKey, shared)
                        db.setTransactionSuccessful()
                        return@withContext Saved.ArticleId(shared)
                    }
                }
            }
            val totals = db.rawQuery("SELECT COUNT(*), COALESCE(SUM(bytes), 0) FROM article WHERE url != ?", arrayOf(refresh?.url ?: url))
                .use { rows -> rows.moveToFirst(); rows.getInt(0) to rows.getLong(1) }
            if (totals.first >= 200 || totals.second + length > 64L * 1024L * 1024L) {
                return@withContext Saved.SpaceLimit
            }
            val args = arrayOf(refresh?.url ?: url)
            val revision = db.rawQuery("SELECT saved FROM article WHERE url = ?", args).use { rows ->
                maxOf(System.currentTimeMillis(), if (rows.moveToFirst()) rows.getLong(0) + 1 else 0)
            }
            val values = ContentValues().apply {
                put("url", refresh?.url ?: url)
                put("title", title.trim().take(300).ifBlank { url.take(300) })
                put("html", content)
                put("bytes", length)
                put("saved", revision)
                if (refresh == null) put("reading_position", 0)
            }
            val id = if (db.update("article", values, "url = ?", args) == 0) {
                db.insertOrThrow("article", null, values)
            } else {
                DatabaseUtils.longForQuery(db, "SELECT id FROM article WHERE url = ?", args)
            }
            if (packId != null && pageKey != null) {
                if (refresh == null) linkPage(db, packId, pageKey, id)
                else touchPack(db, packId, System.currentTimeMillis())
            }
            db.setTransactionSuccessful()
            Saved.ArticleId(id)
        } finally {
            db.endTransaction()
        }
    }

    private fun linkPage(db: SQLiteDatabase, packId: Long, pageKey: String, id: Long) {
        val added = System.currentTimeMillis()
        db.insertOrThrow("offline_pack_page", null, ContentValues().apply {
            put("pack_id", packId)
            put("article_id", id)
            put("page_key", pageKey)
            put("added", added)
        })
        touchPack(db, packId, added)
    }

    private fun touchPack(db: SQLiteDatabase, id: Long, time: Long) {
        db.update("offline_pack", ContentValues().apply { put("updated", time) }, "id=?", arrayOf(id.toString()))
    }

    suspend fun entries(query: String, packId: Long? = null, unpackedOnly: Boolean = false): List<Entry> = withContext(Dispatchers.IO) {
        val words = query.lowercase(Locale.ROOT).trim().split(Regex("\\s+")).filter(String::isNotEmpty)
        val sql = when {
            packId != null -> "SELECT a.id,a.url,a.title,a.reading_position,a.saved,p.page_key FROM article a " +
                "JOIN offline_pack_page p ON a.id=p.article_id WHERE p.pack_id=? ORDER BY p.added ASC,a.id ASC"
            unpackedOnly -> "SELECT id,url,title,reading_position,saved,NULL FROM article a WHERE NOT EXISTS " +
                "(SELECT 1 FROM offline_pack_page p WHERE p.article_id=a.id) ORDER BY saved DESC,id DESC"
            else -> "SELECT id,url,title,reading_position,saved,NULL FROM article ORDER BY saved DESC,id DESC"
        }
        readableDatabase.rawQuery(sql, packId?.let { arrayOf(it.toString()) }).use { rows ->
            buildList {
                while (rows.moveToNext()) {
                    val row = Entry(rows.getLong(0), rows.getString(1), rows.getString(2), rows.getInt(3), rows.getLong(4),
                        if (rows.isNull(5)) null else OfflinePackUrls.directoryGroup(rows.getString(5)))
                    if (words.isEmpty() || words.all((row.title + " " + row.url).lowercase(Locale.ROOT)::contains)) add(row)
                }
            }
        }
    }

    suspend fun createPack(title: String, rootUrl: String): Pack? = withContext(Dispatchers.IO) {
        val origin = OfflinePackUrls.origin(rootUrl) ?: return@withContext null
        val key = OfflinePackUrls.pageKey(rootUrl) ?: return@withContext null
        if (!OfflinePackUrls.safeForCollection(rootUrl)) return@withContext null
        val db = writableDatabase
        db.beginTransaction()
        try {
            if (DatabaseUtils.longForQuery(db, "SELECT COUNT(*) FROM offline_pack", null) >= 100) return@withContext null
            val now = System.currentTimeMillis()
            val name = title.trim().take(120).ifBlank { origin }
            val id = db.insertOrThrow("offline_pack", null, ContentValues().apply {
                put("title", name); put("root_url", key); put("origin", origin)
                put("created", now); put("updated", now)
            })
            db.setTransactionSuccessful()
            Pack(id, name, key, origin, now, 0)
        } finally { db.endTransaction() }
    }

    private fun android.database.Cursor.pack() =
        Pack(getLong(0), getString(1), getString(2), getString(3), getLong(4), getInt(5))

    private val packColumns = "SELECT p.id,p.title,p.root_url,p.origin,p.updated, " +
        "(SELECT COUNT(*) FROM offline_pack_page m WHERE m.pack_id=p.id) FROM offline_pack p"

    suspend fun packs(query: String = ""): List<Pack> = withContext(Dispatchers.IO) {
        val words = query.lowercase(Locale.ROOT).trim().split(Regex("\\s+")).filter(String::isNotEmpty)
        readableDatabase.rawQuery(packColumns + " ORDER BY p.updated DESC,p.id DESC", null).use { rows ->
            buildList {
                while (rows.moveToNext()) {
                    val item = rows.pack()
                    if (words.isEmpty() || words.all((item.title + " " + item.rootUrl).lowercase(Locale.ROOT)::contains)) add(item)
                }
            }
        }
    }

    suspend fun pack(id: Long): Pack? = withContext(readingIo) {
        readableDatabase.rawQuery(packColumns + " WHERE p.id=?", arrayOf(id.toString())).use {
            if (it.moveToFirst()) it.pack() else null
        }
    }

    suspend fun renamePack(id: Long, title: String): Boolean = withContext(Dispatchers.IO) {
        val name = title.trim().take(120)
        if (name.isEmpty()) return@withContext false
        writableDatabase.update("offline_pack", ContentValues().apply {
            put("title", name); put("updated", System.currentTimeMillis())
        }, "id=?", arrayOf(id.toString())) == 1
    }

    /** Removes only the grouping. Saved webpages remain in the library. */
    suspend fun deletePack(id: Long): Boolean = withContext(Dispatchers.IO) {
        writableDatabase.delete("offline_pack", "id=?", arrayOf(id.toString())) == 1
    }

    suspend fun removeFromPack(packId: Long, entry: Entry): Boolean = withContext(Dispatchers.IO) {
        val db = writableDatabase
        db.beginTransaction()
        try {
            val removed = db.delete("offline_pack_page",
                "pack_id=? AND article_id=? AND EXISTS (SELECT 1 FROM article WHERE id=? AND saved=?)",
                arrayOf(packId.toString(), entry.id.toString(), entry.id.toString(), entry.revision.toString())) == 1
            if (removed) db.delete("offline_visit", "pack_id=? AND article_id=?",
                arrayOf(packId.toString(), entry.id.toString()))
            if (removed) db.update("offline_pack", ContentValues().apply { put("updated", System.currentTimeMillis()) },
                "id=?", arrayOf(packId.toString()))
            db.setTransactionSuccessful()
            removed
        } finally { db.endTransaction() }
    }

    /** Canonical-key lookup is strictly contained in a collection when one is open. */
    suspend fun findByPageKey(url: String, packId: Long? = null): Long? = withContext(readingIo) {
        val key = OfflinePackUrls.pageKey(url) ?: return@withContext null
        if (packId != null) {
            return@withContext readableDatabase.rawQuery(
                "SELECT article_id FROM offline_pack_page WHERE pack_id=? AND page_key=?",
                arrayOf(packId.toString(), key)).use { if (it.moveToFirst()) it.getLong(0) else null }
        }
        // Older standalone pages retain their original, possibly fragment-containing URL.
        readableDatabase.rawQuery("SELECT id,url FROM article ORDER BY saved DESC,id DESC", null).use { rows ->
            while (rows.moveToNext()) if (OfflinePackUrls.pageKey(rows.getString(1)) == key) return@withContext rows.getLong(0)
            null
        }
    }

    data class Visit(val id: Long, val title: String, val visited: Long)

    suspend fun recordVisit(packId: Long?, articleId: Long) = withContext(readingIo) {
        val db = writableDatabase
        db.beginTransaction()
        try {
            if (packId != null && DatabaseUtils.longForQuery(db,
                    "SELECT COUNT(*) FROM offline_pack_page WHERE pack_id=? AND article_id=?",
                    arrayOf(packId.toString(), articleId.toString())) == 0L) return@withContext
            val where = if (packId == null) "pack_id IS NULL" else "pack_id=?"
            val args = if (packId == null) emptyArray() else arrayOf(packId.toString())
            val values = ContentValues().apply {
                if (packId == null) putNull("pack_id") else put("pack_id", packId)
                put("article_id", articleId); put("visited", System.currentTimeMillis())
            }
            db.insertWithOnConflict("offline_visit", null, values, SQLiteDatabase.CONFLICT_REPLACE)
            db.execSQL("DELETE FROM offline_visit WHERE $where AND id NOT IN " +
                "(SELECT id FROM offline_visit WHERE $where ORDER BY visited DESC,id DESC LIMIT 100)", args + args)
            db.setTransactionSuccessful()
        } finally { db.endTransaction() }
    }

    suspend fun visits(packId: Long?): List<Visit> = withContext(readingIo) {
        val where = if (packId == null) "v.pack_id IS NULL" else "v.pack_id=? AND EXISTS " +
            "(SELECT 1 FROM offline_pack_page p WHERE p.pack_id=v.pack_id AND p.article_id=v.article_id)"
        readableDatabase.rawQuery("SELECT a.id,a.title,v.visited FROM offline_visit v JOIN article a ON a.id=v.article_id " +
            "WHERE $where ORDER BY v.visited DESC,v.id DESC LIMIT 100", packId?.let { arrayOf(it.toString()) }).use { rows ->
            buildList { while (rows.moveToNext()) add(Visit(rows.getLong(0), rows.getString(1), rows.getLong(2))) }
        }
    }

    // Metadata lookups must not materialize the HTML or the embedded images.
    private fun articleRow(id: Long, packId: Long?, includeBody: Boolean): android.database.Cursor {
        val body = if (includeBody) ",html" else ""
        val membership = if (packId == null) "" else
            " AND EXISTS (SELECT 1 FROM offline_pack_page WHERE pack_id=? AND article_id=article.id)"
        val args = if (packId == null) arrayOf(id.toString()) else arrayOf(id.toString(), packId.toString())
        return readableDatabase.rawQuery(
            "SELECT id,url,title,reading_position,saved$body FROM article WHERE id=?$membership", args)
    }

    private fun android.database.Cursor.metadata() = Entry(getLong(0), getString(1), getString(2), getInt(3), getLong(4))

    suspend fun entry(id: Long, packId: Long? = null): Entry? = withContext(readingIo) {
        articleRow(id, packId, includeBody = false).use { if (it.moveToFirst()) it.metadata() else null }
    }

    suspend fun load(id: Long, packId: Long? = null): Article? = withContext(readingIo) {
        articleRow(id, packId, includeBody = true).use {
            if (it.moveToFirst()) Article(it.metadata(), it.getString(5)) else null
        }
    }

    suspend fun findIdByUrl(url: String): Long? = withContext(readingIo) {
        readableDatabase.rawQuery("SELECT id FROM article WHERE url = ?", arrayOf(url)).use { rows ->
            if (rows.moveToFirst()) rows.getLong(0) else null
        }
    }

    suspend fun savePosition(id: Long, revision: Long, position: Int, packId: Long? = null) = withContext(readingIo) {
        val update = ContentValues().apply { put("reading_position", position) }
        val match = if (packId == null) ARTICLE_REVISION_MATCH else
            "$ARTICLE_REVISION_MATCH AND EXISTS (SELECT 1 FROM offline_pack_page WHERE pack_id = ? AND article_id = article.id)"
        val args = arrayOf(id.toString(), revision.toString())
        writableDatabase.update("article", update, match, if (packId == null) args else args + packId.toString())
    }

    suspend fun delete(entry: Entry): Boolean = withContext(Dispatchers.IO) {
        writableDatabase.delete("article", ARTICLE_REVISION_MATCH, arrayOf(entry.id.toString(), entry.revision.toString())) == 1
    }
}
