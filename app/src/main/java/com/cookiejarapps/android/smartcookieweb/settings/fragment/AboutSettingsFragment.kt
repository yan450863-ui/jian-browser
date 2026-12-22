package com.cookiejarapps.android.smartcookieweb.settings.fragment

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import androidx.preference.Preference
import com.cookiejarapps.android.smartcookieweb.R
import com.cookiejarapps.android.smartcookieweb.updates.BrowserUpdateDialog
import com.google.android.material.dialog.MaterialAlertDialogBuilder

class AboutSettingsFragment : BaseSettingsFragment() {
    override fun onCreatePreferences(savedInstanceState: Bundle?, rootKey: String?) {
        setPreferencesFromResource(R.xml.preferences_about, rootKey)
        val context = requireContext()
        val version = context.packageManager.getPackageInfo(context.packageName, 0).versionName
        findPreference<Preference>("pref_version")?.summary = "版本 $version"
        clickablePreference("pref_browser_update") { BrowserUpdateDialog.show(requireActivity()) }
        clickablePreference("pref_licenses") {
            MaterialAlertDialogBuilder(context).setTitle("开源许可")
                .setItems(arrayOf("简浏览器、GeckoView 和 Android Components\nMozilla Public License 2.0",
                    "Android 开源项目\nApache License 2.0")) { _, index ->
                    val url = if (index == 0) "https://www.mozilla.org/en-US/MPL/2.0/"
                        else "https://www.apache.org/licenses/LICENSE-2.0"
                    startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
                }.setNegativeButton(android.R.string.cancel, null).show()
        }
    }
}
