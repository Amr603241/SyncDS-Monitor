package com.dataspace.syncds.monitor.ui.screens

import android.content.Context
import android.content.Intent
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import androidx.core.content.FileProvider
import dagger.hilt.android.qualifiers.ApplicationContext
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.dataspace.syncds.monitor.core.network.EndpointProbeResult
import com.dataspace.syncds.monitor.core.network.PathKind
import com.dataspace.syncds.monitor.core.security.ThemeMode
import com.dataspace.syncds.monitor.core.security.VaultStorage
import com.dataspace.syncds.monitor.core.update.AppUpdateInfo
import com.dataspace.syncds.monitor.core.update.AppUpdater
import com.dataspace.syncds.monitor.core.update.UpdateDownloadWorker
import com.dataspace.syncds.monitor.core.worker.MobileBackupWorker
import com.dataspace.syncds.monitor.data.local.ServerProfileEntity
import com.dataspace.syncds.monitor.data.remote.BrowseEntryDto
import com.dataspace.syncds.monitor.data.remote.RemoteAuditEntryDto
import com.dataspace.syncds.monitor.data.remote.RemoteTelemetryDto
import com.dataspace.syncds.monitor.data.repository.DashboardSnapshot
import com.dataspace.syncds.monitor.data.repository.MonitorRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject

data class MainUiState(
    val loading: Boolean = false,
    val actionBusy: Boolean = false,
    val snapshot: DashboardSnapshot? = null,
    val error: String? = null,
    val statusMessage: String? = null,
    val probeResults: Map<String, List<EndpointProbeResult>> = emptyMap(),
    val updateInfo: AppUpdateInfo? = null,
    val updateDismissed: Boolean = false,
    val updateProgress: Float? = null,
    val browsingFolderId: String? = null,
    val browsingPrefix: String = "",
    val browseEntries: List<BrowseEntryDto> = emptyList(),
    val browseBusy: Boolean = false,
    val remoteTelemetry: RemoteTelemetryDto? = null,
    val remoteAudit: List<RemoteAuditEntryDto> = emptyList(),
    val folderEncryption: Map<String, com.dataspace.syncds.monitor.data.remote.FolderEncryptionStatusDto> = emptyMap(),
    val scheduler: com.dataspace.syncds.monitor.data.remote.SchedulerResponseDto? = null,
    val busyDeviceIds: Set<String> = emptySet(),
    val lastCrashLog: String? = null,
    val folderVersions: List<com.dataspace.syncds.monitor.data.remote.StVersionEntryDto> = emptyList(),
    val previewFile: java.io.File? = null,
)

@HiltViewModel
class MonitorViewModel @Inject constructor(
    @ApplicationContext private val appContext: Context,
    private val repository: MonitorRepository,
    private val updater: AppUpdater,
    private val vault: VaultStorage,
) : ViewModel() {

    val servers: StateFlow<List<ServerProfileEntity>> = repository.observeServers()
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    val activeServer: StateFlow<ServerProfileEntity?> = repository.observeActiveServer()
        .stateIn(viewModelScope, SharingStarted.Eagerly, null)

    val activePath: StateFlow<PathKind?> = repository.activePath
    val lastLatencyMs: StateFlow<Long?> = repository.lastLatencyMs
    val themeMode: StateFlow<ThemeMode> = vault.themeMode

    private val _uiState = MutableStateFlow(MainUiState())
    val uiState: StateFlow<MainUiState> = _uiState.asStateFlow()
    private var refreshJob: kotlinx.coroutines.Job? = null

    private var networkDebounceJob: kotlinx.coroutines.Job? = null
    private val connectivityManager = appContext.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
    private val networkCallback = object : ConnectivityManager.NetworkCallback() {
        override fun onAvailable(network: Network) {
            if (activeServer.value != null) {
                networkDebounceJob?.cancel()
                networkDebounceJob = viewModelScope.launch {
                    delay(400)
                    refresh()
                }
            }
        }
    }

    init {
        runCatching {
            val req = NetworkRequest.Builder()
                .addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
                .build()
            connectivityManager?.registerNetworkCallback(req, networkCallback)
        }
        viewModelScope.launch {
            updater.progressFlow.collectLatest { p ->
                _uiState.update { it.copy(updateProgress = p) }
            }
        }
        viewModelScope.launch {
            updater.lastErrorFlow.collectLatest { err ->
                if (!err.isNullOrBlank()) {
                    _uiState.update { it.copy(error = err) }
                }
            }
        }
        viewModelScope.launch {
            runCatching { updater.checkLatestUpdate() }.onSuccess { info ->
                if (info != null) {
                    _uiState.update { it.copy(updateInfo = info) }
                }
            }
        }
        viewModelScope.launch {
            activeServer.collectLatest { srv ->
                if (srv != null) refresh() else _uiState.update { it.copy(snapshot = null, error = null) }
            }
        }
    }

    override fun onCleared() {
        super.onCleared()
        runCatching { connectivityManager?.unregisterNetworkCallback(networkCallback) }
    }

    fun clearMessage() = _uiState.update { it.copy(statusMessage = null, error = null) }

    private fun formatConnectionError(err: Throwable): String {
        val srv = activeServer.value
        val msg = err.localizedMessage.orEmpty()
        val hasTemporaryTunnel = srv?.allWanUrls()?.any { it.contains("trycloudflare.com", ignoreCase = true) } == true
        return when {
            err is retrofit2.HttpException && (err.code() == 530 || err.code() == 404) && hasTemporaryTunnel ->
                "انتهت صلاحية رابط النفق المؤقت (trycloudflare) أو أن النفق متوقف على الحاسوب. فعّل النفق الدائم أو EasyTier."
            msg.contains("Unable to resolve host", ignoreCase = true) && hasTemporaryTunnel ->
                "تعذر حل عنوان النفق المؤقت. شغّل النفق الدائم على الحاسوب أو أدخل عنوان EasyTier/Tailscale في الإعدادات."
            else -> msg.ifBlank { "تعذر الاتصال بالخادم" }
        }
    }

    fun refresh() {
        refreshJob?.cancel()
        refreshJob = viewModelScope.launch {
            _uiState.update { it.copy(loading = true, error = null) }
            runCatching { repository.fetchDashboard() }
                .onSuccess { snap -> _uiState.update { it.copy(loading = false, snapshot = snap) } }
                .onFailure { err ->
                    if (err !is kotlinx.coroutines.CancellationException) {
                        _uiState.update { it.copy(loading = false, error = formatConnectionError(err)) }
                    }
                }
        }
    }

    fun runDoctor() {
        viewModelScope.launch {
            _uiState.update { it.copy(loading = true, error = null) }
            runCatching { repository.runDoctorFixAll() }
                .onSuccess { msg ->
                    _uiState.update { it.copy(statusMessage = msg) }
                    refresh()
                }
                .onFailure { err ->
                    _uiState.update { it.copy(loading = false, error = err.localizedMessage) }
                }
        }
    }

    fun toggleDevicePause(deviceId: String, paused: Boolean) {
        _uiState.update { st ->
            st.copy(
                snapshot = st.snapshot?.let { snap ->
                    snap.copy(devices = snap.devices.map { if (it.id == deviceId) it.copy(paused = paused) else it })
                },
            )
        }
        viewModelScope.launch {
            runCatching { repository.setDevicePaused(deviceId, paused) }
                .onSuccess {
                    _uiState.update { it.copy(statusMessage = if (paused) "تم إيقاف الجهاز مؤقتاً" else "تم استئناف مزامنة الجهاز") }
                    refresh()
                }
                .onFailure { e ->
                    _uiState.update { it.copy(error = e.localizedMessage ?: "فشل تنفيذ أمر الجهاز") }
                    refresh()
                }
        }
    }

    fun toggleFolderPause(folderId: String, paused: Boolean) {
        _uiState.update { st ->
            st.copy(
                snapshot = st.snapshot?.let { snap ->
                    snap.copy(folders = snap.folders.map { if (it.id == folderId) it.copy(paused = paused) else it })
                },
            )
        }
        viewModelScope.launch {
            runCatching { repository.setFolderPaused(folderId, paused) }
                .onSuccess {
                    _uiState.update { it.copy(statusMessage = if (paused) "تم إيقاف المجلد مؤقتاً" else "تم استئناف مزامنة المجلد") }
                    refresh()
                }
                .onFailure { e ->
                    _uiState.update { it.copy(error = e.localizedMessage ?: "فشل تنفيذ أمر المجلد") }
                    refresh()
                }
        }
    }

    fun sendGlobalCommand(command: String) {
        viewModelScope.launch {
            runCatching { repository.sendCommand(command) }
                .onSuccess {
                    val label = when (command) {
                        "pause_all" -> "تم إيقاف جميع الأجهزة والمجلدات"
                        "resume_all" -> "تم استئناف جميع الأجهزة والمجلدات"
                        "rescan_all" -> "تم بدء فحص جميع المجلدات"
                        "restart_pc_service" -> "جاري إعادة تشغيل خدمة Sync DS على الحاسوب"
                        else -> "تم تنفيذ الأمر"
                    }
                    _uiState.update { it.copy(statusMessage = label) }
                    refresh()
                }
                .onFailure { e -> _uiState.update { it.copy(error = e.localizedMessage ?: "فشل تنفيذ الأمر") } }
        }
    }

    fun rescanFolder(folderId: String) {
        viewModelScope.launch {
            runCatching { repository.rescanFolder(folderId) }
                .onSuccess {
                    _uiState.update { it.copy(statusMessage = "تم بدء فحص المجلد") }
                    refresh()
                }
                .onFailure { e -> _uiState.update { it.copy(error = e.localizedMessage) } }
        }
    }

    fun openFolderBrowser(folderId: String, prefix: String = "") {
        viewModelScope.launch {
            _uiState.update { it.copy(browsingFolderId = folderId, browsingPrefix = prefix, browseBusy = true) }
            runCatching { repository.browseFolder(folderId, prefix) }
                .onSuccess { list -> _uiState.update { it.copy(browseEntries = list, browseBusy = false) } }
                .onFailure { e -> _uiState.update { it.copy(browseBusy = false, error = e.localizedMessage) } }
        }
    }

    fun closeFolderBrowser() {
        _uiState.update { it.copy(browsingFolderId = null, browsingPrefix = "", browseEntries = emptyList()) }
    }

    fun downloadAndOpenFile(context: Context, folderId: String, relativePath: String) {
        viewModelScope.launch {
            _uiState.update { it.copy(browseBusy = true) }
            runCatching {
                val file = repository.downloadRemoteFile(folderId, relativePath)
                val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
                val mime = context.contentResolver.getType(uri) ?: "*/*"
                val intent = Intent(Intent.ACTION_VIEW).apply {
                    setDataAndType(uri, mime)
                    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
                }
                context.startActivity(Intent.createChooser(intent, file.name))
                file.name
            }.onSuccess { name ->
                _uiState.update { it.copy(browseBusy = false, statusMessage = "تم تنزيل: $name") }
            }.onFailure { e ->
                _uiState.update { it.copy(browseBusy = false, error = e.localizedMessage ?: "فشل التنزيل") }
            }
        }
    }

    fun createShareLink(folderId: String, relativePath: String, password: String = "", onLink: (String) -> Unit) {
        viewModelScope.launch {
            runCatching { repository.createShareLink(folderId, relativePath, password) }
                .onSuccess { url ->
                    onLink(url)
                    _uiState.update { it.copy(statusMessage = "تم إنشاء ونسخ رابط المشاركة") }
                }
                .onFailure { e -> _uiState.update { it.copy(error = e.localizedMessage) } }
        }
    }

    fun switchPath(kind: PathKind) {
        viewModelScope.launch {
            if (repository.switchPath(kind)) {
                refresh()
            } else {
                _uiState.update { it.copy(error = "المسار المطلوب غير مهيأ لهذا الخادم") }
            }
        }
    }

    fun requestUrgentSync(deviceId: String) {
        viewModelScope.launch {
            runCatching { repository.requestUrgentDeviceSync(deviceId) }
                .onSuccess { _uiState.update { it.copy(statusMessage = "تم إرسال طلب مزامنة عاجلة") }; refresh() }
                .onFailure { e -> _uiState.update { it.copy(error = e.localizedMessage) } }
        }
    }

    fun pairRemoteDevice(pin: String, hostHint: String = "") {
        viewModelScope.launch {
            runCatching { repository.pairRemoteDevice(pin, hostHint) }
                .onSuccess { _uiState.update { it.copy(statusMessage = "تم اقتران الجهاز بنجاح") }; refresh() }
                .onFailure { e -> _uiState.update { it.copy(error = e.localizedMessage) } }
        }
    }

    fun addRemoteFolder(id: String, label: String, path: String) {
        viewModelScope.launch {
            runCatching { repository.addRemoteFolder(id, label, path) }
                .onSuccess { _uiState.update { it.copy(statusMessage = "تمت إضافة المجلد بنجاح") }; refresh() }
                .onFailure { e -> _uiState.update { it.copy(error = e.localizedMessage) } }
        }
    }

    fun restoreQuarantinedFolder(folderId: String) {
        viewModelScope.launch {
            runCatching { repository.restoreQuarantinedFolder(folderId) }
                .onSuccess { _uiState.update { it.copy(statusMessage = "تمت استعادة المجلد من اللقطات") }; refresh() }
                .onFailure { e -> _uiState.update { it.copy(error = e.localizedMessage) } }
        }
    }

    fun dismissUpdateBanner() = _uiState.update { it.copy(updateDismissed = true) }

    fun openUpdateInBrowser() {
        updater.openReleaseInBrowser(_uiState.value.updateInfo?.releasePageUrl.orEmpty())
    }

    fun toggleTunnel(enable: Boolean, tunnelToken: String = "", namedWanUrl: String = "") {
        viewModelScope.launch {
            runCatching { repository.toggleTunnel(enable, tunnelToken, namedWanUrl) }
                .onSuccess { st ->
                    val msg = when {
                        st.active && st.wanUrl.isNotBlank() -> "تم تشغيل النفق: ${st.wanUrl}"
                        st.installing -> "جاري تنزيل وتجهيز cloudflared..."
                        enable && st.lastError.isNotBlank() -> st.lastError
                        enable -> "جاري تشغيل النفق..."
                        else -> "تم إيقاف النفق"
                    }
                    _uiState.update { it.copy(statusMessage = msg) }
                    refresh()
                    if (enable && st.wanUrl.isBlank()) {
                        delay(4500)
                        refresh()
                    }
                }
                .onFailure { e -> _uiState.update { it.copy(error = e.localizedMessage ?: "فشل التحكم بالنفق") } }
        }
    }

    fun sendWakeOnLan() {
        viewModelScope.launch {
            val ok = repository.sendWakeOnLan()
            _uiState.update {
                if (ok) it.copy(statusMessage = "تم إرسال إشارة إيقاظ الحاسوب (WOL)")
                else it.copy(error = "تعذر إرسال إشارة WOL (تأكد من حفظ عنوان MAC)")
            }
        }
    }

    fun probeServer(serverId: String) {
        viewModelScope.launch {
            _uiState.update { it.copy(actionBusy = true) }
            runCatching { repository.probeServer(serverId) }
                .onSuccess { list ->
                    _uiState.update { st ->
                        st.copy(actionBusy = false, probeResults = st.probeResults + (serverId to list))
                    }
                }
                .onFailure { e ->
                    _uiState.update { it.copy(actionBusy = false, error = e.localizedMessage) }
                }
        }
    }

    fun refreshServerEndpoints(serverId: String) {
        viewModelScope.launch {
            runCatching { repository.refreshServerEndpoints(serverId) }
                .onSuccess {
                    _uiState.update { it.copy(statusMessage = "تم تحديث بيانات الاتصال بنجاح") }
                    refresh()
                }
                .onFailure { e -> _uiState.update { it.copy(error = e.localizedMessage) } }
        }
    }

    fun hydrateFile(folderId: String, relativePath: String) {
        viewModelScope.launch {
            runCatching { repository.hydrateFile(folderId, relativePath) }
                .onSuccess { _uiState.update { it.copy(statusMessage = "تم بدء ترطيب الملف على الويندوز") } }
                .onFailure { e -> _uiState.update { it.copy(error = e.localizedMessage) } }
        }
    }

    fun dehydrateFile(folderId: String, relativePath: String) {
        viewModelScope.launch {
            runCatching { repository.dehydrateFile(folderId, relativePath) }
                .onSuccess { _uiState.update { it.copy(statusMessage = "تم تحرير مساحة الملف على الويندوز") } }
                .onFailure { e -> _uiState.update { it.copy(error = e.localizedMessage) } }
        }
    }

    fun loadRemoteControlData() {
        viewModelScope.launch {
            _uiState.update { it.copy(actionBusy = true) }
            val telRes = runCatching { repository.fetchRemoteTelemetry() }
            val auditRes = runCatching { repository.fetchRemoteAudit() }
            val errMsg = telRes.exceptionOrNull()?.localizedMessage ?: auditRes.exceptionOrNull()?.localizedMessage
            _uiState.update {
                it.copy(
                    actionBusy = false,
                    remoteTelemetry = telRes.getOrNull() ?: it.remoteTelemetry,
                    remoteAudit = auditRes.getOrNull() ?: it.remoteAudit,
                    error = if (telRes.isFailure && auditRes.isFailure) (errMsg ?: "تعذر جلب بيانات التحكم عن بُعد") else it.error,
                )
            }
        }
    }

    fun sendPowerCommand(command: String) {
        viewModelScope.launch {
            _uiState.update { it.copy(actionBusy = true) }
            runCatching { repository.sendPowerCommand(command) }
                .onSuccess {
                    _uiState.update { it.copy(actionBusy = false, statusMessage = "تم إرسال أمر: $command") }
                    loadRemoteControlData()
                }
                .onFailure { e ->
                    _uiState.update { it.copy(actionBusy = false, error = e.localizedMessage ?: "فشل تنفيذ أمر الطاقة") }
                }
        }
    }

    fun uploadDocumentUri(folderId: String, prefix: String, uri: android.net.Uri, encryptPassword: String? = null) {
        viewModelScope.launch {
            _uiState.update { it.copy(browseBusy = true) }
            runCatching { repository.uploadFromUri(folderId, prefix, uri, encryptPassword).getOrThrow() }
                .onSuccess { name ->
                    _uiState.update { it.copy(browseBusy = false, statusMessage = "تم رفع الملف: $name") }
                    openFolderBrowser(folderId, prefix)
                }
                .onFailure { e ->
                    _uiState.update { it.copy(browseBusy = false, error = e.localizedMessage ?: "فشل رفع الملف") }
                }
        }
    }

    fun scheduleAutoBackup(
        context: Context,
        sourceDir: String,
        targetFolderId: String,
        wifiOnly: Boolean,
        treeUri: String = "",
        cleanupAfter: Boolean = false,
    ) {
        MobileBackupWorker.schedule(context, sourceDir, targetFolderId, wifiOnly, treeUri, cleanupAfter)
        _uiState.update { it.copy(statusMessage = "تم تفعيل النسخ الاحتياطي التلقائي من $sourceDir") }
    }

    fun openFilePreview(folderId: String, relativePath: String) {
        viewModelScope.launch {
            _uiState.update { it.copy(browseBusy = true) }
            runCatching { repository.fetchPreviewFile(folderId, relativePath) }
                .onSuccess { file -> _uiState.update { it.copy(browseBusy = false, previewFile = file) } }
                .onFailure { e -> _uiState.update { it.copy(browseBusy = false, error = e.localizedMessage ?: "تعذر معاينة الملف") } }
        }
    }

    fun closeFilePreview() {
        _uiState.update { it.copy(previewFile = null) }
    }

    fun openLocalFileExternal(context: Context, file: java.io.File) {
        runCatching {
            val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
            val mime = context.contentResolver.getType(uri) ?: "*/*"
            val intent = Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(uri, mime)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(Intent.createChooser(intent, "فتح ${file.name}").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        }.onFailure { e ->
            _uiState.update { it.copy(error = e.localizedMessage ?: "لا يوجد تطبيق مناسب لفتح الملف") }
        }
    }

    fun loadFoldersEncryption() {
        viewModelScope.launch {
            runCatching { repository.fetchFoldersEncryption() }
                .onSuccess { list ->
                    _uiState.update { it.copy(folderEncryption = list.associateBy { f -> f.folderID }) }
                }
        }
    }

    fun setFolderEncryption(folderId: String, deviceId: String, password: String, untrusted: Boolean? = null) {
        viewModelScope.launch {
            _uiState.update { it.copy(actionBusy = true) }
            runCatching { repository.setFolderEncryption(folderId, deviceId, password, untrusted) }
                .onSuccess {
                    _uiState.update { it.copy(actionBusy = false, statusMessage = "تم تحديث إعدادات تشفير المجلد") }
                    loadFoldersEncryption()
                    refresh()
                }
                .onFailure { e ->
                    _uiState.update { it.copy(actionBusy = false, error = e.localizedMessage ?: "تعذر تحديث تشفير المجلد") }
                }
        }
    }

    fun lockRemoteVault() {
        viewModelScope.launch {
            runCatching { repository.lockRemoteVault() }
                .onSuccess { _uiState.update { it.copy(statusMessage = "تم قفل الخزنة عن بُعد") } }
                .onFailure { e -> _uiState.update { it.copy(error = e.localizedMessage ?: "فشل قفل الخزنة") } }
        }
    }

    fun sendClipboardText(text: String) {
        if (text.isBlank()) return
        viewModelScope.launch {
            runCatching { repository.sendEncryptedClipboard(text) }
                .onSuccess { _uiState.update { it.copy(statusMessage = "تم إرسال الحافظة مشفرة إلى الحاسوب (تنتهي خلال 5 دقائق)") } }
                .onFailure { e -> _uiState.update { it.copy(error = e.localizedMessage ?: "فشل إرسال الحافظة") } }
        }
    }

    fun fetchClipboardText(onLoaded: (String) -> Unit) {
        viewModelScope.launch {
            runCatching { repository.fetchEncryptedClipboard() }
                .onSuccess { text ->
                    if (text.isNullOrBlank()) {
                        _uiState.update { it.copy(statusMessage = "لا توجد حافظة نشطة حالياً") }
                    } else {
                        onLoaded(text)
                        _uiState.update { it.copy(statusMessage = "تم جلب الحافظة المشفرة") }
                    }
                }
                .onFailure { e -> _uiState.update { it.copy(error = e.localizedMessage ?: "تعذر فك تشفير الحافظة") } }
        }
    }

    fun loadScheduler() {
        viewModelScope.launch {
            runCatching { repository.fetchScheduler() }
                .onSuccess { res -> _uiState.update { it.copy(scheduler = res) } }
        }
    }

    fun saveScheduler(cfg: com.dataspace.syncds.monitor.data.remote.SyncScheduleConfigDto) {
        viewModelScope.launch {
            runCatching { repository.saveScheduler(cfg) }
                .onSuccess { res ->
                    _uiState.update { it.copy(scheduler = res, statusMessage = "تم حفظ جدول المزامنة الذكية") }
                }
                .onFailure { e -> _uiState.update { it.copy(error = e.localizedMessage ?: "فشل حفظ الجدول") } }
        }
    }

    fun getRecoveryKey(): String = vault.getOrCreateRecoveryKey()
    fun rotateRecoveryKey(): String = vault.rotateRecoveryKey()

    fun loadLastCrashLog() {
        val file = java.io.File(appContext.filesDir, "crash_last.txt")
        if (file.exists()) {
            val txt = runCatching { file.readText() }.getOrNull()?.takeIf { it.isNotBlank() }
            _uiState.update { it.copy(lastCrashLog = txt) }
        }
    }

    fun clearLastCrashLog() {
        runCatching { java.io.File(appContext.filesDir, "crash_last.txt").delete() }
        _uiState.update { it.copy(lastCrashLog = null) }
    }

    fun loadFolderVersions(folderId: String) {
        viewModelScope.launch {
            _uiState.update { it.copy(browseBusy = true) }
            runCatching { repository.fetchVersionsList(folderId) }
                .onSuccess { list -> _uiState.update { it.copy(browseBusy = false, folderVersions = list) } }
                .onFailure { e -> _uiState.update { it.copy(browseBusy = false, error = e.localizedMessage ?: "تعذر جلب الإصدارات") } }
        }
    }

    fun restoreFolderVersion(folderId: String, versionFile: String) {
        viewModelScope.launch {
            _uiState.update { it.copy(browseBusy = true) }
            runCatching { repository.restoreVersion(folderId, versionFile) }
                .onSuccess {
                    _uiState.update { it.copy(browseBusy = false, statusMessage = "تمت استعادة النسخة السابقة بنجاح") }
                    loadFolderVersions(folderId)
                    openFolderBrowser(folderId, _uiState.value.browsingPrefix)
                }
                .onFailure { e -> _uiState.update { it.copy(browseBusy = false, error = e.localizedMessage ?: "فشلت استعادة النسخة") } }
        }
    }

    fun exportVaultToUri(uri: android.net.Uri) {
        viewModelScope.launch {
            runCatching {
                val bundle = vault.exportRecoveryBundle() ?: throw IllegalStateException("لا توجد خوادم محفوظة لتصديرها")
                appContext.contentResolver.openOutputStream(uri)?.use { out ->
                    out.write(bundle.toByteArray(Charsets.UTF_8))
                } ?: throw IllegalStateException("تعذر الكتابة إلى الملف")
            }.onSuccess {
                _uiState.update { it.copy(statusMessage = "تم تصدير ملف الخزنة المشفّر بنجاح") }
            }.onFailure { e ->
                _uiState.update { it.copy(error = e.localizedMessage ?: "فشل تصدير الخزنة") }
            }
        }
    }

    fun importVaultFromUri(recoveryKey: String, uri: android.net.Uri) {
        viewModelScope.launch {
            runCatching {
                val raw = appContext.contentResolver.openInputStream(uri)?.use { it.readBytes().toString(Charsets.UTF_8) }
                    ?: throw IllegalStateException("تعذر قراءة الملف")
                val recoveredJson = vault.importRecoveryBundle(recoveryKey, raw)
                    ?: throw IllegalStateException("مفتاح الاسترداد غير صحيح أو الملف تالف")
                repository.restoreServersFromBackupJson(recoveredJson)
            }.onSuccess { count ->
                _uiState.update { it.copy(statusMessage = "تمت استعادة $count خادم(خوادم) من الخزنة المشفرة") }
                refresh()
            }.onFailure { e ->
                _uiState.update { it.copy(error = e.localizedMessage ?: "فشل استيراد الخزنة") }
            }
        }
    }

    fun cancelAutoBackup(context: Context) {
        MobileBackupWorker.cancel(context)
        _uiState.update { it.copy(statusMessage = "تم إيقاف النسخ الاحتياطي التلقائي") }
    }

    fun setActiveServer(id: String) = viewModelScope.launch { repository.setActiveServer(id) }
    fun updateWanUrl(id: String, wan: String) = viewModelScope.launch {
        repository.updateWanUrl(id, wan)
        _uiState.update { it.copy(statusMessage = "تم حفظ رابط النفق الخارجي") }
        refresh()
    }

    fun deleteServer(id: String) = viewModelScope.launch { repository.deleteServer(id) }
    fun setThemeMode(mode: ThemeMode) = vault.setThemeMode(mode)

    fun checkForUpdates() {
        viewModelScope.launch {
            _uiState.update { it.copy(loading = true, error = null) }
            runCatching { updater.checkLatestUpdate() }
                .onSuccess { info ->
                    _uiState.update {
                        it.copy(
                            loading = false,
                            updateInfo = info,
                            statusMessage = if (info == null) "أنت على أحدث إصدار" else "يتوفر إصدار جديد ${info.latestVersion}",
                        )
                    }
                }
                .onFailure { e ->
                    _uiState.update { it.copy(loading = false, error = "تعذر فحص التحديثات: ${e.localizedMessage}") }
                }
        }
    }

    fun downloadAndInstallUpdate() {
        val info = _uiState.value.updateInfo ?: return
        runCatching {
            UpdateDownloadWorker.enqueue(appContext, info.apkUrl, info.latestVersion)
            _uiState.update { it.copy(statusMessage = "جاري تنزيل التحديث في الخلفية مع إمكانية الاستكمال") }
        }.onFailure { e ->
            _uiState.update { it.copy(error = e.localizedMessage ?: "تعذر بدء تنزيل التحديث") }
        }
    }
}
