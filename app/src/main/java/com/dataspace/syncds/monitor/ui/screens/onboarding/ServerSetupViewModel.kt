package com.dataspace.syncds.monitor.ui.screens.onboarding

import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.dataspace.syncds.monitor.core.network.DiscoveredLanServer
import com.dataspace.syncds.monitor.core.network.LanDiscoveryScanner
import com.dataspace.syncds.monitor.core.network.UntrustedServerCertException
import com.dataspace.syncds.monitor.data.remote.SyncDsApiFactory
import com.dataspace.syncds.monitor.data.repository.MonitorRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import retrofit2.HttpException
import java.io.IOException
import java.net.URLDecoder
import java.util.Base64
import javax.inject.Inject

data class ParsedInvitePayload(
    val lanUrl: String = "",
    val wanUrl: String = "",
    val apiKey: String = "",
    val certSha256: String? = null,
    val name: String = "",
)

data class PendingTofuCert(
    val fingerprint: String,
    val subject: String,
)

data class ServerSetupUiState(
    val name: String = "",
    val baseUrl: String = "",
    val fallbackUrl: String = "",
    val apiKey: String = "",
    val quickPin: String = "",
    val scanningLan: Boolean = false,
    val discoveredLan: List<DiscoveredLanServer> = emptyList(),
    val lanScanDone: Boolean = false,
    val busy: Boolean = false,
    val error: String? = null,
    val pendingCert: PendingTofuCert? = null,
    val connected: Boolean = false,
)

@HiltViewModel
class ServerSetupViewModel @Inject constructor(
    private val repository: MonitorRepository,
    private val lanScanner: LanDiscoveryScanner,
    private val json: Json,
) : ViewModel() {

    private val _uiState = MutableStateFlow(ServerSetupUiState())
    val uiState: StateFlow<ServerSetupUiState> = _uiState.asStateFlow()

    init {
        scanLanServers()
    }

    fun updateName(v: String) = _uiState.update { it.copy(name = v, error = null) }
    fun updateBaseUrl(v: String) = _uiState.update { it.copy(baseUrl = v, error = null) }
    fun updateFallbackUrl(v: String) = _uiState.update { it.copy(fallbackUrl = v, error = null) }
    fun updateApiKey(v: String) = _uiState.update { it.copy(apiKey = v, error = null) }
    fun updateQuickPin(v: String) = _uiState.update { it.copy(quickPin = v.filter { ch -> ch.isDigit() }.take(6), error = null) }
    fun dismissCertDialog() = _uiState.update { it.copy(pendingCert = null) }
    fun showError(msg: String) = _uiState.update { it.copy(error = msg) }

    fun scanLanServers() {
        if (_uiState.value.scanningLan) return
        viewModelScope.launch {
            _uiState.update { it.copy(scanningLan = true, lanScanDone = false, error = null) }
            val found = runCatching { lanScanner.scanPort8384() }.getOrDefault(emptyList())
            _uiState.update { state ->
                state.copy(
                    scanningLan = false,
                    lanScanDone = true,
                    discoveredLan = found,
                    baseUrl = found.firstOrNull()?.url ?: state.baseUrl,
                )
            }
        }
    }

    fun selectDiscoveredServer(srv: DiscoveredLanServer) {
        _uiState.update { it.copy(baseUrl = srv.url, error = null) }
    }

    fun applyQrPayload(raw: String) {
        val parsed = parseInvitePayload(raw, json)
        if (parsed != null) {
            val cleanLan = SyncDsApiFactory.sanitizeUrl(parsed.lanUrl)
            val cleanWan = SyncDsApiFactory.sanitizeUrl(parsed.wanUrl)
            val primary = cleanLan.ifBlank { cleanWan }
            val fallback = if (cleanLan.isNotBlank()) cleanWan else ""
            _uiState.update {
                it.copy(
                    baseUrl = primary.ifBlank { it.baseUrl },
                    fallbackUrl = fallback.ifBlank { it.fallbackUrl },
                    apiKey = parsed.apiKey.ifBlank { it.apiKey },
                    name = parsed.name.ifBlank { it.name },
                    error = null,
                )
            }
            if (primary.isNotBlank() && parsed.apiKey.isNotBlank()) {
                testAndSave(pinnedFingerprint = parsed.certSha256)
            }
            return
        }
        _uiState.update {
            it.copy(error = "الرمز الممسوح ليس رابط اقتران Sync DS. استخدم رمز 6 أرقام أو لصق رابط STINV1.")
        }
    }

    companion object {
        fun parseInvitePayload(raw: String, json: Json = Json { ignoreUnknownKeys = true }): ParsedInvitePayload? {
            val trimmed = raw.trim()
            if (trimmed.isEmpty()) return null

            if (trimmed.startsWith("STINV1:", ignoreCase = true)) {
                return runCatching {
                    val rawB64 = trimmed.substring(7).replace("\\s+".toRegex(), "")
                        .replace('-', '+')
                        .replace('_', '/')
                    val padded = when (rawB64.length % 4) {
                        2 -> "$rawB64=="
                        3 -> "$rawB64="
                        else -> rawB64
                    }
                    val decoded = String(Base64.getDecoder().decode(padded), Charsets.UTF_8)
                    val obj = json.parseToJsonElement(decoded).jsonObject
                    ParsedInvitePayload(
                        lanUrl = SyncDsApiFactory.sanitizeUrl(obj["lanUrl"]?.jsonPrimitive?.content.orEmpty()),
                        wanUrl = SyncDsApiFactory.sanitizeUrl(obj["wanUrl"]?.jsonPrimitive?.content.orEmpty()),
                        apiKey = obj["apiKey"]?.jsonPrimitive?.content.orEmpty(),
                        certSha256 = obj["tlsCertSha256"]?.jsonPrimitive?.content?.ifBlank { null },
                        name = obj["deviceName"]?.jsonPrimitive?.content.orEmpty(),
                    )
                }.getOrNull()
            }

            if (trimmed.startsWith("syncds://", ignoreCase = true) ||
                (trimmed.startsWith("https://", ignoreCase = true) && trimmed.contains("/syncds/pair"))
            ) {
                return runCatching {
                    val query = trimmed.substringAfter("?", "")
                    val params = query.split("&").mapNotNull { part ->
                        val idx = part.indexOf('=')
                        if (idx <= 0) null
                        else URLDecoder.decode(part.substring(0, idx), "UTF-8") to
                            URLDecoder.decode(part.substring(idx + 1), "UTF-8")
                    }.toMap()
                    ParsedInvitePayload(
                        lanUrl = SyncDsApiFactory.sanitizeUrl(params["url"].orEmpty()),
                        wanUrl = SyncDsApiFactory.sanitizeUrl(params["fallback"].orEmpty()),
                        apiKey = params["key"].orEmpty(),
                        certSha256 = params["cert"]?.ifBlank { null },
                        name = params["name"].orEmpty(),
                    )
                }.getOrNull()
            }

            if (trimmed.startsWith("{")) {
                return runCatching {
                    val obj = json.parseToJsonElement(trimmed).jsonObject
                    ParsedInvitePayload(
                        lanUrl = obj["url"]?.jsonPrimitive?.content.orEmpty(),
                        wanUrl = obj["fallbackUrl"]?.jsonPrimitive?.content.orEmpty(),
                        apiKey = obj["apiKey"]?.jsonPrimitive?.content.orEmpty(),
                        certSha256 = obj["tlsCertSha256"]?.jsonPrimitive?.content?.ifBlank { null },
                        name = obj["name"]?.jsonPrimitive?.content.orEmpty(),
                    )
                }.getOrNull()
            }
            return null
        }
    }

    fun connectWithPin(pinnedFingerprint: String? = null) {
        val current = _uiState.value
        if (current.quickPin.length != 6) {
            _uiState.update { it.copy(error = "يرجى إدخال رمز الاقتران المكون من 6 أرقام.") }
            return
        }
        viewModelScope.launch {
            _uiState.update { it.copy(busy = true, error = null, pendingCert = null) }
            try {
                val discovered = current.discoveredLan.ifEmpty {
                    runCatching { lanScanner.scanPort8384() }.getOrDefault(emptyList())
                }
                val candidates = linkedSetOf<String>()
                SyncDsApiFactory.sanitizeUrl(current.baseUrl).takeIf { it.isNotBlank() }?.let { candidates += it }
                discovered.mapNotNull { SyncDsApiFactory.sanitizeUrl(it.url).takeIf { u -> u.isNotBlank() } }
                    .forEach { candidates += it }
                SyncDsApiFactory.sanitizeUrl(current.fallbackUrl).takeIf { it.isNotBlank() }?.let { candidates += it }
                if (candidates.isEmpty()) {
                    val subnet = lanScanner.localSubnetPrefixes().firstOrNull()?.let { "$it.x" } ?: "Wi-Fi"
                    throw IOException("لم يُعثر على خادم Sync DS في الشبكة ($subnet) على المنفذ 8384. افتح نافذة الاقتران على الحاسوب أو أدخل الرابط يدوياً.")
                }

                var lastErr: Throwable? = null
                for (candidateUrl in candidates) {
                    try {
                        repository.pairWithPin(
                            baseUrl = candidateUrl,
                            pin = current.quickPin,
                            name = current.name,
                            fallbackUrl = current.fallbackUrl,
                            pinnedFingerprint = pinnedFingerprint,
                        )
                        _uiState.update { it.copy(busy = false, baseUrl = candidateUrl, connected = true) }
                        return@launch
                    } catch (ex: UntrustedServerCertException) {
                        throw ex
                    } catch (ex: HttpException) {
                        lastErr = ex
                        if (ex.code() == 403 || ex.code() == 404) throw ex
                    } catch (ex: Throwable) {
                        lastErr = ex
                    }
                }
                throw lastErr ?: IOException("No Sync DS server found on local network")
            } catch (ex: UntrustedServerCertException) {
                _uiState.update {
                    it.copy(
                        busy = false,
                        pendingCert = PendingTofuCert(
                            fingerprint = ex.sha256Fingerprint,
                            subject = ex.subject,
                        ),
                    )
                }
            } catch (ex: HttpException) {
                val msg = when (ex.code()) {
                    403 -> "رمز الاقتران غير صحيح أو منتهي الصلاحية. أنشئ رمزاً جديداً من نافذة الاقتران في Sync DS."
                    404 -> "خادم Sync DS على الحاسوب لا يدعم الاقتران المباشر بالرمز بعد؛ استخدم مفتاح API أو حدّث Sync DS."
                    else -> "خطأ من الخادم (${ex.code()}): ${ex.message()}"
                }
                _uiState.update { it.copy(busy = false, error = msg) }
            } catch (ex: IOException) {
                _uiState.update {
                    it.copy(
                        busy = false,
                        error = "تعذر العثور على خادم Sync DS على الشبكة المحلية (${ex.localizedMessage ?: "Network unreachable"}). تأكد أن الهاتف والحاسوب على نفس شبكة Wi-Fi وأن المنفذ 8384 مفتوح.",
                    )
                }
            } catch (ex: Throwable) {
                _uiState.update {
                    it.copy(busy = false, error = ex.localizedMessage ?: "فشل الاقتران بالرمز")
                }
            }
        }
    }

    fun testAndSave(pinnedFingerprint: String? = null, isPinTab: Boolean = false) {
        val current = _uiState.value
        if (isPinTab || (current.quickPin.length == 6 && current.apiKey.isBlank())) {
            connectWithPin(pinnedFingerprint)
            return
        }
        if (current.baseUrl.isBlank() || current.apiKey.isBlank()) {
            _uiState.update { it.copy(error = "يرجى إدخال رابط الخادم ومفتاح API (أو استخدم رمز 6 أرقام).") }
            return
        }
        viewModelScope.launch {
            _uiState.update { it.copy(busy = true, error = null, pendingCert = null) }
            try {
                repository.testAndSaveServer(
                    name = current.name,
                    baseUrl = current.baseUrl,
                    fallbackUrl = current.fallbackUrl,
                    apiKey = current.apiKey,
                    pinnedFingerprint = pinnedFingerprint,
                )
                _uiState.update { it.copy(busy = false, connected = true) }
            } catch (ex: UntrustedServerCertException) {
                _uiState.update {
                    it.copy(
                        busy = false,
                        pendingCert = PendingTofuCert(
                            fingerprint = ex.sha256Fingerprint,
                            subject = ex.subject,
                        ),
                    )
                }
            } catch (ex: HttpException) {
                val msg = if (ex.code() == 401 || ex.code() == 403) {
                    "مفتاح API غير صحيح أو مرفوض (${ex.code()})."
                } else {
                    "خطأ من الخادم (${ex.code()}): ${ex.message()}"
                }
                _uiState.update { it.copy(busy = false, error = msg) }
            } catch (ex: IOException) {
                _uiState.update {
                    it.copy(
                        busy = false,
                        error = "تعذر الوصول للخادم على الشبكة (${ex.localizedMessage ?: "Network unreachable"}). تأكد من أن Sync DS يعمل وأن المنفذ 8384 مفتوح.",
                    )
                }
            } catch (ex: Throwable) {
                _uiState.update {
                    it.copy(busy = false, error = ex.localizedMessage ?: "فشل الاتصال بالخادم")
                }
            }
        }
    }
}
