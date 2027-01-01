package com.cookiejarapps.android.smartcookieweb.settings.fragment

import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.updatePadding
import androidx.preference.Preference
import androidx.preference.Preference.OnPreferenceChangeListener
import androidx.preference.Preference.OnPreferenceClickListener
import androidx.preference.PreferenceFragmentCompat
import androidx.recyclerview.widget.RecyclerView
import com.cookiejarapps.android.smartcookieweb.R

abstract class BaseSettingsFragment : PreferenceFragmentCompat() {

    override fun onViewCreated(view: View, savedInstanceState: android.os.Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        setDivider(null)
    }

    override fun onCreateAdapter(preferenceScreen: androidx.preference.PreferenceScreen): RecyclerView.Adapter<*> {
        fun style(group: androidx.preference.PreferenceGroup) {
            for (index in 0 until group.preferenceCount) {
                val entry = group.getPreference(index)
                when (entry) {
                    is androidx.preference.PreferenceCategory -> {
                        entry.layoutResource = R.layout.jian_preference_section
                        style(entry)
                    }
                    is androidx.preference.SeekBarPreference -> entry.isIconSpaceReserved = false
                    else -> if (entry.key != "pref_version") {
                        entry.layoutResource = R.layout.jian_preference
                        entry.isIconSpaceReserved = false
                        entry.widgetLayoutResource = when {
                            entry is androidx.preference.SwitchPreferenceCompat -> R.layout.jian_preference_switch
                            entry is com.cookiejarapps.android.smartcookieweb.settings.GesturePreference -> R.layout.jian_preference_split_switch
                            entry.isSelectable -> R.layout.jian_preference_arrow
                            else -> 0
                        }
                    }
                }
            }
        }
        style(preferenceScreen)
        return super.onCreateAdapter(preferenceScreen)
    }

    protected fun switchPreference(
        preference: String,
        isChecked: Boolean,
        isEnabled: Boolean = true,
        summary: String? = null,
        onCheckChange: (Boolean) -> Unit
    ) = findPreference<androidx.preference.SwitchPreferenceCompat>(preference)?.apply {
        this.isChecked = isChecked
        this.isEnabled = isEnabled
        summary?.let {
            this.summary = summary
        }
        onPreferenceChangeListener = OnPreferenceChangeListener { _, any: Any ->
            onCheckChange(any as Boolean)
            true
        }
    }

    protected fun clickablePreference(
        preference: String,
        isEnabled: Boolean = true,
        summary: String? = null,
        onClick: () -> Unit
    ) = clickableDynamicPreference(
        preference = preference,
        isEnabled = isEnabled,
        summary = summary,
        onClick = { onClick() }
    )

    protected fun clickableDynamicPreference(
        preference: String,
        isEnabled: Boolean = true,
        summary: String? = null,
        onClick: (SummaryUpdater) -> Unit
    ) = findPreference<Preference>(preference)?.apply {
        this.isEnabled = isEnabled
        summary?.let {
            this.summary = summary
        }
        val summaryUpdate = SummaryUpdater(this)
        onPreferenceClickListener = OnPreferenceClickListener {
            onClick(summaryUpdate)
            true
        }
    }

    protected fun seekbarPreference(
        preference: String,
        isEnabled: Boolean = true,
        summary: String? = null,
        onStateChanged: (Int) -> Unit
    ) = findPreference<androidx.preference.SeekBarPreference>(preference)?.apply {
        this.isEnabled = isEnabled
        summary?.let {
            this.summary = summary
        }
        val summaryUpdate = SummaryUpdater(this)
        onPreferenceChangeListener = OnPreferenceChangeListener { preference: Preference, newValue: Any ->
            onStateChanged(newValue as Int)
            true
        }
    }

}