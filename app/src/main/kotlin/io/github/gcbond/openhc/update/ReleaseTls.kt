package io.github.gcbond.openhc.update

import android.content.Context
import android.os.Build
import io.github.gcbond.openhc.R
import java.security.KeyStore
import java.security.cert.CertificateException
import java.security.cert.CertificateFactory
import java.security.cert.X509Certificate
import javax.net.ssl.HttpsURLConnection
import javax.net.ssl.SSLContext
import javax.net.ssl.TrustManagerFactory
import javax.net.ssl.X509TrustManager

/** 和 WePlay 一样，只给更新请求补齐老系统缺少的 CA，并保留主机名校验。 */
internal class ReleaseTls(context: Context) {
    private val legacyFactory by lazy {
        val certificates = context.resources.openRawResource(R.raw.update_legacy_roots).use {
            CertificateFactory.getInstance("X.509").generateCertificates(it)
        }
        val store = KeyStore.getInstance(KeyStore.getDefaultType()).apply {
            load(null, null)
            certificates.forEachIndexed { index, cert -> setCertificateEntry("release-root-$index", cert) }
        }
        val system = trustManager(null)
        val supplemental = trustManager(store)
        val trust = object : X509TrustManager by system {
            override fun checkServerTrusted(chain: Array<X509Certificate>, authType: String) {
                try {
                    system.checkServerTrusted(chain, authType)
                } catch (systemError: CertificateException) {
                    try {
                        supplemental.checkServerTrusted(chain, authType)
                    } catch (error: CertificateException) {
                        error.addSuppressed(systemError)
                        throw error
                    }
                }
            }

            override fun getAcceptedIssuers(): Array<X509Certificate> = system.acceptedIssuers + supplemental.acceptedIssuers
        }
        SSLContext.getInstance("TLSv1.2").apply { init(null, arrayOf(trust), null) }.socketFactory
    }

    fun applyTo(connection: HttpsURLConnection) {
        if (Build.VERSION.SDK_INT < 26) connection.sslSocketFactory = legacyFactory
    }

    private fun trustManager(store: KeyStore?): X509TrustManager =
        TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm()).run {
            init(store)
            trustManagers.filterIsInstance<X509TrustManager>().first()
        }
}
