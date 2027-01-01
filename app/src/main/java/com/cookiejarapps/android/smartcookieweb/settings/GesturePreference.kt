// SPDX-License-Identifier: Apache-2.0
package com.cookiejarapps.android.smartcookieweb.settings

import android.animation.ObjectAnimator
import android.content.Context
import android.graphics.Rect
import android.graphics.drawable.ColorDrawable
import android.widget.RadioGroup
import android.widget.ScrollView
import androidx.core.view.doOnPreDraw
import com.cookiejarapps.android.smartcookieweb.components.toolbar.JianChromeStyle
import com.cookiejarapps.android.smartcookieweb.settings.fragment.settingsSearchMatcher
import com.google.android.material.radiobutton.MaterialRadioButton
import android.util.AttributeSet
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.TextView
import androidx.preference.Preference
import androidx.preference.PreferenceViewHolder
import com.cookiejarapps.android.smartcookieweb.R
import com.cookiejarapps.android.smartcookieweb.preferences.UserPreferences
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.materialswitch.MaterialSwitch

class GesturePreference(context: Context, attrs: AttributeSet) : Preference(context, attrs) {
    private val prefs = UserPreferences(context)
    companion object {
        private val modes = listOf("智能双指", "单指前进后退", "仅网页栏目", "关闭")
        private const val REFRESH = "下拉刷新"
        private const val TOOLBAR = "工具栏手势"
        private const val CLOSE = "侧滑关闭标签"
        private val targets = linkedMapOf(
            REFRESH to REFRESH,
            TOOLBAR to "$TOOLBAR 切换标签 工具栏切换标签",
            CLOSE to "$CLOSE 侧滑关闭标签页",
            "网页手势" to "网页手势 智能双指 单指前进后退 仅网页栏目 关闭网页手势 滑动"
        )
        val searchTerms = targets.values.joinToString(" ")
    }
    var searchQuery = ""
    private val mode get() = prefs.pageGestureMode.takeIf { it in modes.indices } ?: 0

    init { updateState() }

    private fun updateState() {
        summary = if (prefs.gesturesEnabled) "网页手势 · " + modes[mode] else "已关闭"
    }

    override fun onBindViewHolder(holder: PreferenceViewHolder) {
        super.onBindViewHolder(holder)
        (holder.findViewById(R.id.switchWidget) as MaterialSwitch).apply {
            setOnCheckedChangeListener(null)
            isClickable = true
            isFocusable = true
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_YES
            contentDescription = "手势总开关"
            isChecked = prefs.gesturesEnabled
            setOnCheckedChangeListener { _, enabled ->
                prefs.gesturesEnabled = enabled
                updateState()
            }
        }
    }

    override fun onClick() {
        val builder = MaterialAlertDialogBuilder(context)
        val ctx = builder.context
        fun dp(value: Int) = JianChromeStyle.dp(ctx, value)
        val rows = LinearLayout(ctx).apply { orientation = LinearLayout.VERTICAL }
        val inflater = LayoutInflater.from(ctx)
        val enabled = prefs.gesturesEnabled
        val matches = settingsSearchMatcher(searchQuery)
        val target = if (searchQuery.isBlank() || matches(listOf(title))) null else
            targets.entries.firstOrNull { matches(listOf(it.value, title)) }?.key
        var highlight: View? = null

        val heading = inflater.inflate(R.layout.jian_preference_section, rows, false) as ViewGroup
        heading.getChildAt(0).visibility = View.GONE
        heading.findViewById<TextView>(android.R.id.title).text = "网页手势"
        rows.addView(heading)
        val group = RadioGroup(ctx).apply { setPaddingRelative(dp(16), 0, dp(16), dp(6)) }
        modes.forEachIndexed { index, label ->
            val option = MaterialRadioButton(ctx).apply {
                id = View.generateViewId()
                text = label
                textSize = 16f
                setPaddingRelative(dp(8), 0, 0, 0)
                minHeight = dp(48)
                isEnabled = enabled
                isChecked = index == mode
                setOnClickListener {
                    prefs.pageGestureMode = index
                    updateState()
                }
            }
            group.addView(option, ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
            if (target == "网页手势" && matches(listOf(label, title))) highlight = option
        }
        rows.addView(group)
        if (target == "网页手势" && highlight == null) highlight = group
        rows.addView(View(ctx).apply { setBackgroundResource(R.color.jian_browser_menu_divider) },
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(1)).apply {
                setMargins(dp(20), 0, dp(20), 0)
            })

        fun toggle(label: String, value: Boolean, save: (Boolean) -> Unit) {
            val item = inflater.inflate(R.layout.jian_preference, rows, false) as ViewGroup
            item.findViewById<TextView>(android.R.id.title).text = label
            item.findViewById<TextView>(android.R.id.summary).visibility = View.GONE
            val frame = item.findViewById<ViewGroup>(android.R.id.widget_frame)
            inflater.inflate(R.layout.jian_preference_switch, frame)
            val control = frame.findViewById<MaterialSwitch>(R.id.switchWidget)
            control.isChecked = value
            control.isEnabled = enabled
            control.isClickable = true
            control.isFocusable = true
            control.importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_YES
            control.contentDescription = label
            control.setOnCheckedChangeListener { _, checked -> save(checked) }
            item.setOnClickListener { control.toggle() }
            item.isEnabled = enabled
            item.importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
            item.findViewById<TextView>(android.R.id.title).importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
            rows.addView(item)
            if (target == label) highlight = item
        }
        toggle(REFRESH, prefs.swipeToRefresh) { prefs.swipeToRefresh = it }
        toggle(TOOLBAR, prefs.swipeToolbarForTabs) { prefs.swipeToolbarForTabs = it }
        toggle(CLOSE, prefs.swipeCloseTabs) { prefs.swipeCloseTabs = it }
        if (!enabled) rows.alpha = 0.62f
        val body = ScrollView(ctx).apply { addView(rows) }
        builder.setTitle(title).setView(body).setPositiveButton("完成", null).show()
        highlight?.let { row ->
            row.doOnPreDraw {
                row.requestRectangleOnScreen(Rect(0, 0, row.width, row.height), true)
                val tint = ColorDrawable(ctx.getColor(R.color.jian_settings_text)).apply {
                    setBounds(0, 0, row.width, row.height)
                }
                row.overlay.add(tint)
                ObjectAnimator.ofInt(tint, "alpha", 0, 36, 0).apply {
                    duration = 950
                    start()
                }
            }
        }
    }
}
