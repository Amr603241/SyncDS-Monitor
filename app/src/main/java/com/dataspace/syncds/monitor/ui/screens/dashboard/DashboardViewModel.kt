package com.dataspace.syncds.monitor.ui.screens.dashboard

import android.content.Context
import android.content.Intent
import androidx.core.content.FileProvider
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.dataspace.syncds.monitor.BuildConfig
import com.dataspace.syncds.monitor.core.datastore.MonitorPreferences
import com.dataspace.syncds.monitor.core.datastore.MonitorSettings
import com.dataspace.syncds.monitor.core.update.AppUpdateManager
import com.dataspace.syncds.monitor.core.update.AppUpdateState
import com.dataspace.syncds.monitor.data.local.ServerProfileEntity
import com.dataspace.syncds.monitor.data.remote.ActivityItemDto
import com.dataspace.syncds.monitor.data.remote.AuditEntryDto
import com.dataspace.syncds.monitor.data.remote.BrowseEntryDto
import com.dataspace.syncds.monitor.data.remote.ConflictItemDto
import com.dataspace.syncds.monitor.data.remote.DbStatusDto
import com.dataspace.syncds.monitor.data.repository.DashboardSnapshot
import com.dataspace.syncds.monitor.data.repository.MonitorRepository
import com.dataspace.syncds.monitor.ui.theme.MonitorThemeMode
import com.dataspace.syncds.monitor.worker.MonitorWorkScheduler
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject

data class DashboardUiState(
    val loading: Boolean = false,
    val snapshot: DashboardSnapshot? = null,
    val folderStatuses: Map<String, DbStatusDto> = emptyMap(),
    val conflicts: List<ConflictItemDto> = emptyList(),
    val activityItems: List<ActivityItemDto> = emptyList(),
    val auditEntries: List<AuditEntryDto> = emptyList(),
    val error: String? = null,
    val fixingHealth: Boolean = false,
    val pairPin: String? = null,
    val pairMessage: String? = null,
    val actionMessage: String? = null,
    val actionError: String? = null,
    val browseEntries: List<BrowseEntryDto> = emptyList(),
    val browsePrefix: String = "",
    val browseBusy: Boolean = false,
    val generatedShareUrl: String? = null,
)

@HiltViewModel
class DashboardViewModel @Inject constructor(
    @ApplicationContext private val appContext: Context,
    private val repository: MonitorRepository,
    private val preferences: MonitorPreferences,
    private val workScheduler: MonitorWorkScheduler,
    private val updateManager: AppUpdateManager,
) : ViewModel() {

    val servers: StateFlow<List<ServerProfileEntity>> = repository.observeServers()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val settings: StateFlow<MonitorSettings> = preferences.settings
    val updateState: StateFlow<AppUpdateState> = updateManager.state

    private val _uiState = MutableStateFlow(DashboardUiState())
    val uiState: StateFlow<DashboardUiState> = _uiState.asStateFlow()
    private var refreshJob: Job? = null

    init {
        refresh()
        checkForUpdates()
    }

    fun refresh() {
        refreshJob?.cancel()
        refreshJob = viewModelScope.launch {
            val active = repository.getActiveServer() ?: return@launch
            _uiState.update { it.copy(loading = true, error = null) }
            try {
                val snap = repository.fetchDashboardSnapshot(active)
                val folderIds = snap.config.folders.map { it.id }
                coroutineScope {
                    val statusesD = async { repository.fetchFolderStatuses(active, folderIds) }
                    val conflictsD = async { runCatching { repository.fetchConflicts(active) }.getOrDefault(emptyList()) }
                    val activityD = async { runCatching { repository.fetchActivity(active) }.getOrDefault(emptyList()) }
                    val auditD = async { runCatching { repository.fetchAudit(active) }.getOrDefault(emptyList()) }
                    _uiState.update {
                        it.copy(
                            loading = false,
                            snapshot = snap,
                            folderStatuses = statusesD.await(),
                            conflicts = conflictsD.await(),
                            activityItems = activityD.await(),
                            auditEntries = auditD.await(),
                        )
                    }
                }
            } catch (ex: Throwable) {
                _uiState.update { it.copy(loading = false, error = ex.message ?: "Refresh failed") }
            }
        }
    }

    fun selectServer(serverId: String) {
        viewModelScope.launch {
            repository.setActiveServer(serverId)
            refresh()
        }
    }

    fun updateServerWanUrl(serverId: String, fallbackUrl: String) {
        viewModelScope.launch {
            repository.updateServerWanUrl(serverId, fallbackUrl)
            refresh()
        }
    }

    fun deleteServer(serverId: String) {
        viewModelScope.launch {
            repository.deleteServer(serverId)
            refresh()
        }
    }

    private inline fun runServerAction(
        refreshAfter: Boolean = true,
        crossinline block: suspend (ServerProfileEntity) -> Unit,
    ) {
        val srv = _uiState.value.snapshot?.server ?: return
        viewModelScope.launch {
            runCatching { block(srv) }
                .onSuccess { if (refreshAfter) refresh() }
                .onFailure { err ->
                    _uiState.update { it.copy(actionError = err.localizedMessage ?: "Action failed") }
                }
        }
    }

    fun fixAllHealth() {
        val srv = _uiState.value.snapshot?.server ?: return
        viewModelScope.launch {
            _uiState.update { it.copy(fixingHealth = true, actionError = null) }
            runCatching { repository.fixAllHealth(srv) }
                .onFailure { err -> _uiState.update { it.copy(actionError = err.localizedMessage) } }
            _uiState.update { it.copy(fixingHealth = false) }
            refresh()
        }
    }

    fun rescanFolder(folderId: String) = runServerAction { repository.rescanFolder(it, folderId) }

    fun resolveConflict(folderId: String, conflictPath: String, strategy: String) =
        runServerAction { repository.resolveConflict(it, folderId, conflictPath, strategy) }

    fun toggleDevicePaused(deviceId: String, pause: Boolean) =
        runServerAction { repository.setDevicePaused(it, deviceId, pause) }

    fun upgradeDeviceLink(deviceId: String) =
        runServerAction { repository.upgradeDeviceLink(it, deviceId) }

    fun generateQuickPairPin() {
        val srv = _uiState.value.snapshot?.server ?: return
        viewModelScope.launch {
            runCatching { repository.generateQuickPairPin(srv) }
                .onSuccess { res ->
                    _uiState.update { it.copy(pairPin = res.pin, pairMessage = "PIN active for ${res.ttlSeconds}s") }
                }
                .onFailure { err ->
                    _uiState.update { it.copy(pairMessage = err.message) }
                }
        }
    }

    fun joinWithQuickPairPin(pin: String, hostHint: String) {
        val srv = _uiState.value.snapshot?.server ?: return
        viewModelScope.launch {
            runCatching { repository.joinWithQuickPairPin(srv, pin, hostHint) }
                .onSuccess {
                    _uiState.update { it.copy(pairMessage = "Paired successfully") }
                    refresh()
                }
                .onFailure { err ->
                    _uiState.update { it.copy(pairMessage = err.message) }
                }
        }
    }

    fun setThemeMode(mode: MonitorThemeMode) = preferences.setThemeMode(mode)

    fun setLanguageCode(code: String) = preferences.setLanguageCode(code)

    fun setPollIntervalMinutes(minutes: Long) {
        preferences.setPollIntervalMinutes(minutes)
        workScheduler.schedule(minutes)
    }

    fun setAlertToggles(offline: Boolean, conflicts: Boolean, health: Boolean) =
        preferences.setAlertToggles(offline, conflicts, health)

    fun setTurboMode(mode: String) = runServerAction { repository.setTurboMode(it, mode) }

    fun runConnectionDoctor() {
        val srv = _uiState.value.snapshot?.server ?: return
        viewModelScope.launch {
            _uiState.update { it.copy(fixingHealth = true, actionError = null) }
            runCatching { repository.runConnectionDoctor(srv) }
                .onFailure { err -> _uiState.update { it.copy(actionError = err.localizedMessage) } }
            _uiState.update { it.copy(fixingHealth = false) }
            refresh()
        }
    }

    fun sendUrgentSyncPing(deviceId: String) = runServerAction(refreshAfter = false) {
        repository.sendUrgentSyncPing(it, deviceId, "Urgent sync requested from Sync DS Monitor")
        _uiState.update { st -> st.copy(actionMessage = "تم إرسال نبضة المزامنة العاجلة") }
    }

    fun checkForUpdates() {
        viewModelScope.launch {
            runCatching { updateManager.checkForUpdates() }
        }
    }

    fun downloadAndInstallUpdate() {
        viewModelScope.launch {
            runCatching { updateManager.downloadAndInstall() }
        }
    }

    fun clearActionFeedback() = _uiState.update { it.copy(actionMessage = null, actionError = null) }

    fun clearShareLink() = _uiState.update { it.copy(generatedShareUrl = null) }

    fun browseFolder(folderId: String, prefix: String) {
        val srv = _uiState.value.snapshot?.server ?: return
        viewModelScope.launch {
            _uiState.update { it.copy(browseBusy = true, browsePrefix = prefix, actionError = null) }
            runCatching { repository.browseFolder(srv, folderId, prefix) }
                .onSuccess { entries -> _uiState.update { it.copy(browseBusy = false, browseEntries = entries) } }
                .onFailure { err -> _uiState.update { it.copy(browseBusy = false, actionError = err.localizedMessage) } }
        }
    }

    fun downloadAndOpenFile(folderId: String, relPath: String, fileName: String) {
        val srv = _uiState.value.snapshot?.server ?: return
        viewModelScope.launch {
            _uiState.update { it.copy(browseBusy = true, actionError = null) }
            runCatching {
                val file = repository.downloadFileToCache(srv, folderId, relPath, fileName, appContext.cacheDir)
                val uri = FileProvider.getUriForFile(appContext, "${BuildConfig.APPLICATION_ID}.fileprovider", file)
                val intent = Intent(Intent.ACTION_VIEW).apply {
                    setDataAndType(uri, "*/*")
                    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
                }
                appContext.startActivity(Intent.createChooser(intent, fileName).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            }.onSuccess {
                _uiState.update { it.copy(browseBusy = false, actionMessage = "تم تنزيل $fileName") }
            }.onFailure { err ->
                _uiState.update { it.copy(browseBusy = false, actionError = err.localizedMessage) }
            }
        }
    }

    fun createShareLink(folderId: String, relPath: String, ttlMinutes: Int, password: String) {
        val srv = _uiState.value.snapshot?.server ?: return
        viewModelScope.launch {
            _uiState.update { it.copy(browseBusy = true, actionError = null) }
            runCatching { repository.createShareLink(srv, folderId, relPath, ttlMinutes, password) }
                .onSuccess { url -> _uiState.update { it.copy(browseBusy = false, generatedShareUrl = url) } }
                .onFailure { err -> _uiState.update { it.copy(browseBusy = false, actionError = err.localizedMessage) } }
        }
    }

    fun toggleFolderPaused(folderId: String, paused: Boolean) {
        val srv = _uiState.value.snapshot?.server ?: return
        viewModelScope.launch {
            runCatching { repository.setFolderPaused(srv, folderId, paused) }
                .onSuccess { refresh() }
                .onFailure { err -> _uiState.update { it.copy(actionError = err.localizedMessage) } }
        }
    }

    fun addRemoteFolder(id: String, label: String, path: String) {
        val srv = _uiState.value.snapshot?.server ?: return
        viewModelScope.launch {
            runCatching { repository.addRemoteFolder(srv, id, label, path) }
                .onSuccess {
                    _uiState.update { it.copy(actionMessage = "تمت إضافة المجلد $label") }
                    refresh()
                }
                .onFailure { err -> _uiState.update { it.copy(actionError = err.localizedMessage) } }
        }
    }

    fun setCustomBandwidth(mode: String, maxSendKbps: Int, maxRecvKbps: Int) {
        val srv = _uiState.value.snapshot?.server ?: return
        viewModelScope.launch {
            runCatching { repository.setCustomBandwidth(srv, mode, maxSendKbps, maxRecvKbps) }
                .onSuccess {
                    _uiState.update { it.copy(actionMessage = "تم تحديث حدود السرعة") }
                    refresh()
                }
                .onFailure { err -> _uiState.update { it.copy(actionError = err.localizedMessage) } }
        }
    }

    fun restartServer() {
        val srv = _uiState.value.snapshot?.server ?: return
        viewModelScope.launch {
            runCatching { repository.restartServer(srv) }
                .onSuccess { _uiState.update { it.copy(actionMessage = "تم إرسال أمر إعادة تشغيل Sync DS") } }
                .onFailure { err -> _uiState.update { it.copy(actionError = err.localizedMessage) } }
        }
    }
}
