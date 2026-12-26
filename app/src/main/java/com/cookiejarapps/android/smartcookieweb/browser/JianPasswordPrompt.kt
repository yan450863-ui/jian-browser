package com.cookiejarapps.android.smartcookieweb.browser

import android.content.Context
import android.view.WindowManager
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import com.cookiejarapps.android.smartcookieweb.R
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import mozilla.components.browser.state.store.BrowserStore
import mozilla.components.lib.state.ext.flow

internal fun JianPasswords.bindPrompt(owner: LifecycleOwner, context: Context, store: BrowserStore) {
    val passwords = this
    owner.lifecycleScope.launch {
        owner.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            val window = PasswordPromptWindow(context, passwords, owner)
            passwords.presenter = window
            try {
                store.flow(owner).collect { window.checkPage() }
            } finally {
                if (passwords.presenter === window) passwords.presenter = null
                window.close()
            }
        }
    }
}

private class PasswordPromptWindow(
    private val context: Context,
    private val passwords: JianPasswords,
    private val owner: LifecycleOwner,
) : JianPasswords.Presenter {
    private var offer: JianPasswords.Offer? = null
    private var dialog: AlertDialog? = null
    private var lookup: Job? = null

    override fun show(offer: JianPasswords.Offer) {
        close()
        this.offer = offer
        lookup = owner.lifecycleScope.launch {
            val action = passwordResult { passwords.saveAction(offer) }
            if (this@PasswordPromptWindow.offer !== offer) return@launch
            if (!offer.isCurrent() || action == JianPasswords.SaveAction.UNCHANGED) {
                close()
                return@launch
            }
            if (action == null) {
                Toast.makeText(context, "暂时无法核对已有账号，本次未保存", Toast.LENGTH_LONG).show()
                close()
                return@launch
            }
            open(offer, update = action == JianPasswords.SaveAction.UPDATE)
        }
    }

    private fun open(offer: JianPasswords.Offer, update: Boolean) {
        val title = if (update) R.string.jian_password_update_prompt else R.string.jian_password_save_prompt
        val button = if (update) R.string.jian_password_update_action else R.string.jian_password_save_action
        val name = offer.entry.username.lineSequence().first()
        val account = if (name.length <= 100) name else name.take(48) + "…" + name.takeLast(48)
        val summary = buildString {
            append(offer.site)
            if (account.isNotBlank()) append("\n").append(android.text.BidiFormatter.getInstance().unicodeWrap(account))
            if (update) append("\n\n").append(context.getString(R.string.jian_saved_update_detail))
        }
        val opened = MaterialAlertDialogBuilder(context)
            .setIcon(R.drawable.ic_baseline_lock)
            .setTitle(title)
            .setMessage(summary)
            .setNegativeButton(R.string.cancel, null)
            .setPositiveButton(button) { _, _ ->
                if (this.offer !== offer) return@setPositiveButton
                this.offer = null
                passwords.save(offer) { saved ->
                    if (owner.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) {
                        Toast.makeText(context, if (saved) R.string.jian_password_saved else R.string.jian_password_save_failed,
                            Toast.LENGTH_SHORT).show()
                    }
                }
            }
            .create()
        opened.window?.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        dialog = opened
        opened.setOnDismissListener {
            if (dialog === opened) close()
        }
        opened.show()
    }

    override fun remove(sessionId: String, promptId: String) {
        if (offer?.let { it.sessionId == sessionId && it.request.uid == promptId } == true) close()
    }

    fun checkPage() {
        if (offer?.isCurrent?.invoke() == false) close()
    }

    fun close() {
        lookup?.cancel()
        lookup = null
        val request = offer?.request
        val opened = dialog
        offer = null
        dialog = null
        opened?.dismiss()
        request?.onDismiss?.invoke()
    }
}
