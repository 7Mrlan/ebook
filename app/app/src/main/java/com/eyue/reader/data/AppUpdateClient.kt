package com.eyue.reader.data

import com.eyue.reader.BuildConfig
import kotlinx.coroutines.suspendCancellableCoroutine
import okhttp3.Call
import okhttp3.Callback
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.security.MessageDigest
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

data class AppUpdateResult(
    val available: Boolean,
    val versionName: String,
    val versionCode: Int,
    val changelog: String,
    val downloadUrl: String?,
    val releaseUrl: String,
    val published: Boolean = true,
    val sizeBytes: Long = 0L,
    val sha256: String? = null
)

/**
 * Checks the update manifest and downloads the installer.
 *
 * The manifest and the APK live in the public mirror repository (MIRROR_REPOSITORY): the main
 * repository is private, so releases there are only readable with a GitHub session. Keeping the
 * mirror public is what lets the APK update itself anonymously — no token may be embedded here.
 */
class AppUpdateClient(
    private val client: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(12, TimeUnit.SECONDS).readTimeout(15, TimeUnit.SECONDS)
        .callTimeout(20, TimeUnit.SECONDS).followRedirects(false).followSslRedirects(false).build(),
    private val downloader: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS).readTimeout(60, TimeUnit.SECONDS)
        // Release assets answer with a redirect to GitHub's object CDN; the redirect target is
        // chosen by GitHub, never by the manifest, so following it is safe.
        .followRedirects(true).followSslRedirects(true).build()
) {
    suspend fun check(currentVersionCode: Int): AppUpdateResult = suspendCancellableCoroutine { continuation ->
        val request = Request.Builder().url(UPDATE_MANIFEST_URL)
            .header("Accept", "application/json").header("User-Agent", "ERead/${BuildConfig.VERSION_NAME}")
            .header("Cache-Control", "no-cache").build()
        val call = client.newCall(request)
        continuation.invokeOnCancellation { call.cancel() }
        call.enqueue(object : Callback {
            override fun onFailure(call: Call, e: IOException) {
                if (continuation.isActive) continuation.resumeWithException(IOException("检查更新失败，请检查网络后重试", e))
            }

            override fun onResponse(call: Call, response: Response) {
                try {
                    val result = response.use {
                        if (it.code == 404) AppUpdateResult(false, BuildConfig.VERSION_NAME, currentVersionCode,
                            "更新通道尚未发布，可前往 GitHub 查看。", null, APP_RELEASES_URL, published = false)
                        else {
                            if (!it.isSuccessful) throw IOException(when (it.code) {
                                403, 429 -> "更新服务暂时限制请求，请稍后重试"
                                else -> "检查更新失败（HTTP ${it.code}）"
                            })
                            val body = it.body ?: throw IOException("更新文件为空")
                            if (body.contentLength() > MAX_UPDATE_BYTES) throw IOException("更新文件过大")
                            val bytes = body.byteStream().use { input -> input.readBytesBounded() }
                            parseAppUpdate(bytes.toString(Charsets.UTF_8), currentVersionCode)
                        }
                    }
                    if (continuation.isActive) continuation.resume(result)
                } catch (failure: Exception) {
                    if (continuation.isActive) continuation.resumeWithException(
                        if (failure is IOException) failure else IOException("更新文件格式不正确，请前往 GitHub 查看", failure))
                }
            }
        })
    }

    /**
     * Streams [url] into [destination] and only hands it back once size and SHA-256 match the
     * manifest. The manifest hash is our only authenticator until the APK is written, so a
     * mismatch must delete the file rather than leave it for the installer.
     */
    suspend fun download(
        url: String,
        destination: File,
        expectedSize: Long,
        expectedSha256: String,
        onProgress: (downloaded: Long, total: Long) -> Unit
    ): File = suspendCancellableCoroutine { continuation ->
        val part = File(destination.path + ".part")
        val request = Request.Builder().url(url).header("Accept", "application/octet-stream")
            .header("User-Agent", "ERead/${BuildConfig.VERSION_NAME}").build()
        val call = downloader.newCall(request)
        continuation.invokeOnCancellation { call.cancel() }
        call.enqueue(object : Callback {
            override fun onFailure(call: Call, e: IOException) {
                part.delete()
                if (continuation.isActive) continuation.resumeWithException(IOException("下载更新失败，请检查网络后重试", e))
            }

            override fun onResponse(call: Call, response: Response) {
                try {
                    response.use {
                        if (!it.isSuccessful) throw IOException("下载更新失败（HTTP ${it.code}）")
                        val body = it.body ?: throw IOException("更新安装包为空")
                        val announced = body.contentLength()
                        if (expectedSize > 0 && announced > 0 && announced != expectedSize) {
                            throw IOException("更新安装包大小与清单不一致")
                        }
                        val total = announced.takeIf { size -> size > 0 } ?: expectedSize
                        val digest = MessageDigest.getInstance("SHA-256")
                        var written = 0L
                        part.delete()
                        part.outputStream().buffered().use { output ->
                            body.byteStream().use { input ->
                                val buffer = ByteArray(64 * 1024)
                                while (true) {
                                    val count = input.read(buffer)
                                    if (count < 0) break
                                    output.write(buffer, 0, count)
                                    digest.update(buffer, 0, count)
                                    written += count
                                    if (expectedSize > 0 && written > expectedSize) throw IOException("更新安装包大小与清单不一致")
                                    onProgress(written, total)
                                }
                            }
                        }
                        if (written <= 0L) throw IOException("更新安装包为空")
                        if (expectedSize > 0 && written != expectedSize) throw IOException("更新安装包不完整")
                        val actual = digest.digest().joinToString("") { "%02x".format(it.toInt() and 0xff) }
                        if (!actual.equals(expectedSha256, ignoreCase = true)) throw IOException("更新安装包校验失败，已丢弃")
                        if (!part.renameTo(destination)) {
                            part.copyTo(destination, overwrite = true)
                            part.delete()
                        }
                        if (continuation.isActive) continuation.resume(destination)
                    }
                } catch (failure: Exception) {
                    part.delete()
                    if (continuation.isActive) continuation.resumeWithException(
                        if (failure is IOException) failure else IOException("下载更新失败", failure))
                }
            }
        })
    }
}

internal const val MIRROR_REPOSITORY = "7Mrlan/luoshu-release"
internal const val UPDATE_MANIFEST_URL = "https://raw.githubusercontent.com/$MIRROR_REPOSITORY/main/update.json"
internal const val APP_RELEASES_URL = "https://github.com/$MIRROR_REPOSITORY/releases"
private const val MAX_UPDATE_BYTES = 512 * 1024

internal fun parseAppUpdate(text: String, currentVersionCode: Int): AppUpdateResult {
    val json = JSONObject(text)
    val code = json.getInt("versionCode")
    val name = json.getString("versionName").trim()
    require(code > 0 && name.isNotBlank() && name.length <= 80) { "更新版本号无效" }
    val release = json.optString("releaseUrl", APP_RELEASES_URL).let {
        require(safeUpdateLink(it, download = false)) { "更新页面地址无效" }; it
    }
    val download = json.optString("downloadUrl").trim().takeIf { it.isNotEmpty() }?.also {
        require(safeUpdateLink(it, download = true)) { "更新下载地址无效" }
    }
    // An APK without a manifest hash can still be offered through the browser, but the in-app
    // installer refuses it rather than trusting a file it cannot authenticate.
    val size = json.optLong("sizeBytes", 0L).takeIf { it in 1..MAX_APK_BYTES } ?: 0L
    val sha256 = json.optString("sha256").trim().lowercase()
        .takeIf { it.length == 64 && it.all { char -> char in '0'..'9' || char in 'a'..'f' } }
    val notes = json.opt("changelog").let { value ->
        if (value is org.json.JSONArray) (0 until value.length()).joinToString("\n") { "• ${value.getString(it)}" }
        else json.optString("changelog")
    }
    return AppUpdateResult(code > currentVersionCode, name, code, notes, download, release,
        sizeBytes = size, sha256 = sha256)
}

/** Upper bound for the installer; far above any real build, small enough to reject lies. */
internal const val MAX_APK_BYTES = 512L * 1024 * 1024

private fun safeUpdateLink(value: String, download: Boolean): Boolean = runCatching {
    val uri = java.net.URI(value)
    val path = uri.path.orEmpty()
    uri.scheme == "https" && uri.host == "github.com" && uri.rawUserInfo == null && uri.port == -1 &&
        uri.rawFragment == null && uri.rawQuery == null && '%' !in uri.rawPath && !path.split('/').any { it == "." || it == ".." } &&
        if (download) path.startsWith("/$MIRROR_REPOSITORY/releases/download/") && path.endsWith(".apk")
        else path == "/$MIRROR_REPOSITORY/releases" || path.startsWith("/$MIRROR_REPOSITORY/releases/tag/")
}.getOrDefault(false)

private fun java.io.InputStream.readBytesBounded(): ByteArray {
    val output = java.io.ByteArrayOutputStream()
    val buffer = ByteArray(8192)
    while (true) {
        val count = read(buffer)
        if (count < 0) return output.toByteArray()
        if (output.size() + count > MAX_UPDATE_BYTES) throw IOException("更新文件过大")
        output.write(buffer, 0, count)
    }
}
