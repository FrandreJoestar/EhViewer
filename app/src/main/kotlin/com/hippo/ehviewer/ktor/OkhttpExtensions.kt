package com.hippo.ehviewer.ktor

import com.ehviewer.core.util.isAtLeastQ
import com.hippo.ehviewer.Settings
import com.hippo.ehviewer.bypass.EhBypassDns
import com.hippo.ehviewer.bypass.EhNoSniSsl
import io.ktor.client.engine.okhttp.OkHttpConfig
import okhttp3.android.AndroidDns

fun OkHttpConfig.configureClient() {
    config {
        if (Settings.bypassEnabled.value) {
            dns(EhBypassDns())
            sslSocketFactory(EhNoSniSsl.factory, EhNoSniSsl.platformTrustManager)
            hostnameVerifier(EhNoSniSsl.hostnameVerifier)
        } else if (isAtLeastQ) {
            dns(AndroidDns())
        }
    }
}
