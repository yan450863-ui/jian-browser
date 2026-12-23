package com.cookiejarapps.android.smartcookieweb.support

import android.app.Dialog
import android.content.Context
import android.os.Bundle
import androidx.fragment.app.DialogFragment
import com.cookiejarapps.android.smartcookieweb.BrowserActivity
import com.cookiejarapps.android.smartcookieweb.R
import com.google.android.material.dialog.MaterialAlertDialogBuilder

internal object GithubSupportReminder {
    private const val PREFS = "jian_github_support"
    private const val TAG = "jian-github-support"
    internal const val PROJECT_URL = "https://github.com/yan450863-ui/jian-browser"

    private fun read(context: Context): GithubSupportState {
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        return GithubSupportState(
            firstActiveDay = prefs.getLong("first_day", 0),
            lastActiveDay = prefs.getLong("last_day", 0),
            activeDays = prefs.getInt("active_days", 0),
            lastShownDay = prefs.getLong("last_shown_day", 0),
            shownCount = prefs.getInt("shown_count", 0),
            optedOut = prefs.getBoolean("opted_out", false),
        )
    }

    private fun save(context: Context, state: GithubSupportState) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putLong("first_day", state.firstActiveDay)
            .putLong("last_day", state.lastActiveDay)
            .putInt("active_days", state.activeDays)
            .putLong("last_shown_day", state.lastShownDay)
            .putInt("shown_count", state.shownCount)
            .putBoolean("opted_out", state.optedOut)
            .apply()
    }

    // Called from the focused regular browser activity on the main thread.
    fun recordUseAndMaybeShow(activity: BrowserActivity, canShow: () -> Boolean) {
        val day = supportEpochDay(System.currentTimeMillis())
        val previous = read(activity)
        val state = previous.recordDay(day)
        if (state != previous) save(activity, state)
        if (!state.isDue(day) || !canShow()) return
        val fragments = activity.supportFragmentManager
        if (fragments.isStateSaved || fragments.findFragmentByTag(TAG) != null) return
        GithubSupportDialog().showNow(fragments, TAG)
        save(activity, state.shown(day))
    }

    fun stop(context: Context) = save(context, read(context).stop())
}

internal class GithubSupportDialog : DialogFragment() {
    override fun onCreateDialog(savedInstanceState: Bundle?): Dialog =
        MaterialAlertDialogBuilder(requireContext())
            .setTitle(R.string.jian_github_support_title)
            .setMessage(R.string.jian_github_support_message)
            .setPositiveButton(R.string.jian_github_support_open) { _, _ ->
                GithubSupportReminder.stop(requireContext())
                (activity as? BrowserActivity)?.openJianPage(
                    GithubSupportReminder.PROJECT_URL, newTab = true, privateMode = false,
                )
            }
            .setNegativeButton(R.string.jian_github_support_later, null)
            .setNeutralButton(R.string.jian_github_support_never) { _, _ ->
                GithubSupportReminder.stop(requireContext())
            }
            .create()
}
