package com.eyue.reader.data

import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.content.ContextCompat
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import java.net.InetAddress
import java.net.UnknownHostException

internal const val LOCAL_NETWORK_PERMISSION = "android.permission.ACCESS_LOCAL_NETWORK"

internal class LocalNetworkPermissionException : SecurityException(
    "未获得附近设备（局域网）权限，已停止此操作。请在系统设置 → 应用 → E阅 → 权限中允许附近设备后重试")

/** Only configured network origins reach this gate; Readium's virtual origin is never a LAN server. */
internal class LocalNetworkAccess(
    private val sdk: Int,
    private val target: Int,
    private val granted: () -> Boolean,
    private val resolve: (String) -> List<InetAddress> = { InetAddress.getAllByName(it).toList() }
) {
    constructor(context: Context) : this(Build.VERSION.SDK_INT, context.applicationInfo.targetSdkVersion,
        { ContextCompat.checkSelfPermission(context, LOCAL_NETWORK_PERMISSION) == PackageManager.PERMISSION_GRANTED })

    suspend fun needsPermission(endpoint: String): Boolean = withContext(Dispatchers.IO) {
        enforced && !granted() && localEndpoint(endpoint)
    }

    /** Construct on IO: ownership stays with one transport; every request rechecks revocation. */
    fun guard(endpoint: String): () -> Unit {
        val local = enforced && localEndpoint(endpoint)
        return { if (local && !granted()) throw LocalNetworkPermissionException() }
    }

    private val enforced get() = sdk >= 37 && target >= 37

    private fun localEndpoint(endpoint: String): Boolean {
        val host = endpoint.toHttpUrlOrNull()?.host?.trimEnd('.') ?: return false
        if (host.equals("readium", true) || host.equals("localhost", true) || host.endsWith(".localhost", true)) return false
        // mDNS itself is permission protected, so do not resolve .local before the user grants access.
        if (host.endsWith(".local", true)) return true
        val addresses = try {
            if (host.contains(':') || host.all { it.isDigit() || it == '.' }) listOf(InetAddress.getByName(host))
            else resolve(host)
        } catch (_: UnknownHostException) { return false }
        return addresses.any { address ->
            if (address.isLoopbackAddress || address.isAnyLocalAddress) false
            else {
                val bytes = address.address
                address.isSiteLocalAddress || address.isLinkLocalAddress || address.isMulticastAddress ||
                    (bytes.size == 16 && bytes[0].toInt() and 0xfe == 0xfc) ||
                    (bytes.size == 4 && bytes[0].toInt() and 0xff == 100 && bytes[1].toInt() and 0xc0 == 64)
            }
        }
    }
}
