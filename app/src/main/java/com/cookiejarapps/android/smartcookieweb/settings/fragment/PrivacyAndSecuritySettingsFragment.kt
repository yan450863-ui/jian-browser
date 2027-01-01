package com.cookiejarapps.android.smartcookieweb.settings.fragment

import com.cookiejarapps.android.smartcookieweb.history.HistoryImages
import android.os.Bundle
import android.text.InputType
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.EditorInfo
import android.widget.FrameLayout
import android.widget.Toast
import androidx.core.widget.doAfterTextChanged
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import com.cookiejarapps.android.smartcookieweb.R
import com.cookiejarapps.android.smartcookieweb.components.toolbar.JianChromeStyle
import com.cookiejarapps.android.smartcookieweb.ext.components
import com.cookiejarapps.android.smartcookieweb.preferences.UserPreferences
import com.cookiejarapps.android.smartcookieweb.ssl.siteControlResult
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.textfield.TextInputEditText
import com.google.android.material.textfield.TextInputLayout
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.withContext
import kotlinx.coroutines.launch
import mozilla.components.concept.engine.Engine
import java.util.concurrent.TimeUnit


class PrivacyAndSecuritySettingsFragment : BaseSettingsFragment() {
    private val passwordSettings = JianPasswordSettings(this)
    private var loginDataDialog: androidx.appcompat.app.AlertDialog? = null
    private var loginDataJob: Job? = null

    override fun onCreatePreferences(savedInstanceState: Bundle?, s: String?) {
        addPreferencesFromResource(R.xml.preferences_privacy_and_security)
        if ((activity as? com.cookiejarapps.android.smartcookieweb.settings.activity.SettingsActivity)?.privateMode == true) {
            preferenceScreen.removeAll()
            preferenceScreen.addPreference(androidx.preference.Preference(requireContext()).apply {
                setTitle(R.string.jian_private_global_data_notice)
                isSelectable = false; isPersistent = false
            })
            return
        }
        val app = requireContext().applicationContext
        fun counts(count: Int) = "历史 " + (if (count == 0) "关闭" else "$count 条") + " · 书签 全部"
        clickableDynamicPreference("jian_image_limit", summary = counts(HistoryImages.limit(app))) { summary ->
            val limits = listOf(0, 10, 30, 50, 100, 200, 500)
            MaterialAlertDialogBuilder(requireContext())
                .setTitle("历史图标与预览")
                .setSingleChoiceItems(limits.map { if (it == 0) "关闭" else "$it 条" }.toTypedArray(),
                    limits.indexOf(HistoryImages.limit(app))) { dialog, index ->
                    val count = limits[index]
                    app.components.applicationScope.launch(Dispatchers.IO) { HistoryImages.setLimit(app, count) }
                    summary.updateSummary(counts(count))
                    dialog.dismiss()
                }.show()
        }
        val preferences = UserPreferences(requireContext())
        switchPreference("jian_save_site_passwords", preferences.saveSitePasswords) { enabled ->
            preferences.saveSitePasswords = enabled
        }
        clickablePreference("jian_manage_site_passwords", onClick = passwordSettings::open)

        clickablePreference(
            preference = resources.getString(R.string.key_clear_tabs),
            onClick = { clearTabs() }
        )
        clickablePreference(
            preference = resources.getString(R.string.key_clear_history),
            onClick = { clearHistory() }
        )
        clickablePreference(
            preference = resources.getString(R.string.key_clear_cookies),
            onClick = ::openLoginData
        )
        clickablePreference(
            preference = resources.getString(R.string.key_clear_cache),
            onClick = { clearCache() }
        )
        clickablePreference(
            preference = resources.getString(R.string.key_clear_permissions),
            onClick = { clearPermissions() }
        )

    }

    override fun onPause() {
        passwordSettings.close()
        loginDataDialog?.dismiss()
        loginDataDialog = null
        super.onPause()
    }

    override fun onDestroyView() {
        passwordSettings.destroyView()
        loginDataJob?.cancel()
        loginDataJob = null
        super.onDestroyView()
    }

    private fun clearTabs(){
        MaterialAlertDialogBuilder(requireContext())
            .setTitle(resources.getString(R.string.clear_tabs))
            .setMessage(R.string.jian_clear_tabs_all_notice)
            .setNegativeButton(resources.getString(R.string.cancel)) { _, _ -> }
            .setPositiveButton(resources.getString(R.string.jian_browser_ok)) { _, _ ->
                val components = requireContext().components
                components.recentlyClosed.clearSince(0L)
                components.tabsUseCases.removeAllTabs.invoke()
                Toast.makeText(context, R.string.tabs_cleared, Toast.LENGTH_LONG).show()
            }
            .show()
    }

    private fun clearHistory() {
        val times = resources.getStringArray(R.array.history_delete_times)
        val timeDurations = longArrayOf(TimeUnit.HOURS.toMillis(1), TimeUnit.DAYS.toMillis(1),
            TimeUnit.DAYS.toMillis(2), TimeUnit.DAYS.toMillis(7), TimeUnit.DAYS.toMillis(30),
            TimeUnit.DAYS.toMillis(365), 0L)
        var selection = 0
        MaterialAlertDialogBuilder(requireContext())
            .setTitle(R.string.clear_history)
            .setSingleChoiceItems(times, selection) { _, index -> selection = index }
            .setNegativeButton(R.string.cancel, null)
            .setPositiveButton(R.string.jian_browser_ok) { _, _ ->
                val components = requireContext().components
                val duration = timeDurations.getOrElse(selection) { return@setPositiveButton }
                val cutoff = if (duration == 0L) 0L else System.currentTimeMillis() - duration
                components.recentlyClosed.clearSince(cutoff)
                com.cookiejarapps.android.smartcookieweb.search.RecentInputs.clearSince(requireContext(), cutoff)
                val appContext = requireContext().applicationContext
                val progress = MaterialAlertDialogBuilder(requireContext())
                    .setMessage(R.string.jian_site_data_clearing)
                    .setCancelable(false)
                    .create()
                progress.show()
                viewLifecycleOwner.lifecycleScope.launch {
                    val completed = try {
                        val previewsCleared = withContext(Dispatchers.IO) {
                            com.cookiejarapps.android.smartcookieweb.browser.bookmark.ui.BookmarkLibrary.clearVisitsSince(appContext, cutoff)
                            HistoryImages.clear(appContext, since = cutoff)
                        }
                        components.historyStorage.deleteVisitsSince(cutoff)
                        previewsCleared
                    } catch (e: kotlinx.coroutines.CancellationException) { throw e }
                    catch (_: Exception) { false }
                    finally { progress.dismiss() }
                    if (!lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) return@launch
                    Toast.makeText(requireContext(),
                        if (completed) R.string.history_cleared else R.string.jian_login_data_cleanup_unconfirmed,
                        Toast.LENGTH_LONG).show()
                }
            }.show()
    }

    private fun openLoginData() {
        val owner = viewLifecycleOwnerLiveData.value ?: return
        if (loginDataJob?.isActive == true || loginDataDialog?.isShowing == true) return
        val app = requireContext().components
        val pages = app.store.state.tabs
        loginDataJob = owner.lifecycleScope.launch {
            val domains = siteControlResult { app.siteControls.openSiteDataDomains(pages) }
            if (!owner.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) return@launch
            val builder = MaterialAlertDialogBuilder(requireContext())
                .setTitle(R.string.jian_login_data_open_sites)
                .setNegativeButton(R.string.cancel, null)
                .setPositiveButton(R.string.jian_login_data_enter_site) { _, _ -> enterLoginDataSite() }
                .setNeutralButton(R.string.jian_login_data_clear_all) { _, _ -> confirmLoginDataCleanup(null) }
            when {
                domains == null -> builder.setMessage(R.string.jian_login_data_load_failed)
                domains.isEmpty() -> builder.setMessage(R.string.jian_login_data_no_sites)
                else -> builder.setItems(domains.toTypedArray()) { _, index -> confirmLoginDataCleanup(domains[index]) }
            }
            showLoginDataDialog(builder)
        }
    }

    private fun enterLoginDataSite(initial: String = "") {
        val owner = viewLifecycleOwnerLiveData.value ?: return
        val context = requireContext()
        val controls = context.components.siteControls
        val input = TextInputEditText(context).apply {
            setSingleLine(true)
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_URI or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
            imeOptions = EditorInfo.IME_ACTION_DONE or EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING
            importantForAutofill = View.IMPORTANT_FOR_AUTOFILL_NO
            isSaveEnabled = false
            textDirection = View.TEXT_DIRECTION_LTR
            minHeight = JianChromeStyle.dp(context, 48)
            setText(initial)
            setSelection(length())
        }
        val field = TextInputLayout(context).apply {
            hint = context.getString(R.string.jian_login_data_site_hint)
            addView(input, ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        }
        val content = FrameLayout(context).apply {
            val inset = JianChromeStyle.dp(context, 24)
            setPadding(inset, JianChromeStyle.dp(context, 8), inset, 0)
            addView(field, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        }
        fun returnToSites() {
            loginDataJob?.cancel()
            loginDataJob = null
            loginDataDialog?.dismiss()
            openLoginData()
        }
        val opened = showLoginDataDialog(MaterialAlertDialogBuilder(context)
            .setTitle(R.string.jian_login_data_enter_site)
            .setView(content)
            .setNegativeButton(R.string.cancel) { _, _ -> returnToSites() }
            .setPositiveButton(R.string.jian_login_data_review_site, null))
        val review = opened.getButton(androidx.appcompat.app.AlertDialog.BUTTON_POSITIVE)
        fun resolve() {
            if (loginDataJob?.isActive == true || loginDataDialog !== opened) return
            val typed = input.text.toString()
            if (typed.isBlank()) {
                field.error = getString(R.string.jian_login_data_invalid_site)
                return
            }
            field.error = null
            review.isEnabled = false
            input.isEnabled = false
            loginDataJob = owner.lifecycleScope.launch {
                val domain = siteControlResult { controls.siteDataDomainForInput(typed) }
                if (loginDataDialog !== opened || !owner.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) return@launch
                if (domain == null) {
                    field.error = getString(R.string.jian_login_data_invalid_site)
                    input.isEnabled = true
                    review.isEnabled = true
                    input.requestFocus()
                } else {
                    confirmLoginDataCleanup(domain) { enterLoginDataSite(typed) }
                }
            }
        }
        input.doAfterTextChanged { if (field.error != null) field.error = null }
        input.setOnEditorActionListener { _, action, _ ->
            if (action != EditorInfo.IME_ACTION_DONE) false else {
                resolve()
                true
            }
        }
        review.setOnClickListener { resolve() }
    }

    private fun confirmLoginDataCleanup(domain: String?, goBack: () -> Unit = ::openLoginData) {
        val title = if (domain == null) R.string.jian_login_data_clear_all else R.string.jian_site_data_clear
        val message = if (domain == null) getString(R.string.jian_login_data_clear_all_confirm)
        else getString(R.string.jian_site_data_confirm, domain)
        showLoginDataDialog(MaterialAlertDialogBuilder(requireContext())
            .setTitle(title)
            .setMessage(message)
            .setNegativeButton(R.string.cancel) { _, _ ->
                loginDataDialog?.dismiss()
                goBack()
            }
            .setPositiveButton(R.string.clear) { _, _ -> clearLoginData(domain) })
    }

    private fun clearLoginData(domain: String?) {
        val owner = viewLifecycleOwnerLiveData.value ?: return
        if (loginDataJob?.isActive == true) return
        val controls = requireContext().components.siteControls
        val progress = showLoginDataDialog(MaterialAlertDialogBuilder(requireContext())
            .setMessage(R.string.jian_site_data_clearing)
            .setCancelable(false))
        loginDataJob = owner.lifecycleScope.launch {
            val completed = siteControlResult {
                if (domain == null) controls.clearLoginCookies() else controls.clearSiteData(domain)
            } != null
            progress.dismiss()
            if (!owner.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) return@launch
            val message = if (completed) R.string.jian_login_data_cleanup_finished else R.string.jian_login_data_cleanup_unconfirmed
            Toast.makeText(requireContext(), message, Toast.LENGTH_SHORT).show()
        }
    }

    private fun showLoginDataDialog(builder: MaterialAlertDialogBuilder): androidx.appcompat.app.AlertDialog {
        loginDataDialog?.dismiss()
        val opened = builder.create()
        loginDataDialog = opened
        opened.setOnDismissListener { if (loginDataDialog === opened) loginDataDialog = null }
        opened.show()
        return opened
    }

    private fun clearCache(){
        com.cookiejarapps.android.smartcookieweb.media.PreviewCache.clear(requireContext())
        requireContext().components.engine.clearData(
            Engine.BrowsingData.select(Engine.BrowsingData.ALL_CACHES)
        )
        Toast.makeText(context, R.string.cache_cleared, Toast.LENGTH_LONG).show()
    }

    private fun clearPermissions(){
        val app = requireContext().components
        val progress = MaterialAlertDialogBuilder(requireContext())
            .setMessage(R.string.jian_site_data_clearing)
            .setCancelable(false)
            .create()
        progress.show()
        viewLifecycleOwner.lifecycleScope.launch {
            val completed = try {
                app.engine.clearData(Engine.BrowsingData.select(Engine.BrowsingData.PERMISSIONS))
                app.permissionStorage.removeAll()
                true
            } catch (_: Exception) {
                false
            }
            progress.dismiss()
            if (!lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) return@launch
            Toast.makeText(
                requireContext(),
                if (completed) R.string.permissions_cleared else R.string.jian_login_data_cleanup_unconfirmed,
                Toast.LENGTH_LONG
            ).show()
        }
    }
}
