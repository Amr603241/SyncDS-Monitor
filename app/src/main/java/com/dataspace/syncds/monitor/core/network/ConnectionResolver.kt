package com.dataspace.syncds.monitor.core.network

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import com.dataspace.syncds.monitor.core.security.VaultStorage
import com.dataspace.syncds.monitor.data.remote.SyncDsApiService
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import retrofit2.HttpException
import retrofit2.Retrofit
import retrofit2.converter.kotlinx.serialization.asConverterFactory
import java.io.IOException
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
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

data class EndpointProbeResult(
    val url: String,
    val reachable: Boolean,
    val latencyMs: Long = 0L,
    val detail: String = "",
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
class ConnectionResolver private constructor(
    private val context: Context?,
    private val vault: VaultStorage,
    private val json: Json,
    @Suppress("unused") private val testOnly: Boolean,
) {
    @Inject
    constructor(
        @ApplicationContext context: Context,
        vault: VaultStorage,
        json: Json,
    ) : this(context as Context?, vault, json, false)

    private val preferredUrlByServer = ConcurrentHashMap<String, String>()
    private val serviceCache = ConcurrentHashMap<String, SyncDsApiService>()
    private val mediaTypeJson = "application/json".toMediaType()
    private val baseHttpClient: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectionPool(okhttp3.ConnectionPool(8, 5, TimeUnit.MINUTES))
            .readTimeout(12, TimeUnit.SECONDS)
            .writeTimeout(12, TimeUnit.SECONDS)
            .build()
    }
    private val _activePath = MutableStateFlow<PathKind?>(null)
    val activePath: StateFlow<PathKind?> = _activePath.asStateFlow()
    private val _lastLatencyMs = MutableStateFlow<Long?>(null)
    val lastLatencyMs: StateFlow<Long?> = _lastLatencyMs.asStateFlow()

    fun currentLanNetworkKey(): String {
        val cm = context?.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager ?: return ""
        val net = cm.activeNetwork ?: return ""
        val caps = cm.getNetworkCapabilities(net) ?: return ""
        if (!caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) &&
            !caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET)
        ) {
            return ""
        }
        val lp = cm.getLinkProperties(net) ?: return "wifi"
        val routes = lp.routes.mapNotNull { it.gateway?.hostAddress }.sorted().joinToString(",")
        return routes.ifBlank { lp.interfaceName ?: "wifi" }
    }

    fun isCellularOnly(): Boolean {
        val cm = context?.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager ?: return false
        val net = cm.activeNetwork ?: return false
        val caps = cm.getNetworkCapabilities(net) ?: return false
        return caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) &&
            !caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) &&
            !caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET)
    }

    suspend fun sendWakeOnLan(macAddress: String): Boolean = withContext(Dispatchers.IO) {
        val packetBytes = buildWolPacket(macAddress) ?: return@withContext false
        runCatching {
            DatagramSocket().use { socket ->
                socket.broadcast = true
                val bcast = InetAddress.getByName("255.255.255.255")
                socket.send(DatagramPacket(packetBytes, packetBytes.size, bcast, 9))
            }
            true
        }.getOrDefault(false)
    }

    suspend fun probeEndpoint(
        rawUrl: String,
        apiKey: String?,
        pinnedFingerprint: String? = null,
    ): EndpointProbeResult {
        val url = InviteCodec.sanitizeUrl(rawUrl)
        if (url.isBlank()) {
            return EndpointProbeResult(rawUrl, false, detail = "عنوان غير صالح")
        }
        val t0 = System.currentTimeMillis()
        return try {
            val svc = buildService(url, apiKey, pinnedFingerprint, connectTimeoutMs = 3500L)
            svc.getSystemStatus()
            val ms = (System.currentTimeMillis() - t0).coerceAtLeast(1L)
            EndpointProbeResult(url, true, ms, "متصل (${ms}ms)")
        } catch (ex: HttpException) {
            val ms = (System.currentTimeMillis() - t0).coerceAtLeast(1L)
            val reason = if (ex.code() == 401 || ex.code() == 403) "${ex.code()} Unauthorized" else "HTTP ${ex.code()}"
            EndpointProbeResult(url, false, ms, reason)
        } catch (ex: UntrustedServerCertException) {
            EndpointProbeResult(url, false, detail = "SSL غير موثوق")
        } catch (ex: java.net.SocketTimeoutException) {
            EndpointProbeResult(url, false, detail = "Timeout")
        } catch (ex: java.net.ConnectException) {
            EndpointProbeResult(url, false, detail = "Refused")
        } catch (ex: java.net.UnknownHostException) {
            EndpointProbeResult(url, false, detail = "DNS")
        } catch (ex: javax.net.ssl.SSLException) {
            EndpointProbeResult(url, false, detail = "SSL")
        } catch (ex: Throwable) {
            EndpointProbeResult(url, false, detail = ex.localizedMessage ?: "خطأ")
        }
    }

    companion object {
        fun forTest(vault: VaultStorage, json: Json): ConnectionResolver = ConnectionResolver(null, vault, json, true)

        fun buildWolPacket(macAddress: String): ByteArray? {
            val cleanHex = macAddress.replace(":", "").replace("-", "").trim()
            if (cleanHex.length != 12) return null
            val macBytes = runCatching {
                ByteArray(6) { idx -> cleanHex.substring(idx * 2, idx * 2 + 2).toInt(16).toByte() }
            }.getOrNull() ?: return null
            val packet = ByteArray(6 + 16 * 6)
            for (i in 0 until 6) packet[i] = 0xFF.toByte()
            for (i in 1..16) System.arraycopy(macBytes, 0, packet, i * 6, 6)
            return packet
        }
    }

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
        val normalizedKey = apiKey?.trim().orEmpty()
        val effectivePin = pinnedFingerprint?.trim()?.takeIf { it.isNotEmpty() }
        val cacheKey = "$retrofitBase|${effectivePin.orEmpty()}|$normalizedKey|$connectTimeoutMs"
        serviceCache[cacheKey]?.let { return it }

        val trustManager = TofuTrustManager { effectivePin }
        val sslContext = SSLContext.getInstance("TLS").apply {
            init(null, arrayOf(trustManager), SecureRandom())
        }
        val defaultVerifier = HttpsURLConnection.getDefaultHostnameVerifier()
        val hostnameVerifier = HostnameVerifier { hostname, session ->
            defaultVerifier.verify(hostname, session) ||
                (!effectivePin.isNullOrBlank() && InviteCodec.isLanUrl(clean))
        }
        val client = baseHttpClient.newBuilder()
            .connectTimeout(connectTimeoutMs, TimeUnit.MILLISECONDS)
            .sslSocketFactory(sslContext.socketFactory, trustManager)
            .hostnameVerifier(hostnameVerifier)
            .addInterceptor { chain ->
                val reqBuilder = chain.request().newBuilder()
                if (normalizedKey.isNotEmpty()) {
                    reqBuilder.header("X-API-Key", normalizedKey)
                }
                chain.proceed(reqBuilder.build())
            }
            .build()

        return Retrofit.Builder()
            .baseUrl(retrofitBase)
            .client(client)
            .addConverterFactory(json.asConverterFactory(mediaTypeJson))
            .build()
            .create(SyncDsApiService::class.java)
            .also { created -> serviceCache[cacheKey] = created }
    }

    /**
     * Races LAN (3.5s connect timeout) and Multi-WAN fallback chain (5s connect timeout) concurrently,
     * probing both http:// and https:// in parallel for LAN endpoints.
     */
    suspend fun <T> raceConnect(
        lanUrl: String,
        wanUrl: String,
        apiKey: String?,
        pinnedFingerprint: String?,
        serverId: String? = null,
        extraWanUrls: List<String> = emptyList(),
        block: suspend (SyncDsApiService, String) -> T,
    ): EndpointResult<T> {
        val cleanLan = InviteCodec.sanitizeUrl(lanUrl)
        val cleanWans = (listOf(wanUrl) + extraWanUrls)
            .mapNotNull { InviteCodec.sanitizeUrl(it).takeIf(String::isNotBlank) }
            .filter { it != cleanLan }
            .distinct()
        val cellularOnly = isCellularOnly()
        val candidates = buildList {
            if (!cellularOnly && cleanLan.isNotBlank()) add(cleanLan to 3500L)
            cleanWans.forEach { add(it to 5000L) }
            if (isEmpty() && cleanLan.isNotBlank()) add(cleanLan to 3500L)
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
        extraWanUrls: List<String> = emptyList(),
        savedLanKey: String = "",
        block: suspend (SyncDsApiService) -> T,
    ): T {
        val apiKey = vault.getApiKey(serverId).orEmpty()
        val certFp = vault.getCertFingerprint(serverId)
        val cleanLan = InviteCodec.sanitizeUrl(lanUrl)
        val cleanWans = (listOf(wanUrl) + extraWanUrls)
            .mapNotNull { InviteCodec.sanitizeUrl(it).takeIf(String::isNotBlank) }
            .distinct()
        val cleanWan = cleanWans.firstOrNull().orEmpty()

        val smartPreferred = when {
            isCellularOnly() && cleanWan.isNotBlank() -> cleanWan
            savedLanKey.isNotBlank() && savedLanKey == currentLanNetworkKey() && cleanLan.isNotBlank() -> cleanLan
            else -> preferredUrlByServer[serverId]?.let { InviteCodec.sanitizeUrl(it) }.orEmpty()
        }

        if (smartPreferred.isNotBlank()) {
            try {
                val timeout = if (InviteCodec.isLanUrl(smartPreferred)) 3500L else 5000L
                val svc = buildService(smartPreferred, apiKey, certFp, timeout)
                val t0 = System.currentTimeMillis()
                val res = block(svc)
                _lastLatencyMs.value = (System.currentTimeMillis() - t0).coerceAtLeast(1L)
                _activePath.value = if (InviteCodec.isLanUrl(smartPreferred)) PathKind.LAN else PathKind.WAN
                return res
            } catch (_: IOException) {
                // Fall through to parallel race across LAN and Multi-WAN chain.
            }
        }

        return raceConnect(
            lanUrl = cleanLan,
            wanUrl = cleanWan,
            apiKey = apiKey,
            pinnedFingerprint = certFp,
            serverId = serverId,
            extraWanUrls = cleanWans.drop(1),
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
