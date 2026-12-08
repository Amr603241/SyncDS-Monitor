package com.dataspace.syncds.monitor.ui.screens.dashboard

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.dataspace.syncds.monitor.core.datastore.MonitorPreferences
import com.dataspace.syncds.monitor.core.datastore.MonitorSettings
import com.dataspace.syncds.monitor.core.update.AppUpdateManager
import com.dataspace.syncds.monitor.core.update.AppUpdateState
import com.dataspace.syncds.monitor.data.local.ServerProfileEntity
import com.dataspace.syncds.monitor.data.remote.ActivityItemDto
import com.dataspace.syncds.monitor.data.remote.AuditEntryDto
import com.dataspace.syncds.monitor.data.remote.ConflictItemDto
import com.dataspace.syncds.monitor.data.remote.DbStatusDto
import com.dataspace.syncds.monitor.data.repository.DashboardSnapshot
import com.dataspace.syncds.monitor.data.repository.MonitorRepository
import com.dataspace.syncds.monitor.ui.theme.MonitorThemeMode
import com.dataspace.syncds.monitor.worker.MonitorWorkScheduler
import dagger.hilt.android.lifecycle.HiltViewModel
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
)

@HiltViewModel
class DashboardViewModel @Inject constructor(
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

    init {
        refresh()
        checkForUpdates()
    }

    fun refresh() {
        viewModelScope.launch {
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

    fun deleteServer(serverId: String) {
        viewModelScope.launch {
            repository.deleteServer(serverId)
            refresh()
        }
    }

    fun fixAllHealth() {
        val srv = _uiState.value.snapshot?.server ?: return
        viewModelScope.launch {
            _uiState.update { it.copy(fixingHealth = true) }
            runCatching { repository.fixAllHealth(srv) }
            _uiState.update { it.copy(fixingHealth = false) }
            refresh()
        }
    }

    fun rescanFolder(folderId: String) {
        val srv = _uiState.value.snapshot?.server ?: return
        viewModelScope.launch {
            runCatching { repository.rescanFolder(srv, folderId) }
            refresh()
        }
    }

    fun resolveConflict(folderId: String, conflictPath: String, strategy: String) {
        val srv = _uiState.value.snapshot?.server ?: return
        viewModelScope.launch {
            runCatching { repository.resolveConflict(srv, folderId, conflictPath, strategy) }
            refresh()
        }
    }

    fun toggleDevicePaused(deviceId: String, pause: Boolean) {
        val srv = _uiState.value.snapshot?.server ?: return
        viewModelScope.launch {
            runCatching { repository.setDevicePaused(srv, deviceId, pause) }
            refresh()
        }
    }

    fun upgradeDeviceLink(deviceId: String) {
        val srv = _uiState.value.snapshot?.server ?: return
        viewModelScope.launch {
            runCatching { repository.upgradeDeviceLink(srv, deviceId) }
            refresh()
        }
    }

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

    fun setTurboMode(mode: String) {
        val srv = _uiState.value.snapshot?.server ?: return
        viewModelScope.launch {
            runCatching { repository.setTurboMode(srv, mode) }
            refresh()
        }
    }

    fun runConnectionDoctor() {
        val srv = _uiState.value.snapshot?.server ?: return
        viewModelScope.launch {
            _uiState.update { it.copy(fixingHealth = true) }
            runCatching { repository.runConnectionDoctor(srv) }
            _uiState.update { it.copy(fixingHealth = false) }
            refresh()
        }
    }

    fun sendUrgentSyncPing(deviceId: String) {
        val srv = _uiState.value.snapshot?.server ?: return
        viewModelScope.launch {
            runCatching {
                repository.sendUrgentSyncPing(srv, deviceId, "Urgent sync requested from Sync DS Monitor")
            }
        }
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
}
