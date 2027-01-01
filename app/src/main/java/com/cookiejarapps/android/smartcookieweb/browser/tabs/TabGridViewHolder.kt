package com.cookiejarapps.android.smartcookieweb.browser.tabs

import android.view.View
import android.widget.ImageView
import android.widget.TextView
import androidx.annotation.Dimension
import androidx.annotation.Dimension.Companion.DP
import androidx.annotation.VisibleForTesting
import androidx.appcompat.widget.AppCompatImageButton
import com.cookiejarapps.android.smartcookieweb.components.toolbar.JianChromeStyle
import com.cookiejarapps.android.smartcookieweb.R
import com.google.android.material.card.MaterialCardView
import mozilla.components.browser.state.state.TabSessionState
import mozilla.components.browser.tabstray.TabViewHolder
import mozilla.components.browser.tabstray.TabsTrayStyling
import mozilla.components.browser.tabstray.thumbnail.TabThumbnailView
import mozilla.components.concept.base.images.ImageLoadRequest
import androidx.lifecycle.findViewTreeLifecycleOwner
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.RecyclerView
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import mozilla.components.browser.thumbnails.storage.ThumbnailStorage
import mozilla.components.support.ktx.android.util.dpToPx

class TabGridViewHolder(
        itemView: View,
        private val thumbnailStorage: ThumbnailStorage? = null
) : TabViewHolder(itemView) {
    @VisibleForTesting
    internal val iconView: ImageView = itemView.findViewById(R.id.imageButton)
    @VisibleForTesting
    internal val titleView: TextView = itemView.findViewById(R.id.titleTextView)
    @VisibleForTesting
    internal val closeView: AppCompatImageButton = itemView.findViewById(R.id.mozac_browser_tabstray_close)

    private val thumbnailView: TabThumbnailView = itemView.findViewById(R.id.mozac_browser_tabstray_thumbnail)
    private val card: MaterialCardView = itemView.findViewById(R.id.jian_tab_grid_card)
    init {
        fun dp(value: Int) = JianChromeStyle.dp(itemView.context, value)
        itemView.findViewById<View>(R.id.dropdownBookmark).visibility = View.GONE
        itemView.findViewById<View>(R.id.captionRow).setPaddingRelative(dp(8), 0, dp(8), dp(7))
        iconView.layoutParams = iconView.layoutParams.apply { width = dp(24); height = dp(24) }
        titleView.textSize = 14f
        (titleView.parent as View).layoutParams.let { (it as android.view.ViewGroup.MarginLayoutParams).marginStart = dp(6) }
    }
    internal var keepAlive = false

    override var tab: TabSessionState? = null

    override fun bind(
        tab: TabSessionState,
        isSelected: Boolean,
        styling: TabsTrayStyling,
        delegate: mozilla.components.browser.tabstray.TabsTray.Delegate
    ) {
        if (this.tab?.id != tab.id || this.tab?.content?.url != tab.content.url ||
            this.tab?.content?.private != tab.content.private) clearThumbnail()
        this.tab = tab
        this.styling = styling

        val title = tab.displayTitle(itemView.context.getString(R.string.homepage_title))

        iconView.setImageBitmap(tab.content.icon)
        iconView.visibility = if (tab.content.icon == null) View.GONE else View.VISIBLE
        titleView.text = title
        closeView.labelForTab(title)

        itemView.setOnClickListener {
            delegate.onTabSelected(tab)
        }

        closeView.setOnClickListener {
            delegate.onTabClosed(tab)
        }

        updateSelectedTabIndicator(isSelected)

        val home = tab.content.url == "about:homepage"
        thumbnailView.visibility = if (home) View.GONE else View.VISIBLE
        itemView.findViewById<ImageView>(R.id.default_tab_thumbnail).apply {
            setImageResource(if (home) R.drawable.ic_home else R.drawable.mozac_ic_globe_24)
            scaleType = if (home) ImageView.ScaleType.CENTER else ImageView.ScaleType.CENTER_INSIDE
        }
        if (itemView.isAttachedToWindow) requestThumbnail()
    }

    private var thumbnailJob: Job? = null

    internal fun requestThumbnail() {
        val storage = thumbnailStorage ?: return
        val current = tab ?: return
        if (current.content.url == "about:homepage" || thumbnailView.drawable != null || thumbnailJob?.isActive == true) return
        val owner = itemView.findViewTreeLifecycleOwner() ?: return
        val tray = itemView.parent as? RecyclerView
        thumbnailJob = owner.lifecycleScope.launch {
            // A flung card often leaves the viewport before storage has to decode anything.
            if (tray?.scrollState == RecyclerView.SCROLL_STATE_SETTLING) delay(90)
            if (!itemView.isAttachedToWindow) return@launch
            val target = if (itemView.resources.getBoolean(R.bool.jian_wide_window)) 240 else THUMBNAIL_SIZE
            val size = target.dpToPx(thumbnailView.context.resources.displayMetrics)
            val loading = storage.loadThumbnail(ImageLoadRequest(current.id, size, current.content.private))
            try {
                val bitmap = loading.await() ?: return@launch
                if (itemView.isAttachedToWindow && tab?.id == current.id && tab?.content?.url == current.content.url) {
                    thumbnailView.setImageBitmap(bitmap)
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                // Keep the globe placeholder for an absent or unreadable cached thumbnail.
            } finally {
                loading.cancel()
            }
        }
    }

    internal fun clearThumbnail(recycled: Boolean = true) {
        thumbnailJob?.cancel()
        thumbnailJob = null
        if (recycled) {
            thumbnailView.setImageDrawable(null)
            tab = null
        }
    }

    @VisibleForTesting
    internal var styling: TabsTrayStyling? = null

    override fun updateSelectedTabIndicator(showAsSelected: Boolean) {
        val isPrivate = tab?.content?.private == true
        itemView.isSelected = showAsSelected
        titleView.setTypeface(null, if (showAsSelected) android.graphics.Typeface.BOLD else android.graphics.Typeface.NORMAL)
        card.strokeColor = card.context.getColor(when {
            keepAlive && !isPrivate -> R.color.jian_tab_keep_alive_outline
            showAsSelected -> if (isPrivate) tabGroupInk(true) else R.color.jian_browser_focus
            else -> R.color.jian_browser_menu_divider
        })
        card.strokeWidth = (if (showAsSelected || keepAlive && !isPrivate) 2 else 1).dpToPx(card.resources.displayMetrics)
    }

    companion object {
        @Dimension(unit = DP) private const val THUMBNAIL_SIZE = 180
    }
}
