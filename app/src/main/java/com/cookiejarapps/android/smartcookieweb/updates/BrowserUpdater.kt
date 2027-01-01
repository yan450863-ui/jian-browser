package com.cookiejarapps.android.smartcookieweb.updates

import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.content.FileProvider
import androidx.core.content.pm.PackageInfoCompat
import com.squareup.moshi.JsonDataException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import okhttp3.CacheControl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okio.Buffer
import okio.ByteString.Companion.toByteString
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.security.MessageDigest
import java.util.concurrent.TimeUnit
import kotlin.coroutines.coroutineContext

internal class UpdateFileProvider : FileProvider()

internal object BrowserUpdater {
    class InvalidApk : IOException()

    private const val MAX_FEED_BYTES = 32_768L
    private val hosts = setOf("jian.sugardot.top", "raw.githubusercontent.com", "github.com",
        "release-assets.githubusercontent.com", "objects.githubusercontent.com")
    private val client = OkHttpClient.Builder().followRedirects(false)
        .connectTimeout(10, TimeUnit.SECONDS).readTimeout(25, TimeUnit.SECONDS)
        .callTimeout(10, TimeUnit.MINUTES).build()

    private val feedClient = client.newBuilder().callTimeout(8, TimeUnit.SECONDS).build()

    suspend fun check(): BrowserUpdateFeed = withContext(Dispatchers.IO) {
        BrowserUpdateFeed.latest(::readFeed)
    }

    private suspend fun readFeed(address: String): BrowserUpdateFeed =
        get(address, feedClient, maxRequests = 1).use { response ->
            if (response.code != 200) throw IOException("Update feed unavailable")
            val input = response.body?.source() ?: throw IOException("Missing update feed")
            val buffer = Buffer()
            while (buffer.size <= MAX_FEED_BYTES) {
                coroutineContext.ensureActive()
                if (input.read(buffer, MAX_FEED_BYTES + 1 - buffer.size) == -1L) break
            }
            if (buffer.size > MAX_FEED_BYTES) throw IOException("Update feed too large")
            try {
                BrowserUpdateFeed.parse(buffer.readUtf8())
            } catch (error: JsonDataException) {
                throw IOException("Invalid update feed", error)
            }
        }

    suspend fun download(
        context: Context,
        feed: BrowserUpdateFeed,
        asset: BrowserUpdateFeed.Asset,
        onProgress: suspend (Long) -> Unit,
    ): File = withContext(Dispatchers.IO) {
        val folder = BrowserUpdateTaskStore.directory(context)
        if (!folder.isDirectory && !folder.mkdirs()) throw IOException("Update storage unavailable")
        val apk = BrowserUpdateTaskStore.apk(context, asset)
        val partial = BrowserUpdateTaskStore.partial(context, asset)
        folder.listFiles()?.filter { it.isFile && it != apk && it != partial }?.forEach(File::delete)
        if (apk.isFile) {
            try {
                onProgress(asset.size)
                verifyAsset(context, apk, feed, asset)
                return@withContext apk
            } catch (_: InvalidApk) {
                apk.delete()
            }
        }
        feed.downloadFromSources(asset) { address ->
            val offset = partial.length().takeIf { it <= asset.size } ?: 0L
            try {
                if (offset != asset.size) writeAsset(partial, asset, address, offset, onProgress)
                onProgress(asset.size)
                verifyAsset(context, partial, feed, asset)
            } catch (error: InvalidApk) {
                partial.delete()
                if (offset == 0L) throw error
                // A partial from an old HTTP response may belong to a different mirror object.
                try {
                    writeAsset(partial, asset, address, 0L, onProgress)
                    verifyAsset(context, partial, feed, asset)
                } catch (invalid: InvalidApk) {
                    partial.delete()
                    throw invalid
                }
            }
        }
        ensureActive()
        if (!partial.renameTo(apk)) throw IOException("Cannot keep the verified update")
        apk
    }

    suspend fun restoreVerified(
        context: Context,
        feed: BrowserUpdateFeed,
        asset: BrowserUpdateFeed.Asset,
    ): File = withContext(Dispatchers.IO) {
        BrowserUpdateTaskStore.apk(context, asset).also { apk ->
            verifyAsset(context, apk, feed, asset)
        }
    }

    private suspend fun writeAsset(
        file: File,
        asset: BrowserUpdateFeed.Asset,
        address: String,
        offset: Long,
        onProgress: suspend (Long) -> Unit,
    ) {
        get(address, downloadOffset = offset).use { response ->
            val append = offset > 0 && response.code == 206
            if (append && response.header("Content-Range") != "bytes $offset-${asset.size - 1}/${asset.size}") {
                throw InvalidApk()
            }
            if (offset > 0 && response.code == 416) throw InvalidApk()
            if (!append && response.code != 200) throw IOException("Update asset unavailable")
            var total = if (append) offset else 0L
            var previousPercent = (total * 100 / asset.size).toInt()
            val body = response.body ?: throw IOException("Missing update asset")
            if (body.contentLength().let { it >= 0 && it != asset.size - total }) throw InvalidApk()
            FileOutputStream(file, append).buffered().use { output ->
                onProgress(total)
                val bytes = ByteArray(64 * 1024)
                val input = body.byteStream()
                while (true) {
                    coroutineContext.ensureActive()
                    val count = input.read(bytes)
                    if (count == -1) break
                    total += count
                    if (total > asset.size) throw InvalidApk()
                    output.write(bytes, 0, count)
                    val percent = (total * 100 / asset.size).toInt()
                    if (percent != previousPercent) {
                        previousPercent = percent
                        onProgress(total)
                    }
                }
            }
            if (total != asset.size) throw IOException("Incomplete update asset")
        }
    }

    private suspend fun verifyAsset(context: Context, file: File, feed: BrowserUpdateFeed, asset: BrowserUpdateFeed.Asset) {
        if (!file.isFile || file.length() != asset.size) throw InvalidApk()
        val hash = MessageDigest.getInstance("SHA-256")
        file.inputStream().buffered().use { input ->
            val bytes = ByteArray(64 * 1024)
            while (true) {
                coroutineContext.ensureActive()
                val count = input.read(bytes)
                if (count == -1) break
                hash.update(bytes, 0, count)
            }
        }
        if (hash.digest().toByteString().hex() != asset.sha256) throw InvalidApk()
        verifyPackage(context, file, feed)
    }

    @Suppress("DEPRECATION")
    private fun verifyPackage(context: Context, file: File, feed: BrowserUpdateFeed) {
        val manager = context.packageManager
        val flags = if (Build.VERSION.SDK_INT >= 28) PackageManager.GET_SIGNING_CERTIFICATES else PackageManager.GET_SIGNATURES
        val installed = manager.getPackageInfo(context.packageName, flags)
        val downloaded = manager.getPackageArchiveInfo(file.absolutePath, flags) ?: throw InvalidApk()
        fun signers(info: PackageInfo) = if (Build.VERSION.SDK_INT >= 28) info.signingInfo?.apkContentsSigners else info.signatures
        val expected = signers(installed)?.toSet().orEmpty()
        val code = PackageInfoCompat.getLongVersionCode(downloaded)
        if (downloaded.packageName != context.packageName || code != feed.versionCode ||
            downloaded.versionName != feed.versionName || code <= PackageInfoCompat.getLongVersionCode(installed) ||
            expected.isEmpty() || signers(downloaded)?.toSet() != expected) throw InvalidApk()
    }

    fun installIntent(context: Context, file: File): Intent {
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.updatefiles", file)
        return Intent(Intent.ACTION_VIEW).setDataAndType(uri, "application/vnd.android.package-archive")
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            .apply { clipData = ClipData.newRawUri("Browser update", uri) }
    }

    private fun get(address: String, http: OkHttpClient = client, maxRequests: Int = 6, downloadOffset: Long? = null): Response {
        var url = address.toHttpUrl()
        repeat(maxRequests) {
            if (!url.isHttps || url.port != 443 || url.host !in hosts || url.username.isNotEmpty() || url.password.isNotEmpty()) {
                throw IOException("Unexpected update address")
            }
            val request = Request.Builder().url(url).cacheControl(CacheControl.FORCE_NETWORK).apply {
                if (downloadOffset != null) header("Accept-Encoding", "identity")
                if (downloadOffset != null && downloadOffset > 0) header("Range", "bytes=$downloadOffset-")
            }.build()
            val response = http.newCall(request).execute()
            if (!response.isRedirect) return response
            url = response.use { it.header("Location")?.let(url::resolve) } ?: throw IOException("Invalid update redirect")
        }
        throw IOException("Too many update redirects")
    }
}
