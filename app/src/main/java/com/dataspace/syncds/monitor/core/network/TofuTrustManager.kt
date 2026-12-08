package com.dataspace.syncds.monitor.core.network

import com.dataspace.syncds.monitor.core.security.SecureServerVault
import java.security.KeyStore
import java.security.MessageDigest
import java.security.cert.CertificateException
import java.security.cert.X509Certificate
import javax.net.ssl.TrustManagerFactory
import javax.net.ssl.X509TrustManager

class UntrustedServerCertException(
    val sha256Fingerprint: String,
    val subject: String,
    cause: Throwable? = null,
) : CertificateException("Untrusted server certificate ($sha256Fingerprint) for $subject", cause)

/**
 * Trust-On-First-Use (TOFU) X509TrustManager:
 * 1. Validates against the Android system CA store first.
 * 2. If self-signed / untrusted by system CAs, checks the pinned SHA-256 fingerprint.
 * 3. Throws [UntrustedServerCertException] with the leaf fingerprint if not yet pinned.
 */
class TofuTrustManager(
    private val pinnedFingerprintProvider: () -> String?,
) : X509TrustManager {

    private val defaultTrustManager: X509TrustManager by lazy {
        val factory = TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm())
        factory.init(null as KeyStore?)
        factory.trustManagers.filterIsInstance<X509TrustManager>().first()
    }

    override fun checkClientTrusted(chain: Array<out X509Certificate>?, authType: String?) {
        defaultTrustManager.checkClientTrusted(chain, authType)
    }

    override fun checkServerTrusted(chain: Array<out X509Certificate>?, authType: String?) {
        if (chain.isNullOrEmpty()) {
            throw CertificateException("Empty server certificate chain")
        }
        try {
            defaultTrustManager.checkServerTrusted(chain, authType)
            return
        } catch (systemEx: CertificateException) {
            val leaf = chain[0]
            val actualFp = sha256Fingerprint(leaf)
            val pinned = pinnedFingerprintProvider()?.let { SecureServerVault.normalizeFingerprint(it) }
            if (!pinned.isNullOrBlank() && pinned == actualFp) {
                return
            }
            throw UntrustedServerCertException(
                sha256Fingerprint = actualFp,
                subject = leaf.subjectX500Principal?.name ?: "Sync DS Server",
                cause = systemEx,
            )
        }
    }

    override fun getAcceptedIssuers(): Array<X509Certificate> =
        defaultTrustManager.acceptedIssuers

    companion object {
        fun sha256Fingerprint(cert: X509Certificate): String {
            val digest = MessageDigest.getInstance("SHA-256").digest(cert.encoded)
            return digest.joinToString("") { "%02x".format(it) }
        }
    }
}
