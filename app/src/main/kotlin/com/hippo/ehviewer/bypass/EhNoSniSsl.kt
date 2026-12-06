package com.hippo.ehviewer.bypass

import com.hippo.ehviewer.Settings
import java.net.InetAddress
import java.net.Socket
import java.security.KeyStore
import javax.net.ssl.HostnameVerifier
import javax.net.ssl.HttpsURLConnection
import javax.net.ssl.SSLSocketFactory
import javax.net.ssl.TrustManagerFactory
import javax.net.ssl.X509TrustManager

object EhNoSniSsl {
    private val delegate: SSLSocketFactory = SSLSocketFactory.getDefault() as SSLSocketFactory

    val platformTrustManager: X509TrustManager by lazy {
        val tmf = TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm())
        tmf.init(null as KeyStore?)
        tmf.trustManagers.filterIsInstance<X509TrustManager>().first()
    }

    private val platformVerifier: HostnameVerifier = HttpsURLConnection.getDefaultHostnameVerifier()

    val hostnameVerifier = HostnameVerifier { host, session ->
        platformVerifier.verify(host, session) || shouldNoSni(host)
    }

    private fun shouldNoSni(host: String): Boolean = Bypass.isEhHost(host) && Settings.bypassDomainFronting.value && Bypass.shouldBypassNetwork()

    val factory: SSLSocketFactory = object : SSLSocketFactory() {
        override fun getDefaultCipherSuites() = delegate.defaultCipherSuites

        override fun getSupportedCipherSuites() = delegate.supportedCipherSuites

        override fun createSocket(s: Socket, host: String, port: Int, autoClose: Boolean): Socket {
            if (!shouldNoSni(host)) {
                return delegate.createSocket(s, host, port, autoClose)
            }
            val address: InetAddress = s.inetAddress ?: return delegate.createSocket(s, host, port, autoClose)
            if (autoClose) s.close()
            // Do not pass the host so that the ClientHello carries no SNI.
            return delegate.createSocket(address, port)
        }

        override fun createSocket(host: String, port: Int): Socket =
            delegate.createSocket(host, port)

        override fun createSocket(host: String, port: Int, localHost: InetAddress, localPort: Int): Socket =
            delegate.createSocket(host, port, localHost, localPort)

        override fun createSocket(host: InetAddress, port: Int): Socket =
            delegate.createSocket(host, port)

        override fun createSocket(
            address: InetAddress,
            port: Int,
            localAddress: InetAddress,
            localPort: Int,
        ): Socket = delegate.createSocket(address, port, localAddress, localPort)
    }
}
