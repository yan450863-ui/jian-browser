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
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import mozilla.components.lib.state.ext.flow

/** Shows the saved accounts for the focused login field and fills after device verification. */
internal class AccountPicker(private val fragment: Fragment) {
    private var unlocking: JianPasswords.FillOffer? = null
    private var afterUnlock: ((Boolean) -> Unit)? = null
    private val unlock = fragment.registerForActivityResult(ActivityResultContracts.StartActivityForResult()) {
        val action = afterUnlock
        afterUnlock = null
        action?.invoke(it.resultCode == Activity.RESULT_OK)
    }

    fun bind(app: Components) {
        val owner = fragment.viewLifecycleOwner
        val context = fragment.requireContext()
        val passwords = app.passwords
        owner.lifecycleScope.launch {
            owner.repeatOnLifecycle(Lifecycle.State.RESUMED) {
                passwords.fillOffer.collectLatest { offer ->
                    if (offer == null || unlocking === offer) return@collectLatest
                    if (!offer.isCurrent() || unlocking != null || !fragment.requireActivity().hasWindowFocus()) {
                        passwords.finishFill(offer)
                        return@collectLatest
                    }

                    val dialog = createPicker(context, offer.site, offer.accounts) { index ->
                        if (unlocking != null || !offer.isCurrent() || passwords.fillOffer.value !== offer) return@createPicker
                        val lock = context.getSystemService(KeyguardManager::class.java)
                        val intent = lock?.takeIf { it.isDeviceSecure }?.createConfirmDeviceCredentialIntent(
                            context.getString(R.string.jian_password_unlock_fill), offer.site,
                        )
                        if (intent == null) {
                            Toast.makeText(context, R.string.jian_password_lock_required, Toast.LENGTH_SHORT).show()
                            return@createPicker
                        }
                        unlocking = offer
                        val account = offer.accounts[index]
                        owner.lifecycleScope.launch selection@{
                            fun finish() {
                                unlocking = null
                                passwords.finishFill(offer)
                            }
                            fun retry() {
                                Toast.makeText(context, R.string.jian_password_retry_fill, Toast.LENGTH_SHORT).show()
                            }
                            var launched = false
                            try {
                                val form = app.passwordFill.prepareForm(offer.page) {
                                    passwords.fillOffer.value === offer && offer.isCurrent()
                                }
                                if (form == null || !fragment.requireActivity().hasWindowFocus()) {
                                    retry()
                                    return@selection
                                }
                                afterUnlock = { verified ->
                                    owner.lifecycleScope.launch result@{
                                        try {
                                            if (!verified) return@result
                                            val focused = withTimeoutOrNull(1_000) {
                                                owner.withResumed { }
                                                while (!fragment.requireActivity().hasWindowFocus() && offer.isCurrent()) delay(40)
                                                true
                                            } == true
                                            val login = if (focused && offer.isCurrent()) passwordResult {
                                                passwords.accountForFill(account, offer.site)
                                            } else null
                                            val filled = login != null && app.passwordFill.fill(form, login) {
                                                owner.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED) &&
                                                    fragment.requireActivity().hasWindowFocus() && offer.isCurrent()
                                            }
                                            if (!filled) retry()
                                        } finally {
                                            finish()
                                        }
                                    }
                                }
                                unlock.launch(intent)
                                launched = true
                            } catch (_: android.content.ActivityNotFoundException) {
                                Toast.makeText(context, R.string.jian_password_lock_unavailable, Toast.LENGTH_SHORT).show()
                            } finally {
                                if (!launched) {
                                    afterUnlock = null
                                    finish()
                                }
                            }
                        }
                    }
                    positionPicker(dialog)
                    coroutineScope {
                        val monitor = launch {
                            app.store.flow(owner).collect { if (!offer.isCurrent()) dialog.dismiss() }
                        }
                        dialog.setOnDismissListener { monitor.cancel() }
                        try {
                            dialog.show()
                            monitor.join()
                        } finally {
                            dialog.dismiss()
                            if (unlocking !== offer) passwords.finishFill(offer)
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
                text = site.removePrefix("https://")
                ellipsize = TextUtils.TruncateAt.MIDDLE
                typeface = android.graphics.Typeface.create("sans-serif-medium", android.graphics.Typeface.NORMAL)
                setPadding(dp(10), dp(4), dp(10), dp(4))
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
                    onSelected(index)
                    dialog.dismiss()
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

    private fun positionPicker(dialog: Dialog) {
        val window = dialog.window ?: return
        val view = fragment.requireView()
        val frame = Rect().also(view::getWindowVisibleDisplayFrame)
        fun dp(value: Int) = JianChromeStyle.dp(view.context, value)
        val top = maxOf(dp(12), frame.height() / 5)
        if (frame.width() > 0 && frame.height() > top) {
            val width = minOf(dp(340), frame.width())
            val height = minOf(dp(264), frame.height() - top)
            val content = dialog.findViewById<View>(android.R.id.content)
            content?.measure(View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(height, View.MeasureSpec.AT_MOST))
            window.setLayout(width, content?.measuredHeight?.takeIf { it > 0 } ?: height)
        }
        window.setGravity(Gravity.TOP or Gravity.CENTER_HORIZONTAL)
        window.attributes = window.attributes.apply { y = top }
        // Keep the login field and its native autocomplete request focused.
        window.addFlags(WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE)
    }
}
