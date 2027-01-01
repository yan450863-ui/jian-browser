package com.cookiejarapps.android.smartcookieweb.browser.bookmark.ui

import android.content.Context
import android.graphics.Bitmap
import com.cookiejarapps.android.smartcookieweb.utils.withScaledPreview
import android.graphics.BitmapFactory
import android.net.Uri
import android.util.LruCache
import com.cookiejarapps.android.smartcookieweb.browser.bookmark.items.BookmarkSiteItem
import java.io.File
import java.io.RandomAccessFile
import java.util.UUID

/** Locally generated previews are JPEGs; reject incomplete writes before asking the decoder. */
internal fun completePreviewJpeg(file: File): Boolean = runCatching {
    if (!file.isFile || file.length() < 4L) return false
    RandomAccessFile(file, "r").use { jpeg ->
        if (jpeg.readUnsignedByte() != 0xff || jpeg.readUnsignedByte() != 0xd8) return false
        jpeg.seek(jpeg.length() - 2)
        jpeg.readUnsignedByte() == 0xff && jpeg.readUnsignedByte() == 0xd9
    }
}.getOrDefault(false)

internal object BookmarkLibrary {
    private const val MONTH = 30L * 86400000L
    fun prefs(c: Context) = c.getSharedPreferences("bookmark_display", Context.MODE_PRIVATE)
    private fun key(url: String) = UUID.nameUUIDFromBytes(url.toByteArray()).toString()
    private fun times(raw: String?) = raw.orEmpty().split(',').mapNotNull(String::toLongOrNull)
    fun opened(c: Context, url: String) {
        val p = prefs(c)
        val id = "hit_" + key(url)
        val now = System.currentTimeMillis()
        val hits = times(p.getString(id, null)).filter { it >= now - MONTH } + now
        p.edit().putString(id, hits.joinToString(",")).apply()
    }
    fun counts(c: Context): Map<String, Int> {
        val since = System.currentTimeMillis() - MONTH
        return prefs(c).all.filterKeys { it.startsWith("hit_") }.mapValues { times(it.value as? String).count { t -> t >= since } }
    }
    fun count(counts: Map<String,Int>, url: String) = counts["hit_" + key(url)] ?: 0
    fun pinned(c: Context, url: String) = prefs(c).getBoolean("pin_" + key(url), false)
    fun toggle(c: Context, url: String) = prefs(c).edit().putBoolean("pin_" + key(url), !pinned(c,url)).apply()
    private val rules = linkedMapOf(
        "影视视频" to "视频|影视|电影|追剧|动漫|番剧|直播|哔哩|优酷|爱奇艺|抖音|youtube|bilibili|netflix|iqiyi|youku|douyin|v[.]qq[.]com|twitch|vimeo|tiktok|movie|cinema|追番|放映|动画|剧场|电影|剧集|短剧|video|/watch|/play/|影库|影城|tv[.]|影院|剧院|剧集|片库|影视|在线观看|合集播放",
        "小说阅读" to "小说|阅读|漫画|书城|文学|起点|晋江|读书|qidian|jjwxc|weread|fanqienovel|kindle|manga|comic|novel|book|书库|书屋|书阁|书网|书籍|连载|章节|文库|看书|文集|轻小说|笔趣|全文|书院|图书|书站|电子书|/read/",
        "软件资源" to "软件|下载|开源|网盘|资源|github|gitlab|gitee|apk|sourceforge|f-droid|pan[.]baidu|alipan|google play|download|software|应用商店|插件|应用市场|应用库|磁力|云盘|分享文件|客户端|安装包|蓝奏|lanzou|crx|/release|酷安|吾爱破解|素材",
        "游戏娱乐" to "游戏|手游|网游|攻略|steam|game|游侠|电玩|游民|taptap|原神|米哈游|playstation|nintendo",
        "音乐音频" to "音乐|音频|播客|歌曲|听书|电台|music|spotify|soundcloud|podcast|喜马拉雅|酷狗",
        "图片设计" to "壁纸|图片|插画|设计|美术|图集|相册|摄影|图库|wallpaper|pixiv|unsplash|pinterest|figma|photo|dribbble|behance",
        "新闻资讯" to "新闻|资讯|头条|日报|财经|快讯|news|36kr|澎湃|观察者网|路透|it之家|ithome",
        "学习资料" to "教程|课程|百科|文档|学习|大学|教育|wikipedia|developer[.]mozilla|docs[.]|coursera|edu[.]|mdn|w3schools",
        "社区论坛" to "社区|论坛|贴吧|微博|知乎|豆瓣|小红书|reddit|zhihu|weibo|douban|v2ex|tieba|bbs[.]|xiaohongshu|stackoverflow|论坛|forum|社区|博客|blog|问答|facebook|discord|twitter|telegram|csdn|掘金|/post/|/thread/",
        "购物" to "购物|商城|淘宝|京东|拼多多|天猫|amazon|taobao|jd[.]com|tmall|ebay|pinduoduo",
        "搜索工具" to "搜索|翻译|工具|地图|邮箱|google|bing[.]com|baidu|duckduckgo|sogou|yandex|chatgpt|deepseek|导航|查询|在线转换|在线编辑|助手|搜索引擎|开发者工具|网速|speedtest|tools|tool[.]|search|翻译|claude|gemini|openai|[.]ai\\b"
    ).mapValues { Regex(it.value, RegexOption.IGNORE_CASE) }
    val categories get() = rules.keys.toList() + "其他"
    fun overrideName(c: Context, site: BookmarkSiteItem) = prefs(c).getString("group_" + site.id,null)
    fun assign(c: Context, site: BookmarkSiteItem, name: String?) {
        prefs(c).edit().putString("group_" + site.id,name).apply()
    }
    fun category(c: Context, site: BookmarkSiteItem, folder: String?): String {
        overrideName(c,site)?.let { return it }
        val uri = Uri.parse(site.url)
        val text = site.title.orEmpty() + " " + uri.host.orEmpty()
        fun match(value: String) = rules.entries.firstOrNull { it.value.containsMatchIn(value) }?.key
        return match(text) ?: match(uri.path.orEmpty()) ?: match(folder.orEmpty()) ?: "其他"
    }
    private fun iconDir(c: Context) = File(c.filesDir, "bookmark-icons")
    private val icons = LruCache<String, Bitmap>(128)

    fun cachedIcon(iconUrl: String): Bitmap? = icons.get(iconUrl)

    fun iconUrl(url: String): String? {
        val uri = Uri.parse(url)
        if (uri.scheme !in listOf("http", "https") || uri.host.isNullOrBlank() || uri.userInfo != null) return null
        return uri.buildUpon().path("/favicon.ico").clearQuery().fragment(null).build().toString()
    }
    fun loadIcon(c: Context, iconUrl: String, token: Long): Bitmap? {
        if (token != generation) return null
        cachedIcon(iconUrl)?.let { return it }
        val decoded = readIcon(c, iconUrl) ?: return null
        return synchronized(this) {
            if (token != generation) null else cachedIcon(iconUrl) ?: decoded.also { icons.put(iconUrl, it) }
        }
    }

    private fun readIcon(c: Context, iconUrl: String): Bitmap? = runCatching {
        val file = File(iconDir(c), key(iconUrl) + ".png")
        if (file.isFile) BitmapFactory.decodeFile(file.path) else null
    }.getOrNull()

    // A real page icon supersedes the fallback. A late fallback must not overwrite it.
    @Synchronized fun saveIcon(c: Context, iconUrl: String, bitmap: Bitmap, token: Long, fallback: Boolean = false): Bitmap? {
        if (token != generation || bitmap.isRecycled || minOf(bitmap.width, bitmap.height) < 8) return null
        if (fallback) loadIcon(c, iconUrl, token)?.let { return it }
        return runCatching {
            val dst = File(iconDir(c), key(iconUrl) + ".png")
            dst.parentFile?.mkdirs()
            val tmp = File(dst.path + ".tmp")
            val scale = minOf(1f, 128f / maxOf(bitmap.width, bitmap.height))
            val scaled = if (scale == 1f) bitmap else Bitmap.createScaledBitmap(bitmap,
                (bitmap.width * scale).toInt().coerceAtLeast(1), (bitmap.height * scale).toInt().coerceAtLeast(1), true)
            try {
                icons.put(iconUrl, scaled)
                if (tmp.outputStream().use { scaled.compress(Bitmap.CompressFormat.PNG, 100, it) }) tmp.renameTo(dst)
            } finally {
                tmp.delete()
            }
            scaled
        }.getOrElse { cachedIcon(iconUrl) }
    }

    // Previews are part of the bookmark library, so keep them outside Android's evictable cache.
    private fun dir(c: Context) = File(c.filesDir, "bookmark-previews")
    private fun legacyDir(c: Context) = File(c.cacheDir, "bookmark-previews")
    private fun file(c: Context, url: String) = File(dir(c), key(url) + ".jpg")
    private fun existingFile(c: Context, url: String): File? = file(c, url).takeIf { it.isFile }
        ?: File(legacyDir(c), key(url) + ".jpg").takeIf { it.isFile }
    fun load(c: Context, url: String): Bitmap? = runCatching {
        val cached = existingFile(c, url) ?: return null
        if (cached.parentFile == legacyDir(c)) {
            file(c, url).parentFile?.mkdirs()
            runCatching { cached.copyTo(file(c, url), overwrite = false) }
        }
        BitmapFactory.decodeFile(cached.path)
    }.getOrNull()
    /** Check cached previews on an IO dispatcher; decode only a small sample. */
    fun hasPreview(c: Context, url: String): Boolean = runCatching {
        val cached = existingFile(c,url) ?: return false
        if (!completePreviewJpeg(cached)) return false
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(cached.path, bounds)
        if (bounds.outMimeType != "image/jpeg" || bounds.outWidth <= 0 || bounds.outHeight <= 0) return false
        var sample = 1
        while (maxOf(bounds.outWidth, bounds.outHeight) / sample > 128 && sample < (1 shl 24)) sample *= 2
        val bitmap = BitmapFactory.decodeFile(cached.path, BitmapFactory.Options().apply {
            inSampleSize = sample
        }) ?: return false
        try { bitmap.width > 0 && bitmap.height > 0 } finally { bitmap.recycle() }
    }.getOrDefault(false)
    @Volatile var generation = 0L
        private set
    @Synchronized fun save(c: Context, url: String, bitmap: Bitmap, token: Long): Boolean {
        if (generation != token || bitmap.isRecycled || bitmap.width < 64 || bitmap.height < 64) return false
        return runCatching {
            val dst = file(c,url)
            dst.parentFile?.mkdirs()
            withScaledPreview(bitmap, minOf(bitmap.height,bitmap.width*2/3), 800) { scaled ->
                val tmp = File(dst.path + ".tmp")
                try {
                    if (!tmp.outputStream().use { scaled.compress(Bitmap.CompressFormat.JPEG,82,it) } || !tmp.renameTo(dst)) return false
                } finally { tmp.delete() }
            }
            File(legacyDir(c), dst.name).delete()
            true
        }.getOrDefault(false)
    }
    fun clearVisitsSince(c: Context, cutoff: Long) {
        val p = prefs(c)
        val edit = p.edit()
        p.all.filterKeys { it.startsWith("hit_") }.forEach { (id,raw) ->
            val kept = times(raw as? String).filter { it < cutoff && it >= System.currentTimeMillis() - MONTH }
            if (kept.isEmpty()) edit.remove(id) else edit.putString(id,kept.joinToString(","))
        }
        edit.apply()
    }
    @Synchronized fun clearSince(c: Context, cutoff: Long): Boolean {
        generation++
        icons.evictAll()
        clearVisitsSince(c, cutoff)
        var cleared = true
        for (folder in listOf(dir(c), legacyDir(c), iconDir(c))) {
            if (!folder.exists()) continue
            val files = folder.listFiles()
            if (files == null) {
                cleared = false
                continue
            }
            for (file in files) {
                if (file.lastModified() >= cutoff && !file.delete() && file.exists()) cleared = false
            }
        }
        return cleared
    }
}
