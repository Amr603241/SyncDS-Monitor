package com.dataspace.syncds.monitor.ui.screens.connect

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.dataspace.syncds.monitor.core.network.DiscoveredServer
import com.dataspace.syncds.monitor.core.network.InviteCodec
import com.dataspace.syncds.monitor.core.network.LanMdnsScanner
import com.dataspace.syncds.monitor.core.network.UntrustedServerCertException
import com.dataspace.syncds.monitor.data.repository.MonitorRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.serialization.json.Json
import retrofit2.HttpException
import java.io.IOException
import javax.inject.Inject

data class PendingCertPrompt(
    val fingerprint: String,
    val subject: String,
    val retryPin: Boolean,
)

data class ConnectUiState(
    val pin: String = "",
    val lanUrl: String = "",
    val wanUrl: String = "",
    val wanUrls: List<String> = emptyList(),
    val apiKey: String = "",
    val serverName: String = "",
    val macAddress: String = "",
    val discovered: List<DiscoveredServer> = emptyList(),
    val scanning: Boolean = false,
    val scanDone: Boolean = false,
    val busy: Boolean = false,
    val error: String? = null,
    val pendingCert: PendingCertPrompt? = null,
    val connected: Boolean = false,
)

@HiltViewModel
class ConnectViewModel @Inject constructor(
    private val repository: MonitorRepository,
    private val scanner: LanMdnsScanner,
    private val json: Json,
) : ViewModel() {

    private val _uiState = MutableStateFlow(ConnectUiState())
    val uiState: StateFlow<ConnectUiState> = _uiState.asStateFlow()

    init {
        scanLan()
    }

    fun updatePin(v: String) {
        _uiState.update { it.copy(pin = v.filter(Char::isDigit).take(6), error = null) }
    }

    fun updateLanUrl(v: String) = _uiState.update { it.copy(lanUrl = v, error = null) }
    fun updateWanUrl(v: String) = _uiState.update { it.copy(wanUrl = v, error = null) }
    fun updateApiKey(v: String) = _uiState.update { it.copy(apiKey = v, error = null) }
    fun updateServerName(v: String) = _uiState.update { it.copy(serverName = v, error = null) }
    fun dismissCertPrompt() = _uiState.update { it.copy(pendingCert = null) }

    fun scanLan() {
        if (_uiState.value.scanning) return
        viewModelScope.launch {
            _uiState.update { it.copy(scanning = true) }
            val found = runCatching { scanner.scanPort8384() }.getOrDefault(emptyList())
            _uiState.update { state ->
                state.copy(
                    scanning = false,
                    scanDone = true,
                    discovered = found,
                    lanUrl = state.lanUrl.ifBlank { found.firstOrNull()?.url.orEmpty() },
                )
            }
        }
    }

    fun applyInvitePayload(raw: String) {
        val parsed = InviteCodec.parse(raw, json)
        if (parsed == null) {
            _uiState.update { it.copy(error = "الرمز أو الرابط غير صالح. انسخ دعوة STINV1 أو امسح QR من Sync DS.") }
            return
        }
        _uiState.update {
            it.copy(
                lanUrl = parsed.lanUrl,
                wanUrl = parsed.wanUrl,
                wanUrls = parsed.wanUrls,
                apiKey = parsed.apiKey,
                serverName = parsed.name,
                macAddress = parsed.macAddress,
                error = null,
            )
        }
        if ((parsed.lanUrl.isNotBlank() || parsed.wanUrl.isNotBlank()) && parsed.apiKey.isNotBlank()) {
            connectManual(pinnedFingerprint = parsed.certSha256)
        } else {
            _uiState.update { it.copy(error = "الدعوة لا تحتوي على عنوان خادم قابل للوصول ومفتاح API.") }
        }
    }

    fun connectWithPin(pinnedFingerprint: String? = null) {
        val state = _uiState.value
        if (state.pin.length != 6) {
            _uiState.update { it.copy(error = "أدخل رمز الاقتران المكون من 6 أرقام.") }
            return
        }
        viewModelScope.launch {
            _uiState.update { it.copy(busy = true, error = null, pendingCert = null) }
            try {
                val lanList = state.discovered.ifEmpty {
                    runCatching { scanner.scanPort8384() }.getOrDefault(emptyList())
                }
                val candidates = buildList {
                    if (state.lanUrl.isNotBlank()) add(state.lanUrl)
                    lanList.forEach { add(it.url) }
                    if (state.wanUrl.isNotBlank()) add(state.wanUrl)
                }
                if (candidates.isEmpty()) {
                    val subnet = scanner.localSubnetPrefixes().firstOrNull()?.let { "$it.x" } ?: "Wi-Fi"
                    throw IOException("لم يُعثر على خادم Sync DS في الشبكة ($subnet). أدخل رابط النفق الخارجي أو امسح QR.")
                }
                repository.pairWithPin(
                    candidateUrls = candidates,
                    pin = state.pin,
                    name = state.serverName,
                    extraWanUrl = state.wanUrl,
                    pinnedFingerprint = pinnedFingerprint,
                )
                _uiState.update { it.copy(busy = false, connected = true) }
            } catch (ex: UntrustedServerCertException) {
                _uiState.update {
                    it.copy(
                        busy = false,
                        pendingCert = PendingCertPrompt(ex.sha256Fingerprint, ex.subject, retryPin = true),
                    )
                }
            } catch (ex: HttpException) {
                val msg = if (ex.code() == 403) "رمز الاقتران غير صحيح أو منتهي الصلاحية." else "خطأ من الخادم (${ex.code()})."
                _uiState.update { it.copy(busy = false, error = msg) }
            } catch (ex: Throwable) {
                _uiState.update { it.copy(busy = false, error = ex.localizedMessage ?: "تعذر الاتصال بالخادم") }
            }
        }
    }

    fun connectManual(pinnedFingerprint: String? = null) {
        val state = _uiState.value
        if ((state.lanUrl.isBlank() && state.wanUrl.isBlank()) || state.apiKey.isBlank()) {
            _uiState.update { it.copy(error = "أدخل عنوان الخادم ومفتاح API على الأقل.") }
            return
        }
        viewModelScope.launch {
            _uiState.update { it.copy(busy = true, error = null, pendingCert = null) }
            try {
                repository.connectAndSave(
                    name = state.serverName,
                    lanUrl = state.lanUrl,
                    wanUrl = state.wanUrl,
                    apiKey = state.apiKey,
                    macAddress = state.macAddress,
                    extraWanUrls = state.wanUrls,
                    pinnedFingerprint = pinnedFingerprint,
                )
                _uiState.update { it.copy(busy = false, connected = true) }
            } catch (ex: UntrustedServerCertException) {
                _uiState.update {
                    it.copy(
                        busy = false,
                        pendingCert = PendingCertPrompt(ex.sha256Fingerprint, ex.subject, retryPin = false),
                    )
                }
            } catch (ex: HttpException) {
                val msg = if (ex.code() == 401 || ex.code() == 403) "مفتاح API غير صحيح (${ex.code()})." else "خطأ (${ex.code()})."
                _uiState.update { it.copy(busy = false, error = msg) }
            } catch (ex: Throwable) {
                _uiState.update { it.copy(busy = false, error = ex.localizedMessage ?: "فشل الاتصال بالخادم") }
            }
        }
    }
}
