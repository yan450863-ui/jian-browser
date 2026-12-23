package com.cookiejarapps.android.smartcookieweb.browser

import android.app.Activity
import android.app.KeyguardManager
import android.view.WindowManager
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.fragment.app.Fragment
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import com.cookiejarapps.android.smartcookieweb.R
import com.cookiejarapps.android.smartcookieweb.components.Components
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import mozilla.components.browser.state.selector.selectedTab
import mozilla.components.browser.state.state.TabSessionState
import mozilla.components.lib.state.ext.flow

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
                    if (current() == null || afterUnlock != null || !fragment.requireActivity().hasWindowFocus()) return@collectLatest
                    val rows = passwordResult { app.passwords.accountsForSite(site) }.orEmpty()
                    if (rows.isEmpty() || current() == null) return@collectLatest
                    val dialog = MaterialAlertDialogBuilder(context).setTitle(site)
                        .setItems(rows.map { it.username.ifBlank { "未命名账号" } }.toTypedArray()) { _, index ->
                            if (current() == null) return@setItems
                            val lock = context.getSystemService(KeyguardManager::class.java)
                            val intent = lock?.takeIf { it.isDeviceSecure }?.createConfirmDeviceCredentialIntent("填充已保存的账号", site)
                            if (intent == null) {
                                Toast.makeText(context, R.string.jian_password_lock_required, Toast.LENGTH_SHORT).show()
                                return@setItems
                            }
                            afterUnlock = {
                                owner.lifecycleScope.launch {
                                    if (current() != null && passwordResult {
                                            service.fill(page, rows[index].id, click, ::current)
                                        } != JianPasswordFill.Result.FILLED)
                                        Toast.makeText(context, "表单已变化，请重新点选账号框", Toast.LENGTH_SHORT).show()
                                }
                            }
                            try { unlock.launch(intent) } catch (_: android.content.ActivityNotFoundException) { afterUnlock = null }
                        }.setNegativeButton(android.R.string.cancel, null).create()
                    dialog.window?.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
                    dialog.show()
                    try {
                        store.flow(owner).collect { if (current() == null) dialog.dismiss() }
                    } finally { dialog.dismiss() }
                }
            }
        }
    }
}
