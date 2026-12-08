package com.dataspace.syncds.monitor.core.network

import okhttp3.OkHttpClient
import java.security.SecureRandom
import java.util.concurrent.TimeUnit
import javax.inject.Inject
import javax.inject.Singleton
import javax.net.ssl.HostnameVerifier
import javax.net.ssl.SSLContext

@Singleton
class OkHttpClientFactory @Inject constructor() {

    fun create(
        apiKeyProvider: () -> String?,
        pinnedFingerprintProvider: () -> String?,
        connectTimeoutMs: Long = 5000L,
    ): OkHttpClient {
        val trustManager = TofuTrustManager(pinnedFingerprintProvider)
        val sslContext = SSLContext.getInstance("TLS").apply {
            init(null, arrayOf(trustManager), SecureRandom())
        }
        val hostnameVerifier = HostnameVerifier { hostname, session ->
            val defaultVerified = javax.net.ssl.HttpsURLConnection.getDefaultHostnameVerifier()
                .verify(hostname, session)
            if (defaultVerified) {
                true
            } else {
                // Allow IP/LAN hostnames when user explicitly pinned the leaf certificate fingerprint.
                !pinnedFingerprintProvider().isNullOrBlank()
            }
        }
        return OkHttpClient.Builder()
            .connectTimeout(connectTimeoutMs, TimeUnit.MILLISECONDS)
            .readTimeout(10, TimeUnit.SECONDS)
            .writeTimeout(10, TimeUnit.SECONDS)
            .sslSocketFactory(sslContext.socketFactory, trustManager)
            .hostnameVerifier(hostnameVerifier)
            .addInterceptor(ApiKeyInterceptor(apiKeyProvider))
            .build()
    }
}
