package com.cookiejarapps.android.smartcookieweb.browser.bookmark.ui

import android.content.Context
import android.graphics.Bitmap
import android.graphics.PixelFormat
import android.media.ImageReader
import android.net.Uri
import android.os.Handler
import android.os.Looper
import com.cookiejarapps.android.smartcookieweb.ext.components
import com.cookiejarapps.android.smartcookieweb.utils.awaitPreviewBitmap
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import org.mozilla.geckoview.AllowOrDeny
import org.mozilla.geckoview.GeckoDisplay
import org.mozilla.geckoview.GeckoResult
import org.mozilla.geckoview.GeckoSession
import org.mozilla.geckoview.GeckoSession.NavigationDelegate
import org.mozilla.geckoview.GeckoSession.NavigationDelegate.LoadRequest
import org.mozilla.geckoview.WebRequestError

/** One disposable private session per address. No browser tab, history or foreground navigation. */
internal object BookmarkPreviewRefresh {
    fun eligible(url: String): Boolean {
        val uri = Uri.parse(url)
        return uri.scheme in listOf("http", "https") && !uri.host.isNullOrBlank() && uri.userInfo == null
    }

    suspend fun refresh(context: Context, url: String, token: Long): Boolean {
        if (!eligible(url) || token != BookmarkLibrary.generation) return false
        var captured: Bitmap? = null
        return try {
            // Transfer ownership before crossing the timeout and dispatcher boundaries.
            val ready = withTimeoutOrNull(15000L) {
                captured = capture(context,url)
                captured != null
            } ?: false
            if (!ready) return false
            val bitmap = captured ?: return false
            withContext(Dispatchers.IO) {
                // Do not replace a previous image with an empty compositor frame.
                val first = bitmap.getPixel(0,0)
                val painted = (1..24).any { x -> (1..24).any { y ->
                    bitmap.getPixel(bitmap.width*x/25,bitmap.height*y/25) != first
                } }
                painted && BookmarkLibrary.save(context,url,bitmap,token)
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) { false }
        finally { captured?.recycle() }
    }

    private suspend fun capture(context: Context, url: String): Bitmap? {
        val session = context.components.newPreviewSession()
        val loaded = CompletableDeferred<Boolean>()
        var started = false
        var failed = false
        session.progressDelegate = object : GeckoSession.ProgressDelegate {
            override fun onPageStart(session: GeckoSession, url: String) {
                if (eligible(url)) started = true
            }
            override fun onPageStop(session: GeckoSession, success: Boolean) {
                if (started) loaded.complete(success)
            }
        }
        session.navigationDelegate = object : NavigationDelegate {
            override fun onLoadRequest(session: GeckoSession, request: LoadRequest): GeckoResult<AllowOrDeny>? =
                if (request.target == NavigationDelegate.TARGET_WINDOW_NEW || !eligible(request.uri)) GeckoResult.deny() else null
            override fun onSubframeLoadRequest(session: GeckoSession, request: LoadRequest) = onLoadRequest(session,request)
            override fun onLoadError(session: GeckoSession, uri: String?, error: WebRequestError): GeckoResult<String>? {
                failed = true
                loaded.complete(false)
                return null
            }
        }
        var display: GeckoDisplay? = null
        var reader: ImageReader? = null
        try {
            val output = session.acquireDisplay()
            display = output
            val frames = ImageReader.newInstance(800, 960, PixelFormat.RGBA_8888, 3)
            reader = frames
            frames.setOnImageAvailableListener({ source -> runCatching { source.acquireLatestImage()?.close() } }, Handler(Looper.getMainLooper()))
            output.surfaceChanged(GeckoDisplay.SurfaceInfo.Builder(frames.surface).size(800,960)
                .newSurfaceProvider { failed = true; loaded.complete(false) }.build())
            session.setFocused(false)
            session.setActive(true)
            session.load(GeckoSession.Loader().uri(url).flags(GeckoSession.LOAD_FLAGS_BYPASS_CACHE))
            if (!loaded.await()) return null
            delay(650L)
            if (failed) return null
            val bitmap = awaitPreviewBitmap { complete ->
                output.capturePixels().accept({ complete(it) }, { complete(null) })
            } ?: return null
            if (failed) {
                bitmap.recycle()
                return null
            }
            return bitmap
        } finally {
            runCatching { session.setActive(false) }
            display?.let { runCatching { it.surfaceDestroyed() }; runCatching { session.releaseDisplay(it) } }
            reader?.let { runCatching { it.close() } }
            runCatching { session.close() }
        }
    }
}
