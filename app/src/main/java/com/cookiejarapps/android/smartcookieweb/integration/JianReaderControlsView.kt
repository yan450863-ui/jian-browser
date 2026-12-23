// SPDX-License-Identifier: Apache-2.0
package com.cookiejarapps.android.smartcookieweb.integration

import android.content.Context
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.View
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.appcompat.app.AlertDialog
import com.cookiejarapps.android.smartcookieweb.R
import com.cookiejarapps.android.smartcookieweb.components.toolbar.JianChromeStyle
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import mozilla.components.feature.readerview.ReaderViewFeature.ColorScheme
import mozilla.components.feature.readerview.ReaderViewFeature.FontType
import mozilla.components.feature.readerview.view.ReaderViewControlsView

enum class ReaderAppearanceSection { ALL, FONT, THEME }

/** Native Jian presentation of the real AC ReaderViewControlsView. The Reader presenter
 * supplies persisted preferences and its listener changes and saves actual Gecko settings. */
internal class JianReaderControlsView(private val context: Context) : ReaderViewControlsView {
    override var listener: ReaderViewControlsView.Listener? = null
    private var section = ReaderAppearanceSection.ALL
    private var currentFont = FontType.SERIF
    private var currentSize = 3
    private var currentScheme = ColorScheme.LIGHT
    // ReaderViewFeature checks asView().visibility when handling Back, even with a dialog UI.
    private val visibilityProxy = View(context).apply { visibility = View.GONE }
    private var dialog: AlertDialog? = null
    private var sizeValue: TextView? = null
    private var decrease: TextView? = null
    private var increase: TextView? = null
    private var sample: TextView? = null
    private val fontChoices = mutableMapOf<FontType, TextView>()
    private data class ThemeChoice(val root: LinearLayout, val label: TextView, val swatch: TextView)
    private val themeChoices = mutableMapOf<ColorScheme, ThemeChoice>()

    fun selectSection(value: ReaderAppearanceSection) { section = value }
    override fun tryInflate() = true
    override fun asView(): View = visibilityProxy
    override fun setFont(font: FontType) { currentFont = font; renderState() }
    override fun setFontSize(size: Int) { currentSize = size.coerceIn(1, 9); renderState() }
    override fun setColorScheme(colorScheme: ColorScheme) { currentScheme = colorScheme; renderState() }

    private fun dp(n: Int) = JianChromeStyle.dp(context, n)
    private val ink get() = context.getColor(R.color.jian_browser_ink)
    private val muted get() = context.getColor(R.color.jian_browser_muted)
    private val focus get() = context.getColor(R.color.jian_browser_focus)

    private fun label(value: Int, size: Float = 13f, emphasis: Boolean = false) = TextView(context).apply {
        setText(value)
        textSize = size
        setTextColor(if (emphasis) ink else muted)
        if (emphasis) typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
        includeFontPadding = false
    }

    private fun button(textRes: Int, action: () -> Unit) = TextView(context).apply {
        setText(textRes)
        textSize = 14f
        gravity = Gravity.CENTER
        minimumHeight = dp(48)
        setTextColor(JianChromeStyle.ink(context))
        background = JianChromeStyle.background(context)
        isFocusable = true
        setOnClickListener { if (listener != null && dialog?.isShowing == true) action() }
    }

    private fun LinearLayout.addSpacing(height: Int) {
        addView(View(context).apply { importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO },
            LinearLayout.LayoutParams(-1, dp(height)))
    }

    private fun fontPanel(body: LinearLayout) {
        body.addView(label(R.string.jian_reader_font_size, 14f, true))
        body.addSpacing(8)
        val row = LinearLayout(context).apply { gravity = Gravity.CENTER_VERTICAL }
        decrease = button(R.string.jian_reader_size_minus) {
            listener?.let { currentSize = it.onFontSizeDecreased().coerceIn(1, 9); renderState() }
        }.apply { contentDescription = context.getString(R.string.jian_reader_size_decrease) }
        increase = button(R.string.jian_reader_size_plus) {
            listener?.let { currentSize = it.onFontSizeIncreased().coerceIn(1, 9); renderState() }
        }.apply { contentDescription = context.getString(R.string.jian_reader_size_increase) }
        sizeValue = TextView(context).apply {
            gravity = Gravity.CENTER
            textSize = 17f
            typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
            setTextColor(ink)
            accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE
        }
        row.addView(decrease, LinearLayout.LayoutParams(0, dp(48), 1f))
        row.addView(sizeValue, LinearLayout.LayoutParams(0, dp(48), 1f))
        row.addView(increase, LinearLayout.LayoutParams(0, dp(48), 1f))
        body.addView(row)
        body.addSpacing(16)
        body.addView(label(R.string.jian_reader_font_family, 14f, true))
        body.addSpacing(8)
        val choices = LinearLayout(context)
        listOf(FontType.SANSSERIF to R.string.jian_reader_sans_serif, FontType.SERIF to R.string.jian_reader_serif).forEach { (type, name) ->
            val choice = button(name) {
                listener?.let { it.onFontChanged(type); currentFont = type; renderState() }
            }
            fontChoices[type] = choice
            choices.addView(choice, LinearLayout.LayoutParams(0, dp(48), 1f))
        }
        body.addView(choices)
    }

    private fun colors(scheme: ColorScheme): Pair<Int, Int> = when (scheme) {
        ColorScheme.LIGHT -> 0xFFFFFFFF.toInt() to 0xFF222222.toInt()
        ColorScheme.SEPIA -> 0xFFF3E9D2.toInt() to 0xFF4B3A25.toInt()
        ColorScheme.DARK -> 0xFF202124.toInt() to 0xFFE8E8E8.toInt()
    }

    private fun themeName(scheme: ColorScheme) = when (scheme) {
        ColorScheme.LIGHT -> R.string.jian_reader_light
        ColorScheme.SEPIA -> R.string.jian_reader_sepia
        ColorScheme.DARK -> R.string.jian_reader_dark
    }

    private fun themePanel(body: LinearLayout) {
        body.addView(label(R.string.jian_reader_color_scheme, 14f, true))
        body.addSpacing(8)
        val row = LinearLayout(context).apply { gravity = Gravity.CENTER_VERTICAL }
        listOf(ColorScheme.LIGHT, ColorScheme.SEPIA, ColorScheme.DARK).forEach { scheme ->
            val tile = LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER
                minimumHeight = dp(72)
                setPadding(dp(3), dp(4), dp(3), dp(4))
                background = JianChromeStyle.background(context)
                isFocusable = true
                setOnClickListener {
                    if (dialog?.isShowing == true) listener?.let {
                        it.onColorSchemeChanged(scheme); currentScheme = scheme; renderState()
                    }
                }
            }
            val swatch = TextView(context).apply {
                text = "Aa"
                gravity = Gravity.CENTER
                textSize = 19f
                typeface = Typeface.create("serif", Typeface.NORMAL)
                importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
            }
            val title = label(themeName(scheme), 12f).apply {
                gravity = Gravity.CENTER
                importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
            }
            tile.addView(swatch, LinearLayout.LayoutParams(-1, dp(42)))
            tile.addView(title, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(4) })
            themeChoices[scheme] = ThemeChoice(tile, title, swatch)
            row.addView(tile, LinearLayout.LayoutParams(0, -2, 1f).apply { marginStart = dp(2); marginEnd = dp(2) })
        }
        body.addView(row)
    }

    override fun showControls() {
        if (listener == null) return
        hideControls()
        val body = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(8), dp(20), dp(12))
        }
        if (section != ReaderAppearanceSection.THEME) fontPanel(body)
        if (section == ReaderAppearanceSection.ALL) body.addSpacing(20)
        if (section != ReaderAppearanceSection.FONT) themePanel(body)
        body.addSpacing(16)
        sample = TextView(context).apply {
            setText(R.string.jian_reader_preview)
            setPadding(dp(12), dp(12), dp(12), dp(12))
            minLines = 2
            includeFontPadding = false
        }
        body.addView(sample, LinearLayout.LayoutParams(-1, -2))
        val scroll = ScrollView(context).apply {
            isFillViewport = false
            addView(body)
        }
        val opened = MaterialAlertDialogBuilder(context)
            .setTitle(when (section) {
                ReaderAppearanceSection.FONT -> R.string.jian_reader_font_settings
                ReaderAppearanceSection.THEME -> R.string.jian_reader_theme_settings
                ReaderAppearanceSection.ALL -> R.string.jian_reader_settings
            })
            .setView(scroll)
            .setPositiveButton(R.string.jian_reader_done, null)
            .create()
        dialog = opened
        opened.setOnDismissListener {
            if (dialog === opened) {
                dialog = null
                visibilityProxy.visibility = View.GONE
                clearControls()
            }
        }
        try {
            opened.show()
            visibilityProxy.visibility = View.VISIBLE
            renderState()
        } catch (_: android.view.WindowManager.BadTokenException) {
            dialog = null
            visibilityProxy.visibility = View.GONE
            clearControls()
        }
    }

    private fun renderState() {
        sizeValue?.apply {
            text = context.getString(R.string.jian_reader_size_value, currentSize)
            contentDescription = context.getString(R.string.jian_reader_size_value, currentSize)
        }
        decrease?.isEnabled = listener != null && currentSize > 1
        increase?.isEnabled = listener != null && currentSize < 9
        fontChoices.forEach { (type, button) ->
            val selected = type == currentFont
            button.isSelected = selected
            val name = context.getString(if (type == FontType.SERIF) R.string.jian_reader_serif else R.string.jian_reader_sans_serif)
            button.text = if (selected) "$name ✓" else name
            button.setTextColor(if (selected) focus else ink)
        }
        themeChoices.forEach { (scheme, option) ->
            val selected = scheme == currentScheme
            val name = context.getString(themeName(scheme))
            val (background, foreground) = colors(scheme)
            option.root.isSelected = selected
            option.root.contentDescription = if (selected) name + "，" + context.getString(R.string.jian_reader_selected) else name
            option.label.text = if (selected) "$name ✓" else name
            option.label.setTextColor(if (selected) focus else muted)
            option.swatch.setTextColor(foreground)
            option.swatch.background = GradientDrawable().apply {
                setColor(background); cornerRadius = dp(8).toFloat()
                setStroke(dp(if (selected) 2 else 1), if (selected) focus else context.getColor(R.color.jian_browser_menu_divider))
            }
        }
        sample?.apply {
            val (backgroundColor, foreground) = colors(currentScheme)
            background = JianChromeStyle.shape(context, backgroundColor, 8)
            setTextColor(foreground)
            typeface = Typeface.create(if (currentFont == FontType.SERIF) "serif" else "sans-serif", Typeface.NORMAL)
            textSize = (12 + currentSize * 2).toFloat()
        }
    }

    private fun clearControls() {
        sizeValue = null; decrease = null; increase = null; sample = null
        fontChoices.clear(); themeChoices.clear()
    }

    override fun hideControls() {
        val old = dialog
        dialog = null
        visibilityProxy.visibility = View.GONE
        old?.dismiss()
        clearControls()
    }
}
