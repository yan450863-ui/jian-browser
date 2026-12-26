package com.cookiejarapps.android.smartcookieweb.browser

import android.animation.ValueAnimator
import android.content.Context
import android.util.AttributeSet
import android.view.LayoutInflater
import android.widget.FrameLayout
import androidx.core.view.isVisible
import androidx.lifecycle.findViewTreeLifecycleOwner
import androidx.lifecycle.lifecycleScope
import com.cookiejarapps.android.smartcookieweb.R
import com.cookiejarapps.android.smartcookieweb.components.toolbar.JianFeedback
import com.cookiejarapps.android.smartcookieweb.databinding.TabPreviewBinding
import com.cookiejarapps.android.smartcookieweb.ext.components
import com.cookiejarapps.android.smartcookieweb.preferences.UserPreferences
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import mozilla.components.browser.state.selector.selectedTab
import mozilla.components.browser.state.state.TabSessionState
import mozilla.components.concept.base.images.ImageLoadRequest

class FakeTab @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyle: Int = 0
) : FrameLayout(context, attrs, defStyle) {

    private val binding = TabPreviewBinding.inflate(LayoutInflater.from(context), this)
    private val preferences = UserPreferences(context)
    private var loading: Job? = null
    private var frame: Runnable? = null
    private var target: String? = null

    fun loadPreview(tab: TabSessionState) {
        clearPreview()
        target = tab.id
        val home = tab.content.url == "about:homepage"
        val privateMode = tab.content.private
        binding.previewTitle.text = when {
            privateMode -> context.getString(R.string.jian_private_tab_preview)
            home -> context.getString(R.string.homepage_title)
            else -> tab.content.title.ifBlank { android.net.Uri.parse(tab.content.url).host.orEmpty() }
        }
        binding.previewIcon.setImageResource(when {
            privateMode -> R.drawable.ic_incognito
            home -> R.drawable.ic_home
            else -> R.drawable.mozac_ic_globe_24
        })
        val bar = resources.getDimensionPixelSize(R.dimen.browser_toolbar_height)
        binding.fakeToolbar.layoutParams = (binding.fakeToolbar.layoutParams as LayoutParams).apply {
            gravity = preferences.toolbarPositionType.androidGravity
        }
        binding.previewThumbnail.layoutParams = (binding.previewThumbnail.layoutParams as LayoutParams).apply {
            topMargin = if (preferences.shouldUseBottomToolbar) 0 else bar
            bottomMargin = if (preferences.shouldUseBottomToolbar) bar else 0
        }
        if (home || privateMode) return
        val owner = findViewTreeLifecycleOwner() ?: return
        val size = maxOf(rootView.height, rootView.width).coerceIn(320, 1440)
        loading = owner.lifecycleScope.launch {
            val request = context.components.thumbnailStorage.loadThumbnail(ImageLoadRequest(tab.id, size, false))
            try {
                val bitmap = request.await() ?: return@launch
                val live = context.components.store.state.tabs.firstOrNull { it.id == tab.id }
                if (target == tab.id && live?.content?.url == tab.content.url && !live.content.private) {
                    binding.previewThumbnail.setImageBitmap(bitmap)
                    binding.previewIcon.isVisible = false
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                // A tab without a cached image keeps its local placeholder.
            } finally {
                request.cancel()
            }
        }
    }

    fun finishWhenSelected(id: String) {
        if (id != target) return
        if (!ValueAnimator.areAnimatorsEnabled()) { clearPreview(); return }
        val start = android.os.SystemClock.uptimeMillis()
        val source = context.components.store.state.selectedTabId
        var selectedFrame = false
        val check = object : Runnable {
            override fun run() {
                if (id != target || frame !== this) return
                val current = context.components.store.state.selectedTab
                if (!isAttachedToWindow || !hasWindowFocus() || current?.content?.private == true ||
                    (current?.id != source && current?.id != id)) {
                    clearPreview()
                    return
                }
                val elapsed = android.os.SystemClock.uptimeMillis() - start
                if (elapsed < 240L && !(selectedFrame && current?.id == id && current.engineState.engineSession != null)) {
                    selectedFrame = current?.id == id
                    postOnAnimation(this)
                    return
                }
                frame = null
                animate().alpha(0f).setDuration(125L).setInterpolator(JianFeedback.ease)
                    .withEndAction { if (target == id) clearPreview() }.start()
            }
        }
        frame = check
        postOnAnimation(check)
    }

    fun clearPreview() {
        target = null
        frame?.let { removeCallbacks(it) }
        frame = null
        animate().cancel()
        loading?.cancel()
        loading = null
        isVisible = false
        alpha = 1f
        binding.previewTitle.text = null
        binding.previewThumbnail.setImageDrawable(null)
        binding.previewIcon.isVisible = true
    }

    override fun onDetachedFromWindow() {
        clearPreview()
        super.onDetachedFromWindow()
    }
}
