// SPDX-License-Identifier: Apache-2.0
package com.cookiejarapps.android.smartcookieweb.components.toolbar

import android.animation.ValueAnimator
import android.content.Context
import com.cookiejarapps.android.smartcookieweb.browser.JianSiteMode
import android.content.Intent
import android.content.res.ColorStateList
import android.content.res.Configuration
import android.graphics.Rect
import android.graphics.Typeface
import android.graphics.drawable.InsetDrawable
import android.graphics.drawable.LayerDrawable
import android.net.Uri
import android.text.TextUtils
import android.util.TypedValue
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.ViewGroup
import android.view.ViewTreeObserver
import android.view.WindowManager
import android.widget.AbsListView
import android.widget.BaseAdapter
import android.widget.ImageView
import android.widget.ImageButton
import android.widget.LinearLayout
import android.widget.ListView
import android.widget.TextView
import com.cookiejarapps.android.smartcookieweb.history.HistoryImages
import mozilla.components.browser.state.state.selectedOrDefaultSearchEngine
import cn.jianbrowser.core.siteConnection
import cn.jianbrowser.core.SiteConnection
import android.widget.Toast
import com.cookiejarapps.android.smartcookieweb.preferences.UserPreferences
import com.cookiejarapps.android.smartcookieweb.settings.ThemeChoice
import com.cookiejarapps.android.smartcookieweb.settings.JianNightMode
import androidx.appcompat.app.AlertDialog
import androidx.constraintlayout.widget.ConstraintLayout
import androidx.core.content.ContextCompat
import androidx.core.view.ViewCompat
import androidx.core.view.accessibility.AccessibilityNodeInfoCompat.AccessibilityActionCompat
import androidx.core.view.children
import androidx.core.view.updatePaddingRelative
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.lifecycleScope
import com.cookiejarapps.android.smartcookieweb.R
import com.cookiejarapps.android.smartcookieweb.BrowserActivity
import com.cookiejarapps.android.smartcookieweb.BuildConfig
import com.cookiejarapps.android.smartcookieweb.browser.spaces.showBrowseSpaces
import com.cookiejarapps.android.smartcookieweb.addons.JianAddon
import com.cookiejarapps.android.smartcookieweb.addons.JianScriptTools
import com.cookiejarapps.android.smartcookieweb.browser.JianWebAppUrl
import com.cookiejarapps.android.smartcookieweb.browser.bookmark.repository.BookmarkManager
import com.cookiejarapps.android.smartcookieweb.browser.bookmark.ui.BookmarkLibrary
import com.cookiejarapps.android.smartcookieweb.browser.bookmark.ui.AddBookmarkSiteDialog
import com.cookiejarapps.android.smartcookieweb.browser.shortcuts.ShortcutDatabase
import com.cookiejarapps.android.smartcookieweb.browser.shortcuts.ShortcutEntity
import com.cookiejarapps.android.smartcookieweb.downloads.JianDownloadsActivity
import com.cookiejarapps.android.smartcookieweb.offline.OfflineCapture
import com.cookiejarapps.android.smartcookieweb.offline.OfflinePackCollector
import com.cookiejarapps.android.smartcookieweb.offline.OfflineSiteToolbar
import com.cookiejarapps.android.smartcookieweb.offline.OfflineLibraryActivity
import com.cookiejarapps.android.smartcookieweb.offline.offlineCopySource
import com.cookiejarapps.android.smartcookieweb.offline.messageRes
import com.cookiejarapps.android.smartcookieweb.ext.components
import com.cookiejarapps.android.smartcookieweb.integration.ReaderAppearanceSection
import com.cookiejarapps.android.smartcookieweb.media.MediaSniffer
import com.cookiejarapps.android.smartcookieweb.media.VideoToolbar
import com.cookiejarapps.android.smartcookieweb.settings.activity.SettingsActivity
import com.cookiejarapps.android.smartcookieweb.utils.awaitPreviewBitmap
import com.cookiejarapps.android.smartcookieweb.utils.copyCleanLink
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.snackbar.Snackbar
import kotlin.math.roundToInt
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import mozilla.components.browser.engine.gecko.GeckoEngineView
import mozilla.components.browser.state.selector.findCustomTabOrSelectedTab
import mozilla.components.browser.state.state.BrowserState
import mozilla.components.browser.state.state.TabSessionState
import mozilla.components.browser.state.store.BrowserStore
import mozilla.components.browser.toolbar.BrowserToolbar
import mozilla.components.browser.toolbar.display.DisplayToolbar
import mozilla.components.concept.engine.EngineView
import mozilla.components.concept.toolbar.Toolbar
import mozilla.components.feature.tabs.toolbar.TabCounterToolbarButton
import mozilla.components.lib.state.ext.flow
import mozilla.components.lib.state.ext.flowScoped
import mozilla.components.support.base.feature.LifecycleAwareFeature
import org.mozilla.geckoview.GeckoView
import org.mozilla.geckoview.PanZoomController
import org.mozilla.geckoview.ScreenLength
import mozilla.components.browser.toolbar.R as BrowserToolbarResources
import mozilla.components.ui.tabcounter.R as TabCounterResources

/**
 * Five areas around the existing AC URL/security view. Invoke after the old default actions
 * are omitted. Reuses BrowserToolbarViewInteractor -> menu controller -> AC use cases.
 */
class JianBrowserChrome(
    private val context: Context,
    private val toolbar: BrowserToolbar,
    private val store: BrowserStore,
    private val owner: LifecycleOwner,
    private val interactor: BrowserToolbarViewInteractor,
    private val sessionId: String? = null,
    private val isHomePage: Boolean = false,
    private val pageEngineView: EngineView? = null,
) : LifecycleAwareFeature, DefaultLifecycleObserver {
    private var scope: CoroutineScope? = null
    private var toolbox: OpenToolbox? = null
    private var advancedPanel: JianAdvancedPanel? = null
    private var contextualKey: String? = null
    private var hiddenContextualKey: String? = null
    private var contextualSignature: List<Any?>? = null
    private var contextualKind: String? = null
    private val secondaryBar = JianSecondaryBar(toolbar, ::syncContextOverlays)
    private val offlineSiteToolbar = OfflineSiteToolbar(toolbar, secondaryBar) { currentSession as? TabSessionState }
    private val video = if (isHomePage || sessionId != null) null else VideoToolbar(toolbar,
        store.flow().map { it.findCustomTabOrSelectedTab(sessionId) as? TabSessionState }, secondaryBar, ::showAdvanced) {
        currentSession as? TabSessionState
    }
    private var historyLookup: Job? = null
    private var tabCounterView: View? = null
    private var lastTabCount: Pair<Boolean, Int>? = null
    private val addressBackground = toolbar.findViewById<View>(BrowserToolbarResources.id.mozac_browser_toolbar_background)
    private val addressOrigin = toolbar.findViewById<View>(BrowserToolbarResources.id.mozac_browser_toolbar_origin_view)
    private val defaultAddressPaddingEnd = addressOrigin?.paddingEnd ?: 0
    private var appliedAddressInset = -1
    private val addressLayoutListener = View.OnLayoutChangeListener { view, _, _, _, _, _, _, _, _ ->
        updateAddressSpacing(view.width)
    }
    private val activity = generateSequence(context) { (it as? android.content.ContextWrapper)?.baseContext }
        .filterIsInstance<BrowserActivity>().firstOrNull()
    private val panel = JianToolPanel(context,
        currentTools = { tools(store.state) },
        currentPageControls = ::pageControls,
        isPrivate = { privateMode },
        onVisibilityChanged = { _ -> toolbar.invalidateActions() },
        onSettings = { interactor.onBrowserToolbarMenuItemTapped(ToolbarMenu.Item.Settings) },
        onExit = {
            com.cookiejarapps.android.smartcookieweb.media.PreviewCache.clear(context)
            generateSequence(context) { (it as? android.content.ContextWrapper)?.baseContext }
                .filterIsInstance<android.app.Activity>().firstOrNull()?.finishAndRemoveTask()
        })
    private val currentSession get() = store.state.findCustomTabOrSelectedTab(sessionId)
    private val navigationHistory = JianTabNavigationHistory(context) { currentSession }
    private val translationMemory = activity?.let { ViewModelProvider(it)[JianTranslationMemory::class.java] }
        ?: JianTranslationMemory()
    private val translation = JianPageTranslation(toolbar, store, { context.components.engine }, translationMemory) { currentSession }
    private fun canReturnToHomeSource(state: BrowserState) = isHomePage && activity?.canReturnToJianHomeSource(state) == true

    private val back = NavigationAction(R.drawable.jian_chrome_chevron_back,
        label = { if (canReturnToHomeSource(store.state)) R.string.jian_home_return_to_page else R.string.jian_browser_back },
        enabled = { currentSession?.content?.canGoBack == true || canReturnToHomeSource(store.state) ||
            JianDownloadsActivity.canReturnFromSource(currentSession) },
        canHold = { currentSession?.content?.canGoBack == true },
        holdLabel = R.string.jian_tab_history_back,
        hold = { showNavigationHistory(forward = false) }) {
        if (sessionId != null || !JianDownloadsActivity.returnFromSource(activity)) {
            interactor.onBrowserToolbarMenuItemTapped(ToolbarMenu.Item.Back(false))
        }
    }
    private val advanced = NavigationAction(R.drawable.jian_chrome_advanced,
        { R.string.jian_advanced_title }, { activity != null && sessionId == null },
        holdLabel = R.string.jian_advanced_more, hold = ::showAdvanced,
        active = { when (currentQuickAction()) {
            AdvancedQuickAction.PANEL -> false
            else -> true
        } },
        dynamicIcon = ::advancedIcon,
        dynamicDescription = ::advancedDescription,
        badgeCount = ::advancedBadgeCount,
        clickSignature = ::advancedClickSignature) { clickAdvanced() }

    private fun canShowToolbox(): Boolean = !isHomePage &&
        (currentSession as? TabSessionState)?.let {
            !it.engineState.crashed && JianPageTranslation.isWebPage(it.content.url)
        } == true

    private fun currentQuickAction(): AdvancedQuickAction {
        val tab = currentSession as? TabSessionState
        val regular = sessionId == null && activity != null
        val normal = regular && !isHomePage && tab != null && !tab.engineState.crashed
        val playing = normal && !privateMode && (video?.detectionFor(tab)?.playingCount ?: 0) > 0
        val reading = normal && tab?.readerState?.active == true
        val readerAvailable = normal && tab?.content?.loading == false && tab.readerState.readerable
        val collector = context.components.offlinePackCollector
        val collecting = regular && !privateMode && collector.state.value != null
        val offlineSite = normal && !privateMode && context.components.offlineCapture.siteBridge?.siteFor(tab) != null
        return advancedQuickAction(playing, reading, readerAvailable, collecting, offlineSite)
    }

    private fun advancedBadgeCount(): Int? = if (sessionId == null && activity != null && !privateMode)
        context.components.offlinePackCollector.state.value?.count else null

    private fun advancedClickSignature(): Any {
        val tab = currentSession
        val action = currentQuickAction()
        return listOf(action, tab?.id, tab?.content?.url, tab?.content?.loadRequest,
            if (action == AdvancedQuickAction.OFFLINE_STOP && !privateMode)
                context.components.offlinePackCollector.state.value?.pack?.id else null)
    }

    private fun advancedIcon(): Int = when (currentQuickAction()) {
        AdvancedQuickAction.PANEL -> R.drawable.jian_chrome_advanced
        AdvancedQuickAction.VIDEO -> R.drawable.jian_chrome_advanced_video
        AdvancedQuickAction.READER_ENTER -> R.drawable.jian_chrome_reader
        AdvancedQuickAction.READER_EXIT -> R.drawable.jian_chrome_reader_active
        AdvancedQuickAction.OFFLINE_SITE -> if (context.components.offlineCapture.siteBridge?.siteFor(currentSession as? TabSessionState)?.online == true)
            R.drawable.jian_chrome_site_online else R.drawable.jian_chrome_site_offline
        AdvancedQuickAction.OFFLINE_STOP -> R.drawable.jian_chrome_archive
    }

    private fun advancedDescription(): String {
        val label = context.getString(when (currentQuickAction()) {
            AdvancedQuickAction.PANEL -> R.string.jian_advanced_title
            AdvancedQuickAction.VIDEO -> R.string.jian_advanced_quick_video
            AdvancedQuickAction.READER_ENTER -> R.string.jian_browser_reader
            AdvancedQuickAction.READER_EXIT -> R.string.jian_browser_exit_reader
            AdvancedQuickAction.OFFLINE_SITE -> R.string.jian_offline_site_tools
            AdvancedQuickAction.OFFLINE_STOP -> R.string.jian_offline_pack_stop
        })
        return advancedBadgeCount()?.let { context.getString(R.string.jian_advanced_quick_count, label, it) } ?: label
    }

    private fun clickAdvanced() {
        val tab = currentSession as? TabSessionState
        when (currentQuickAction()) {
            AdvancedQuickAction.VIDEO -> video?.openPlaying()
            AdvancedQuickAction.READER_ENTER, AdvancedQuickAction.READER_EXIT ->
                tab?.let { interactor.onBrowserToolbarMenuItemTapped(ToolbarMenu.Item.ReaderMode(it.id)) }
            AdvancedQuickAction.OFFLINE_SITE -> offlineSiteToolbar.toggle()
            AdvancedQuickAction.OFFLINE_STOP -> activity?.takeUnless { privateMode }?.let {
                context.components.offlinePackCollector.stop(it)
            }
            AdvancedQuickAction.PANEL -> showAdvanced()
        }
    }

    private fun advancedRows(): List<JianAdvancedPanel.Row> {
        val tab = currentSession as? TabSessionState
        val host = activity
        val regular = sessionId == null && host != null
        val normalPage = regular && !isHomePage && tab != null && !tab.engineState.crashed
        val isPrivate = privateMode
        val sniffer = video
        val canVideo = normalPage && !isPrivate && tab != null && sniffer != null && MediaSniffer.canOpen(tab)
        val detection = if (canVideo) sniffer?.detectionFor(tab) else null
        val enabled = canVideo && context.components.mediaSniffer.enabled.value
        val videos = detection?.count ?: 0
        val videoStatus = when {
            isPrivate -> context.getString(R.string.jian_advanced_unavailable_private)
            !canVideo -> context.getString(R.string.jian_advanced_video_unavailable)
            !enabled && detection?.phase == VideoToolbar.DetectionPhase.PROTECTED ->
                context.getString(R.string.jian_advanced_video_protected)
            !enabled && (detection?.playingCount ?: 0) > 0 ->
                context.getString(R.string.jian_advanced_video_light_playing, detection?.playingCount ?: 0)
            !enabled -> context.getString(R.string.jian_advanced_video_disabled)
            detection == null || detection.phase == VideoToolbar.DetectionPhase.SCANNING -> context.getString(R.string.jian_advanced_video_scanning)
            detection.phase == VideoToolbar.DetectionPhase.PROTECTED -> context.getString(R.string.jian_advanced_video_protected)
            detection.phase == VideoToolbar.DetectionPhase.UNAVAILABLE -> context.getString(R.string.jian_advanced_video_unavailable)
            detection.playingCount > 0 -> context.getString(R.string.jian_advanced_video_playing, detection.playingCount)
            videos > 0 -> context.getString(R.string.jian_advanced_video_found, videos)
            else -> context.getString(R.string.jian_advanced_video_none)
        }
        val videoAction = if (!enabled) JianAdvancedPanel.Action(
            context.getString(R.string.jian_advanced_video_enable), canVideo, close = false) {
            if (canVideo && !context.components.mediaSniffer.enabled.value) sniffer?.toggle(showFeedback = false)
        } else JianAdvancedPanel.Action(context.getString(R.string.jian_advanced_video_open), canVideo) {
            sniffer?.open()
        }
        val videoStop = if (enabled) JianAdvancedPanel.Action(
            context.getString(R.string.jian_advanced_video_disable), true, close = false) {
            if (context.components.mediaSniffer.enabled.value) sniffer?.toggle(showFeedback = false)
        } else null

        val reading = normalPage && tab?.readerState?.active == true
        val canRead = normalPage && (reading || tab?.readerState?.readerable == true)
        val readerStatus = context.getString(when {
            reading -> R.string.jian_advanced_reader_active
            canRead -> R.string.jian_advanced_reader_available
            else -> R.string.jian_advanced_reader_unavailable
        })
        val readerAction = JianAdvancedPanel.Action(context.getString(
            if (reading) R.string.jian_browser_exit_reader else R.string.jian_browser_reader), canRead) {
            if (canRead && tab != null) interactor.onBrowserToolbarMenuItemTapped(ToolbarMenu.Item.ReaderMode(tab.id))
        }

        val collector = context.components.offlinePackCollector
        val collecting = if (regular && !isPrivate) collector.state.value else null
        val canCollect = regular && !isPrivate && (collecting != null ||
            normalPage && collector.canStart(tab, offlineCollectionTaskId()))
        val offlineStatus = when {
            isPrivate -> context.getString(R.string.jian_advanced_unavailable_private)
            collecting != null -> context.getString(collecting.phase.messageRes(), collecting.count)
            canCollect -> context.getString(R.string.jian_advanced_offline_idle)
            else -> context.getString(R.string.jian_advanced_offline_unavailable)
        }
        val offlineAction = JianAdvancedPanel.Action(context.getString(
            if (collecting == null) R.string.jian_offline_pack_start else R.string.jian_offline_pack_stop), canCollect) {
            if (host != null && !privateMode) {
                if (collecting != null) {
                    if (collector.state.value?.pack?.id == collecting.pack.id) collector.stop(host)
                } else startOfflinePack(tab, null)
            }
        }
        val offlineSecondary = if (collecting != null) JianAdvancedPanel.Action(
            context.getString(R.string.jian_offline_pack_open), true) {
            if (host != null && !privateMode && collector.state.value?.pack?.id == collecting.pack.id)
                host.startActivity(OfflineLibraryActivity.packIntent(host, collecting.pack.id))
        } else if (canCollect) JianAdvancedPanel.Action(
            context.getString(R.string.jian_offline_pack_continue), true) { chooseOfflinePack(tab) } else null

        val site = context.components.offlineCapture.siteBridge?.siteFor(tab)
        val siteRows = if (normalPage && !isPrivate && site != null) listOf(
            JianAdvancedPanel.Row("site", context.getString(R.string.jian_offline_site_tools),
                context.getString(if (site.online) R.string.jian_offline_site_online else R.string.jian_offline_site_local),
                if (site.online) R.drawable.jian_chrome_site_online else R.drawable.jian_chrome_site_offline,
                true, JianAdvancedPanel.Action(context.getString(R.string.jian_offline_site_open_bar), true) {
                    if (!offlineSiteToolbar.isShowing) offlineSiteToolbar.toggle()
                })
        ) else emptyList()

        return siteRows + listOf(
            JianAdvancedPanel.Row("video", context.getString(R.string.jian_advanced_video), videoStatus,
                R.drawable.jian_chrome_advanced_video, videos > 0, videoAction, videoStop),
            JianAdvancedPanel.Row("reader", context.getString(R.string.jian_browser_reader), readerStatus,
                if (reading) R.drawable.jian_chrome_reader_active else R.drawable.jian_chrome_reader,
                reading, readerAction, if (reading && tab != null) JianAdvancedPanel.Action(
                    context.getString(R.string.jian_secondary_appearance), true) {
                    hiddenContextualKey = null
                    refreshContextualBar()
                    interactor.onBrowserToolbarMenuItemTapped(ToolbarMenu.Item.ReaderAppearance(tab.id))
                } else null),
            JianAdvancedPanel.Row("offline", context.getString(R.string.jian_advanced_offline), offlineStatus,
                R.drawable.jian_chrome_archive, collecting != null, offlineAction, offlineSecondary),
        ).filter { it.key != "reader" || canRead }.sortedBy { row ->
            when {
                row.key == "reader" && reading -> 0
                row.key == "offline" && collecting != null -> 1
                row.key == "video" && videos > 0 -> 2
                row.key == "reader" -> 3
                else -> 4
            }
        }
    }

    private fun showAdvanced() {
        if (activity == null || sessionId != null || activity.isFinishing || activity.isDestroyed) return
        if (advancedPanel?.isShowing == true) {
            advancedPanel?.dismiss()
            advancedPanel = null
            return
        }
        panel.dismiss()
        toolbox?.dialog?.dismiss()
        video?.dismiss()
        advancedPanel = JianAdvancedPanel(context, { privateMode }, ::advancedRows).also { it.show() }
    }

    private fun syncContextOverlays() {
        if (sessionId != null || isHomePage || activity == null) return
        val visible = secondaryBar.contextualVisible
        context.components.offlinePackCollector.setSecondaryVisible(this, visible && contextualKind == "collect")
        (currentSession as? TabSessionState)?.let { tab ->
            interactor.onBrowserToolbarMenuItemTapped(ToolbarMenu.Item.ReaderSecondaryVisible(tab.id,
                visible && contextualKind == "reader"))
        }
    }

    /** Reader and collector use the same compact strip as explicit offline-site and video actions. */
    private fun refreshContextualBar() {
        val tab = currentSession as? TabSessionState
        val host = activity
        val regular = sessionId == null && host != null && !isHomePage && !privateMode && tab != null &&
            !tab.engineState.crashed
        val reader = regular && tab?.readerState?.active == true
        val collector = context.components.offlinePackCollector
        val collecting = if (regular) collector.state.value else null
        val key = when {
            reader -> "reader:" + tab?.id
            collecting != null -> "collect:" + collecting.pack.id
            else -> null
        }
        if (key != contextualKey) {
            contextualKey = key
            hiddenContextualKey = null
            contextualSignature = null
        }
        if (key == null || hiddenContextualKey == key) {
            contextualKind = null
            contextualSignature = null
            secondaryBar.setContextual(null)
            syncContextOverlays()
            return
        }
        val signature = listOf(key, collecting?.phase, collecting?.count, tab?.id, tab?.content?.url)
        if (signature == contextualSignature) { syncContextOverlays(); return }
        contextualSignature = signature
        fun action(label: Int, icon: Int, accent: Boolean = false, run: () -> Unit) =
            JianCompactFeatureBar.Action(context.getString(label), icon, accent = accent) {
                if (contextualSignature == signature && contextualKey == key && !privateMode) run()
            }
        val view = if (reader && tab != null) {
            contextualKind = "reader"
            fun appearance(section: ReaderAppearanceSection = ReaderAppearanceSection.ALL) {
                if ((currentSession as? TabSessionState)?.let { it.id == tab.id && it.readerState.active } == true)
                    interactor.onBrowserToolbarMenuItemTapped(ToolbarMenu.Item.ReaderAppearance(tab.id, section))
            }
            JianCompactFeatureBar.create(context, R.drawable.jian_chrome_reader_active,
                context.getString(R.string.jian_secondary_reader), context.getString(R.string.jian_secondary_reader_detail),
                listOf(
                    action(R.string.jian_secondary_font, R.drawable.jian_chrome_font) { appearance(ReaderAppearanceSection.FONT) },
                    action(R.string.jian_secondary_theme, R.drawable.jian_chrome_night) { appearance(ReaderAppearanceSection.THEME) },
                    action(R.string.jian_secondary_exit, R.drawable.jian_chrome_reader, accent = true) {
                        interactor.onBrowserToolbarMenuItemTapped(ToolbarMenu.Item.ReaderMode(tab.id))
                    }), context.getString(R.string.jian_secondary_close),
                onStatus = { appearance() }) {
                    hiddenContextualKey = key; refreshContextualBar()
                }
        } else if (collecting != null && host != null) {
            contextualKind = "collect"
            val title = when (collecting.phase) {
                OfflinePackCollector.Phase.WAITING -> R.string.jian_secondary_collect_wait
                OfflinePackCollector.Phase.SAVING -> R.string.jian_secondary_collect_save
                OfflinePackCollector.Phase.COLLECTING -> R.string.jian_secondary_collecting
                OfflinePackCollector.Phase.OUTSIDE -> R.string.jian_secondary_collect_outside
                OfflinePackCollector.Phase.PAUSED -> R.string.jian_secondary_collect_pause
                OfflinePackCollector.Phase.FULL -> R.string.jian_secondary_collect_full
                OfflinePackCollector.Phase.UNAVAILABLE -> R.string.jian_secondary_collect_unavailable
            }
            fun openPack() {
                if (!privateMode && collector.state.value?.pack?.id == collecting.pack.id)
                    host.startActivity(OfflineLibraryActivity.packIntent(host, collecting.pack.id))
            }
            JianCompactFeatureBar.create(context, R.drawable.jian_chrome_archive,
                context.getString(title), context.getString(R.string.jian_secondary_saved_count, collecting.count),
                listOf(
                    action(R.string.jian_secondary_stop, R.drawable.jian_chrome_secondary_stop, accent = true) {
                        if (collector.state.value?.pack?.id == collecting.pack.id) collector.stop(host)
                    },
                    action(R.string.jian_secondary_view, R.drawable.jian_chrome_folder) { openPack() },
                    action(R.string.jian_secondary_more, R.drawable.jian_chrome_more) { showAdvanced() }),
                context.getString(R.string.jian_secondary_close),
                onStatus = { openPack() }) {
                    hiddenContextualKey = key; refreshContextualBar()
                }
        } else null
        secondaryBar.setContextual(view)
        syncContextOverlays()
    }

    private fun refreshAdvanced() {
        toolbar.invalidateActions()
        offlineSiteToolbar.refresh()
        refreshContextualBar()
        advancedPanel?.let { opened ->
            if (opened.isShowing) opened.refresh() else advancedPanel = null
        }
    }

    private fun pageControls(): List<JianToolPanel.Tool> {
        val page = currentSession
        val usable = !isHomePage && page != null && !page.engineState.crashed
        val canForward = page != null && !page.engineState.crashed && page.content.canGoForward
        return listOf(
            JianToolPanel.Tool("forward", context.getString(R.string.jian_browser_forward),
                R.drawable.jian_chrome_chevron_forward, enabled = canForward,
                longActionLabel = R.string.jian_tab_history_forward,
                longAction = { showNavigationHistory(forward = true) }) {
                interactor.onBrowserToolbarMenuItemTapped(ToolbarMenu.Item.Forward(false))
            },
            reloadTool(usable && page?.content?.loading == true, enabled = usable),
        )
    }
    private val tabs = object : TabCounterToolbarButton(
        lifecycleOwner = owner,
        showTabs = interactor::onTabCounterClicked,
        store = store,
        showMaskInPrivateMode = false
    ) {
        override fun createView(parent: ViewGroup): View = super.createView(parent).apply {
            tabCounterView = this
            lastTabCount = null
            updateTabCounterAccessibility(store.state)
            background = actionFeedback(context)
            if (sessionId == null && activity != null) {
                setOnLongClickListener {
                    activity.openJianTab()
                    true
                }
            }
            minimumWidth = JianChromeStyle.dp(context, 48)
            minimumHeight = JianChromeStyle.dp(context, 48)
            stateListAnimator = null
            elevation = 0f
            val ink = context.getColor(R.color.jian_browser_ink)
            findViewById<ImageView>(TabCounterResources.id.counter_box)?.apply {
                importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
                contentDescription = null
                imageTintList = ColorStateList.valueOf(ink)
                layoutParams = layoutParams.apply {
                    width = JianChromeStyle.dp(context, ACTION_ICON_SIZE)
                    height = width
                }
            }
            findViewById<TextView>(TabCounterResources.id.counter_text)?.apply {
                importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
                setTextColor(ink)
                includeFontPadding = false
                gravity = Gravity.CENTER
                maxLines = 1
                val frontPageInterior = JianChromeStyle.dp(context, 15)
                layoutParams = (layoutParams as ViewGroup.MarginLayoutParams).apply {
                    width = frontPageInterior
                    height = frontPageInterior
                    bottomMargin = 0
                }
                val minimumSize = JianChromeStyle.dp(context, 8)
                val preferredSize = textSize.roundToInt().coerceAtLeast(minimumSize + 1)
                setAutoSizeTextTypeUniformWithConfiguration(minimumSize, preferredSize, 1, TypedValue.COMPLEX_UNIT_PX)
                val frontPageOffset = ACTION_ICON_SIZE / 24f * resources.displayMetrics.density
                translationX = -frontPageOffset
                translationY = frontPageOffset
            }
        }
    }

    private fun updateTabCounterAccessibility(state: BrowserState) {
        val view = tabCounterView ?: return
        val privateGroup = state.findCustomTabOrSelectedTab(sessionId)?.content?.private ?: privateMode
        val count = state.tabs.count { it.content.private == privateGroup }
        val previous = lastTabCount
        lastTabCount = privateGroup to count
        if (previous != null && previous.first == privateGroup && previous.second != count) {
            val number = view.findViewById<TextView>(TabCounterResources.id.counter_text)
            number?.animate()?.cancel()
            if (number != null && number.isAttachedToWindow && ValueAnimator.areAnimatorsEnabled()) {
                number.alpha = .55f
                number.scaleX = .84f
                number.scaleY = .84f
                number.animate().alpha(1f).scaleX(1f).scaleY(1f).setDuration(180).start()
            } else if (number != null) {
                number.alpha = 1f
                number.scaleX = 1f
                number.scaleY = 1f
            }
        }
        val label = context.getString(if (privateGroup) R.string.jian_browser_private_tabs else R.string.jian_browser_tabs, count)
        if (label == view.contentDescription && label == view.tooltipText) return
        view.contentDescription = label
        view.tooltipText = view.contentDescription
        if (sessionId == null && activity != null) {
            ViewCompat.replaceAccessibilityAction(view, AccessibilityActionCompat.ACTION_LONG_CLICK,
                context.getString(if (privateGroup) R.string.jian_tabs_new_private_tab else R.string.jian_tabs_new_tab)
            ) { host, _ -> host.performLongClick() }
        }
    }
    private val menu = NavigationAction(R.drawable.jian_chrome_menu,
        { R.string.jian_browser_tools }, { true },
        activeIcon = R.drawable.jian_chrome_menu_close,
        active = { panel.isShowing },
        activeLabel = "收起菜单") {
        if (panel.isShowing) panel.dismiss() else panel.showTools(tools(store.state))
    }
    private val home = NavigationAction(R.drawable.ic_home, { R.string.jian_browser_home }, { true }) {
        interactor.onBrowserToolbarMenuItemTapped(ToolbarMenu.Item.Home)
    }
    private val shield get() = toolbar.findViewById<android.widget.ImageView>(
        BrowserToolbarResources.id.mozac_browser_toolbar_site_info_indicator)

    private fun updateShield() {
        val status = if (isHomePage) null else currentSession?.siteConnection()?.status
        val (icon, description) = when (status) {
            SiteConnection.Status.VERIFIED -> R.drawable.jian_chrome_shield to "三级，HTTPS 连接已验证"
            SiteConnection.Status.UNENCRYPTED, SiteConnection.Status.UNVERIFIED ->
                R.drawable.jian_shield_warning to "一级，连接未加密或验证失败"
            else -> R.drawable.jian_shield_unknown to if (isHomePage) "连接安全说明" else "二级，连接待确认"
        }
        shield?.apply {
            setImageResource(icon)
            contentDescription = description
        }
    }

    private fun explainSafety() {
        MaterialAlertDialogBuilder(context).setTitle("连接与安全模式")
            .setMessage("盾牌只表示连接状态，不能判断网页内容是否可信。\n\n✓  三级 · HTTPS 已验证\n—  二级 · 连接待确认\n!  一级 · 未加密或验证失败\n\n安全模式对所有标签生效，限制网页脚本、弹窗、脚本自动跨站跳转和外部应用唤起。视频、登录可能无法使用。切换会刷新当前网页，其他已打开的网页请刷新后再使用。")
            .setPositiveButton(android.R.string.ok, null).show()
    }

    private var wideHomeVisible = false
    private val windowListener = View.OnLayoutChangeListener { _, _, _, _, _, _, _, _, _ -> updatePageActions() }

    private fun updatePageActions() {
        val showHome = !isHomePage && sessionId == null && currentSession != null &&
            toolbar.resources.getBoolean(R.bool.jian_wide_window) &&
            toolbar.width >= JianChromeStyle.dp(context, 560)
        if (showHome == wideHomeVisible) return
        wideHomeVisible = showHome
        if (showHome) toolbar.addNavigationAction(home) else toolbar.removeNavigationAction(home)
        toolbar.invalidateActions()
    }

    init {
        toolbar.display.menuBuilder = null
        toolbar.display.menuController = null
        toolbar.addNavigationAction(back)
        toolbar.addNavigationAction(advanced)
        toolbar.addOnLayoutChangeListener(windowListener)
        toolbar.addBrowserAction(tabs)
        toolbar.addBrowserAction(menu)
        toolbar.elevation = 0f
        toolbar.setBackgroundColor(JianChromeStyle.color(context, R.color.jian_browser_surface))
        updateAddressSpacing(addressBackground?.takeIf { it.isLaidOut }?.width)
        addressBackground?.addOnLayoutChangeListener(addressLayoutListener)
        val ink = JianChromeStyle.color(context, R.color.jian_browser_ink)
        val muted = JianChromeStyle.color(context, R.color.jian_browser_muted)
        toolbar.display.colors = toolbar.display.colors.copy(text = ink, title = ink, hint = muted,
            menu = ink, siteInfoIconSecure = ink, siteInfoIconInsecure = ink, emptyIcon = muted)
        toolbar.display.indicators = listOf(DisplayToolbar.Indicators.SECURITY,
            DisplayToolbar.Indicators.EMPTY, DisplayToolbar.Indicators.HIGHLIGHT)
        if (isHomePage) {
            toolbar.display.indicators = listOf(DisplayToolbar.Indicators.EMPTY)
            toolbar.findViewById<View>(BrowserToolbarResources.id.mozac_browser_toolbar_empty_indicator)?.apply {
                importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_YES
                contentDescription = "连接安全说明"
                isFocusable = true
                setOnClickListener { explainSafety() }
            }
            toolbar.findViewById<TextView>(R.id.mozac_browser_toolbar_url_view)?.apply {
                setCompoundDrawablesRelativeWithIntrinsicBounds(0,0,R.drawable.jian_chrome_search,0)
                compoundDrawableTintList = ColorStateList.valueOf(muted)
            }
            toolbar.url = ""
            toolbar.display.hint = "搜索"
            toolbar.display.icons = toolbar.display.icons.copy(
                emptyIcon = ContextCompat.getDrawable(context, R.drawable.jian_shield_unknown))
            toolbar.display.onUrlClicked = {
                interactor.onBrowserToolbarClicked()
                false
            }
        }
        // AC's action containers already allocate 48dp; its nested site button defaults to 40dp.
        toolbar.findViewById<View>(BrowserToolbarResources.id.mozac_browser_toolbar_site_info_indicator)?.apply {
            contentDescription = context.getString(R.string.jian_site_information)
            layoutParams = (layoutParams as ConstraintLayout.LayoutParams).apply {
                width = JianChromeStyle.dp(context, 48)
                height = JianChromeStyle.dp(context, 48)
                topMargin = JianChromeStyle.dp(context, 4)
            }
        }
        owner.lifecycle.addObserver(this)
    }

    private fun updateAddressSpacing(width: Int?) {
        val fullInset = JianChromeStyle.dp(context, 8)
        val horizontalInset = when {
            width == null || width >= JianChromeStyle.dp(context, 144) -> fullInset
            width >= JianChromeStyle.dp(context, 120) -> JianChromeStyle.dp(context, 4)
            else -> 0
        }
        if (appliedAddressInset == horizontalInset) return
        appliedAddressInset = horizontalInset

        val verticalInset = JianChromeStyle.dp(context, 2)
        val fill = context.getColor(R.color.jian_browser_address)
        toolbar.display.setUrlBackground(InsetDrawable(JianChromeStyle.shape(context, fill, 18),
            horizontalInset, verticalInset, horizontalInset, verticalInset))
        val padding = horizontalInset + JianChromeStyle.dp(context, 4)
        addressOrigin?.updatePaddingRelative(
            end = if (horizontalInset == fullInset) maxOf(padding, defaultAddressPaddingEnd) else padding,
        )
    }

    override fun start() {
        if (scope != null) return
        scope = store.flowScoped(dispatcher = Dispatchers.Main) { flow ->
            flow.map { state ->
                val tab = state.findCustomTabOrSelectedTab(sessionId)
                listOf(state.search.selectedOrDefaultSearchEngine?.id,tab?.id, state.tabs.size, tab?.content?.canGoBack, tab?.content?.canGoForward,
                    tab?.content?.loading, tab?.content?.url, tab?.content?.private, tab?.content?.desktopMode,
                    (tab as? TabSessionState)?.readerState,
                    tab?.translationsState, tab?.translationsState?.translationEngineState?.let(System::identityHashCode),
                    tab?.engineState?.engineSession, tab?.engineState?.crashed,
                    tab?.content?.history, tab?.content?.loadRequest,
                    tab?.extensionState, state.extensions, tab?.content?.webAppManifest, tab?.content?.securityInfo,
                    canReturnToHomeSource(state))
            }.distinctUntilChanged().collect {
                if (!isHomePage && translationMemory.enabled && !translation.isAutoEnabled) scope?.let(translation::open)
                schedulePreview()
                translation.onSessionChanged(currentSession)
                navigationHistory.invalidate()
                updatePageActions()
                updateTabCounterAccessibility(store.state)
                toolbar.invalidateActions()
                toolbar.post { updateShield() }
                if (panel.isShowing) panel.updateTools(tools(store.state))
                toolbox?.refresh?.invoke()
                advancedPanel?.refresh()
                offlineSiteToolbar.refresh()
                refreshContextualBar()
            }
        }
        if (!isHomePage && sessionId == null) {
            scope?.launch {
                store.flow().map { state ->
                    state.findCustomTabOrSelectedTab(sessionId)?.content?.let { content ->
                        if (content.private || content.loading) null else content.icon?.let { content.url to it }
                    }
                }.distinctUntilChanged().collect { page ->
                    page?.let { (url, icon) -> savePageIcon(url, icon) }
                }
            }
        }
        scope?.let { video?.start(it); offlineSiteToolbar.start(it) }
        scope?.launch { context.components.offlineCapture.siteState.collect { refreshAdvanced() } }
        video?.let { controller ->
            scope?.launch { controller.detectionState.collect { refreshAdvanced() } }
        }
        if (activity != null && sessionId == null) {
            scope?.launch {
                context.components.offlinePackCollector.state.collect {
                    refreshAdvanced()
                    if (panel.isShowing) panel.updateTools(tools(store.state))
                }
            }
        }
        // The sniffer owns a StateFlow independent of BrowserStore.
        scope?.launch {
            context.components.mediaSniffer.enabled.collect {
                refreshAdvanced()
                if (panel.isShowing) panel.updateTools(tools(store.state))
                toolbox?.refresh?.invoke()
            }
        }
        if (video != null) scope?.launch {
            context.components.mediaSniffer.videoEvents.collect { event ->
                val tab = currentSession
                if (event.action == "toolbox" && toolbar.hasWindowFocus() && toolbar.isShown &&
                    event.session === tab?.engineState?.engineSession && event.url == tab?.content?.url) showToolbox()
            }
        }
        if (!isHomePage && translationMemory.enabled) scope?.let(translation::open)
        toolbar.invalidateActions()
    }

    override fun stop() {
        previewKey = null
        scope?.cancel()
        scope = null
        video?.stop()
        offlineSiteToolbar.stop()
        contextualKind = null
        contextualSignature = null
        secondaryBar.clear()
        syncContextOverlays()
        dismissMenu()
        translation.detach()
    }

    fun dismissMenu() {
        advancedPanel?.dismiss()
        advancedPanel = null
        panel.dismiss()
        historyLookup?.cancel()
        historyLookup = null
        navigationHistory.dismiss()
        toolbox?.dialog?.dismiss()
        toolbox = null
        video?.dismiss()
    }

    override fun onStart(owner: LifecycleOwner) = start()

    override fun onStop(owner: LifecycleOwner) = stop()

    override fun onDestroy(owner: LifecycleOwner) {
        stop()
        addressBackground?.removeOnLayoutChangeListener(addressLayoutListener)
        toolbar.removeOnLayoutChangeListener(windowListener)
        if (wideHomeVisible) toolbar.removeNavigationAction(home)

        toolbar.removeNavigationAction(back)
        toolbar.removeNavigationAction(advanced)
        toolbar.removeBrowserAction(tabs)
        toolbar.removeBrowserAction(menu)
        tabCounterView = null
        lastTabCount = null
        owner.lifecycle.removeObserver(this)
    }

    private val privateMode get() = currentSession?.content?.private ?: (activity?.isJianPrivateMode == true)

    private fun item(key: String, label: Int, icon: Int, action: ToolbarMenu.Item) =
        JianToolPanel.Tool(key, context.getString(label), icon) {
            interactor.onBrowserToolbarMenuItemTapped(action)
        }

    private fun reloadTool(loading: Boolean, enabled: Boolean = true) =
        JianToolPanel.Tool("reload", if (loading) "停止加载" else "刷新网页",
            if (loading) R.drawable.jian_chrome_stop_active else R.drawable.jian_chrome_reload,
            enabled = enabled, selected = loading, toggle = true, keepOpenOnToggle = true,
            layoutLabel = "停止加载") {
            interactor.onBrowserToolbarMenuItemTapped(
                if (loading) ToolbarMenu.Item.Stop else ToolbarMenu.Item.Reload(false))
        }

    private fun bookmarkTool(key: String, tab: TabSessionState?, enabled: Boolean): JianToolPanel.Tool {
        // Never inspect the user's bookmarks for an ineligible or private tab.
        val saved = tab != null && !isHomePage && !privateMode && !tab.content.private &&
            canBookmark(tab.content.url) && BookmarkManager.getInstance(context).isBookmarked(tab.content.url)
        return JianToolPanel.Tool(key, if (saved) "已收藏" else "收藏书签",
            if (saved) R.drawable.jian_chrome_bookmark_saved else R.drawable.jian_chrome_bookmark_add,
            enabled = enabled, selected = saved, layoutLabel = "收藏书签") {
            tab?.let { saveBookmark(it.id, it.content.url) }
        }
    }

    private fun snifferTool(tab: TabSessionState?, enabled: Boolean, keepOpen: Boolean): JianToolPanel.Tool {
        val active = context.components.mediaSniffer.enabled.value
        return JianToolPanel.Tool("web-video", "视频嗅探",
            if (active) R.drawable.jian_chrome_sniffer_on else R.drawable.jian_chrome_sniffer_off,
            enabled = enabled && tab != null && video != null && MediaSniffer.canOpen(tab),
            selected = active, toggle = true, keepOpenOnToggle = keepOpen, layoutLabel = "视频嗅探",
            longAction = if (active) ({ video?.open() }) else null,
            longActionLabel = R.string.jian_view_resources) { video?.toggle(showFeedback = !keepOpen) }
    }

    private fun tools(state: BrowserState): List<JianToolPanel.Tool> {
        val tab = state.findCustomTabOrSelectedTab(sessionId) as? TabSessionState
        val webpage = !isHomePage && tab != null && JianPageTranslation.isWebPage(tab.content.url)
        val host = tab?.let { JianSiteMode.host(it.content.url) }
        val canTranslate = webpage && tab?.readerState?.active == false
        val translated = canTranslate && tab?.translationsState?.isTranslated == true
        val autoTranslating = canTranslate && translation.isAutoEnabled
        val translationMode = jianTranslationMenuMode(canTranslate, autoTranslating, translated)
        val desktop = webpage && tab?.content?.desktopMode == true
        val landscape = context.resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE
        val adsEnabled = !privateMode && webpage && state.extensions[JianAddon.BlockAds.id]?.enabled == true
        val preferences = UserPreferences(context)
        val night = JianNightMode.dark(context)
        val quick = if (sessionId != null || activity == null) emptyList() else listOfNotNull(
            JianToolPanel.Tool("safety", "安全模式",
                if (preferences.safetyMode) R.drawable.jian_chrome_safety_on else R.drawable.jian_chrome_safety_off,
                selected = preferences.safetyMode, toggle = true, keepOpenOnToggle = true,
                layoutLabel = "安全模式", longAction = ::explainSafety,
                longActionLabel = R.string.jian_site_information) {
                val active = !preferences.safetyMode
                context.components.setSafetyMode(active)
                if (webpage) interactor.onBrowserToolbarMenuItemTapped(ToolbarMenu.Item.Reload(false))
                if (active) Toast.makeText(context, "安全模式已开，限制脚本和外部唤起。其他页面请刷新，视频和登录可能受影响", Toast.LENGTH_LONG).show()
            },
            JianToolPanel.Tool("night", "夜间模式",
                if (night) R.drawable.jian_chrome_night_active else R.drawable.jian_chrome_sun,
                selected = night, toggle = true, layoutLabel = "夜间模式",
                longActionLabel = R.string.jian_night_settings, longAction = { JianNightMode.show(context) }) {
                JianNightMode.choose(context, if (night) ThemeChoice.LIGHT else ThemeChoice.DARK)
            },
            JianToolPanel.Tool("mark-ad", "标记广告", R.drawable.jian_chrome_mark,
                enabled = webpage && tab != null && MediaSniffer.canOpen(tab)) {
                if (tab != null) scope?.launch {
                    if (!context.components.mediaSniffer.markAd(tab) { currentSession as? TabSessionState }) {
                        Toast.makeText(context, "此页面暂时无法标记，请刷新后重试", Toast.LENGTH_SHORT).show()
                    }
                }
            },
            snifferTool(tab, enabled = true, keepOpen = true),
            JianToolPanel.Tool("block-ads", "广告拦截",
                if (adsEnabled) R.drawable.jian_chrome_adblock_on else R.drawable.jian_chrome_adblock_off,
                enabled = !privateMode && webpage && tab?.readerState?.active == false,
                longAction = { JianScriptTools.open(context, JianAddon.BlockAds) },
                selected = adsEnabled, toggle = true, keepOpenOnToggle = true,
                layoutLabel = "广告拦截", longActionLabel = R.string.jian_addon_options) { toggleAdBlocking() },
            item("find", R.string.jian_browser_find, R.drawable.jian_chrome_search,
                ToolbarMenu.Item.FindInPage).copy(enabled = webpage),
            item("share", R.string.jian_browser_share, R.drawable.jian_chrome_share,
                ToolbarMenu.Item.Share).copy(enabled = webpage),
        )
        val entries = quick + listOfNotNull(
            item("bookmarks", R.string.jian_browser_bookmarks, R.drawable.jian_chrome_bookmark, ToolbarMenu.Item.Bookmarks),
            bookmarkTool("new-bookmark", tab, webpage && !privateMode && tab != null &&
                    !tab.content.loading && !tab.readerState.active && canBookmark(tab.content.url)),
            item("history", R.string.jian_browser_history, R.drawable.jian_chrome_history, ToolbarMenu.Item.History).copy(enabled = !privateMode),
            JianToolPanel.Tool("downloads", context.getString(
                if (privateMode) R.string.jian_downloads_private else R.string.jian_browser_downloads),
                R.drawable.jian_chrome_download) {
                JianDownloadsActivity.open(context, privateMode)
            },
            item("home", R.string.jian_browser_home, R.drawable.ic_home, ToolbarMenu.Item.Home)
                .copy(enabled = !isHomePage && sessionId == null),
            JianToolPanel.Tool("translate", translationMode.label,
                when (translationMode) {
                    JianTranslationMenuMode.AUTO -> R.drawable.jian_chrome_translate_auto
                    JianTranslationMenuMode.TRANSLATED -> R.drawable.jian_chrome_translate_active
                    JianTranslationMenuMode.OFF -> R.drawable.jian_chrome_translate
                },
                enabled = canTranslate && sessionId == null,
                selected = translationMode != JianTranslationMenuMode.OFF, toggle = true,
                layoutLabel = "自动翻译",
                stateDescription = when (translationMode) {
                    JianTranslationMenuMode.AUTO -> R.string.jian_translation_auto_active
                    JianTranslationMenuMode.TRANSLATED -> R.string.jian_translation_page_translated
                    JianTranslationMenuMode.OFF -> null
                },
                longAction = { scope?.let(translation::chooseSettings) },
                longActionLabel = R.string.jian_translation_target) {
                scope?.let(translation::toggle)
            },
            JianToolPanel.Tool("desktop", if (desktop) "电脑网页" else "手机网页",
                if (desktop) R.drawable.jian_chrome_desktop else R.drawable.jian_chrome_mobile,
                enabled = canTranslate && sessionId == null && host != null,
                selected = desktop, toggle = true, keepOpenOnToggle = true, layoutLabel = "电脑网页",
                longActionLabel = R.string.jian_site_mode_title,
                longAction = {
                    if (tab != null && host != null) interactor.onBrowserToolbarMenuItemTapped(
                        ToolbarMenu.Item.SiteDisplay(tab.id, host))
                }) {
                if (tab != null && host != null) interactor.onBrowserToolbarMenuItemTapped(
                    ToolbarMenu.Item.SiteDisplay(tab.id, host, toggle = true))
            },
            JianToolPanel.Tool("toolbox", context.getString(R.string.jian_browser_toolbox), R.drawable.jian_chrome_toolbox,
                enabled = webpage) { showToolbox() },
            JianToolPanel.Tool("spaces", context.getString(R.string.jian_spaces), R.drawable.jian_chrome_spaces,
                enabled = activity != null && sessionId == null && !privateMode) { activity?.showBrowseSpaces() },
            JianToolPanel.Tool("private", "无痕浏览",
                if (privateMode) R.drawable.jian_chrome_private_on else R.drawable.jian_chrome_private_off,
                enabled = activity != null && sessionId == null, selected = privateMode, toggle = true,
                layoutLabel = "无痕浏览") {
                activity?.toggleJianPrivateMode()
            },
            offlineCollectionTool(tab),
            JianToolPanel.Tool("offline-library", context.getString(R.string.jian_offline_library),
                R.drawable.jian_chrome_archive, enabled = !privateMode, page = 1) {
                if (!privateMode) context.startActivity(Intent(context, OfflineLibraryActivity::class.java))
            },
            JianToolPanel.Tool("scripts", context.getString(R.string.jian_scripts), R.drawable.jian_chrome_script,
                enabled = !privateMode,
                longAction = { JianScriptTools.open(context, JianAddon.Scripts) },
                longActionLabel = R.string.jian_scripts_settings, page = 1) {
                val selected = currentSession
                val extension = store.state.extensions[JianAddon.Scripts.id]?.takeIf { it.enabled }
                val action = extension?.browserAction?.copyWithOverride(selected?.extensionState?.get(extension.id)?.browserAction)
                if (!isHomePage && selected != null && action != null && action.enabled != false) action.onClick()
                else JianScriptTools.open(context, JianAddon.Scripts)
            },
            JianToolPanel.Tool("font", context.getString(R.string.jian_web_text_size), R.drawable.jian_chrome_font, page = 1) {
                SettingsActivity.open(context, SettingsActivity.Section.TextSize, privateMode)
            },
            JianToolPanel.Tool("full-screen", context.getString(R.string.jian_fullscreen), R.drawable.jian_chrome_fullscreen,
                enabled = webpage && activity != null && sessionId == null, page = 1) {
                activity?.enterJianFullscreen()
            },
            JianToolPanel.Tool("rotate", if (landscape) "横屏" else "竖屏",
                if (landscape) R.drawable.jian_chrome_landscape else R.drawable.jian_chrome_portrait,
                enabled = activity != null && sessionId == null, selected = landscape, toggle = true,
                layoutLabel = "横屏", page = 1) { activity?.rotateJianScreen() },
            JianToolPanel.Tool("clean", context.getString(R.string.jian_cleanup), R.drawable.jian_chrome_clean,
                enabled = !privateMode, page = 1) {
                if (!privateMode) SettingsActivity.open(context, SettingsActivity.Section.Cleanup, false)
            },
        )
        val order = listOf("bookmarks", "history", "night", "web-video",
            "new-bookmark", "downloads", "mark-ad", "block-ads",
            "desktop", "private", "toolbox",
            "safety", "offline-collect", "offline-library", "full-screen", "share",
            "spaces", "scripts", "rotate", "font", "clean", "translate", "find", "home")
        val saved = context.getSharedPreferences("jian_menu", Context.MODE_PRIVATE)
            .getString("order", null)?.split(',').orEmpty()
        val ranks = (saved + order).distinct()
        return entries.sortedBy { ranks.indexOf(it.key).takeIf { rank -> rank >= 0 } ?: Int.MAX_VALUE }
            .mapIndexed { index, tool -> tool.copy(page = index / 12) }
    }

    private fun offlineCollectionTaskId(): String? =
        if (BuildConfig.JIAN_ECOSYSTEM) context.components.ecosystemPageRead.taskTab.value else null

    private fun offlineCollectionTool(tab: TabSessionState?): JianToolPanel.Tool {
        val collector = context.components.offlinePackCollector
        val collecting = collector.state.value != null
        val enabled = !privateMode && sessionId == null && activity != null &&
            (collecting || collector.canStart(tab, offlineCollectionTaskId()))
        return JianToolPanel.Tool("offline-collect",
            context.getString(if (collecting) R.string.jian_offline_pack_stop else R.string.jian_offline_pack_start),
            if (collecting) R.drawable.jian_chrome_stop else R.drawable.jian_chrome_folder_add,
            enabled = enabled, selected = collecting, toggle = true,
            layoutLabel = context.getString(R.string.jian_offline_pack_start),
            longActionLabel = if (!collecting) R.string.jian_offline_pack_continue else null,
            longAction = if (!collecting && enabled) ({ chooseOfflinePack(tab) }) else null) {
            val host = activity
            if (host != null) {
                if (collector.state.value != null) collector.stop(host)
                else startOfflinePack(tab, null)
            }
        }
    }

    private fun startOfflinePack(shown: TabSessionState?, packId: Long?) {
        val host = activity ?: return
        val live = currentSession as? TabSessionState ?: return
        val collector = context.components.offlinePackCollector
        if (shown == null || shown.id != live.id || shown.content.url != live.content.url || privateMode ||
            !collector.canStart(live, offlineCollectionTaskId())) return
        host.lifecycleScope.launch {
            val started = try {
                collector.start(host, store, live, ::offlineCollectionTaskId, packId)
            } catch (e: CancellationException) { throw e } catch (_: Exception) { false }
            if (!started && !host.isFinishing && !host.isDestroyed) {
                Snackbar.make(host.binding.root, R.string.jian_offline_pack_start_failed, Snackbar.LENGTH_LONG).show()
            }
        }
    }

    private fun chooseOfflinePack(shown: TabSessionState?) {
        val host = activity ?: return
        val tab = shown ?: return
        host.lifecycleScope.launch {
            val packs = try { context.components.offlinePackCollector.packsFor(tab.content.url) }
                catch (e: CancellationException) { throw e } catch (_: Exception) { emptyList() }
            if (privateMode || host.isFinishing || host.isDestroyed ||
                currentSession?.id != tab.id || currentSession?.content?.url != tab.content.url) return@launch
            val titles = listOf(context.getString(R.string.jian_offline_pack_new)) +
                packs.map { context.getString(R.string.jian_offline_pack_title_count, it.title, it.count) }
            MaterialAlertDialogBuilder(host).setTitle(R.string.jian_offline_pack_continue)
                .setItems(titles.toTypedArray()) { _, which ->
                    startOfflinePack(tab, if (which == 0) null else packs.getOrNull(which - 1)?.id)
                }
                .setNegativeButton(android.R.string.cancel, null).show()
        }
    }

    private fun webpageTools(
        tab: TabSessionState,
        canOpenInApp: Boolean,
        supportsPinning: Boolean,
        savedCopy: OfflineCopyLink?,
        scrollController: PanZoomController?,
    ): List<JianToolPanel.Tool> = buildList {
        val loading = tab.content.loading
        if (!loading && !tab.readerState.active && !tab.engineState.crashed) {
            add(item("reload-bypass-cache", R.string.jian_browser_reload_bypass_cache, R.drawable.jian_chrome_reload,
                ToolbarMenu.Item.Reload(bypassCache = true)))
        }
        add(item("site-information", R.string.jian_site_information, R.drawable.ic_baseline_info,
            ToolbarMenu.Item.SiteInformation))
        if (!privateMode && store.state.extensions[JianAddon.BlockAds.id]?.enabled == true) {
            add(JianToolPanel.Tool("site-ads", context.getString(R.string.jian_site_ads),
                R.drawable.jian_chrome_adblock_on) { openAdPanel() })
        }
        if (video != null && MediaSniffer.canOpen(tab)) {
            add(snifferTool(tab, enabled = true, keepOpen = false))
        }
        if (!privateMode && !tab.readerState.active && canBookmark(tab.content.url)) {
            add(bookmarkTool("save-bookmark", tab, !tab.content.loading))
            add(JianToolPanel.Tool("quick-access", context.getString(R.string.jian_browser_quick_access),
                R.drawable.jian_chrome_add, enabled = !tab.content.loading) { saveQuickAccess(tab.id, tab.content.url) })
        }
        add(item("find", R.string.jian_browser_find, R.drawable.jian_chrome_search, ToolbarMenu.Item.FindInPage))
        if (scrollController != null) {
            add(JianToolPanel.Tool("page-top", context.getString(R.string.jian_browser_page_top),
                R.drawable.ic_baseline_chevron_up) { scrollPage(scrollController, ScreenLength.top()) })
            add(JianToolPanel.Tool("page-bottom", context.getString(R.string.jian_browser_page_bottom),
                R.drawable.ic_baseline_chevron_down) { scrollPage(scrollController, ScreenLength.bottom()) })
        }
        add(item("share", R.string.jian_browser_share, R.drawable.jian_chrome_share, ToolbarMenu.Item.Share))
        JianCleanLink.withoutTracking(tab.content.url)?.let { cleanUrl ->
            add(JianToolPanel.Tool("copy-clean-link", context.getString(R.string.jian_browser_copy_clean_link),
                R.drawable.ic_baseline_link) { context.copyCleanLink(cleanUrl, tab.content.private) })
        }
        if (tab.readerState.readerable || tab.readerState.active) {
            add(item("reader", if (tab.readerState.active) R.string.jian_browser_exit_reader else R.string.jian_browser_reader,
                if (tab.readerState.active) R.drawable.jian_chrome_reader_active else R.drawable.jian_chrome_reader,
                ToolbarMenu.Item.ReaderMode(tab.id)).copy(selected = tab.readerState.active, toggle = true))
        }
        if (!privateMode && savedCopy != null && tab.offlineCopySource() == savedCopy.url) {
            add(JianToolPanel.Tool("read-offline-copy", context.getString(R.string.jian_offline_read_copy),
                R.drawable.jian_chrome_archive) { openOfflineCopy(tab, savedCopy) })
        }
        if (!privateMode) add(offlineCollectionTool(tab))
        if (!privateMode && OfflineCapture.canSave(tab)) {
            add(item("save-offline", R.string.jian_offline_save, R.drawable.jian_chrome_save,
                ToolbarMenu.Item.SaveOffline(tab.id, tab.content.url)))
        }
        if (supportsPinning && JianWebsiteShortcut.canAdd(tab)) {
            add(item("home", R.string.jian_browser_homescreen, R.drawable.jian_chrome_home_add,
                ToolbarMenu.Item.AddToHomeScreen(tab.id, tab.content.url)))
            if (JianWebAppUrl.installable(tab) != null) {
                add(item("install-website", R.string.jian_pwa_install, R.drawable.jian_chrome_install,
                    ToolbarMenu.Item.InstallWebsite(tab.id, tab.content.url)))
            }
        }
        add(item("pdf", R.string.jian_browser_pdf, R.drawable.ic_baseline_pdf, ToolbarMenu.Item.PDF))
        add(item("print", R.string.jian_browser_print, R.drawable.jian_chrome_print, ToolbarMenu.Item.Print))
        if (canOpenInApp) {
            add(item("external", R.string.jian_browser_external, R.drawable.jian_chrome_external,
                ToolbarMenu.Item.OpenInApp))
        }
    }

    private fun attachedPageController(): PanZoomController? {
        val engine = pageEngineView as? GeckoEngineView ?: return null
        val view = engine.children.filterIsInstance<GeckoView>().singleOrNull() ?: return null
        return view.session?.takeIf { view.isAttachedToWindow && it.isOpen }?.panZoomController
    }

    private fun scrollPage(controller: PanZoomController, position: ScreenLength) {
        val behavior = if (ValueAnimator.areAnimatorsEnabled()) PanZoomController.SCROLL_BEHAVIOR_SMOOTH
            else PanZoomController.SCROLL_BEHAVIOR_AUTO
        controller.scrollTo(ScreenLength.zero(), position, behavior)
    }

    private fun showToolbox() {
        val tab = currentSession as? TabSessionState ?: return
        if (!canShowToolbox()) return
        toolbox?.dialog?.dismiss()
        val openedEngine = tab.engineState.engineSession
        val openedController = attachedPageController()
        var externalAppAvailable = canOpenInApp(tab.content.url)
        val supportsPinning = !tab.content.private && context.components.webAppUseCases.isPinningSupported()
        var savedCopy: OfflineCopyLink? = null
        fun livePage(): TabSessionState? = (currentSession as? TabSessionState)?.takeIf {
            it.id == tab.id && it.content.url == tab.content.url && it.content.private == tab.content.private
        }
        fun scrollController(page: TabSessionState): PanZoomController? = openedController?.takeIf {
            openedEngine != null && page.engineState.engineSession === openedEngine && !page.engineState.crashed &&
                !page.content.loading && !page.readerState.active && attachedPageController() === it
        }
        fun buildRows(page: TabSessionState): List<JianToolPanel.Tool> {
            val bottomActions = listOf("save-bookmark", "find", "web-video", "share")
            return webpageTools(page, externalAppAvailable, supportsPinning, savedCopy, scrollController(page))
                .filter { it.enabled }
                .sortedBy { bottomActions.indexOf(it.key).takeIf { index -> index >= 0 }?.plus(1) ?: 0 }
        }
        var rows = buildRows(tab)
        val toolboxAdapter = object : BaseAdapter() {
            override fun getCount() = rows.size
            override fun getItem(position: Int) = rows[position]
            override fun getItemId(position: Int) = position.toLong()
            override fun getView(position: Int, convertView: View?, parent: ViewGroup): View {
                val tool = getItem(position)
                val rowContext = parent.context
                val groupInk = rowContext.getColor(if (tool.selected) R.color.jian_browser_focus else R.color.jian_browser_ink)
                val label = convertView as? TextView ?: TextView(rowContext).apply {
                    gravity = Gravity.START or Gravity.CENTER_VERTICAL
                    letterSpacing = 0f
                    setPaddingRelative(JianChromeStyle.dp(rowContext, 16), JianChromeStyle.dp(rowContext, 6),
                        JianChromeStyle.dp(rowContext, 16), JianChromeStyle.dp(rowContext, 6))
                    textSize = 15f
                    minHeight = JianChromeStyle.dp(rowContext, 48)
                    compoundDrawablePadding = JianChromeStyle.dp(rowContext, 8)
                }
                label.tag = getItem(position)
                label.text = tool.label
                label.setTextColor(groupInk)
                val size = JianChromeStyle.dp(rowContext, 24)
                val icon = rowContext.getDrawable(tool.icon)?.mutate()?.apply {
                    setTint(groupInk)
                    setBounds(0, 0, size, size)
                }
                label.setCompoundDrawablesRelative(icon, null, null, null)
                return label
            }
        }
        val builder = MaterialAlertDialogBuilder(context)
        val verticalInset = JianChromeStyle.dp(context, 8)
        val dialog = builder.setBackgroundInsetTop(verticalInset).setBackgroundInsetBottom(verticalInset).create()
        val content = object : LinearLayout(builder.context) {
            var heightLimit = Int.MAX_VALUE
                set(value) {
                    if (field == value) return
                    field = value
                    requestLayout()
                }

            override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
                if (heightLimit == Int.MAX_VALUE) {
                    super.onMeasure(widthMeasureSpec, heightMeasureSpec)
                    return
                }
                val heightMode = MeasureSpec.getMode(heightMeasureSpec)
                val height = if (heightMode == MeasureSpec.UNSPECIFIED) heightLimit
                    else minOf(heightLimit, MeasureSpec.getSize(heightMeasureSpec))
                super.onMeasure(widthMeasureSpec, MeasureSpec.makeMeasureSpec(height, MeasureSpec.AT_MOST))
            }
        }.apply {
            orientation = LinearLayout.VERTICAL
            ViewCompat.setAccessibilityPaneTitle(this, context.getString(R.string.jian_browser_toolbox))
        }
        val list = ListView(builder.context).apply {
            adapter = toolboxAdapter
            divider = null
            isVerticalScrollBarEnabled = true
            isStackFromBottom = true
        }
        content.addView(list, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        dialog.setView(content)
        if (tab.content.private) dialog.window?.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        var touching = false
        var scrolling = false

        fun refresh() {
            if (!dialog.isShowing) return
            val page = livePage()
            if (page == null) {
                dialog.dismiss()
                return
            }
            if (touching || scrolling) return
            val next = buildRows(page)
            if (rows.size == next.size && rows.indices.all {
                rows[it].key == next[it].key && rows[it].label == next[it].label && rows[it].icon == next[it].icon
            }) return
            val firstPosition = list.firstVisiblePosition
            val selectedPosition = list.selectedItemPosition
            val top = list.getChildAt(0)?.top
            val firstKey = rows.getOrNull(firstPosition)?.key
            val selectedKey = rows.getOrNull(selectedPosition)?.key
            rows = next
            toolboxAdapter.notifyDataSetChanged()
            val nextSelection = next.indexOfFirst { it.key == selectedKey }
            val nextFirst = next.indexOfFirst { it.key == firstKey }
            if (!list.isInTouchMode && nextSelection >= 0) {
                list.setSelection(nextSelection)
            } else if (nextFirst >= 0 && top != null) {
                list.setSelectionFromTop(nextFirst, top - list.paddingTop)
            }
        }

        val finishTouch = Runnable { touching = false; refresh() }
        val viewport = toolbar.rootView
        val visibleFrame = Rect()
        fun updateToolboxSize() {
            viewport.getWindowVisibleDisplayFrame(visibleFrame)
            val width = minOf((visibleFrame.width().takeIf { it > 0 } ?: viewport.width) - JianChromeStyle.dp(context, 16),
                JianChromeStyle.dp(context, 224))
            val height = minOf(visibleFrame.height().takeIf { it > 0 } ?: viewport.height, viewport.height)
            if (height > 0) {
                val cap = maxOf((height * 0.62f).roundToInt(), JianChromeStyle.dp(context, 160)).coerceAtMost(height)
                content.heightLimit = (cap - 2 * verticalInset).coerceAtLeast(1)
            }
            val window = dialog.window ?: return
            val attributes = window.attributes
            val gravity = Gravity.END or Gravity.BOTTOM
            val sideInset = JianChromeStyle.dp(context, 8)
            val bottomInset = context.resources.getDimensionPixelSize(R.dimen.browser_toolbar_height)
            if (attributes.gravity != gravity || attributes.x != sideInset || attributes.y != bottomInset) {
                window.attributes = attributes.apply {
                    this.gravity = gravity
                    x = sideInset
                    y = bottomInset
                }
            }
            if (width > 0 && window.attributes.width != width) {
                window.setLayout(width, WindowManager.LayoutParams.WRAP_CONTENT)
            }
        }
        val viewportListener = ViewTreeObserver.OnGlobalLayoutListener { updateToolboxSize() }
        toolbox = OpenToolbox(dialog, ::refresh)
        var copyLookup: Job? = null
        dialog.setOnDismissListener {
            copyLookup?.cancel()
            viewport.viewTreeObserver.removeOnGlobalLayoutListener(viewportListener)
            list.removeCallbacks(finishTouch)
            if (toolbox?.dialog === dialog) toolbox = null
        }
        dialog.window?.setGravity(Gravity.END or Gravity.BOTTOM)
        updateToolboxSize()
        list.apply {
            setOnTouchListener { view, event ->
                when (event.actionMasked) {
                    MotionEvent.ACTION_DOWN -> {
                        view.removeCallbacks(finishTouch)
                        touching = true
                    }
                    MotionEvent.ACTION_UP -> view.postOnAnimationDelayed(
                        finishTouch, ViewConfiguration.getPressedStateDuration().toLong(),
                    )
                    MotionEvent.ACTION_CANCEL -> view.post(finishTouch)
                }
                false
            }
            setOnScrollListener(object : AbsListView.OnScrollListener {
                override fun onScrollStateChanged(view: AbsListView, state: Int) {
                    scrolling = state != AbsListView.OnScrollListener.SCROLL_STATE_IDLE
                    if (!scrolling) view.post { refresh() }
                }

                override fun onScroll(view: AbsListView, firstVisibleItem: Int, visibleItemCount: Int, totalItemCount: Int) = Unit
            })
            setOnItemClickListener { _, view, _, _ ->
                val shown = view.tag as? JianToolPanel.Tool ?: return@setOnItemClickListener
                val current = livePage()
                if (current == null) {
                    dialog.dismiss()
                    return@setOnItemClickListener
                }
                if (shown.key == "external") externalAppAvailable = canOpenInApp(current.content.url)
                val action = webpageTools(current, externalAppAvailable, supportsPinning, savedCopy, scrollController(current))
                    .firstOrNull { it.key == shown.key && it.label == shown.label && it.enabled }
                if (action != null) {
                    dialog.dismiss()
                    action.action()
                } else {
                    touching = false
                    refresh()
                    Toast.makeText(context, R.string.jian_toolbox_action_changed, Toast.LENGTH_SHORT).show()
                }
            }
        }
        dialog.show()
        viewport.viewTreeObserver.addOnGlobalLayoutListener(viewportListener)
        updateToolboxSize()
        if (!privateMode) tab.offlineCopySource()?.let { url ->
            copyLookup = scope?.launch {
                val id = findOfflineCopy(url) ?: return@launch
                if (livePage()?.offlineCopySource() == url) {
                    savedCopy = OfflineCopyLink(url, id)
                    refresh()
                }
            }
        }
    }

    private data class OfflineCopyLink(val url: String, val id: Long)

    private suspend fun findOfflineCopy(url: String): Long? = try {
        context.components.offlineLibrary.findIdByUrl(url)
    } catch (error: CancellationException) {
        throw error
    } catch (_: android.database.sqlite.SQLiteException) {
        null
    }

    private fun openOfflineCopy(page: TabSessionState, copy: OfflineCopyLink) {
        scope?.launch {
            val id = findOfflineCopy(copy.url)
            val live = currentSession as? TabSessionState ?: return@launch
            if (privateMode || live.id != page.id || live.offlineCopySource() != copy.url ||
                live.content.loadRequest != page.content.loadRequest ||
                live.engineState.engineSession !== page.engineState.engineSession) return@launch
            if (id != null && id == copy.id) context.startActivity(OfflineLibraryActivity.readIntent(context, id))
            else Toast.makeText(context, R.string.jian_offline_open_failed, Toast.LENGTH_SHORT).show()
        }
    }

    private fun canOpenInApp(url: String) = context.components.appLinksUseCases.appLinkRedirect(url).hasExternalApp()

    private data class OpenToolbox(val dialog: AlertDialog, val refresh: () -> Unit)

    private var changingAds = false

    private fun toggleAdBlocking() {
        if (changingAds || privateMode || isHomePage) return
        scope?.launch {
            changingAds = true
            fun finishChange(message: Int) {
                changingAds = false
                toolbar.post {
                    if (!panel.isShowing || message == R.string.jian_addon_error)
                        Toast.makeText(context, message, Toast.LENGTH_SHORT).show()
                    if (panel.isShowing) panel.updateTools(tools(store.state))
                }
            }
            try {
                val manager = context.components.addonManager
                val addon = manager.getAddonByID(JianAddon.BlockAds.id)
                if (addon == null) {
                    changingAds = false
                    panel.dismiss()
                    JianScriptTools.open(context, JianAddon.BlockAds)
                } else if (addon.isEnabled()) {
                    manager.disableAddon(addon, onSuccess = { finishChange(R.string.jian_ads_disabled) },
                        onError = { finishChange(R.string.jian_addon_error) })
                } else {
                    manager.enableAddon(addon, onSuccess = { finishChange(R.string.jian_ads_enabled) },
                        onError = { finishChange(R.string.jian_addon_error) })
                }
            } catch (cancelled: CancellationException) {
                changingAds = false
                throw cancelled
            } catch (_: mozilla.components.feature.addons.AddonManagerException) {
                finishChange(R.string.jian_addon_error)
            }
        }
    }

    private fun openAdPanel() {
        val tab = currentSession as? TabSessionState ?: return
        if (isHomePage || tab.content.private || tab.readerState.active || !canBookmark(tab.content.url)) return
        val extension = store.state.extensions[JianAddon.BlockAds.id]?.takeIf { it.enabled }
        if (extension == null) {
            JianScriptTools.open(context, JianAddon.BlockAds)
            return
        }
        val action = extension.browserAction?.copyWithOverride(tab.extensionState[extension.id]?.browserAction)
        if (action == null || action.enabled == false) {
            Snackbar.make(toolbar, R.string.jian_mark_ad_unavailable, Snackbar.LENGTH_SHORT).show()
            return
        }
        action.onClick()
    }

    private fun saveQuickAccess(tabId: String, url: String) {
        val tab = currentSession as? TabSessionState ?: return
        if (tab.id != tabId || tab.content.url != url || privateMode || tab.content.loading ||
            tab.readerState.active || !canBookmark(url)) return
        val title = tab.content.title.takeIf { it.isNotBlank() } ?: Uri.parse(url).host ?: url
        scope?.launch {
            val message = try {
                val added = withContext(Dispatchers.IO) {
                    ShortcutDatabase.get(context).shortcutDao().insertIfAbsent(ShortcutEntity(url = url, title = title))
                }
                if (added) R.string.jian_browser_quick_access_saved else R.string.jian_browser_quick_access_exists
            } catch (exception: CancellationException) {
                throw exception
            } catch (_: android.database.SQLException) {
                R.string.jian_browser_quick_access_failed
            }
            if (toolbar.isAttachedToWindow) Snackbar.make(toolbar, message, Snackbar.LENGTH_SHORT).show()
        }
    }

    private fun canBookmark(url: String): Boolean = Uri.parse(url).let { uri ->
        (uri.scheme == "http" || uri.scheme == "https") && !uri.host.isNullOrBlank() && uri.userInfo == null
    }

    private suspend fun savePageIcon(url: String, icon: android.graphics.Bitmap) {
        val favicon = BookmarkLibrary.iconUrl(url) ?: return
        if (store !== context.components.store) return
        val token = BookmarkLibrary.generation
        val historyToken = HistoryImages.epoch
        val bookmarked = BookmarkManager.getInstance(context).isBookmarked(url)
        withContext(Dispatchers.IO) {
            HistoryImages.save(context, url, icon, historyToken, icon = true)
            if (bookmarked) BookmarkLibrary.saveIcon(context, favicon, icon, token)
        }
    }

    private var previewKey: Pair<String,String>? = null
    private fun schedulePreview(force: Boolean = false) {
        val engine = pageEngineView ?: return
        if (isHomePage || sessionId != null || store !== context.components.store) return
        val tab = currentSession as? TabSessionState ?: return
        val url = tab.content.url
        if (tab.content.private || tab.content.loading || tab.engineState.crashed || !canBookmark(url)) {
            previewKey = null
            return
        }
        val key = tab.id to url
        if (!force && previewKey == key) return
        previewKey = key
        val token = BookmarkLibrary.generation
        val historyToken = HistoryImages.epoch
        fun visible(): Boolean {
            val live = currentSession ?: return false
            return live.id == tab.id && live.content.url == url && !live.content.private && !live.content.loading &&
                live.engineState.engineSession === tab.engineState.engineSession && engine.asView().isShown && token == BookmarkLibrary.generation
        }
        scope?.launch {
            kotlinx.coroutines.delay(if (force) 120L else 450L)
            if (!visible()) return@launch
            val bookmarked = BookmarkManager.getInstance(context).isBookmarked(url)
            if (force && bookmarked) {
                currentSession?.content?.icon?.let { savePageIcon(url, it) }
                if (!visible()) return@launch
            }
            val bitmap = awaitPreviewBitmap { complete -> engine.captureThumbnail(complete) } ?: return@launch
            try {
                if (!visible()) return@launch
                withContext(Dispatchers.IO) {
                    if (bookmarked) BookmarkLibrary.save(context,url,bitmap,token)
                    HistoryImages.save(context,url,bitmap,historyToken)
                }
            } finally { bitmap.recycle() }
        }
    }

    private fun saveBookmark(tabId: String, url: String) {
        val tab = currentSession as? TabSessionState ?: return
        if (tab.id != tabId || tab.content.url != url || tab.content.private || tab.content.loading ||
            tab.readerState.active || !canBookmark(url)) return
        val manager = BookmarkManager.getInstance(context)
        val existing = manager.siteFor(url)
        val editor = if (existing != null) AddBookmarkSiteDialog(context, manager, existing)
            else AddBookmarkSiteDialog(context, tab.content.title.ifBlank { url }, url)
        editor.setOnClickListener { _, _ -> schedulePreview(true) }.show()
    }

    private fun showNavigationHistory(forward: Boolean) {
        historyLookup?.cancel()
        historyLookup = scope?.launch {
            if (!navigationHistory.show(forward)) {
                Snackbar.make(toolbar, R.string.jian_tab_history_unavailable, Snackbar.LENGTH_SHORT).show()
            }
        }
    }

    private fun actionFeedback(context: Context): InsetDrawable = InsetDrawable(
        JianChromeStyle.background(context, radius = 14), JianChromeStyle.dp(context, 4),
    )

    private inner class NavigationAction(private val icon: Int, private val label: () -> Int,
        private val enabled: () -> Boolean,
        private val canHold: () -> Boolean = enabled,
        private val holdLabel: Int? = null,
        private val hold: (() -> Unit)? = null,
        private val activeIcon: Int? = null,
        private val active: () -> Boolean = { false },
        private val activeLabel: String? = null,
        private val dynamicIcon: (() -> Int)? = null,
        private val dynamicDescription: (() -> String)? = null,
        private val badgeCount: (() -> Int?)? = null,
        private val clickSignature: (() -> Any)? = null,
        private val click: () -> Unit) : Toolbar.Action {
        private val renderedIcons = java.util.WeakHashMap<View, Int>()
        private val renderedBadges = java.util.WeakHashMap<View, JianCountBadge>()
        private val renderedSignatures = java.util.WeakHashMap<View, Any>()
        private fun drawableId() = dynamicIcon?.invoke() ?: if (active()) activeIcon ?: icon else icon
        private fun description(context: Context) = dynamicDescription?.invoke()
            ?: if (active()) activeLabel ?: context.getString(label()) else context.getString(label())

        override fun createView(parent: ViewGroup): View = JianChromeStyle.icon(parent.context, drawableId(),
            description(parent.context), iconSize = ACTION_ICON_SIZE) { if (enabled()) click() }.also { view ->
                renderedIcons[view] = drawableId()
                view.background = actionFeedback(view.context)
                if (badgeCount != null) {
                    val badge = JianCountBadge(view.context)
                    renderedBadges[view] = badge
                    view.overlay.add(badge)
                    view.addOnLayoutChangeListener { host, _, _, _, _, _, _, _, _ ->
                        badge.update(host, badgeCount.invoke())
                    }
                }
                if (clickSignature != null) view.setOnClickListener {
                    if (!enabled()) return@setOnClickListener
                    // Never execute a newly changed context action while the old icon is still visible.
                    if (renderedSignatures[view] != clickSignature.invoke()) {
                        bind(view)
                        return@setOnClickListener
                    }
                    click()
                }
                hold?.let { onHold ->
                    view.setOnLongClickListener {
                        if (!enabled() || !canHold()) return@setOnLongClickListener false
                        onHold()
                        true
                    }
                    view.isLongClickable = false
                }
                bind(view)
            }
        override fun bind(view: View) {
            val value = enabled()
            if (view.isEnabled != value) view.isEnabled = value
            val desiredIcon = drawableId()
            if (view is ImageButton) {
                if (renderedIcons[view] != desiredIcon) {
                    val source = ContextCompat.getDrawable(view.context, desiredIcon)
                    if (source != null) {
                        view.setImageDrawable(LayerDrawable(arrayOf(source)).apply {
                            setLayerSize(0, JianChromeStyle.dp(view.context, ACTION_ICON_SIZE),
                                JianChromeStyle.dp(view.context, ACTION_ICON_SIZE))
                            setLayerGravity(0, Gravity.CENTER)
                        })
                        renderedIcons[view] = desiredIcon
                        view.animate().cancel()
                        if (view.isAttachedToWindow && ValueAnimator.areAnimatorsEnabled()) {
                            view.scaleX = .86f
                            view.scaleY = .86f
                            view.animate().scaleX(1f).scaleY(1f).setDuration(180).start()
                        } else {
                            view.scaleX = 1f
                            view.scaleY = 1f
                        }
                    }
                }
                view.imageTintList = if (value && active())
                    ColorStateList.valueOf(view.context.getColor(R.color.jian_browser_focus))
                else JianChromeStyle.ink(view.context)
            }
            renderedBadges[view]?.update(view, badgeCount?.invoke())
            clickSignature?.let { renderedSignatures[view] = it() }
            val description = description(view.context)
            if (view.contentDescription != description) {
                view.contentDescription = description
                view.tooltipText = description
            }
            val longClickable = value && hold != null && canHold()
            if (view.isLongClickable != longClickable) {
                view.isLongClickable = longClickable
                val action = AccessibilityActionCompat.ACTION_LONG_CLICK
                if (longClickable && holdLabel != null) {
                    ViewCompat.replaceAccessibilityAction(view, action, view.context.getString(holdLabel)) { host, _ ->
                        host.performLongClick()
                    }
                } else {
                    ViewCompat.removeAccessibilityAction(view, action.id)
                }
            }
        }
    }

    private companion object {
        const val ACTION_ICON_SIZE = 28
    }
}

/** Menu wording must describe only the actual page or auto-translation state. */
internal enum class JianTranslationMenuMode(val label: String) {
    OFF("网页翻译"), AUTO("自动翻译"), TRANSLATED("已翻译")
}

internal fun jianTranslationMenuMode(allowed: Boolean, autoEnabled: Boolean, translated: Boolean) = when {
    !allowed -> JianTranslationMenuMode.OFF
    autoEnabled -> JianTranslationMenuMode.AUTO
    translated -> JianTranslationMenuMode.TRANSLATED
    else -> JianTranslationMenuMode.OFF
}
