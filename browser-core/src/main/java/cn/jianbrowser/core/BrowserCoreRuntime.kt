// SPDX-License-Identifier: MPL-2.0
package cn.jianbrowser.core

import android.content.Context
import mozilla.components.browser.engine.gecko.GeckoEngine
import mozilla.components.browser.engine.gecko.ext.toContentBlockingSetting
import mozilla.components.browser.engine.gecko.fetch.GeckoViewFetchClient
import mozilla.components.concept.engine.DefaultSettings
import mozilla.components.concept.engine.Engine
import mozilla.components.concept.engine.EngineSession
import mozilla.components.concept.fetch.Client
import mozilla.components.feature.webcompat.WebCompatFeature
import org.mozilla.geckoview.Autocomplete
import org.mozilla.geckoview.ContentBlocking
import org.mozilla.geckoview.GeckoResult
import org.mozilla.geckoview.GeckoRuntime
import org.mozilla.geckoview.GeckoRuntimeSettings
import org.mozilla.geckoview.GeckoSession
import org.mozilla.geckoview.GeckoSessionSettings
import java.util.UUID

data class BrowserRuntimeConfig(
    val trackingPolicy: EngineSession.TrackingProtectionPolicy,
    val safeBrowsingEnabled: Boolean,
    val debugLogging: Boolean,
)

/**
 * Create one owner per application process, never per Activity, tab or preview.
 * GeckoView itself remains the engine; AC manages its sessions and web-compat feature.
 *
 * The runtime is lazy and is shared by the engine, resource client and every private preview
 * session. The application retains ownership of preferences, delegates and session lifetime.
 */
class BrowserCoreRuntime(
    context: Context,
    runtimeConfig: () -> BrowserRuntimeConfig,
    engineSettings: () -> DefaultSettings,
) {
    private val appContext = context.applicationContext

    val runtime: GeckoRuntime by lazy {
        val config = runtimeConfig()
        val settings = GeckoRuntimeSettings.Builder()
            .aboutConfigEnabled(true)
            .extensionsProcessEnabled(true)
            .debugLogging(config.debugLogging)
            .extensionsWebAPIEnabled(true)
            .contentBlocking(config.trackingPolicy.toContentBlockingSetting())
            .build()

        settings.contentBlocking.setSafeBrowsing(
            if (config.safeBrowsingEnabled) ContentBlocking.SafeBrowsing.DEFAULT else ContentBlocking.SafeBrowsing.NONE,
        )
        if (config.safeBrowsingEnabled) {
            settings.contentBlocking.setSafeBrowsingProviders(
                ContentBlocking.GOOGLE_SAFE_BROWSING_PROVIDER,
                ContentBlocking.GOOGLE_LEGACY_SAFE_BROWSING_PROVIDER,
            )
            settings.contentBlocking.setSafeBrowsingMalwareTable("goog-malware-proto", "goog-unwanted-proto")
            settings.contentBlocking.setSafeBrowsingPhishingTable("goog-phish-proto")
        } else {
            settings.contentBlocking.setSafeBrowsingProviders()
            settings.contentBlocking.setSafeBrowsingMalwareTable()
            settings.contentBlocking.setSafeBrowsingPhishingTable()
        }

        GeckoRuntime.create(appContext, settings).apply {
            // Keep the shared Gecko login provider empty: products manage their own credentials.
            // Never enable automatic Gecko login lookup as a side effect of the refactor.
            autocompleteStorageDelegate = object : Autocomplete.StorageDelegate {
                override fun onLoginFetch(domain: String): GeckoResult<Array<Autocomplete.LoginEntry>> =
                    GeckoResult.fromValue(emptyArray())

                override fun onLoginFetch(): GeckoResult<Array<Autocomplete.LoginEntry>> =
                    GeckoResult.fromValue(emptyArray())
            }
        }
    }

    val engine: Engine by lazy {
        GeckoEngine(appContext, engineSettings(), runtime).also {
            WebCompatFeature.install(it)
        }
    }

    val client: Client by lazy { GeckoViewFetchClient(appContext, runtime) }

    /** The caller owns and closes each returned session. It is isolated from normal tabs. */
    fun newPrivatePreviewSession(): GeckoSession {
        val settings = GeckoSessionSettings.Builder()
            .usePrivateMode(true)
            .contextId("preview-" + UUID.randomUUID())
            .suspendMediaWhenInactive(true)
            .build()
        return GeckoSession(settings).apply { open(runtime) }
    }

    fun setJavaScriptPolicy(userEnabled: Boolean, safetyModeActive: Boolean) {
        runtime.settings.setJavaScriptEnabled(browserJavaScriptEnabled(userEnabled, safetyModeActive))
    }
}
