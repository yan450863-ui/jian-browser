package com.cookiejarapps.android.smartcookieweb.browser.bookmark.ui

import android.content.Context
import android.graphics.Bitmap
import android.net.Uri
import android.os.SystemClock
import android.util.LruCache
import androidx.annotation.MainThread
import com.cookiejarapps.android.smartcookieweb.ext.components
import java.io.ByteArrayInputStream
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import mozilla.components.browser.icons.Icon
import mozilla.components.browser.icons.IconRequest
import mozilla.components.browser.icons.IconRequest.Resource
import mozilla.components.concept.fetch.Request
import org.jsoup.Jsoup

internal object BookmarkIcons {
    private const val RETRY_DELAY_MS = 300_000L
    private const val HTML_LIMIT = 96 * 1024
    private val slots = Semaphore(4)
    private val pending = mutableMapOf<Pair<Long, String>, Deferred<Bitmap?>>()
    private val failed = LruCache<Pair<Long, String>, Long>(128)

    @MainThread
    suspend fun load(context: Context, iconUrl: String, token: Long): Bitmap? {
        if (token != BookmarkLibrary.generation) return null
        BookmarkLibrary.cachedIcon(iconUrl)?.let { return it }
        val key = token to iconUrl
        pending[key]?.let { return it.await() }

        val app = context.applicationContext
        // A recycled row stops waiting. The shared job can still finish saving the icon.
        val request = app.components.applicationScope.async(start = CoroutineStart.LAZY) {
            try {
                withContext(Dispatchers.IO) { BookmarkLibrary.loadIcon(app, iconUrl, token) }?.let { return@async it }
                if (SystemClock.elapsedRealtime() < (failed.get(key) ?: 0L)) return@async null
                slots.withPermit {
                    if (token != BookmarkLibrary.generation) return@withPermit null
                    val bitmap = findSiteIcon(app, iconUrl)
                    if (bitmap == null) {
                        failed.put(key, SystemClock.elapsedRealtime() + RETRY_DELAY_MS)
                        return@withPermit null
                    }
                    withContext(Dispatchers.IO) {
                        BookmarkLibrary.saveIcon(app, iconUrl, bitmap, token, fallback = true)
                    }
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                failed.put(key, SystemClock.elapsedRealtime() + RETRY_DELAY_MS)
                null
            } finally {
                pending.remove(key)
            }
        }
        pending[key] = request
        return request.await()
    }

    private suspend fun findSiteIcon(context: Context, iconUrl: String): Bitmap? {
        val home = Uri.parse(iconUrl).buildUpon().path("/").build().toString()
        val icons = context.components.icons
        suspend fun load(resources: List<Resource>) = icons.loadIcon(
            IconRequest(home, resources = resources, isPrivate = true),
        ).await().takeUnless { it.source == Icon.Source.GENERATOR }?.bitmap

        return load(listOf(Resource(iconUrl, Resource.Type.FAVICON)))
            ?: withContext(Dispatchers.IO) { discover(context, home) }
                .takeIf { it.isNotEmpty() }?.let { load(it) }
    }

    private fun discover(context: Context, home: String): List<Resource> {
        val timeout = 3L to TimeUnit.SECONDS
        val request = Request(home, connectTimeout = timeout, readTimeout = timeout,
            cookiePolicy = Request.CookiePolicy.OMIT, private = true)
        return context.components.client.fetch(request).use { response ->
            if (response.status !in 200..299) return emptyList()
            val document = response.body.useStream { input ->
                val html = ByteArray(HTML_LIMIT)
                var size = 0
                while (size < html.size) {
                    val read = input.read(html, size, html.size - size)
                    if (read <= 0) break
                    size += read
                }
                Jsoup.parse(ByteArrayInputStream(html, 0, size), null, response.url)
            }
            document.head().select("link[rel][href]").asSequence().mapNotNull { link ->
                val rel = link.attr("rel").lowercase().split(Regex("\\s+"))
                val type = when {
                    "icon" in rel -> Resource.Type.FAVICON
                    "apple-touch-icon" in rel || "apple-touch-icon-precomposed" in rel -> Resource.Type.APPLE_TOUCH_ICON
                    else -> return@mapNotNull null
                }
                val url = link.absUrl("href")
                if (BookmarkLibrary.iconUrl(url) == null) return@mapNotNull null
                Resource(url, type)
            }.distinctBy { it.url }.take(4).toList()
        }
    }
}
