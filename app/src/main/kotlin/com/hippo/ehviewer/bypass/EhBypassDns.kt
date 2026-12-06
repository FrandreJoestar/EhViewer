package com.hippo.ehviewer.bypass

import android.os.Build
import com.ehviewer.core.util.logcat
import com.hippo.ehviewer.Settings
import java.net.InetAddress
import okhttp3.Dns
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.android.AndroidDns
import okhttp3.dnsoverhttps.DnsOverHttps

class EhBypassDns(
    private val fallback: Dns = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) AndroidDns() else Dns.SYSTEM,
) : Dns {
    override fun lookup(hostname: String): List<InetAddress> {
        if (!Settings.bypassEnabled.value) {
            return fallback.lookup(hostname)
        }

        Bypass.parseCustomHosts(Settings.bypassCustomHosts.value)[hostname]?.let { return it.shuffled() }

        if (Settings.bypassBuiltInHosts.value) {
            Bypass.resolveHosts(Bypass.eHosts, hostname)?.let { return it.shuffled() }
        }
        if (Settings.bypassBuiltInExHosts.value) {
            Bypass.resolveHosts(Bypass.exHosts, hostname)?.let { return it.shuffled() }
        }
        if (Settings.bypassDoh.value) {
            runCatching { doh.lookup(hostname) }
                .onFailure { logcat(Bypass.TAG) { "DoH failed: $hostname $it" } }
                .getOrNull()
                ?.takeIf { it.isNotEmpty() }
                ?.let { return it.shuffled() }
        }
        return fallback.lookup(hostname)
    }

    // This client must not use EhBypassDns, otherwise DoH resolution would recurse.
    private val doh: DnsOverHttps by lazy {
        DnsOverHttps.Builder()
            .client(OkHttpClient.Builder().build())
            .url(Settings.bypassDohUrl.value.toHttpUrl())
            .post(true)
            .build()
    }
}
