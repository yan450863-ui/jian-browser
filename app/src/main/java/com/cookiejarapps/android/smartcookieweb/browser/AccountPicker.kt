package com.cookiejarapps.android.smartcookieweb.browser

import com.cookiejarapps.android.smartcookieweb.components.toolbar.JianFeedback

import android.app.Activity
import android.app.Dialog
import android.app.KeyguardManager
import android.content.Context
import android.graphics.Color
import android.graphics.Rect
import android.graphics.drawable.ColorDrawable
import android.text.TextUtils
import android.view.Gravity
import android.view.View
import android.view.Window
import android.view.WindowManager
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.fragment.app.Fragment
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.lifecycle.withResumed
import com.cookiejarapps.android.smartcookieweb.R
import com.cookiejarapps.android.smartcookieweb.components.Components
import com.cookiejarapps.android.smartcookieweb.components.toolbar.JianChromeStyle
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import mozilla.components.browser.state.selector.selectedTab
import mozilla.components.browser.state.state.TabSessionState
import mozilla.components.lib.state.ext.flow
import kotlin.math.roundToInt

/** Shows the saved accounts for the focused login field and fills after device verification. */
internal class AccountPicker(private val fragment: Fragment) {
    private var afterUnlock: (() -> Unit)? = null
    private val unlock = fragment.registerForActivityResult(ActivityResultContracts.StartActivityForResult()) {
        val action = afterUnlock
        afterUnlock = null
        if (it.resultCode == Activity.RESULT_OK) action?.invoke()
    }

    fun bind(app: Components) {
        val owner = fragment.viewLifecycleOwner
        val context = fragment.requireContext()
        val store = app.store
        val service = app.passwordFill
        owner.lifecycleScope.launch {
            owner.repeatOnLifecycle(Lifecycle.State.RESUMED) {
                service.clicks.collectLatest { click ->
                    val page = store.state.selectedTab ?: return@collectLatest
                    val site = passwordFillSite(page) ?: return@collectLatest
                    fun current(): TabSessionState? = store.state.selectedTab?.takeIf {
                        it.id == page.id && it.engineState.engineSession === click.port.engineSession &&
                            it.content.loadRequest == page.content.loadRequest && it.content.url == click.url &&
                            passwordFillSite(it) == site && service.latest === click
                    }
                    if (current() == null || afterUnlock != null ||
                        !fragment.requireActivity().hasWindowFocus()) return@collectLatest
                    val rows = passwordResult { app.passwords.accountsForSite(site) }
                    if (current() == null || !fragment.requireActivity().hasWindowFocus()) return@collectLatest
                    if (rows == null) {
                        Toast.makeText(context, R.string.jian_password_read_failed, Toast.LENGTH_SHORT).show()
                        return@collectLatest
                    }
                    if (rows.isEmpty()) return@collectLatest

                    val dialog = createPicker(context, site, rows) { index ->
                        if (current() == null) return@createPicker
                        val lock = context.getSystemService(KeyguardManager::class.java)
                        val intent = lock?.takeIf { it.isDeviceSecure }
                            ?.createConfirmDeviceCredentialIntent(context.getString(R.string.jian_password_unlock_fill), site)
                        if (intent == null) {
                            Toast.makeText(context, R.string.jian_password_lock_required, Toast.LENGTH_SHORT).show()
                            return@createPicker
                        }
                        afterUnlock = {
                            owner.lifecycleScope.launch {
                                owner.withResumed { }
                                if (current() == null || passwordResult {
                                        service.fill(page, rows[index].id, click, ::current)
                                    } != JianPasswordFill.Result.FILLED) {
                                    Toast.makeText(context, R.string.jian_password_retry_fill, Toast.LENGTH_SHORT).show()
                                }
                            }
                        }
                        try {
                            unlock.launch(intent)
                        } catch (_: android.content.ActivityNotFoundException) {
                            afterUnlock = null
                            Toast.makeText(context, R.string.jian_password_lock_unavailable, Toast.LENGTH_SHORT).show()
                        }
                    }
                    if (!positionPicker(dialog, click)) return@collectLatest
                    coroutineScope {
                        val monitor = launch {
                            store.flow(owner).collect { if (current() == null) dialog.dismiss() }
                        }
                        dialog.setOnDismissListener { monitor.cancel() }
                        try {
                            dialog.show()
                            monitor.join()
                        } finally {
                            dialog.dismiss()
                        }
                    }
                }
            }
        }
    }

    private fun createPicker(
        context: Context,
        site: String,
        rows: List<JianPasswords.SavedAccount>,
        onSelected: (Int) -> Unit,
    ): Dialog {
        fun dp(value: Int) = JianChromeStyle.dp(context, value)
        fun label(size: Float, color: Int) = TextView(context).apply {
            textSize = size
            setTextColor(context.getColor(color))
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
        }

        val dialog = Dialog(context)
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE)
        val panel = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(6), dp(6), dp(6), dp(6))
            background = JianChromeStyle.shape(context, context.getColor(R.color.jian_browser_surface), 16).apply {
                setStroke(dp(1), context.getColor(R.color.jian_browser_menu_divider))
            }
            addView(label(14f, R.color.jian_browser_ink).apply {
                setText(R.string.jian_password_accounts)
                if (rows.size > 1) text = context.getString(R.string.jian_saved_account_count, rows.size)
                typeface = android.graphics.Typeface.create("sans-serif-medium", android.graphics.Typeface.NORMAL)
                setPadding(dp(10), dp(4), dp(10), 0)
            })
            addView(label(12f, R.color.jian_browser_muted).apply {
                text = site.removePrefix("https://")
                ellipsize = TextUtils.TruncateAt.MIDDLE
                setPadding(dp(10), 0, dp(10), dp(4))
            })
        }
        val list = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        rows.forEachIndexed { index, account ->
            if (index > 0) list.addView(View(context).apply {
                setBackgroundColor(context.getColor(R.color.jian_browser_menu_divider))
            }, LinearLayout.LayoutParams(-1, dp(1)))
            val row = LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                minimumHeight = dp(56)
                setPadding(dp(10), dp(6), dp(10), dp(6))
                isFocusable = true
                background = JianChromeStyle.background(context, 10)
                setOnClickListener {
                    JianFeedback.tick(this)
                    dialog.dismiss()
                    onSelected(index)
                }
                addView(android.widget.ImageView(context).apply {
                    setImageResource(R.drawable.ic_baseline_lock)
                    setColorFilter(context.getColor(R.color.jian_browser_focus))
                    setPadding(dp(7), dp(7), dp(7), dp(7))
                    background = JianChromeStyle.shape(context, context.getColor(R.color.jian_browser_selected), 10)
                    importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
                }, LinearLayout.LayoutParams(dp(32), dp(32)).apply { marginEnd = dp(10) })
                val labels = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
                labels.addView(label(16f, R.color.jian_browser_ink).apply {
                    text = account.username.ifBlank { context.getString(R.string.jian_password_unnamed) }
                    // Retain both the prefix and domain when similar accounts are long.
                    ellipsize = TextUtils.TruncateAt.MIDDLE
                    setSingleLine()
                })
                labels.addView(label(12f, R.color.jian_browser_muted).apply {
                    setText(R.string.jian_password_masked_hint)
                })
                addView(labels, LinearLayout.LayoutParams(0, -2, 1f))
            }
            list.addView(row)
        }
        panel.addView(ScrollView(context).apply {
            addView(list)
            isVerticalScrollBarEnabled = rows.size > 1
            isScrollbarFadingEnabled = false
        }, LinearLayout.LayoutParams(-1, -2, 1f))
        dialog.setContentView(panel)
        dialog.setCanceledOnTouchOutside(true)
        dialog.window?.apply {
            setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
            addFlags(WindowManager.LayoutParams.FLAG_SECURE)
            clearFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND)
        }
        return dialog
    }

    private fun positionPicker(dialog: Dialog, click: JianPasswordFill.Click): Boolean {
        val window = dialog.window ?: return false
        val engine = fragment.view?.findViewById<View>(R.id.engineView) ?: return false
        fun dp(value: Int) = JianChromeStyle.dp(engine.context, value)
        val frame = Rect().also(engine::getWindowVisibleDisplayFrame)
        val location = IntArray(2).also(engine::getLocationOnScreen)
        val bounds = Rect(location[0], location[1], location[0] + engine.width, location[1] + engine.height)
        if (!bounds.intersect(frame)) return false
        val gap = dp(8)
        bounds.inset(gap, gap)
        if (bounds.isEmpty) return false

        // The page reports CSS pixels relative to the visual viewport, including pinch zoom.
        val scale = click.scale.takeIf { it.isFinite() && it > 0f } ?: engine.resources.displayMetrics.density
        fun px(value: Float, limit: Int) = (value * scale).takeIf { it.isFinite() }
            ?.roundToInt()?.coerceIn(0, limit) ?: 0
        val fieldLeft = location[0] + px(click.x, engine.width)
        val fieldTop = location[1] + px(click.y, engine.height)
        val fieldBottom = location[1] + px(click.bottom, engine.height)
        val above = (fieldTop - gap - bounds.top).coerceAtLeast(0)
        val below = (bounds.bottom - fieldBottom - gap).coerceAtLeast(0)
        val width = minOf(dp(if (engine.resources.configuration.fontScale > 1.1f) 340 else 302), bounds.width())
        val maxHeight = minOf(dp(if (engine.resources.configuration.fontScale > 1.1f) 320 else 264), bounds.height())
        val content = dialog.findViewById<View>(android.R.id.content) ?: return false
        content.measure(View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(maxHeight, View.MeasureSpec.AT_MOST))
        val desired = content.measuredHeight
        val showAbove = above >= desired || (below < desired && above >= below)
        val room = if (showAbove) above else below
        val height = minOf(desired, maxOf(room, dp(112)), maxHeight)
        val top = if (showAbove) fieldTop - gap - height else fieldBottom + gap
        window.setLayout(width, height)
        window.setGravity(Gravity.TOP or Gravity.LEFT)
        window.attributes = window.attributes.apply {
            x = fieldLeft.coerceIn(bounds.left, bounds.right - width) - frame.left
            y = top.coerceIn(bounds.top, bounds.bottom - height) - frame.top
        }
        return true
    }
}
