package com.cookiejarapps.android.smartcookieweb.settings

import android.content.Context
import androidx.appcompat.app.AppCompatDelegate
import com.cookiejarapps.android.smartcookieweb.R
import com.cookiejarapps.android.smartcookieweb.ext.components
import com.cookiejarapps.android.smartcookieweb.ext.isAppInDarkTheme
import com.cookiejarapps.android.smartcookieweb.preferences.UserPreferences
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.materialswitch.MaterialSwitch

internal object JianNightMode {
    fun dark(context: Context) = when (UserPreferences(context).webThemeChoice) {
        ThemeChoice.DARK.ordinal -> true
        ThemeChoice.SYSTEM.ordinal -> context.applicationContext.isAppInDarkTheme()
        else -> false
    }

    fun applyTheme(context: Context) {
        AppCompatDelegate.setDefaultNightMode(when (UserPreferences(context).webThemeChoice) {
            ThemeChoice.DARK.ordinal -> AppCompatDelegate.MODE_NIGHT_YES
            ThemeChoice.SYSTEM.ordinal -> AppCompatDelegate.MODE_NIGHT_FOLLOW_SYSTEM
            else -> AppCompatDelegate.MODE_NIGHT_NO
        })
    }

    fun syncPages(context: Context) {
        val components = context.components
        val scheme = components.darkEnabled()
        if (components.engine.settings.preferredColorScheme != scheme) {
            components.engine.settings.preferredColorScheme = scheme
        }
        components.mediaSniffer.syncControl()
    }

    fun choose(context: Context, choice: ThemeChoice) {
        UserPreferences(context).webThemeChoice = choice.ordinal
        syncPages(context)
        applyTheme(context)
    }

    fun show(context: Context) {
        val prefs = UserPreferences(context)
        var choice = ThemeChoice.entries.getOrNull(prefs.webThemeChoice) ?: ThemeChoice.LIGHT
        val fallback = MaterialSwitch(context).apply {
            text = "将浅色网页转为深色"
            isChecked = prefs.darkenLightPages
            val inset = (24 * resources.displayMetrics.density).toInt()
            setPadding(inset, inset / 2, inset, inset / 2)
        }
        MaterialAlertDialogBuilder(context)
            .setTitle(R.string.jian_night_settings)
            .setSingleChoiceItems(arrayOf("浅色", "深色", "跟随系统"), choice.ordinal) { _, index ->
                choice = ThemeChoice.entries[index]
            }
            .setView(fallback)
            .setNegativeButton(android.R.string.cancel, null)
            .setPositiveButton(android.R.string.ok) { _, _ ->
                prefs.darkenLightPages = fallback.isChecked
                choose(context, choice)
            }.show()
    }
}
