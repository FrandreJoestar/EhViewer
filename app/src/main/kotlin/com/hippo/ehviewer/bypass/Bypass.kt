package com.hippo.ehviewer.bypass

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import com.hippo.ehviewer.Settings
import java.net.InetAddress
import splitties.init.appCtx

object Bypass {
    const val TAG = "EhBypass"

    // Built-in hosts for e-hentai.org and its related domains.
    val eHosts: Map<String, List<String>> = mapOf(
        "e-hentai.org" to listOf(
            "104.20.18.168",
            "104.20.19.168",
            "172.66.132.196",
            "172.66.140.62",
            "172.67.2.238",
        ),
        "api.e-hentai.org" to listOf(
            "104.20.18.168",
            "104.20.19.168",
            "172.67.2.238",
        ),
        "repo.e-hentai.org" to listOf(
            "104.20.18.168",
            "104.20.19.168",
            "172.67.2.238",
        ),
        "forums.e-hentai.org" to listOf(
            "172.66.132.196",
            "172.66.140.62",
        ),
        "upld.e-hentai.org" to listOf(
            "89.149.221.236",
            "95.211.208.236",
        ),
        "upload.e-hentai.org" to listOf(
            "89.149.221.236",
            "95.211.208.236",
        ),
        "ehgt.org" to listOf(
            "185.132.132.79",
            "62.112.8.152",
            "185.132.132.76",
            "2a00:7c80:0:123::3a85",
            "2a00:7c80:0:12d::38a1",
            "2a00:7c80:0:13b::37a4",
        ),
        "raw.githubusercontent.com" to listOf(
            "151.101.0.133",
            "151.101.64.133",
            "151.101.128.133",
            "151.101.192.133",
        ),
    )

    // Built-in hosts for exhentai.org and its related domains.
    val exHosts: Map<String, List<String>> = mapOf(
        "exhentai.org" to listOf(
            "178.175.128.251", "178.175.128.252", "178.175.128.253", "178.175.128.254",
            "178.175.129.251", "178.175.129.252", "178.175.129.253", "178.175.129.254",
            "178.175.132.19", "178.175.132.20", "178.175.132.21", "178.175.132.22",
        ),
        "upld.exhentai.org" to listOf(
            "178.175.132.22", "178.175.129.254", "178.175.128.254",
        ),
        "s.exhentai.org" to listOf(
            "178.175.129.253", "178.175.129.254",
            "178.175.128.253", "178.175.128.254",
            "178.175.132.21", "178.175.132.22",
        ),
    )

    fun isEhHost(host: String): Boolean = host == "e-hentai.org" || host.endsWith(".e-hentai.org") || host == "exhentai.org" || host.endsWith(".exhentai.org") || host == "ehgt.org" || host.endsWith(".ehgt.org")

    fun isVpnActive(context: Context = appCtx): Boolean {
        val cm = context.getSystemService(ConnectivityManager::class.java) ?: return false
        val network = cm.activeNetwork ?: return false
        val caps = cm.getNetworkCapabilities(network) ?: return false
        return caps.hasTransport(NetworkCapabilities.TRANSPORT_VPN)
    }

    fun shouldBypassNetwork(): Boolean = Settings.bypassEnabled.value && !isVpnActive()

    fun inet(host: String, ip: String): InetAddress? = runCatching {
        InetAddress.getByAddress(host, InetAddress.getByName(ip).address)
    }.getOrNull()

    fun resolveHosts(map: Map<String, List<String>>, host: String): List<InetAddress>? =
        map[host]?.mapNotNull { inet(host, it) }?.takeIf { it.isNotEmpty() }

    @Volatile
    private var cachedCustomRaw: String? = null

    @Volatile
    private var cachedCustomHosts: Map<String, List<InetAddress>> = emptyMap()

    fun parseCustomHosts(raw: String): Map<String, List<InetAddress>> {
        if (raw == cachedCustomRaw) return cachedCustomHosts
        val parsed =
            raw.lineSequence()
                .map { it.trim() }
                .filter { it.isNotEmpty() && !it.startsWith("#") }
                .mapNotNull { line ->
                    val parts = line.split(Regex("\\s+"))
                    if (parts.size < 2) return@mapNotNull null
                    val host = parts[0].lowercase()
                    val addrs = parts.drop(1).mapNotNull { inet(host, it) }
                    if (addrs.isEmpty()) null else host to addrs
                }
                .toMap()
        cachedCustomHosts = parsed
        cachedCustomRaw = raw
        return parsed
    }
}
