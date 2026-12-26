package com.cookiejarapps.android.smartcookieweb.addons

import android.app.ProgressDialog
import android.content.Intent
import android.os.Bundle
import android.view.LayoutInflater
import android.view.Menu
import android.view.MenuInflater
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.EditorInfo
import android.widget.AdapterView
import android.widget.AdapterView.OnItemSelectedListener
import android.widget.ArrayAdapter
import android.widget.Spinner
import android.widget.Toast
import androidx.annotation.VisibleForTesting
import androidx.appcompat.widget.SearchView
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.isVisible
import androidx.core.view.updatePadding
import androidx.fragment.app.Fragment
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.cookiejarapps.android.smartcookieweb.BrowserActivity
import com.cookiejarapps.android.smartcookieweb.R
import com.cookiejarapps.android.smartcookieweb.databinding.FragmentAddOnsBinding
import com.cookiejarapps.android.smartcookieweb.ext.components
import com.cookiejarapps.android.smartcookieweb.ext.isAppInDarkTheme
import com.cookiejarapps.android.smartcookieweb.preferences.UserPreferences
import androidx.lifecycle.lifecycleScope
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import kotlinx.coroutines.Job
import kotlinx.coroutines.withContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import mozilla.components.concept.engine.webextension.InstallationMethod
import mozilla.components.feature.addons.Addon
import mozilla.components.feature.addons.AddonManagerException
import mozilla.components.feature.addons.ui.AddonInstallationDialogFragment
import mozilla.components.feature.addons.ui.AddonsManagerAdapterDelegate
import mozilla.components.feature.addons.ui.PermissionsDialogFragment
import mozilla.components.feature.addons.ui.translateName
import mozilla.components.support.base.feature.ViewBoundFeatureWrapper
import mozilla.components.support.ktx.android.content.res.resolveAttribute
import org.mozilla.gecko.util.ThreadUtils
import java.util.concurrent.CancellationException


// Fragment used for managing add-ons.

class AddonsFragment : Fragment(), AddonsManagerAdapterDelegate {
    private lateinit var recyclerView: RecyclerView
    private lateinit var spinner: Spinner
    private var loadJob: Job? = null
    private var queryText = ""
    private var handledInstall = false
    private var adapter: AddonsAdapter? = null
    private var addons: List<Addon> = emptyList()
    private val webExtensionPromptFeature = ViewBoundFeatureWrapper<WebExtensionPromptFeature>()

    private var _binding: FragmentAddOnsBinding? = null
    private val binding get() = _binding!!

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View {
        setHasOptionsMenu(true)

        _binding = FragmentAddOnsBinding.inflate(inflater, container, false)
        val view = binding.root

        return view
    }

    override fun onViewCreated(rootView: View, savedInstanceState: Bundle?) {
        super.onViewCreated(rootView, savedInstanceState)
        recyclerView = binding.addOnsList
        recyclerView.layoutManager = LinearLayoutManager(requireContext())
        bindSpinner(rootView)
        bindMoreButton(rootView)

        ViewCompat.setOnApplyWindowInsetsListener(binding.addOnsContainer) { v, insets ->
            val bars = insets.getInsets(
                WindowInsetsCompat.Type.systemBars()
                        or WindowInsetsCompat.Type.displayCutout()
            )
            v.updatePadding(
                left = bars.left,
                top = bars.top,
                right = bars.right,
                bottom = bars.bottom,
            )
            val insetsController = WindowCompat.getInsetsController(requireActivity().window, rootView)
            insetsController.isAppearanceLightStatusBars = !requireContext().isAppInDarkTheme()
            WindowInsetsCompat.CONSUMED
        }

        webExtensionPromptFeature.set(
            feature = WebExtensionPromptFeature(
                store = components.store,
                provideAddons = { addons },
                context = requireContext(),
                fragmentManager = parentFragmentManager,
                onLinkClicked = { url, _ ->
                    components.tabsUseCases.addTab(url, selectTab = true)
                },
                view = rootView,
            ),
            owner = this,
            view = rootView,
        )
    }

    override fun onStart() {
        super.onStart()

        reloadAddons()

        findPreviousPermissionDialogFragment()?.let { dialog ->
            dialog.onPositiveButtonClicked = onConfirmPermissionButtonClicked
        }

        findPreviousInstallationDialogFragment()?.let { dialog ->
            dialog.onConfirmButtonClicked = onConfirmInstallationButtonClicked
        }
    }

    private fun bindMoreButton(rootView: View) {
        val moreButton = rootView.findViewById<View>(R.id.all_extensions)
        moreButton.setOnClickListener {
            components.tabsUseCases.addTab(
                "https://addons.mozilla.org/en-US/android/",
                selectTab = true
            )
            val intent = Intent(requireContext(), BrowserActivity::class.java)
            intent.addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP)
            this.startActivity(intent)
        }
    }

    override fun onCreateOptionsMenu(menu: Menu, inflater: MenuInflater) {
        inflater.inflate(R.menu.search_menu, menu)
        val searchItem = menu.findItem(R.id.search)
        val searchView: SearchView = searchItem.actionView as SearchView
        searchView.imeOptions = EditorInfo.IME_ACTION_DONE
        searchView.queryHint = getString(R.string.search)
        if (queryText.isNotEmpty()) {
            searchItem.expandActionView()
            searchView.setQuery(queryText, false)
        }

        searchView.setOnQueryTextListener(object : SearchView.OnQueryTextListener {
            override fun onQueryTextSubmit(query: String): Boolean {
                return filterAddonByQuery(query.trim())
            }

            override fun onQueryTextChange(query: String): Boolean {
                return filterAddonByQuery(query.trim())
            }
        })
    }


    private fun filterAddonByQuery(query: String): Boolean {
        queryText = query
        val ui = _binding ?: return true
        if (ui.addOnsLoading.isVisible) return true
        val filtered = if (query.isEmpty()) addons else addons.filter {
            it.translateName(ui.root.context).contains(query, ignoreCase = true)
        }
        adapter?.updateAddons(filtered)
        ui.addOnsNoResults.isVisible = filtered.isEmpty()
        ui.addOnsList.isVisible = filtered.isNotEmpty()
        return true
    }

    private fun bindSpinner(rootView: View) {
        val users = arrayOf(
            requireContext().resources.getString(R.string.sort_rating),
            requireContext().resources.getString(R.string.sort_a_z),
            requireContext().resources.getString(R.string.sort_z_a)
        )

        spinner = rootView.findViewById(R.id.sort_spinner)
        val adapter: ArrayAdapter<String> =
            ArrayAdapter<String>(requireContext(), android.R.layout.simple_spinner_item, users)
        adapter.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item)
        spinner.adapter = adapter
        spinner.setSelection(UserPreferences(requireContext()).addonSort)

        spinner.onItemSelectedListener = object : OnItemSelectedListener {
            override fun onItemSelected(
                adapterView: AdapterView<*>?,
                view: View?,
                position: Int,
                row: Long
            ) {
                UserPreferences(requireContext()).addonSort = position
                if (recyclerView.adapter != null && recyclerView.adapter is AddonsAdapter) {
                    (recyclerView.adapter as AddonsAdapter).sortAddonList()
                }
            }

            override fun onNothingSelected(adapterView: AdapterView<*>?) {
                return
            }
        }
    }

    private fun reloadAddons() {
        val ui = _binding ?: return
        val manager = components.addonManager
        loadJob?.cancel()
        ui.addOnsLoading.isVisible = adapter == null
        ui.addOnsNoResults.isVisible = false
        loadJob = viewLifecycleOwner.lifecycleScope.launch {
            try {
                addons = withContext(Dispatchers.IO) { manager.getAddons() }
            } catch (e: AddonManagerException) {
                ui.addOnsLoading.isVisible = false
                filterAddonByQuery(queryText)
                Toast.makeText(ui.root.context, R.string.mozac_feature_addons_failed_to_load_extensions,
                    Toast.LENGTH_SHORT).show()
                return@launch
            }
            if (adapter == null) {
                val theme = requireContext().theme
                val style = AddonsAdapter.Style(
                    dividerColor = theme.resolveAttribute(android.R.attr.textColorSecondary),
                    dividerHeight = R.dimen.mozac_browser_menu_item_divider_height,
                    addonNameTextColor = theme.resolveAttribute(android.R.attr.textColorPrimary),
                    sectionsTextColor = theme.resolveAttribute(android.R.attr.textColorPrimary)
                )
                adapter = AddonsAdapter(
                    addonCollectionProvider = components.addonCollectionProvider,
                    addonsManagerDelegate = this@AddonsFragment,
                    addons = addons,
                    style = style,
                    context = requireContext()
                )
                recyclerView.adapter = adapter
            }
            ui.addOnsLoading.isVisible = false
            filterAddonByQuery(queryText)
            val args = arguments
            val id = args?.getString("ADDON_ID")
            if (!handledInstall && id != null) {
                handledInstall = true
                installAddonById(addons, id, args.getString("ADDON_URL", ""))
            }
        }
    }

    override fun onStop() {
        loadJob?.cancel()
        super.onStop()
    }

    override fun onDestroyView() {
        recyclerView.adapter = null
        adapter = null
        _binding = null
        super.onDestroyView()
    }

    @VisibleForTesting
    internal fun installAddonById(supportedAddons: List<Addon>, id: String, url: String) {
        val addonToInstall = supportedAddons.find { it.id == id }
        if (addonToInstall == null) {
            val builder = MaterialAlertDialogBuilder(requireContext())
            builder.setMessage(resources.getString(R.string.addon_not_available))
                .setPositiveButton(R.string.mozac_feature_prompts_ok) { _, _ ->
                    val loadingDialog = ProgressDialog.show(
                        activity, "",
                        requireContext().resources.getString(R.string.loading), true
                    )

                    components.engine.installWebExtension(url,
                        InstallationMethod.FROM_FILE,
                        onSuccess = {
                            ThreadUtils.runOnUiThread {
                                loadingDialog.dismiss()
                                context?.let { Toast.makeText(it, R.string.installed, Toast.LENGTH_LONG).show() }
                                reloadAddons()
                            }
                        },
                        onError = {
                            loadingDialog.dismiss()
                            Toast.makeText(
                                requireContext(),
                                requireContext().resources.getString(R.string.error),
                                Toast.LENGTH_LONG
                            ).show()
                        })
                }
                .setNegativeButton(R.string.cancel) { dialog, _ ->
                    dialog.cancel()
                }

            builder.create().show()
        } else {
            if (addonToInstall.isInstalled()) {
                // error
            } else {
                installAddon(addonToInstall)
            }
        }
    }

    override fun onAddonItemClicked(addon: Addon) {
        val context = requireContext()

        if (addon.isInstalled()) {
            val intent = Intent(context, InstalledAddonDetailsActivity::class.java)
            intent.putExtra("add_on", addon)
            context.startActivity(intent)
        } else {
            val intent = Intent(context, AddonDetailsActivity::class.java)
            intent.putExtra("add_on", addon)
            this.startActivity(intent)
        }
    }

    override fun onInstallAddonButtonClicked(addon: Addon) {
        installAddon(addon)
    }

    private fun updateInstalledAddon(installed: Addon) {
        addons = addons.map { if (it.id == installed.id) installed else it }
        filterAddonByQuery(queryText)
    }

    internal fun installAddon(addon: Addon) {
        requireContext().components.addonManager.installAddon(
            addon.downloadUrl,
            InstallationMethod.MANAGER,
            onSuccess = {
                isInstallationInProgress = false
                updateInstalledAddon(it)
                _binding?.addonProgressOverlay?.root?.visibility = View.GONE
            },
            onError = { e ->
                this.view?.let {
                    // No need to display an error message if installation was cancelled by the user.
                    if (e !is CancellationException) {
                        Toast.makeText(
                            requireContext(),
                            requireContext().resources.getString(R.string.error),
                            Toast.LENGTH_LONG
                        ).show()
                    }
                    binding.addonProgressOverlay.root.visibility = View.GONE
                    isInstallationInProgress = false
                }
            },
        )
    }

    override fun onNotYetSupportedSectionClicked(unsupportedAddons: List<Addon>) {
        val intent = Intent(context, NotYetSupportedAddonActivity::class.java)
        intent.flags = Intent.FLAG_ACTIVITY_NEW_TASK
        intent.putExtra("add_ons", ArrayList(unsupportedAddons))
        requireContext().startActivity(intent)
    }

    private fun isAlreadyADialogCreated(): Boolean {
        return findPreviousPermissionDialogFragment() != null && findPreviousInstallationDialogFragment() != null
    }

    private fun findPreviousPermissionDialogFragment(): PermissionsDialogFragment? {
        return parentFragmentManager.findFragmentByTag(
            PERMISSIONS_DIALOG_FRAGMENT_TAG
        ) as? PermissionsDialogFragment
    }

    private fun findPreviousInstallationDialogFragment(): AddonInstallationDialogFragment? {
        return parentFragmentManager.findFragmentByTag(
            INSTALLATION_DIALOG_FRAGMENT_TAG
        ) as? AddonInstallationDialogFragment
    }

    private fun showInstallationDialog(addon: Addon) {
        if (isInstallationInProgress) {
            return
        }
        requireContext().components.addonCollectionProvider
        val dialog = AddonInstallationDialogFragment.newInstance(
            addon = addon,
            onConfirmButtonClicked = onConfirmInstallationButtonClicked
        )

        if (!isAlreadyADialogCreated() && isAdded) {
            dialog.show(parentFragmentManager, INSTALLATION_DIALOG_FRAGMENT_TAG)
        }
    }

    private val onConfirmInstallationButtonClicked: ((Addon) -> Unit) = {  }

    private val onConfirmPermissionButtonClicked: ((Addon, Boolean, Boolean) -> Unit) = { addon, allowInPrivateBrowsing, _ ->
        binding.addonProgressOverlay.root.visibility = View.VISIBLE
        isInstallationInProgress = true

        val installOperation = requireContext().components.addonManager.installAddon(
            addon.downloadUrl,
            InstallationMethod.MANAGER,
            onSuccess = { installedAddon ->
                context?.let {
                    updateInstalledAddon(installedAddon)
                    _binding?.addonProgressOverlay?.root?.visibility = View.GONE
                    isInstallationInProgress = false
                    showInstallationDialog(installedAddon)
                }
            },
            onError = { e ->
                // No need to display an error message if installation was cancelled by the user.
                if (e !is CancellationException) {
                    Toast.makeText(
                        requireContext(), getString(
                            R.string.mozac_feature_addons_failed_to_install,
                            addon.translateName(requireContext())
                        ),
                        Toast.LENGTH_SHORT
                    ).show()
                }

                _binding?.addonProgressOverlay?.root?.visibility = View.GONE
                isInstallationInProgress = false
            }
        )

        if (allowInPrivateBrowsing) {
            requireContext().components.addonManager.setAddonAllowedInPrivateBrowsing(
                addon,
                allowInPrivateBrowsing
            )
        }

        binding.addonProgressOverlay.cancelButton.setOnClickListener {
            viewLifecycleOwner.lifecycleScope.launch {
                // Hide the installation progress overlay once cancellation is successful.
                if (installOperation.cancel().await()) {
                    binding.addonProgressOverlay.root.visibility = View.GONE
                }
            }
        }
    }

    /**
     * Whether or not an add-on installation is in progress.
     */
    private var isInstallationInProgress = false

    companion object {
        private const val PERMISSIONS_DIALOG_FRAGMENT_TAG = "ADDONS_PERMISSIONS_DIALOG_FRAGMENT"
        private const val INSTALLATION_DIALOG_FRAGMENT_TAG = "ADDONS_INSTALLATION_DIALOG_FRAGMENT"
    }
}
