package com.cookiejarapps.android.smartcookieweb.updates

import android.content.Context
import android.os.Build
import androidx.core.content.pm.PackageInfoCompat
import org.json.JSONObject
import java.io.File
import java.io.IOException

internal object BrowserUpdateTaskStore {
    enum class Phase { DOWNLOADING, READY, FAILED, INVALID }

    data class Task(val feed: BrowserUpdateFeed, val asset: BrowserUpdateFeed.Asset, val phase: Phase)

    private const val KEY = "task"
    private fun preferences(context: Context) =
        context.getSharedPreferences("browser-update-transfer", Context.MODE_PRIVATE)

    fun directory(context: Context) = File(context.filesDir, "browser-update")

    fun apk(context: Context, asset: BrowserUpdateFeed.Asset) = File(directory(context), "${asset.sha256}.apk")

    fun partial(context: Context, asset: BrowserUpdateFeed.Asset) = File(directory(context), "${asset.sha256}.partial.apk")

    fun write(context: Context, task: Task): Boolean {
        val (feed, asset, phase) = task
        val abi = Build.SUPPORTED_ABIS.firstOrNull { feed.assetFor(listOf(it)) == asset } ?: return false
        val entry = JSONObject().put("size", asset.size).put("sha256", asset.sha256)
        val payload = JSONObject()
            .put("schema", 1)
            .put("versionName", feed.versionName)
            .put("versionCode", feed.versionCode)
            .put("assets", JSONObject().put(abi, entry))
        val record = JSONObject().put("feed", payload).put("phase", phase.name)
        return preferences(context).edit().putString(KEY, record.toString()).commit()
    }

    fun read(context: Context): Task? {
        val saved = preferences(context).getString(KEY, null) ?: return null
        val task = try {
            val record = JSONObject(saved)
            val feed = BrowserUpdateFeed.parse(record.getJSONObject("feed").toString())
            val asset = feed.assetFor(Build.SUPPORTED_ABIS.toList()) ?: throw IOException("No compatible ABI")
            val installed = context.packageManager.getPackageInfo(context.packageName, 0)
            if (feed.versionCode <= PackageInfoCompat.getLongVersionCode(installed)) {
                discard(context)
                return null
            }
            Task(feed, asset, Phase.valueOf(record.getString("phase")))
        } catch (_: Exception) {
            // Unreadable records never authorize a download or an installer.
            discard(context)
            return null
        }
        return task
    }

    private fun discard(context: Context) {
        preferences(context).edit().remove(KEY).apply()
        directory(context).listFiles()?.filter(File::isFile)?.forEach(File::delete)
    }
}
