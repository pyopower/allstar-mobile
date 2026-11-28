package ovh.adan.allstar

import android.content.Context
import java.security.KeyStore
import java.security.cert.CertificateFactory
import java.security.cert.X509Certificate
import javax.net.ssl.HttpsURLConnection
import javax.net.ssl.SSLContext
import javax.net.ssl.TrustManagerFactory
import javax.net.ssl.X509TrustManager

/**
 * HTTPS on any Android: trusts the system CAs PLUS the Let's Encrypt roots shipped with the app
 * (ISRG Root X1/X2 and the new Root YE/YR) and GlobalSign R6. Old Android versions lack them, and the
 * AllStarLink, EchoLink and Allmon3 servers use them. It only adds trust in those public roots; no check
 * is disabled. [provider] = a modern TLS stack (Conscrypt in the Lite build for Android 4.4).
 */
object Tls {
    private val ROOTS = intArrayOf(R.raw.isrg_root_x1, R.raw.isrg_root_x2, R.raw.isrg_root_ye, R.raw.isrg_root_yr,
        R.raw.globalsign_root_r6)

    fun install(ctx: Context, provider: java.security.Provider? = null) {
        runCatching {
            val tmf = factory(ctx)
            val ssl = (if (provider != null) SSLContext.getInstance("TLS", provider) else SSLContext.getInstance("TLS"))
                .apply { init(null, tmf.trustManagers, null) }
            // Android 4.4 has TLS 1.2 but only offers TLS 1.0 by default: enabled on every socket
            HttpsURLConnection.setDefaultSSLSocketFactory(
                if (android.os.Build.VERSION.SDK_INT < 20) Tls12Factory(ssl.socketFactory) else ssl.socketFactory)
        }.onFailure { android.util.Log.w("Tls", "custom trust not installed", it) }
    }

    private fun factory(ctx: Context): TrustManagerFactory {
        val ks = KeyStore.getInstance(KeyStore.getDefaultType()).apply { load(null, null) }
        val sys = TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm()).apply { init(null as KeyStore?) }
        sys.trustManagers.filterIsInstance<X509TrustManager>().firstOrNull()?.acceptedIssuers
            ?.forEachIndexed { i, c -> ks.setCertificateEntry("sys$i", c) }
        val cf = CertificateFactory.getInstance("X.509")
        ROOTS.forEachIndexed { i, id ->
            ctx.resources.openRawResource(id).use { ks.setCertificateEntry("app$i", cf.generateCertificate(it) as X509Certificate) }
        }
        return TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm()).apply { init(ks) }
    }
}

/** Enables TLS 1.1/1.2 on the sockets (Android 4.4 supports them but only offers TLS 1.0 by default). */
private class Tls12Factory(private val d: javax.net.ssl.SSLSocketFactory) : javax.net.ssl.SSLSocketFactory() {
    private fun on(s: java.net.Socket): java.net.Socket {
        if (s is javax.net.ssl.SSLSocket) s.enabledProtocols = s.supportedProtocols.filter { it.startsWith("TLSv1") }.toTypedArray()
        return s
    }
    override fun getDefaultCipherSuites(): Array<String> = d.defaultCipherSuites
    override fun getSupportedCipherSuites(): Array<String> = d.supportedCipherSuites
    override fun createSocket(s: java.net.Socket?, host: String?, port: Int, autoClose: Boolean) = on(d.createSocket(s, host, port, autoClose))
    override fun createSocket(host: String?, port: Int) = on(d.createSocket(host, port))
    override fun createSocket(host: String?, port: Int, lh: java.net.InetAddress?, lp: Int) = on(d.createSocket(host, port, lh, lp))
    override fun createSocket(host: java.net.InetAddress?, port: Int) = on(d.createSocket(host, port))
    override fun createSocket(a: java.net.InetAddress?, port: Int, la: java.net.InetAddress?, lp: Int) = on(d.createSocket(a, port, la, lp))
}
