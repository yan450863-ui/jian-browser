package com.cookiejarapps.android.smartcookieweb.ecosystem

import android.content.Context
import android.graphics.PixelFormat
import android.media.ImageReader
import android.os.Handler
import android.os.Looper
import androidx.core.view.children
import mozilla.components.browser.state.selector.findTab
import mozilla.components.browser.state.state.BrowserState
import mozilla.components.concept.engine.Engine
import mozilla.components.concept.engine.EngineSession
import mozilla.components.concept.engine.EngineView
import org.mozilla.geckoview.GeckoDisplay
import org.mozilla.geckoview.GeckoSession
import org.mozilla.geckoview.GeckoView

/** Main-thread-only display for the single authorized, unselected task. No pixels are retained. */
internal class TaskViewport(private val context: Context) : AutoCloseable {
    private var engineSession: EngineSession? = null
    private var engineView: EngineView? = null
    private var session: GeckoSession? = null
    private var display: GeckoDisplay? = null
    private var images: ImageReader? = null
    private var remote: RemoteBrowserView? = null
    private val handler = Handler(Looper.getMainLooper())

    fun update(engine: Engine, state: BrowserState, taskId: String?) {
        val tab = taskId?.let(state::findTab)?.takeIf {
            canUseTaskTab(it.id, state.selectedTabId) && !it.content.private && !it.engineState.crashed &&
                (it.contextId == null || it.isBackgroundTaskTab())
        }
        val next = tab?.engineState?.engineSession
        if (next == null) {
            close()
            return
        }
        if (next === engineSession) {
            resize()
            return
        }
        close()
        bindOffscreen(engine, next)
    }

    private fun bindOffscreen(engine: Engine, next: EngineSession) {
        try {
            // Use the public EngineView binding, without attaching it to an Android window.
            // Its GeckoView therefore owns no display; this task supplies its own Surface.
            val view = engine.createView(context)
            engineView = view
            view.render(next)
            val gecko = (view.asView() as? android.view.ViewGroup)?.children
                ?.filterIsInstance<GeckoView>()?.singleOrNull()?.session ?: run { close(); return }
            session = gecko
            engineSession = next
            display = gecko.acquireDisplay()
            gecko.setFocused(false)
            resize()
            if (images != null) gecko.setActive(true)
        } catch (_: RuntimeException) {
            close()
        }
    }

    @androidx.annotation.RequiresApi(30)
    fun attach(engine: Engine, tabSession: EngineSession, host: android.os.Bundle): android.os.Bundle {
        if (engineSession !== tabSession) return bridgeStatus("LOADING")
        // A GeckoSession may only drive one display.
        val current = session ?: return bridgeStatus("LOADING")
        close()
        engineSession = tabSession
        session = current
        val output = RemoteBrowserView()
        remote = output
        try {
            return output.attach(context, host, current).also {
                if (it.getString("status") != "OK") detach(engine)
            }
        } catch (error: RuntimeException) {
            detach(engine)
            throw error
        }
    }

    @androidx.annotation.RequiresApi(30)
    fun resizeRemote(width: Int, height: Int) = remote?.resize(width, height) ?: bridgeStatus("STALE")

    fun detach(engine: Engine) {
        if (remote == null) return
        val next = engineSession ?: return
        close()
        bindOffscreen(engine, next)
    }

    fun resize(force: Boolean = false) {
        val output = display ?: return
        val metrics = context.resources.displayMetrics
        val width = metrics.widthPixels
        val height = metrics.heightPixels
        if (width <= 0 || height <= 0) return
        if (!force && images?.let { it.width == width && it.height == height } == true) return
        try {
            images?.let { output.surfaceDestroyed(); it.close() }
            images = null
            val reader = ImageReader.newInstance(width, height, PixelFormat.RGBA_8888, 2)
            images = reader
            reader.setOnImageAvailableListener({ source ->
                // Drain compositor buffers, without saving, decoding or exposing screenshots.
                runCatching { source.acquireLatestImage()?.close() }
            }, handler)
            output.surfaceChanged(GeckoDisplay.SurfaceInfo.Builder(reader.surface)
                .size(width, height)
                .newSurfaceProvider { if (display === output) resize(force = true) }
                .build())
        } catch (_: RuntimeException) {
            close()
        }
    }

    override fun close() {
        val gecko = session
        val output = display
        if (android.os.Build.VERSION.SDK_INT >= 30) remote?.detach()
        remote = null
        session = null
        display = null
        engineSession = null
        if (output != null) {
            runCatching { output.surfaceDestroyed() }
            runCatching { gecko?.releaseDisplay(output) }
            runCatching { gecko?.setActive(false) }
        }
        images?.close()
        images = null
        engineView?.release()
        engineView = null
    }
}
