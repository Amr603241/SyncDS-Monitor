package com.dataspace.syncds.monitor.core.network

import com.dataspace.syncds.monitor.core.security.VaultStorage
import com.dataspace.syncds.monitor.data.remote.SyncDsApiService
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.serialization.json.Json
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import retrofit2.HttpException
import retrofit2.Retrofit
import retrofit2.converter.kotlinx.serialization.asConverterFactory
import java.io.IOException
import java.security.KeyStore
import java.security.MessageDigest
import java.security.SecureRandom
import java.security.cert.CertificateException
import java.security.cert.X509Certificate
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import javax.inject.Inject
import javax.inject.Singleton
import javax.net.ssl.HostnameVerifier
import javax.net.ssl.HttpsURLConnection
import javax.net.ssl.SSLContext
import javax.net.ssl.TrustManagerFactory
import javax.net.ssl.X509TrustManager

enum class PathKind { LAN, WAN }

data class EndpointResult<T>(
    val value: T,
    val url: String,
    val pathKind: PathKind,
)

class UntrustedServerCertException(
    val sha256Fingerprint: String,
    val subject: String,
    cause: Throwable? = null,
) : CertificateException("Untrusted server certificate ($sha256Fingerprint) for $subject", cause)

/**
 * Accepts standard system-trusted certificates (Cloudflare Tunnel / Let's Encrypt)
 * AND self-signed Sync DS certificates matching the pinned SHA-256 TOFU fingerprint.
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
        if (chain.isNullOrEmpty()) throw CertificateException("Empty certificate chain")
        try {
            defaultTrustManager.checkServerTrusted(chain, authType)
            return
        } catch (systemEx: CertificateException) {
            val leaf = chain[0]
            val actualFp = sha256Fingerprint(leaf)
            val pinned = pinnedFingerprintProvider()?.let { VaultStorage.normalizeFingerprint(it) }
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

    override fun getAcceptedIssuers(): Array<X509Certificate> = defaultTrustManager.acceptedIssuers

    companion object {
        fun sha256Fingerprint(cert: X509Certificate): String {
            val digest = MessageDigest.getInstance("SHA-256").digest(cert.encoded)
            return digest.joinToString("") { "%02x".format(it) }
        }
    }
}

@Singleton
class ConnectionResolver @Inject constructor(
    private val vault: VaultStorage,
    private val json: Json,
) {
    private val preferredUrlByServer = ConcurrentHashMap<String, String>()
    private val _activePath = MutableStateFlow<PathKind?>(null)
    val activePath: StateFlow<PathKind?> = _activePath.asStateFlow()
    private val _lastLatencyMs = MutableStateFlow<Long?>(null)
    val lastLatencyMs: StateFlow<Long?> = _lastLatencyMs.asStateFlow()

    fun preferPath(serverId: String, kind: PathKind, lanUrl: String, wanUrl: String): Boolean {
        val target = when (kind) {
            PathKind.LAN -> InviteCodec.sanitizeUrl(lanUrl)
            PathKind.WAN -> InviteCodec.sanitizeUrl(wanUrl)
        }
        if (target.isBlank()) return false
        preferredUrlByServer[serverId] = target
        _activePath.value = kind
        return true
    }

    fun buildService(
        baseUrl: String,
        apiKey: String?,
        pinnedFingerprint: String?,
        connectTimeoutMs: Long = 5000L,
    ): SyncDsApiService {
        val clean = InviteCodec.normalizeBaseUrl(baseUrl)
        val retrofitBase = if (clean.endsWith("/")) clean else "$clean/"

        val trustManager = TofuTrustManager { pinnedFingerprint }
        val sslContext = SSLContext.getInstance("TLS").apply {
            init(null, arrayOf(trustManager), SecureRandom())
        }
        val hostnameVerifier = HostnameVerifier { hostname, session ->
            HttpsURLConnection.getDefaultHostnameVerifier().verify(hostname, session) ||
                !pinnedFingerprint.isNullOrBlank()
        }
        val client = OkHttpClient.Builder()
            .connectTimeout(connectTimeoutMs, TimeUnit.MILLISECONDS)
            .readTimeout(12, TimeUnit.SECONDS)
            .writeTimeout(12, TimeUnit.SECONDS)
            .sslSocketFactory(sslContext.socketFactory, trustManager)
            .hostnameVerifier(hostnameVerifier)
            .addInterceptor { chain ->
                val reqBuilder = chain.request().newBuilder()
                val key = apiKey?.trim().orEmpty()
                if (key.isNotEmpty()) {
                    reqBuilder.header("X-API-Key", key)
                }
                chain.proceed(reqBuilder.build())
            }
            .build()

        return Retrofit.Builder()
            .baseUrl(retrofitBase)
            .client(client)
            .addConverterFactory(json.asConverterFactory("application/json".toMediaType()))
            .build()
            .create(SyncDsApiService::class.java)
    }

    /**
     * Races LAN (3.5s connect timeout) and WAN (5s connect timeout) concurrently,
     * probing both http:// and https:// in parallel for LAN endpoints.
     */
    suspend fun <T> raceConnect(
        lanUrl: String,
        wanUrl: String,
        apiKey: String?,
        pinnedFingerprint: String?,
        serverId: String? = null,
        block: suspend (SyncDsApiService, String) -> T,
    ): EndpointResult<T> {
        val cleanLan = InviteCodec.sanitizeUrl(lanUrl)
        val cleanWan = InviteCodec.sanitizeUrl(wanUrl).takeIf { it != cleanLan }.orEmpty()
        val candidates = buildList {
            if (cleanLan.isNotBlank()) add(cleanLan to 3500L)
            if (cleanWan.isNotBlank()) add(cleanWan to 5000L)
        }
        if (candidates.isEmpty()) {
            throw IOException("لا يوجد عنوان شبكة محلي أو خارجي صالح للاتصال.")
        }
        if (candidates.size == 1) {
            val (url, timeout) = candidates.first()
            val t0 = System.currentTimeMillis()
            val value = tryWithHttpsUpgrade(url, apiKey, pinnedFingerprint, timeout, block)
            _lastLatencyMs.value = (System.currentTimeMillis() - t0).coerceAtLeast(1L)
            val kind = if (InviteCodec.isLanUrl(url)) PathKind.LAN else PathKind.WAN
            serverId?.let { preferredUrlByServer[it] = url }
            _activePath.value = kind
            return EndpointResult(value = value, url = url, pathKind = kind)
        }

        val winner = CompletableDeferred<EndpointResult<T>>()
        val remaining = AtomicInteger(candidates.size)
        val errors = ConcurrentHashMap<String, Throwable>()

        coroutineScope {
            val jobs = candidates.map { (url, timeout) ->
                launch {
                    try {
                        val value = tryWithHttpsUpgrade(url, apiKey, pinnedFingerprint, timeout, block)
                        val kind = if (InviteCodec.isLanUrl(url)) PathKind.LAN else PathKind.WAN
                        winner.complete(EndpointResult(value = value, url = url, pathKind = kind))
                    } catch (t: Throwable) {
                        errors[url] = t
                        if (remaining.decrementAndGet() == 0 && !winner.isCompleted) {
                            val prioritized = errors.values.firstOrNull { it is UntrustedServerCertException }
                                ?: errors.values.firstOrNull { it is HttpException }
                                ?: errors.values.firstOrNull()
                                ?: IOException("Connection failed")
                            winner.completeExceptionally(prioritized)
                        }
                    }
                }
            }
            try {
                val res = winner.await()
                jobs.forEach { it.cancel() }
                serverId?.let { preferredUrlByServer[it] = res.url }
                _activePath.value = res.pathKind
                res
            } catch (t: Throwable) {
                jobs.forEach { it.cancel() }
                throw t
            }
        }
        return winner.await()
    }

    suspend fun <T> executeWithFailover(
        serverId: String,
        lanUrl: String,
        wanUrl: String,
        block: suspend (SyncDsApiService) -> T,
    ): T {
        val apiKey = vault.getApiKey(serverId).orEmpty()
        val certFp = vault.getCertFingerprint(serverId)
        val preferred = preferredUrlByServer[serverId]?.let { InviteCodec.sanitizeUrl(it) }.orEmpty()
        val cleanLan = InviteCodec.sanitizeUrl(lanUrl)
        val cleanWan = InviteCodec.sanitizeUrl(wanUrl)

        if (preferred.isNotBlank()) {
            try {
                val timeout = if (InviteCodec.isLanUrl(preferred)) 3500L else 5000L
                val svc = buildService(preferred, apiKey, certFp, timeout)
                val t0 = System.currentTimeMillis()
                val res = block(svc)
                _lastLatencyMs.value = (System.currentTimeMillis() - t0).coerceAtLeast(1L)
                _activePath.value = if (InviteCodec.isLanUrl(preferred)) PathKind.LAN else PathKind.WAN
                return res
            } catch (_: IOException) {
                // Fall through to parallel race across both LAN and WAN.
            }
        }

        return raceConnect(
            lanUrl = cleanLan,
            wanUrl = cleanWan,
            apiKey = apiKey,
            pinnedFingerprint = certFp,
            serverId = serverId,
            block = { svc, _ -> block(svc) },
        ).value
    }

    private suspend fun <T> tryWithHttpsUpgrade(
        url: String,
        apiKey: String?,
        pinnedFingerprint: String?,
        timeoutMs: Long,
        block: suspend (SyncDsApiService, String) -> T,
    ): T {
        if (!url.startsWith("http://", ignoreCase = true)) {
            val svc = buildService(url, apiKey, pinnedFingerprint, timeoutMs)
            return block(svc, url)
        }
        val httpsUrl = "https://" + url.substring(7)
        val winner = CompletableDeferred<T>()
        val remaining = AtomicInteger(2)
        val errors = ConcurrentHashMap<String, Throwable>()
        coroutineScope {
            val jobs = listOf(url, httpsUrl).map { schemeUrl ->
                launch {
                    try {
                        val svc = buildService(schemeUrl, apiKey, pinnedFingerprint, timeoutMs)
                        winner.complete(block(svc, schemeUrl))
                    } catch (t: Throwable) {
                        errors[schemeUrl] = t
                        if (remaining.decrementAndGet() == 0 && !winner.isCompleted) {
                            val prioritized = errors.values.firstOrNull { it is UntrustedServerCertException }
                                ?: errors.values.firstOrNull { it is HttpException }
                                ?: errors.values.firstOrNull()
                                ?: IOException("Connection failed")
                            winner.completeExceptionally(prioritized)
                        }
                    }
                }
            }
            try {
                val res = winner.await()
                jobs.forEach { it.cancel() }
                res
            } catch (t: Throwable) {
                jobs.forEach { it.cancel() }
                throw t
            }
        }
        return winner.await()
    }
}
