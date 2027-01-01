package com.cookiejarapps.android.smartcookieweb.components

import android.content.Context
import android.content.SharedPreferences
import cn.jianbrowser.core.BrowserCoreRuntime
import cn.jianbrowser.core.BrowserCoreStore
import cn.jianbrowser.core.BrowserEngineOptions
import cn.jianbrowser.core.BrowserRuntimeConfig
import cn.jianbrowser.core.createBrowserEngineSettings
import androidx.core.app.NotificationManagerCompat
import com.cookiejarapps.android.smartcookieweb.BrowserActivity
import com.cookiejarapps.android.smartcookieweb.BuildConfig
import com.cookiejarapps.android.smartcookieweb.R
import com.cookiejarapps.android.smartcookieweb.settings.JianNightMode
import com.cookiejarapps.android.smartcookieweb.downloads.DownloadService
import com.cookiejarapps.android.smartcookieweb.browser.JianSiteMode
import com.cookiejarapps.android.smartcookieweb.browser.SearchEngineList
import com.cookiejarapps.android.smartcookieweb.browser.JianPasswords
import com.cookiejarapps.android.smartcookieweb.browser.JianPasswordFill
import com.cookiejarapps.android.smartcookieweb.ecosystem.EcosystemPageRead
import com.cookiejarapps.android.smartcookieweb.ecosystem.TaskViewport
import com.cookiejarapps.android.smartcookieweb.browser.applicationSearchEngines
import cn.jianbrowser.core.BrowserSessionCoordinator
import com.cookiejarapps.android.smartcookieweb.browser.selectedSearchEngineId
import cn.jianbrowser.core.TabKeepAlive
import cn.jianbrowser.core.TabSleepStatus
import com.cookiejarapps.android.smartcookieweb.browser.withCurrentPageSnapshots
import com.cookiejarapps.android.smartcookieweb.browser.tabs.JianRecentlyClosed
import com.cookiejarapps.android.smartcookieweb.ext.components
import com.cookiejarapps.android.smartcookieweb.media.MediaSessionService
import com.cookiejarapps.android.smartcookieweb.media.MediaSniffer
import com.cookiejarapps.android.smartcookieweb.offline.OfflineCapture
import com.cookiejarapps.android.smartcookieweb.offline.OfflineLibrary
import com.cookiejarapps.android.smartcookieweb.offline.OfflinePackCollector
import mozilla.components.browser.icons.BrowserIcons
import mozilla.components.browser.state.action.SearchAction
import mozilla.components.browser.state.engine.middleware.TranslationsMiddleware
import mozilla.components.browser.state.selector.selectedTab
import mozilla.components.browser.state.state.BrowserState
import mozilla.components.browser.state.state.SearchState
import mozilla.components.browser.state.store.BrowserStore
import mozilla.components.browser.storage.sync.PlacesHistoryStorage
import mozilla.components.browser.thumbnails.ThumbnailsMiddleware
import mozilla.components.browser.thumbnails.storage.ThumbnailStorage
import mozilla.components.concept.engine.DownloadDelegate
import mozilla.components.concept.engine.Engine
import mozilla.components.concept.engine.mediaquery.PreferredColorScheme
import mozilla.components.concept.fetch.Client
import mozilla.components.feature.addons.AddonManager
import mozilla.components.feature.addons.migration.DefaultSupportedAddonsChecker
import mozilla.components.feature.addons.update.DefaultAddonUpdater
import mozilla.components.feature.app.links.AppLinksInterceptor
import mozilla.components.feature.app.links.AppLinksUseCases
import mozilla.components.feature.contextmenu.ContextMenuUseCases
import mozilla.components.feature.downloads.DownloadMiddleware
import com.cookiejarapps.android.smartcookieweb.downloads.ac.DownloadRecovery
import mozilla.components.feature.downloads.DownloadsUseCases
import mozilla.components.feature.media.MediaSessionFeature
import mozilla.components.feature.media.middleware.RecordingDevicesMiddleware
import mozilla.components.feature.pwa.ManifestStorage
import mozilla.components.feature.pwa.WebAppShortcutManager
import mozilla.components.feature.pwa.WebAppUseCases
import mozilla.components.feature.readerview.ReaderViewMiddleware
import mozilla.components.feature.search.SearchUseCases
import mozilla.components.feature.search.middleware.SearchMiddleware
import mozilla.components.feature.search.region.RegionMiddleware
import mozilla.components.feature.session.HistoryDelegate
import mozilla.components.feature.session.middleware.LastAccessMiddleware
import mozilla.components.feature.tabs.TabsUseCases
import mozilla.components.feature.webnotifications.WebNotificationFeature
import mozilla.components.lib.publicsuffixlist.PublicSuffixList
import mozilla.components.lib.state.ext.flow
import mozilla.components.service.location.LocationService
import com.cookiejarapps.android.smartcookieweb.browser.spaces.BrowseSpaces
import com.cookiejarapps.android.smartcookieweb.preferences.UserPreferences
import com.cookiejarapps.android.smartcookieweb.request.AppRequestInterceptor
import com.cookiejarapps.android.smartcookieweb.share.SaveToPDFMiddleware
import com.cookiejarapps.android.smartcookieweb.ssl.JianSiteControls
import com.cookiejarapps.android.smartcookieweb.utils.ClipboardHandler
import mozilla.components.browser.engine.gecko.permission.GeckoSitePermissionsStorage
import mozilla.components.concept.engine.EngineSession
import mozilla.components.feature.addons.amo.AMOAddonsProvider
import mozilla.components.feature.downloads.DefaultFileSizeFormatter
import mozilla.components.feature.prompts.PromptMiddleware
import mozilla.components.feature.prompts.file.FileUploadsDirCleaner
import mozilla.components.feature.sitepermissions.OnDiskSitePermissionsStorage
import mozilla.components.support.base.android.NotificationsDelegate
import mozilla.components.support.utils.DefaultDateTimeProvider
import mozilla.components.support.utils.DefaultDownloadFileUtils
import mozilla.components.support.utils.DownloadFileUtils
import mozilla.components.support.base.worker.Frequency
import java.util.Locale
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob


private const val DAY_IN_MINUTES = 24 * 60L

/**
 * A [LocationService] that derives the region from the device locale.
 */
private class LocaleLocationService : LocationService {
    override suspend fun fetchRegion(readFromCache: Boolean): LocationService.Region {
        val country = Locale.getDefault().country.ifBlank { "US" }
        return LocationService.Region(country, country)
    }

    override fun hasRegionCached(): Boolean = false
}

@Suppress("LargeClass")
open class Components(private val applicationContext: Context) {
    val applicationScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    internal val passwords by lazy { JianPasswords(applicationContext, applicationScope) }
    internal val passwordFill by lazy { JianPasswordFill(applicationScope) }
    internal val spaces: BrowseSpaces by lazy {
        BrowseSpaces(applicationContext, runtime, engine, engineSettings, applicationScope, ecosystemPageRead)
    }
    internal val ecosystemPageRead: EcosystemPageRead by lazy {
        EcosystemPageRead(applicationScope, TaskViewport(applicationContext)) { spaces.ai.contextId }
    }
    internal val taskStore get() = ecosystemPageRead.taskStore(store)
    internal val tabKeepAlive = UserPreferences(applicationContext).let { preferences ->
        TabKeepAlive(read = { preferences.keepAliveTabIds }, write = { preferences.keepAliveTabIds = it })
    }
    internal val tabSleepStatus = TabSleepStatus()
    internal val recentlyClosed by lazy { JianRecentlyClosed.create(applicationContext) }
    internal val siteMode = JianSiteMode(applicationContext)
    internal val offlineLibrary by lazy { OfflineLibrary(applicationContext) }
    internal val pageGestures by lazy { com.cookiejarapps.android.smartcookieweb.browser.PageGestures(this) }
    internal val offlineCapture by lazy { OfflineCapture(applicationScope, offlineLibrary, applicationContext) }
    internal val offlinePackCollector by lazy { OfflinePackCollector(offlineLibrary, offlineCapture) }
    internal val mediaSniffer by lazy { MediaSniffer(applicationScope, applicationContext) }
    companion object {
        const val BROWSER_PREFERENCES = "browser_preferences"
    }

    val publicSuffixList by lazy { PublicSuffixList(applicationContext) }

    val clipboardHandler by lazy { ClipboardHandler(applicationContext) }

    val fileSizeFormatter by lazy { DefaultFileSizeFormatter(applicationContext) }

    val dateTimeProvider by lazy { DefaultDateTimeProvider() }

    val downloadFileUtils: DownloadFileUtils by lazy { DefaultDownloadFileUtils(applicationContext) {
        com.cookiejarapps.android.smartcookieweb.downloads.DownloadFolder.location(applicationContext)
    } }

    val preferences: SharedPreferences =
            applicationContext.getSharedPreferences(BROWSER_PREFERENCES, Context.MODE_PRIVATE)


    fun darkEnabled(): PreferredColorScheme =
        if (JianNightMode.dark(applicationContext))
            PreferredColorScheme.Dark else PreferredColorScheme.Light

    val appRequestInterceptor by lazy {
        AppRequestInterceptor(applicationContext)
    }

    // Shared AC settings; only product delegates and preferences belong to the app.
    private val engineSettings by lazy {
        val prefs = UserPreferences(applicationContext)
        createBrowserEngineSettings(
            BrowserEngineOptions(
                remoteDebugging = prefs.remoteDebugging,
                trustThirdPartyCerts = prefs.trustThirdPartyCerts,
                customFontSizeFactor = if (prefs.autoFontSize) null else prefs.fontSizeFactor,
                preferredColorScheme = darkEnabled(),
                userJavaScriptEnabled = prefs.javaScriptEnabled,
                safetyModeActive = prefs.safetyMode,
            ),
        ) {
            historyTrackingDelegate = HistoryDelegate(lazyHistoryStorage)
            downloadDelegate = object : DownloadDelegate {
                override fun guessFileName(contentDisposition: String?, url: String?, mimeType: String?): String =
                    downloadFileUtils.guessFileName(contentDisposition, url, mimeType)
            }
            requestInterceptor = appRequestInterceptor
        }
    }

    private val browserCore by lazy {
        BrowserCoreRuntime(
            applicationContext,
            runtimeConfig = {
                BrowserRuntimeConfig(
                    trackingPolicy = trackingPolicy,
                    safeBrowsingEnabled = UserPreferences(applicationContext).safeBrowsing,
                    debugLogging = BuildConfig.DEBUG,
                )
            },
            engineSettings = { engineSettings },
            loginStorageDelegate = passwords.autocompleteStorage { store.state.selectedTab },
        )
    }

    internal val runtime get() = browserCore.runtime

    private val notificationManagerCompat = NotificationManagerCompat.from(applicationContext)

    val notificationsDelegate: NotificationsDelegate by lazy {
        NotificationsDelegate(
            notificationManagerCompat,
        )
    }

    val addonUpdater by lazy {
        DefaultAddonUpdater(applicationContext, Frequency(1, TimeUnit.DAYS), store)
    }

    // One shared core runtime backs the upstream engine and fetch client.
    open val engine: Engine by lazy { browserCore.engine }

    open val client: Client by lazy { browserCore.client }

    private val iconCache = lazy { BrowserIcons(applicationContext, client) }
    val icons by iconCache

    internal fun trimIcons(level: Int) {
        if (iconCache.isInitialized()) icons.onTrimMemory(level)
    }

    // Storage
    private val lazyHistoryStorage = lazy { PlacesHistoryStorage(applicationContext) }
    val historyStorage by lazy { lazyHistoryStorage.value }

    // Shared coordinator owns the AC restore / persistence lifecycle; app supplies transient-tab policy.
    private val sessionCoordinator by lazy {
        BrowserSessionCoordinator(
            applicationContext,
            engine = { engine },
            store = { store },
            tabs = { tabsUseCases },
            applicationScope = applicationScope,
            excludedTabIds = { ecosystemPageRead.excludedSnapshotTabIds(it) },
            restoreTransform = { it.withCurrentPageSnapshots() },
        )
    }

    internal suspend fun restoreSessions() = sessionCoordinator.restoreSessions()
    internal fun autoSaveSessions() = sessionCoordinator.autoSaveSessions()
    internal fun checkpointSessions(onFailure: () -> Unit = {}) = sessionCoordinator.checkpointSessions(onFailure)

    private val savedSitePermissions by lazy { OnDiskSitePermissionsStorage(applicationContext, applicationScope) }
    val permissionStorage by lazy { GeckoSitePermissionsStorage(runtime, savedSitePermissions) }
    internal val siteControls by lazy {
        JianSiteControls(
            runtime.storageController,
            permissionStorage,
            savedSitePermissions,
            publicSuffixList,
            trackingPolicy != EngineSession.TrackingProtectionPolicy.none(),
        )
    }

    val thumbnailStorage by lazy { ThumbnailStorage(applicationContext) }

    internal val builtInSearchEngines by lazy { SearchEngineList().getEngines() }

    private val coreStore by lazy {
        val searchPreferences = UserPreferences(applicationContext)
        BrowserCoreStore(
                initialState = { BrowserState(
                    desktopMode = siteMode.defaultDesktop,
                    search = SearchState(
                        applicationSearchEngines = searchPreferences.applicationSearchEngines(builtInSearchEngines),
                        userSelectedSearchEngineId = searchPreferences.selectedSearchEngineId(builtInSearchEngines),
                    ),
                ) },
                middleware = { (if (BuildConfig.JIAN_ECOSYSTEM) listOf(ecosystemPageRead.trackSnapshotRemoval, ecosystemPageRead.protectTaskTab) else emptyList()) + listOf(
                        passwords,
                        tabKeepAlive,
                        tabSleepStatus,
                        appRequestInterceptor.popupGuard,
                        appRequestInterceptor.windowGuard,
                        siteMode.middleware(applicationScope),
                        DownloadRecovery(applicationContext, applicationScope, downloadFileUtils),
                        DownloadMiddleware(
                                applicationContext,
                                DownloadService::class.java,
                                deleteFileFromStorage = { false },
                                downloadFileUtils = downloadFileUtils,
                        ),
                        ReaderViewMiddleware(),
                        ThumbnailsMiddleware(thumbnailStorage),
                        RegionMiddleware(
                                applicationContext,
                                LocaleLocationService(),
                                applicationScope = applicationScope
                        ),
                        SearchMiddleware(applicationContext),
                        { _, next, action ->
                            next(if (action is SearchAction.SetSearchEnginesAction) {
                                action.copy(
                                    customSearchEngines = emptyList(),
                                    userSelectedSearchEngineId = searchPreferences.selectedSearchEngineId(builtInSearchEngines),
                                    userSelectedSearchEngineName = null,
                                )
                            } else action)
                        },
                        RecordingDevicesMiddleware(applicationContext, notificationsDelegate),
                        PromptMiddleware(),
                        LastAccessMiddleware(),
                        SaveToPDFMiddleware(applicationContext),
                        TranslationsMiddleware(engine, applicationScope, isTranslationsEnabled = { true })
                ) },
                engine = { engine },
                applicationScope = applicationScope,
                trimMemoryAutomatically = false,
                onReady = { readyStore ->
                    icons.install(engine, readyStore)
                    readyStore.dispatch(SearchAction.RefreshSearchEnginesAction)
                    WebNotificationFeature(
                        applicationContext, engine, icons, R.drawable.ic_notification,
                        permissionStorage, BrowserActivity::class.java,
                        notificationsDelegate = notificationsDelegate,
                    )
                    MediaSessionFeature(applicationContext, MediaSessionService::class.java, readyStore).start()
                },
        )
    }

    val store: BrowserStore get() = coreStore.store
    val sessionUseCases get() = coreStore.sessionUseCases

    // Addons
    val addonManager by lazy {
        AddonManager(store, engine, addonCollectionProvider, addonUpdater)
    }

    val addonCollectionProvider by lazy {
        if(UserPreferences(applicationContext).customAddonCollection){
            AMOAddonsProvider(
                    applicationContext,
                    client,
                    collectionUser = UserPreferences(applicationContext).customAddonCollectionUser,
                    collectionName = UserPreferences(applicationContext).customAddonCollectionName,
                    maxCacheAgeInMinutes = 0,
            )
        }
        else{
            AMOAddonsProvider(
                    applicationContext,
                    client,
                    collectionUser = BuildConfig.VERSION_CODE.toString(),
                    collectionName = "scw",
                    maxCacheAgeInMinutes = DAY_IN_MINUTES,
                    serverURL = "https://addons.smartcookieweb.com"
            )
        }
    }

    val supportedAddonsChecker by lazy {
        DefaultSupportedAddonsChecker(
                applicationContext, Frequency(
                1,
                TimeUnit.DAYS
        )
        )
    }

    val searchUseCases by lazy {
        SearchUseCases(store, tabsUseCases, sessionUseCases)
    }

    val defaultSearchUseCase by lazy {
        { searchTerms: String ->
            searchUseCases.defaultSearch.invoke(
                    searchTerms = searchTerms,
                    searchEngine = null,
                    parentSessionId = null
            )
        }
    }
    val appLinksUseCases by lazy { AppLinksUseCases(applicationContext) }

    val appLinksInterceptor by lazy {
        AppLinksInterceptor(
                applicationContext,
                launchInApp = { false }
        )
    }

    val fileUploadsDirCleaner: FileUploadsDirCleaner by lazy {
        FileUploadsDirCleaner(scope = applicationScope) { applicationContext.cacheDir }
    }

    internal fun newPreviewSession(): org.mozilla.geckoview.GeckoSession =
        browserCore.newPrivatePreviewSession()

    fun setSafetyMode(active: Boolean) {
        val prefs = UserPreferences(applicationContext)
        prefs.safetyMode = active
        browserCore.setJavaScriptPolicy(prefs.javaScriptEnabled, active)
    }

    private val trackingPolicy by lazy{
        if(UserPreferences(applicationContext).trackingProtection) EngineSession.TrackingProtectionPolicy.recommended()
        else EngineSession.TrackingProtectionPolicy.none()
    }

    val webAppManifestStorage by lazy { ManifestStorage(applicationContext) }
    internal val webAppShortcutManager by lazy { WebAppShortcutManager(
            applicationContext,
            client,
            webAppManifestStorage
    ) }
    val webAppUseCases by lazy { WebAppUseCases(applicationContext, store, webAppShortcutManager) }

    val tabsUseCases: TabsUseCases get() = coreStore.tabsUseCases
    internal val customTabsUseCases get() = coreStore.customTabsUseCases
    val downloadsUseCases: DownloadsUseCases by lazy { DownloadsUseCases(store, downloadFileUtils) }
    val contextMenuUseCases: ContextMenuUseCases by lazy { ContextMenuUseCases(store) }
}
