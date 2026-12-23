package com.cookiejarapps.android.smartcookieweb.integration

import android.content.Context
import com.google.android.material.floatingactionbutton.FloatingActionButton
import mozilla.components.browser.state.selector.selectedTab
import mozilla.components.browser.state.store.BrowserStore
import mozilla.components.concept.engine.Engine
import mozilla.components.feature.readerview.ReaderViewFeature
import mozilla.components.support.base.feature.UserInteractionHandler
import mozilla.components.support.base.feature.LifecycleAwareFeature

@Suppress("UndocumentedPublicClass")
class ReaderModeIntegration(
    context: Context,
    engine: Engine,
    private val store: BrowserStore,
    private val readerViewAppearanceButton: FloatingActionButton
) : LifecycleAwareFeature, UserInteractionHandler {

    private var secondaryVisible = false
    private val view = JianReaderControlsView(context)
    private val feature = ReaderViewFeature(context, engine, store, view) { _, active ->
        if (active && !secondaryVisible) readerViewAppearanceButton.show() else readerViewAppearanceButton.hide()
        if (!active) view.hideControls()
    }

    init {
        readerViewAppearanceButton.setOnClickListener {
            store.state.selectedTab?.let { showAppearance(it.id, ReaderAppearanceSection.ALL) }
        }
    }

    fun showAppearance(tabId: String, section: ReaderAppearanceSection = ReaderAppearanceSection.ALL) {
        if (store.state.selectedTab?.let { it.id == tabId && it.readerState.active } != true) return
        view.selectSection(section)
        feature.showControls()
    }

    fun setSecondaryVisible(tabId: String, visible: Boolean) {
        val tab = store.state.selectedTab?.takeIf { it.id == tabId } ?: return
        if (secondaryVisible == visible) return
        secondaryVisible = visible
        if (tab.readerState.active && !visible) readerViewAppearanceButton.show() else readerViewAppearanceButton.hide()
    }

    fun toggle(tabId: String) {
        val tab = store.state.selectedTab?.takeIf { it.id == tabId } ?: return
        if (tab.readerState.active) {
            feature.hideControls()
            feature.hideReaderView()
        } else if (tab.readerState.readerable) {
            feature.showReaderView()
        }
    }

    override fun start() {
        feature.start()
    }

    override fun stop() {
        view.hideControls()
        feature.stop()
    }

    override fun onBackPressed(): Boolean {
        return feature.onBackPressed()
    }
}
