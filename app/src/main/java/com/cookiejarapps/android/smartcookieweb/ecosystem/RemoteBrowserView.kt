// SPDX-License-Identifier: Apache-2.0
package com.cookiejarapps.android.smartcookieweb.ecosystem

import android.content.Context
import android.hardware.display.DisplayManager
import android.os.Build
import android.os.Bundle
import android.view.SurfaceControlViewHost
import android.view.WindowManager
import android.window.InputTransferToken
import androidx.annotation.RequiresApi
import org.mozilla.geckoview.GeckoSession
import org.mozilla.geckoview.GeckoView

@RequiresApi(30)
internal class RemoteBrowserView {
    private var window: SurfaceControlViewHost? = null
    private var view: GeckoView? = null

    @Suppress("DEPRECATION")
    fun attach(context: Context, params: Bundle, session: GeckoSession): Bundle {
        val width = params.getInt("width")
        val height = params.getInt("height")
        val display = context.getSystemService(DisplayManager::class.java)
            .getDisplay(params.getInt("displayId", -1)) ?: return bridgeStatus("BAD_ARGS")
        if (width <= 0 || height <= 0) return bridgeStatus("BAD_ARGS")
        val ctx = context.createDisplayContext(display).createWindowContext(WindowManager.LayoutParams.TYPE_APPLICATION, null)
        val host = if (Build.VERSION.SDK_INT >= 35) {
            val token = params.getParcelable("inputToken", InputTransferToken::class.java) ?: return bridgeStatus("BAD_ARGS")
            SurfaceControlViewHost(ctx, display, token)
        } else {
            val token = params.getBinder("hostToken") ?: return bridgeStatus("BAD_ARGS")
            SurfaceControlViewHost(ctx, display, token)
        }
        detach()
        window = host
        try {
            val content = GeckoView(ctx)
            view = content
            host.setView(content, width, height)
            content.setSession(session)
            val surface = checkNotNull(host.surfacePackage)
            return bridgeStatus("OK").apply { putParcelable("surface", surface) }
        } catch (error: RuntimeException) {
            detach()
            throw error
        }
    }

    fun resize(width: Int, height: Int): Bundle {
        if (width <= 0 || height <= 0) return bridgeStatus("BAD_ARGS")
        val host = window ?: return bridgeStatus("STALE")
        host.relayout(width, height)
        return bridgeStatus("OK")
    }

    fun detach() {
        view?.releaseSession()
        view = null
        window?.release()
        window = null
    }
}
