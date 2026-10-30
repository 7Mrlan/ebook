package com.eyue.reader.data

import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.ParcelFileDescriptor
import android.os.SystemClock
import android.provider.Settings
import com.eyue.reader.BuildConfig
import com.eyue.reader.MainActivity
import moe.shizuku.server.IRemoteProcess
import moe.shizuku.server.IShizukuService
import rikka.shizuku.Shizuku
import java.io.InputStream
import java.io.OutputStream
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import java.io.File
import java.io.IOException

/** How this device can install the downloaded APK. */
enum class SilentInstall { Unavailable, NeedsPermission, Ready }

sealed interface AppUpdateState {
    data object Idle : AppUpdateState
    data object Checking : AppUpdateState
    data class Latest(val update: AppUpdateResult) : AppUpdateState
    data class Available(val update: AppUpdateResult) : AppUpdateState
    data class Downloading(val update: AppUpdateResult, val downloaded: Long, val total: Long) : AppUpdateState
    data class Ready(val update: AppUpdateResult, val needsPermission: Boolean,
        val silent: SilentInstall = SilentInstall.Unavailable) : AppUpdateState
    data object Installing : AppUpdateState
    data object Installed : AppUpdateState
    data class Unpublished(val update: AppUpdateResult) : AppUpdateState
    data class Failure(val message: String, val update: AppUpdateResult? = null) : AppUpdateState
}

/**
 * Owns the whole in-app update flow so it outlives the settings screen: leaving "关于" during a
 * download must not cancel it, and coming back has to show the same progress.
 *
 * The installer only accepts an APK whose manifest hash, package name, version code and signing
 * certificate all agree with this app. The certificate check is the one that matters: the manifest
 * itself travels over the same channel, so a swapped download must be rejected even if its hash
 * matches a tampered manifest.
 */
object AppUpdateController {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val client = AppUpdateClient()
    private val _state = MutableStateFlow<AppUpdateState>(AppUpdateState.Idle)
    val state: StateFlow<AppUpdateState> = _state.asStateFlow()
    private var job: Job? = null

    fun check() {
        if (job?.isActive == true) return
        job = scope.launch {
            _state.value = AppUpdateState.Checking
            try {
                val result = client.check(BuildConfig.VERSION_CODE)
                _state.value = when {
                    !result.published -> AppUpdateState.Unpublished(result)
                    result.available -> AppUpdateState.Available(result)
                    else -> AppUpdateState.Latest(result)
                }
            } catch (cancelled: CancellationException) {
                _state.value = AppUpdateState.Idle
                throw cancelled
            } catch (failure: Exception) {
                _state.value = AppUpdateState.Failure(failure.message ?: "无法连接更新服务器，请稍后重试")
            }
        }
    }

    fun download(context: Context) {
        val app = context.applicationContext
        val update = when (val current = _state.value) {
            is AppUpdateState.Available -> current.update
            is AppUpdateState.Ready -> current.update
            is AppUpdateState.Failure -> current.update
            else -> null
        } ?: return
        val url = update.downloadUrl
        if (url == null || update.sha256 == null || update.sizeBytes <= 0L) {
            _state.value = AppUpdateState.Failure("更新清单缺少校验信息，请在浏览器中下载安装", update)
            return
        }
        if (job?.isActive == true) return
        job = scope.launch {
            _state.value = AppUpdateState.Downloading(update, 0L, update.sizeBytes)
            try {
                val directory = updateDirectory(app)
                directory.mkdirs()
                // Only the newest build is worth keeping; a stale APK would just waste cache space.
                directory.listFiles()?.forEach { it.delete() }
                val apk = apkFile(app, update)
                // Chunk-sized updates would recompose the settings screen hundreds of times per MB;
                // the bar only needs to move a few times a second.
                var lastEmit = 0L
                client.download(url, apk, update.sizeBytes, update.sha256) { done, total ->
                    val now = SystemClock.elapsedRealtime()
                    if (now - lastEmit >= PROGRESS_INTERVAL_MS || done >= update.sizeBytes) {
                        lastEmit = now
                        _state.value = AppUpdateState.Downloading(update, done, total)
                    }
                }
                val problem = verifyInstallable(app, apk)
                if (problem != null) {
                    apk.delete()
                    throw IOException(problem)
                }
                _state.value = AppUpdateState.Ready(update,
                    needsPermission = !app.packageManager.canRequestPackageInstalls(), silent = silentInstallState())
            } catch (cancelled: CancellationException) {
                _state.value = AppUpdateState.Available(update)
                throw cancelled
            } catch (failure: Exception) {
                _state.value = AppUpdateState.Failure(failure.message ?: "下载更新失败", update)
            }
        }
    }

    fun install(context: Context) {
        val app = context.applicationContext
        val current = _state.value as? AppUpdateState.Ready ?: return
        val update = current.update
        val apk = apkFile(app, update)
        if (!apk.isFile) {
            _state.value = AppUpdateState.Failure("安装包已丢失，请重新下载", update)
            return
        }
        val problem = verifyInstallable(app, apk)
        if (problem != null) {
            apk.delete()
            _state.value = AppUpdateState.Failure(problem, update)
            return
        }
        // Shizuku runs the install as the ADB shell, which already holds INSTALL_PACKAGES; that is
        // the only way a sideloaded app can update itself without the system confirmation screen.
        when (silentInstallState()) {
            SilentInstall.Ready -> {
                appContext = app
                pendingApk = apk
                runSilentInstall(app, apk, update)
                return
            }
            SilentInstall.NeedsPermission -> {
                appContext = app
                pendingApk = apk
                _state.value = AppUpdateState.Ready(update, needsPermission = false, silent = SilentInstall.NeedsPermission)
                requestShizukuPermission()
                return
            }
            SilentInstall.Unavailable -> Unit
        }
        // Android only installs packages the user has allowed this app to install; the toggle is
        // per source app, so the first update sends the user to that settings page once.
        if (!app.packageManager.canRequestPackageInstalls()) {
            _state.value = AppUpdateState.Ready(update, needsPermission = true, silent = SilentInstall.Unavailable)
            runCatching {
                app.startActivity(Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                    Uri.parse("package:${app.packageName}")).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            }
            return
        }
        if (job?.isActive == true) return
        job = scope.launch {
            _state.value = AppUpdateState.Installing
            try {
                commitInstallSession(app, apk)
            } catch (failure: Exception) {
                _state.value = AppUpdateState.Failure(failure.message ?: "启动安装失败", update)
            }
        }
    }

    fun cancel() {
        job?.cancel()
        job = null
    }

    internal fun onInstallStatus(next: AppUpdateState) {
        _state.value = next
    }

    /** Silent install needs Shizuku running and this app holding its permission. */
    fun silentInstallState(): SilentInstall = runCatching {
        if (!Shizuku.pingBinder()) return@runCatching SilentInstall.Unavailable
        // Shizuku before 11 had no per-app permission model; being connected was enough.
        if (Shizuku.isPreV11() || Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED) {
            SilentInstall.Ready
        } else {
            SilentInstall.NeedsPermission
        }
    }.getOrDefault(SilentInstall.Unavailable)

    private fun requestShizukuPermission() {
        Handler(Looper.getMainLooper()).post { runCatching { Shizuku.requestPermission(SHIZUKU_PERMISSION_CODE) } }
    }

    private fun runSilentInstall(context: Context, apk: File, update: AppUpdateResult) {
        if (job?.isActive == true) return
        job = scope.launch {
            _state.value = AppUpdateState.Installing
            try {
                val failure = pmInstall(context, apk)
                _state.value = if (failure == null) AppUpdateState.Installed else AppUpdateState.Failure(failure, update)
            } catch (failure: Exception) {
                _state.value = AppUpdateState.Failure(failure.message ?: "静默安装失败", update)
            }
        }
    }

    /**
     * Streams the APK into `pm install -S`: the shell identity cannot read this app's private cache
     * directory. The restart runs in the same shell, so it still happens after the installer has
     * replaced this process.
     */
    private fun pmInstall(context: Context, apk: File): String? {
        // Shizuku 13 no longer exposes newProcess(); the published AIDL still does, and it is the
        // same binder the library itself uses. Any failure here falls back to the system installer.
        val service = IShizukuService.Stub.asInterface(Shizuku.getBinder())
        val component = "${context.packageName}/${MainActivity::class.java.name}"
        val process = RemoteProcess(service.newProcess(
            arrayOf("sh", "-c", "pm install -r -S ${apk.length()} 2>&1 && am start -n $component"), null, null))
        try {
            process.outputStream.use { output -> apk.inputStream().use { it.copyTo(output, 64 * 1024) } }
        } catch (_: IOException) {
            // pm exited before consuming the whole file; its output below says why.
        }
        val code = process.waitFor()
        val output = process.inputStream.bufferedReader().use { it.readText() }.trim()
        return if (code == 0) null else output.take(200).ifBlank { "静默安装失败（退出码 $code）" }
    }

    private var appContext: Context? = null
    private var pendingApk: File? = null

    private val shizukuPermission = Shizuku.OnRequestPermissionResultListener { requestCode, grantResult ->
        if (requestCode == SHIZUKU_PERMISSION_CODE) {
            val update = (_state.value as? AppUpdateState.Ready)?.update
            val apk = pendingApk
            val app = appContext
            if (grantResult == PackageManager.PERMISSION_GRANTED && apk != null && app != null && update != null) {
                _state.value = AppUpdateState.Ready(update, needsPermission = false, silent = SilentInstall.Ready)
                runSilentInstall(app, apk, update)
            } else if (update != null) {
                _state.value = AppUpdateState.Ready(update, needsPermission = false, silent = SilentInstall.Unavailable)
            }
        }
    }

    init {
        runCatching { Shizuku.addRequestPermissionResultListener(shizukuPermission) }
    }

    private fun commitInstallSession(context: Context, apk: File) {
        val installer = context.packageManager.packageInstaller
        // A session left behind by an interrupted attempt would block the next one.
        runCatching {
            installer.mySessions.forEach { if (it.appPackageName == context.packageName) installer.abandonSession(it.sessionId) }
        }
        val params = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL)
        params.setAppPackageName(context.packageName)
        val sessionId = installer.createSession(params)
        try {
            installer.openSession(sessionId).use { session ->
                apk.inputStream().use { input ->
                    session.openWrite("base.apk", 0L, apk.length()).use { output ->
                        input.copyTo(output, 64 * 1024)
                        session.fsync(output)
                    }
                }
                val callback = Intent(context, AppInstallReceiver::class.java)
                    .setAction(ACTION_INSTALL_STATUS)
                    .putExtra(EXTRA_APK_VERSION, apk.name)
                val pending = PendingIntent.getBroadcast(context, sessionId, callback,
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_MUTABLE)
                session.commit(pending.intentSender)
            }
        } catch (failure: Exception) {
            runCatching { installer.abandonSession(sessionId) }
            throw failure
        }
    }

    private fun verifyInstallable(context: Context, apk: File): String? {
        val manager = context.packageManager
        val archive = manager.getPackageArchiveInfo(apk.absolutePath, PackageManager.GET_SIGNING_CERTIFICATES)
            ?: return "更新安装包无法解析"
        if (archive.packageName != context.packageName) return "更新安装包与本应用不匹配"
        if (archive.longVersionCode <= BuildConfig.VERSION_CODE) return "更新安装包版本不高于当前版本"
        val archiveSigners = archive.signingInfo?.apkContentsSigners
            ?: return "更新安装包缺少签名"
        val installedSigners = manager.getPackageInfo(context.packageName, PackageManager.GET_SIGNING_CERTIFICATES)
            .signingInfo?.apkContentsSigners ?: return "无法读取本应用签名"
        val signedByUs = archiveSigners.any { candidate ->
            installedSigners.any { it.toByteArray().contentEquals(candidate.toByteArray()) }
        }
        return if (signedByUs) null else "更新安装包签名与本应用不一致"
    }

    private const val PROGRESS_INTERVAL_MS = 200L
    private const val SHIZUKU_PERMISSION_CODE = 4213

    private fun updateDirectory(context: Context) = File(context.cacheDir, "updates")
    private fun apkFile(context: Context, update: AppUpdateResult) =
        File(updateDirectory(context), "Luoshu-${update.versionCode}.apk")

    internal const val ACTION_INSTALL_STATUS = "com.eyue.reader.action.INSTALL_STATUS"
    internal const val EXTRA_APK_VERSION = "apk_version"
}

/** Hands the session outcome back to [AppUpdateController]; the system owns this broadcast. */
class AppInstallReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        when (intent.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE)) {
            PackageInstaller.STATUS_PENDING_USER_ACTION -> {
                val confirmation = if (Build.VERSION.SDK_INT >= 33) {
                    intent.getParcelableExtra(Intent.EXTRA_INTENT, Intent::class.java)
                } else {
                    @Suppress("DEPRECATION") intent.getParcelableExtra(Intent.EXTRA_INTENT)
                }
                if (confirmation == null) {
                    AppUpdateController.onInstallStatus(AppUpdateState.Failure("系统未提供安装确认界面"))
                } else {
                    runCatching { context.startActivity(confirmation.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
                }
            }
            PackageInstaller.STATUS_SUCCESS -> {
                AppUpdateController.onInstallStatus(AppUpdateState.Installed)
                // Best effort: a self-update usually replaces this process before the broadcast lands.
                runCatching { context.startActivity(Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
            }
            PackageInstaller.STATUS_FAILURE_ABORTED ->
                AppUpdateController.onInstallStatus(AppUpdateState.Failure("已取消安装"))
            else -> {
                val reason = intent.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE)
                AppUpdateController.onInstallStatus(AppUpdateState.Failure(
                    "系统未完成安装${if (reason.isNullOrBlank()) "" else "：$reason"}"))
            }
        }
    }
}

/** Adapts Shizuku's AIDL remote process to the standard [Process] surface. */
private class RemoteProcess(private val remote: IRemoteProcess) : Process() {
    override fun getOutputStream(): OutputStream = ParcelFileDescriptor.AutoCloseOutputStream(remote.outputStream)
    override fun getInputStream(): InputStream = ParcelFileDescriptor.AutoCloseInputStream(remote.inputStream)
    override fun getErrorStream(): InputStream = ParcelFileDescriptor.AutoCloseInputStream(remote.errorStream)
    override fun waitFor(): Int = remote.waitFor()
    override fun exitValue(): Int = remote.exitValue()
    override fun destroy() { runCatching { remote.destroy() } }
}
