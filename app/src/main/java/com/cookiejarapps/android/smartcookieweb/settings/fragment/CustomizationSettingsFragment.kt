package com.cookiejarapps.android.smartcookieweb.settings.fragment

import android.app.Activity
import android.content.DialogInterface
import android.content.Intent
import android.os.Bundle
import android.widget.EditText
import android.widget.Toast
import androidx.activity.result.ActivityResultLauncher
import androidx.activity.result.contract.ActivityResultContracts
import androidx.preference.Preference
import androidx.preference.SeekBarPreference
import androidx.preference.SwitchPreferenceCompat
import com.cookiejarapps.android.smartcookieweb.R
import com.cookiejarapps.android.smartcookieweb.settings.websiteAddress
import com.cookiejarapps.android.smartcookieweb.preferences.UserPreferences
import com.cookiejarapps.android.smartcookieweb.settings.HomepageBackgroundChoice
import com.google.android.material.dialog.MaterialAlertDialogBuilder


class CustomizationSettingsFragment : BaseSettingsFragment() {

    override fun onViewCreated(view: android.view.View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        if (arguments?.getBoolean("scroll_to_font") == true) {
            scrollToPreference(getString(R.string.key_auto_font_size))
        }
    }

    private lateinit var getBackgroundImageUri: ActivityResultLauncher<Intent>

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        getBackgroundImageUri = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
            if (result.resultCode != Activity.RESULT_OK) return@registerForActivityResult
            val uri = result.data?.data
            if (uri == null || runCatching {
                    requireContext().contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
                }.isFailure) {
                Toast.makeText(requireContext(), R.string.failed, Toast.LENGTH_LONG).show()
                return@registerForActivityResult
            }
            saveBackground(HomepageBackgroundChoice.GALLERY, uri.toString())
        }
    }

    override fun onCreatePreferences(savedInstanceState: Bundle?, s: String?) {
        addPreferencesFromResource(R.xml.preferences_customization)

        switchPreference(
            preference = requireContext().resources.getString(R.string.key_move_navbar),
            isChecked = UserPreferences(requireContext()).shouldUseBottomToolbar,
            onCheckChange = {
                UserPreferences(requireContext()).shouldUseBottomToolbar = it
            }
        )

        switchPreference(
            preference = requireContext().resources.getString(R.string.key_swipe_refresh),
            isChecked = UserPreferences(requireContext()).swipeToRefresh,
            onCheckChange = {
                UserPreferences(requireContext()).swipeToRefresh = it
                Toast.makeText(
                    context,
                    requireContext().resources.getText(R.string.app_restart),
                    Toast.LENGTH_LONG
                ).show()
            }
        )

        switchPreference(
            preference = "jian_swipe_toolbar_tabs",
            isChecked = UserPreferences(requireContext()).swipeToolbarForTabs,
            onCheckChange = { UserPreferences(requireContext()).swipeToolbarForTabs = it }
        )

        switchPreference(
            preference = requireContext().resources.getString(R.string.key_hide_url_bar),
            isChecked = UserPreferences(requireContext()).hideBarWhileScrolling,
            onCheckChange = {
                UserPreferences(requireContext()).hideBarWhileScrolling = it
                Toast.makeText(
                    context,
                    requireContext().resources.getText(R.string.app_restart),
                    Toast.LENGTH_LONG
                ).show()
            }
        )

        switchPreference(
            preference = requireContext().resources.getString(R.string.key_show_protocol),
            isChecked = UserPreferences(requireContext()).showUrlProtocol,
            onCheckChange = {
                UserPreferences(requireContext()).showUrlProtocol = it
                Toast.makeText(
                    context,
                    requireContext().resources.getText(R.string.app_restart),
                    Toast.LENGTH_LONG
                ).show()
            }
        )

        switchPreference(
            preference = requireContext().resources.getString(R.string.key_show_tabs_in_grid),
            isChecked = UserPreferences(requireContext()).showTabsInGrid,
            onCheckChange = {
                UserPreferences(requireContext()).showTabsInGrid = it
                Toast.makeText(
                    context,
                    requireContext().resources.getText(R.string.app_restart),
                    Toast.LENGTH_LONG
                ).show()
            }
        )

        switchPreference(
            preference = requireContext().resources.getString(R.string.key_shortcuts_visible),
            isChecked = UserPreferences(requireContext()).showShortcuts,
            onCheckChange = {
                UserPreferences(requireContext()).showShortcuts = it
                Toast.makeText(
                    context,
                    requireContext().resources.getText(R.string.app_restart),
                    Toast.LENGTH_LONG
                ).show()
            }
        )

        switchPreference(
            preference = requireContext().resources.getString(R.string.key_stack_from_bottom),
            isChecked = UserPreferences(requireContext()).stackFromBottom,
            onCheckChange = {
                UserPreferences(requireContext()).stackFromBottom = it
                Toast.makeText(
                    context,
                    requireContext().resources.getText(R.string.app_restart),
                    Toast.LENGTH_LONG
                ).show()
            }
        )

        switchPreference(
            preference = requireContext().resources.getString(R.string.key_load_shortcut_icons),
            isChecked = UserPreferences(requireContext()).loadShortcutIcons,
            onCheckChange = {
                UserPreferences(requireContext()).loadShortcutIcons = it
            }
        )

        clickablePreference(
            preference = requireContext().resources.getString(R.string.key_web_theme_type),
            onClick = { pickWebTheme() }
        )

        clickablePreference(
            preference = requireContext().resources.getString(R.string.key_homepage_background_image),
            onClick = { pickHomepageBackground() },
            summary = resources.getStringArray(R.array.homepage_background_image_types)
                .getOrNull(UserPreferences(requireContext()).homepageBackgroundChoice)
        )

        switchPreference(
            preference = requireContext().resources.getString(R.string.key_auto_font_size),
            isChecked = UserPreferences(requireContext()).autoFontSize,
            onCheckChange = {
                UserPreferences(requireContext()).autoFontSize = it
                preferenceScreen.findPreference<SeekBarPreference>(resources.getString(R.string.key_font_size_factor))!!.isEnabled =
                    !it
                Toast.makeText(
                    context,
                    requireContext().resources.getText(R.string.app_restart),
                    Toast.LENGTH_LONG
                ).show()
            }
        )

        seekbarPreference(
            preference = requireContext().resources.getString(R.string.key_font_size_factor),
            isEnabled = !UserPreferences(requireContext()).autoFontSize,
            onStateChanged = {
                UserPreferences(requireContext()).fontSizeFactor = it.toFloat() / 100
                Toast.makeText(
                    context,
                    requireContext().resources.getText(R.string.app_restart),
                    Toast.LENGTH_LONG
                ).show()
            }
        )

    }

    private fun saveBackground(choice: HomepageBackgroundChoice, address: String? = null) {
        val edit = UserPreferences(requireContext()).preferences.edit()
            .putInt(UserPreferences.HOMEPAGE_BACKGROUND_CHOICE, choice.ordinal)
        if (address != null) edit.putString(UserPreferences.HOMEPAGE_BACKGROUND_URL, address)
        edit.apply()
        findPreference<Preference>(getString(R.string.key_homepage_background_image))?.summary =
            resources.getStringArray(R.array.homepage_background_image_types)[choice.ordinal]
        Toast.makeText(requireContext(), R.string.successful, Toast.LENGTH_SHORT).show()
    }

    private fun pickHomepageBackground() {
        val preferences = UserPreferences(requireContext())
        val choices = HomepageBackgroundChoice.entries
        var selected = choices.getOrNull(preferences.homepageBackgroundChoice) ?: HomepageBackgroundChoice.NONE
        MaterialAlertDialogBuilder(requireContext())
            .setTitle(R.string.homepage_background_image)
            .setSingleChoiceItems(R.array.homepage_background_image_types, selected.ordinal) { _, which ->
                selected = choices[which]
            }
            .setNegativeButton(R.string.cancel, null)
            .setPositiveButton(R.string.jian_browser_ok) { _, _ ->
                when (selected) {
                    HomepageBackgroundChoice.NONE -> saveBackground(selected)
                    HomepageBackgroundChoice.GALLERY -> getBackgroundImageUri.launch(
                        Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
                            addCategory(Intent.CATEGORY_OPENABLE)
                            type = "image/*"
                            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION)
                        }
                    )
                    HomepageBackgroundChoice.URL -> pickBackgroundUrl(preferences.homepageBackgroundUrl)
                }
            }.show()
    }

    private fun pickBackgroundUrl(previous: String) {
        val dialog = MaterialAlertDialogBuilder(requireContext())
            .setTitle(R.string.homepage_background_image)
            .setMessage(R.string.url)
            .setView(R.layout.dialog_edittext)
            .setPositiveButton(R.string.jian_browser_ok, null)
            .setNegativeButton(R.string.cancel, null)
            .show()
        val input = dialog.findViewById<EditText>(R.id.edit_text) ?: return
        input.setText(websiteAddress(previous).orEmpty())
        dialog.getButton(DialogInterface.BUTTON_POSITIVE).setOnClickListener {
            val address = websiteAddress(input.text.toString())
            if (address == null) {
                input.error = getString(R.string.jian_homepage_url_invalid)
                input.requestFocus()
            } else {
                saveBackground(HomepageBackgroundChoice.URL, address)
                dialog.dismiss()
            }
        }
    }

    private fun pickWebTheme() = com.cookiejarapps.android.smartcookieweb.settings.JianNightMode.show(requireContext())

}
