package com.dataspace.syncds.monitor.data.remote

import com.dataspace.syncds.monitor.core.network.OkHttpClientFactory
import com.dataspace.syncds.monitor.core.security.SecureServerVault
import kotlinx.serialization.json.Json
import okhttp3.MediaType.Companion.toMediaType
import retrofit2.Retrofit
import retrofit2.converter.kotlinx.serialization.asConverterFactory
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class SyncDsApiFactory @Inject constructor(
    private val okHttpClientFactory: OkHttpClientFactory,
    private val vault: SecureServerVault,
    private val json: Json,
) {
    fun create(
        baseUrl: String,
        apiKeyOverride: String? = null,
        serverId: String? = null,
        pinnedFingerprintOverride: String? = null,
        connectTimeoutMs: Long = 5000L,
    ): SyncDsApiService {
        val clean = normalizeBaseUrl(baseUrl)
        val normalizedBase = if (clean.endsWith("/")) clean else "$clean/"
        val client = okHttpClientFactory.create(
            apiKeyProvider = {
                apiKeyOverride ?: serverId?.let { vault.getApiKey(it) }
            },
            pinnedFingerprintProvider = {
                pinnedFingerprintOverride ?: serverId?.let { vault.getCertFingerprint(it) }
            },
            connectTimeoutMs = connectTimeoutMs,
        )
        return Retrofit.Builder()
            .baseUrl(normalizedBase)
            .client(client)
            .addConverterFactory(json.asConverterFactory("application/json".toMediaType()))
            .build()
            .create(SyncDsApiService::class.java)
    }

    companion object {
        fun isUnroutableHost(raw: String): Boolean {
            val trimmed = raw.trim()
            if (trimmed.isEmpty()) return true
            val host = runCatching {
                val withScheme = if (trimmed.contains("://")) trimmed else "http://$trimmed"
                java.net.URI(withScheme).host?.lowercase()?.trim('[', ']')
            }.getOrNull() ?: trimmed.substringBefore(":").lowercase().trim('[', ']')
            return host.isEmpty() ||
                host == "0.0.0.0" ||
                host == "::" ||
                host == "::1" ||
                host == "localhost" ||
                host.startsWith("127.") ||
                host.startsWith("169.254.")
        }

        fun sanitizeUrl(raw: String): String {
            val trimmed = raw.trim().trimEnd('/')
            if (trimmed.isEmpty() || isUnroutableHost(trimmed)) return ""
            return normalizeBaseUrl(trimmed)
        }

        fun normalizeBaseUrl(raw: String): String {
            val trimmed = raw.trim().trimEnd('/')
            require(trimmed.isNotEmpty()) { "Server URL cannot be empty" }
            if (trimmed.startsWith("http://", ignoreCase = true) ||
                trimmed.startsWith("https://", ignoreCase = true)
            ) {
                return trimmed
            }
            val isLocalIp = trimmed.startsWith("192.168.") ||
                trimmed.startsWith("10.") ||
                trimmed.startsWith("172.")
            val withScheme = if (isLocalIp) "http://$trimmed" else "https://$trimmed"
            return if (isLocalIp && !trimmed.contains(":")) "$withScheme:8384" else withScheme
        }
    }
}
