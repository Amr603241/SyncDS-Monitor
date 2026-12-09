package com.dataspace.syncds.monitor

import android.content.Intent
import android.os.Bundle
import androidx.fragment.app.FragmentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Computer
import androidx.compose.material.icons.filled.Dashboard
import androidx.compose.material.icons.filled.Devices
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.ui.Alignment
import androidx.compose.ui.unit.dp
import com.dataspace.syncds.monitor.core.network.PathKind
import com.dataspace.syncds.monitor.ui.components.DotState
import com.dataspace.syncds.monitor.ui.components.LiveStatusDot
import com.dataspace.syncds.monitor.ui.components.StatusPill
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.hilt.navigation.compose.hiltViewModel
import com.dataspace.syncds.monitor.ui.screens.MonitorViewModel
import com.dataspace.syncds.monitor.ui.screens.connect.ConnectScreen
import com.dataspace.syncds.monitor.ui.screens.dashboard.DashboardScreen
import com.dataspace.syncds.monitor.ui.screens.devices.DevicesScreen
import com.dataspace.syncds.monitor.ui.screens.folders.FoldersScreen
import com.dataspace.syncds.monitor.ui.screens.remote.RemoteControlScreen
import com.dataspace.syncds.monitor.ui.screens.settings.SettingsScreen
import com.dataspace.syncds.monitor.ui.theme.SyncDsTheme
import dagger.hilt.android.AndroidEntryPoint

@AndroidEntryPoint
class MainActivity : FragmentActivity() {

    private var deepLinkUri by mutableStateOf<String?>(null)

    private fun extractInviteFromIntent(intent: Intent?): String? {
        if (intent == null) return null
        return intent.dataString?.takeIf { it.isNotBlank() }
            ?: intent.getStringExtra(Intent.EXTRA_TEXT)?.takeIf {
                it.contains("STINV2:", ignoreCase = true) ||
                    it.contains("STINV1:", ignoreCase = true) ||
                    it.contains("syncds://pair", ignoreCase = true)
            }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        deepLinkUri = extractInviteFromIntent(intent)

        setContent {
            val vm: MonitorViewModel = hiltViewModel()
            val themeMode by vm.themeMode.collectAsState()
            val activeServer by vm.activeServer.collectAsState()
            val servers by vm.servers.collectAsState()
            val activePath by vm.activePath.collectAsState()
            val latencyMs by vm.lastLatencyMs.collectAsState()
            val uiState by vm.uiState.collectAsState()
            val context = LocalContext.current
            var addingServer by rememberSaveable { mutableStateOf(false) }
            var selectedTab by rememberSaveable { mutableIntStateOf(0) }
            val snackbarHostState = remember { SnackbarHostState() }

            LaunchedEffect(uiState.statusMessage, uiState.error) {
                val msg = uiState.statusMessage ?: uiState.error
                if (!msg.isNullOrBlank()) {
                    snackbarHostState.showSnackbar(msg)
                    vm.clearMessage()
                }
            }

            SyncDsTheme(mode = themeMode) {
                if (activeServer == null || addingServer || !deepLinkUri.isNullOrBlank()) {
                    if (addingServer && activeServer != null) {
                        BackHandler { addingServer = false }
                    }
                    ConnectScreen(
                        initialInvite = deepLinkUri,
                        onConnected = {
                            deepLinkUri = null
                            addingServer = false
                            selectedTab = 0
                        },
                    )
                } else {
                    if (selectedTab != 0) {
                        BackHandler { selectedTab = 0 }
                    }
                    @OptIn(ExperimentalMaterial3Api::class)
                    Scaffold(
                        snackbarHost = { SnackbarHost(snackbarHostState) },
                        topBar = {
                            TopAppBar(
                                title = {
                                    Text(
                                        when (selectedTab) {
                                            0 -> "الرئيسية"
                                            1 -> "الأجهزة"
                                            2 -> "المجلدات"
                                            3 -> "التحكم"
                                            else -> "الإعدادات"
                                        },
                                    )
                                },
                                actions = {
                                    val msText = latencyMs?.let { " · ${it}ms" } ?: ""
                                    val (label, dotState) = when (activePath) {
                                        PathKind.LAN -> "متصل محلياً LAN$msText" to DotState.HEALTHY
                                        PathKind.WAN -> "متصل عن بُعد WAN$msText" to DotState.ACTIVE
                                        null -> "غير متصل" to DotState.WARN
                                    }
                                    androidx.compose.foundation.layout.Row(
                                        modifier = Modifier.padding(end = 12.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(6.dp),
                                    ) {
                                        LiveStatusDot(state = dotState)
                                        Text(
                                            text = label,
                                            style = androidx.compose.material3.MaterialTheme.typography.labelMedium,
                                        )
                                    }
                                },
                            )
                        },
                        bottomBar = {
                            NavigationBar {
                                NavigationBarItem(
                                    selected = selectedTab == 0,
                                    onClick = { selectedTab = 0 },
                                    icon = { Icon(Icons.Default.Dashboard, contentDescription = null) },
                                    label = { Text("الرئيسية") },
                                )
                                NavigationBarItem(
                                    selected = selectedTab == 1,
                                    onClick = { selectedTab = 1 },
                                    icon = { Icon(Icons.Default.Devices, contentDescription = null) },
                                    label = { Text("الأجهزة") },
                                )
                                NavigationBarItem(
                                    selected = selectedTab == 2,
                                    onClick = { selectedTab = 2 },
                                    icon = { Icon(Icons.Default.Folder, contentDescription = null) },
                                    label = { Text("المجلدات") },
                                )
                                NavigationBarItem(
                                    selected = selectedTab == 3,
                                    onClick = { selectedTab = 3 },
                                    icon = { Icon(Icons.Default.Computer, contentDescription = null) },
                                    label = { Text("التحكم") },
                                )
                                NavigationBarItem(
                                    selected = selectedTab == 4,
                                    onClick = { selectedTab = 4 },
                                    icon = { Icon(Icons.Default.Settings, contentDescription = null) },
                                    label = { Text("الإعدادات") },
                                )
                            }
                        },
                    ) { innerPadding ->
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .padding(innerPadding),
                        ) {
                            when (selectedTab) {
                                0 -> DashboardScreen(
                                    state = uiState,
                                    activePath = activePath,
                                    latencyMs = latencyMs,
                                    onRefresh = vm::refresh,
                                    onRunDoctor = vm::runDoctor,
                                    onGlobalCommand = vm::sendGlobalCommand,
                                    onSwitchPath = vm::switchPath,
                                    onToggleTunnel = vm::toggleTunnel,
                                    onWakeOnLan = vm::sendWakeOnLan,
                                    onRestoreQuarantined = vm::restoreQuarantinedFolder,
                                    onInstallUpdate = vm::downloadAndInstallUpdate,
                                    onOpenUpdateBrowser = vm::openUpdateInBrowser,
                                    onDismissUpdate = vm::dismissUpdateBanner,
                                )
                                1 -> DevicesScreen(
                                    devices = uiState.snapshot?.devices.orEmpty(),
                                    onTogglePause = vm::toggleDevicePause,
                                    onUrgentSync = vm::requestUrgentSync,
                                    onPairRemoteDevice = vm::pairRemoteDevice,
                                )
                                2 -> FoldersScreen(
                                    folders = uiState.snapshot?.folders.orEmpty(),
                                    browsingFolderId = uiState.browsingFolderId,
                                    browsingPrefix = uiState.browsingPrefix,
                                    browseEntries = uiState.browseEntries,
                                    browseBusy = uiState.browseBusy,
                                    onRescan = vm::rescanFolder,
                                    onTogglePause = vm::toggleFolderPause,
                                    onAddFolder = vm::addRemoteFolder,
                                    onBrowse = vm::openFolderBrowser,
                                    onCloseBrowser = vm::closeFolderBrowser,
                                    onDownloadFile = { fId, path -> vm.downloadAndOpenFile(context, fId, path) },
                                    onUploadFile = vm::uploadDocumentUri,
                                    onHydrateFile = vm::hydrateFile,
                                    onDehydrateFile = vm::dehydrateFile,
                                    onShareFile = vm::createShareLink,
                                    onScheduleBackup = { src, dst, wifiOnly, treeUri, cleanup ->
                                        vm.scheduleAutoBackup(context, src, dst, wifiOnly, treeUri, cleanup)
                                    },
                                    onCancelBackup = { vm.cancelAutoBackup(context) },
                                    versions = uiState.folderVersions,
                                    scheduler = uiState.scheduler,
                                    folderEncryption = uiState.folderEncryption,
                                    previewFile = uiState.previewFile,
                                    onLoadVersions = vm::loadFolderVersions,
                                    onRestoreVersion = vm::restoreFolderVersion,
                                    onSaveScheduler = vm::saveScheduler,
                                    onLoadEncryption = vm::loadFoldersEncryption,
                                    onSetFolderEncryption = vm::setFolderEncryption,
                                    onPreviewFile = vm::openFilePreview,
                                    onClosePreview = vm::closeFilePreview,
                                    onOpenExternal = { f -> vm.openLocalFileExternal(context, f) },
                                )
                                3 -> RemoteControlScreen(
                                    telemetry = uiState.remoteTelemetry,
                                    auditEntries = uiState.remoteAudit,
                                    busy = uiState.actionBusy,
                                    onRefresh = vm::loadRemoteControlData,
                                    onPowerCommand = vm::sendPowerCommand,
                                    onWakeOnLan = vm::sendWakeOnLan,
                                    onSendClipboard = vm::sendClipboardText,
                                    onFetchClipboard = vm::fetchClipboardText,
                                )
                                else -> SettingsScreen(
                                    servers = servers,
                                    probeResults = uiState.probeResults,
                                    actionBusy = uiState.actionBusy,
                                    themeMode = themeMode,
                                    updateInfo = uiState.updateInfo,
                                    updateProgress = uiState.updateProgress,
                                    onSelectServer = vm::setActiveServer,
                                    onProbeServer = vm::probeServer,
                                    onRefreshServer = vm::refreshServerEndpoints,
                                    onSaveWanUrl = vm::updateWanUrl,
                                    onConfigurePersistentTunnel = { tok, url -> vm.toggleTunnel(true, tok, url) },
                                    onDeleteServer = vm::deleteServer,
                                    onAddServer = { addingServer = true },
                                    onRestartPcService = { vm.sendGlobalCommand("restart_pc_service") },
                                    onCheckUpdates = vm::checkForUpdates,
                                    onInstallUpdate = vm::downloadAndInstallUpdate,
                                    onOpenUpdateBrowser = vm::openUpdateInBrowser,
                                    onThemeChange = vm::setThemeMode,
                                    onGetRecoveryKey = vm::getRecoveryKey,
                                    onRotateRecoveryKey = vm::rotateRecoveryKey,
                                    onExportVault = vm::exportVaultToUri,
                                    onImportVault = vm::importVaultFromUri,
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        deepLinkUri = extractInviteFromIntent(intent)
    }
}
