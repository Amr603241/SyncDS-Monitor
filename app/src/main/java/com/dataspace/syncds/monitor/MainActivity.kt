package com.dataspace.syncds.monitor

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.ContextCompat
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Dashboard
import androidx.compose.material.icons.filled.Devices
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.LayoutDirection
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import com.dataspace.syncds.monitor.ui.screens.commands.CommandCenterScreen
import com.dataspace.syncds.monitor.ui.screens.dashboard.DashboardScreen
import com.dataspace.syncds.monitor.ui.screens.dashboard.DashboardViewModel
import com.dataspace.syncds.monitor.ui.screens.devices.DevicesScreen
import com.dataspace.syncds.monitor.ui.screens.folders.FileBrowserScreen
import com.dataspace.syncds.monitor.ui.screens.folders.FoldersScreen
import com.dataspace.syncds.monitor.ui.screens.issues.IssuesScreen
import com.dataspace.syncds.monitor.ui.screens.onboarding.ServerSetupScreen
import com.dataspace.syncds.monitor.ui.screens.settings.SettingsScreen
import com.dataspace.syncds.monitor.ui.theme.SyncDsMonitorTheme
import com.dataspace.syncds.monitor.worker.NotificationHelper
import dagger.hilt.android.AndroidEntryPoint
import java.util.Locale

@AndroidEntryPoint
class MainActivity : ComponentActivity() {

    private val requestNotifPermission = registerForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) { _ -> }

    @OptIn(ExperimentalMaterial3Api::class)
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            if (ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
                requestNotifPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
            }
        }
        val initialExtraRoute = intent?.getStringExtra(NotificationHelper.EXTRA_ROUTE)
        val initialDeepLink = intent?.data?.toString()
        setContent {
            val dashboardVm: DashboardViewModel = hiltViewModel()
            val servers by dashboardVm.servers.collectAsState()
            val uiState by dashboardVm.uiState.collectAsState()
            val appSettings by dashboardVm.settings.collectAsState()
            val updateState by dashboardVm.updateState.collectAsState()

            val baseContext = LocalContext.current
            val localizedContext = remember(baseContext, appSettings.languageCode) {
                wrapLocaleContext(baseContext, appSettings.languageCode)
            }
            val layoutDir = remember(appSettings.languageCode) {
                when (appSettings.languageCode) {
                    "ar" -> LayoutDirection.Rtl
                    "en" -> LayoutDirection.Ltr
                    else -> if (Locale.getDefault().language == "ar") LayoutDirection.Rtl else LayoutDirection.Ltr
                }
            }

            CompositionLocalProvider(
                LocalContext provides localizedContext,
                LocalLayoutDirection provides layoutDir,
            ) {
                SyncDsMonitorTheme(themeMode = appSettings.themeMode) {
                    val navController = rememberNavController()
                    val backStackEntry by navController.currentBackStackEntryAsState()
                    val currentRoute = backStackEntry?.destination?.route
                    val startRoute = when {
                        !initialDeepLink.isNullOrBlank() -> "setup"
                        servers.isEmpty() -> "setup"
                        !initialExtraRoute.isNullOrBlank() -> initialExtraRoute
                        else -> "dashboard"
                    }

                    androidx.compose.runtime.LaunchedEffect(servers) {
                        if (servers.isNotEmpty() && currentRoute == "setup") {
                            dashboardVm.refresh()
                            navController.navigate("dashboard") {
                                popUpTo("setup") { inclusive = true }
                            }
                        }
                    }

                    Scaffold(
                        topBar = {
                            TopAppBar(
                                title = { Text(stringResource(R.string.app_name)) },
                                actions = {
                                    IconButton(onClick = { navController.navigate("settings") { launchSingleTop = true } }) {
                                        Icon(Icons.Default.Settings, contentDescription = stringResource(R.string.nav_settings))
                                    }
                                },
                            )
                        },
                        bottomBar = {
                            if (currentRoute != "setup") {
                                NavigationBar {
                                    NavigationBarItem(
                                        selected = currentRoute == "dashboard",
                                        onClick = { navController.navigate("dashboard") { launchSingleTop = true } },
                                        icon = { Icon(Icons.Default.Dashboard, contentDescription = null) },
                                        label = { Text(stringResource(R.string.nav_dashboard), maxLines = 1) },
                                    )
                                    NavigationBarItem(
                                        selected = currentRoute == "devices",
                                        onClick = { navController.navigate("devices") { launchSingleTop = true } },
                                        icon = { Icon(Icons.Default.Devices, contentDescription = null) },
                                        label = { Text(stringResource(R.string.nav_devices), maxLines = 1) },
                                    )
                                    NavigationBarItem(
                                        selected = currentRoute == "folders",
                                        onClick = { navController.navigate("folders") { launchSingleTop = true } },
                                        icon = { Icon(Icons.Default.Folder, contentDescription = null) },
                                        label = { Text(stringResource(R.string.nav_folders), maxLines = 1) },
                                    )
                                    NavigationBarItem(
                                        selected = currentRoute == "issues",
                                        onClick = { navController.navigate("issues") { launchSingleTop = true } },
                                        icon = { Icon(Icons.Default.Warning, contentDescription = null) },
                                        label = { Text(stringResource(R.string.nav_issues), maxLines = 1) },
                                    )
                                }
                            }
                        },
                    ) { padding ->
                        Box(modifier = Modifier.padding(padding)) {
                            NavHost(
                                navController = navController,
                                startDestination = startRoute,
                            ) {
                                composable("setup") {
                                    ServerSetupScreen(
                                        initialInviteUri = initialDeepLink,
                                        onConnected = {
                                            dashboardVm.refresh()
                                            navController.navigate("dashboard") {
                                                popUpTo("setup") { inclusive = true }
                                            }
                                        },
                                    )
                                }
                                composable("dashboard") {
                                    DashboardScreen(
                                        uiState = uiState,
                                        updateState = updateState,
                                        onRefresh = dashboardVm::refresh,
                                        onFixAll = dashboardVm::fixAllHealth,
                                        onRunDoctor = dashboardVm::runConnectionDoctor,
                                        onSetTurboMode = dashboardVm::setTurboMode,
                                        onDownloadUpdate = dashboardVm::downloadAndInstallUpdate,
                                        onOpenCommandCenter = { navController.navigate("commands") },
                                    )
                                }
                                composable("devices") {
                                    DevicesScreen(
                                        uiState = uiState,
                                        onTogglePause = dashboardVm::toggleDevicePaused,
                                        onUpgradeLink = dashboardVm::upgradeDeviceLink,
                                        onSendUrgentPing = dashboardVm::sendUrgentSyncPing,
                                        onGeneratePin = dashboardVm::generateQuickPairPin,
                                        onJoinPin = dashboardVm::joinWithQuickPairPin,
                                    )
                                }
                                composable("folders") {
                                    FoldersScreen(
                                        uiState = uiState,
                                        onRescanFolder = dashboardVm::rescanFolder,
                                        onTogglePauseFolder = dashboardVm::toggleFolderPaused,
                                        onBrowseFolder = { fid ->
                                            navController.navigate("browse/${android.net.Uri.encode(fid)}")
                                        },
                                    )
                                }
                                composable("browse/{folderId}") { backStackEntry ->
                                    val fid = android.net.Uri.decode(backStackEntry.arguments?.getString("folderId").orEmpty())
                                    FileBrowserScreen(
                                        folderId = fid,
                                        uiState = uiState,
                                        onBrowse = dashboardVm::browseFolder,
                                        onDownloadFile = dashboardVm::downloadAndOpenFile,
                                        onCreateShareLink = dashboardVm::createShareLink,
                                        onClearShareLink = dashboardVm::clearShareLink,
                                        onBack = { navController.popBackStack() },
                                    )
                                }
                                composable("commands") {
                                    CommandCenterScreen(
                                        uiState = uiState,
                                        onAddFolder = dashboardVm::addRemoteFolder,
                                        onJoinPin = dashboardVm::joinWithQuickPairPin,
                                        onSetCustomBandwidth = dashboardVm::setCustomBandwidth,
                                        onRestartServer = dashboardVm::restartServer,
                                        onClearFeedback = dashboardVm::clearActionFeedback,
                                    )
                                }
                                composable("issues") {
                                    IssuesScreen(
                                        uiState = uiState,
                                        onFixAllHealth = dashboardVm::fixAllHealth,
                                        onResolveConflict = dashboardVm::resolveConflict,
                                    )
                                }
                                composable("settings") {
                                    SettingsScreen(
                                        servers = servers,
                                        settings = appSettings,
                                        updateState = updateState,
                                        onSelectServer = dashboardVm::selectServer,
                                        onDeleteServer = dashboardVm::deleteServer,
                                        onUpdateServerWanUrl = dashboardVm::updateServerWanUrl,
                                        onAddServer = { navController.navigate("setup") },
                                        onThemeChange = dashboardVm::setThemeMode,
                                        onLanguageChange = dashboardVm::setLanguageCode,
                                        onPollIntervalChange = dashboardVm::setPollIntervalMinutes,
                                        onAlertTogglesChange = dashboardVm::setAlertToggles,
                                        onCheckUpdates = dashboardVm::checkForUpdates,
                                        onDownloadUpdate = dashboardVm::downloadAndInstallUpdate,
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    private fun wrapLocaleContext(context: Context, languageCode: String): Context {
        if (languageCode != "ar" && languageCode != "en") return context
        val locale = Locale(languageCode)
        val config = Configuration(context.resources.configuration)
        config.setLocale(locale)
        config.setLayoutDirection(locale)
        return context.createConfigurationContext(config)
    }
}
