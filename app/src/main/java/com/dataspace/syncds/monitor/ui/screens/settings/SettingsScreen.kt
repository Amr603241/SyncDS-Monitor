package com.dataspace.syncds.monitor.ui.screens.settings

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.dataspace.syncds.monitor.BuildConfig
import com.dataspace.syncds.monitor.R
import com.dataspace.syncds.monitor.core.datastore.MonitorSettings
import com.dataspace.syncds.monitor.core.update.AppUpdateState
import com.dataspace.syncds.monitor.data.local.ServerProfileEntity
import com.dataspace.syncds.monitor.ui.components.LtrText
import com.dataspace.syncds.monitor.ui.theme.MonitorThemeMode

@Composable
fun SettingsScreen(
    servers: List<ServerProfileEntity>,
    settings: MonitorSettings,
    updateState: AppUpdateState,
    onSelectServer: (String) -> Unit,
    onDeleteServer: (String) -> Unit,
    onUpdateServerWanUrl: (String, String) -> Unit,
    onAddServer: () -> Unit,
    onThemeChange: (MonitorThemeMode) -> Unit,
    onLanguageChange: (String) -> Unit,
    onPollIntervalChange: (Long) -> Unit,
    onAlertTogglesChange: (offline: Boolean, conflicts: Boolean, health: Boolean) -> Unit,
    onCheckUpdates: () -> Unit,
    onDownloadUpdate: () -> Unit,
) {
    var editingWanServer by remember { mutableStateOf<ServerProfileEntity?>(null) }
    var wanDraft by remember { mutableStateOf("") }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        // Servers Section
        Text(text = stringResource(R.string.saved_servers), style = MaterialTheme.typography.titleMedium)
        servers.forEach { srv ->
            Card(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(12.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                border = BorderStroke(
                    width = 1.dp,
                    color = if (srv.isActive) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline,
                ),
                onClick = { onSelectServer(srv.id) },
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(12.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(text = srv.name, style = MaterialTheme.typography.titleMedium)
                        LtrText(
                            text = srv.baseUrl,
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        if (srv.fallbackUrl.isNotBlank()) {
                            LtrText(
                                text = "WAN: ${srv.fallbackUrl}",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.primary,
                            )
                        }
                    }
                    IconButton(
                        onClick = {
                            editingWanServer = srv
                            wanDraft = srv.fallbackUrl
                        },
                    ) {
                        Icon(Icons.Default.Edit, contentDescription = stringResource(R.string.edit_wan_url))
                    }
                    IconButton(onClick = { onDeleteServer(srv.id) }) {
                        Icon(Icons.Default.Delete, contentDescription = "Delete")
                    }
                }
            }
        }
        Button(
            onClick = onAddServer,
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 48.dp),
        ) {
            Text(stringResource(R.string.add_server))
        }

        // Theme Section
        Text(text = stringResource(R.string.theme_label), style = MaterialTheme.typography.titleMedium)
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            FilterChip(
                selected = settings.themeMode == MonitorThemeMode.LIGHT,
                onClick = { onThemeChange(MonitorThemeMode.LIGHT) },
                label = { Text(stringResource(R.string.theme_light)) },
            )
            FilterChip(
                selected = settings.themeMode == MonitorThemeMode.DARK_SLATE,
                onClick = { onThemeChange(MonitorThemeMode.DARK_SLATE) },
                label = { Text(stringResource(R.string.theme_dark)) },
            )
            FilterChip(
                selected = settings.themeMode == MonitorThemeMode.BLACK_OLED,
                onClick = { onThemeChange(MonitorThemeMode.BLACK_OLED) },
                label = { Text(stringResource(R.string.theme_oled)) },
            )
        }

        // Language Section
        Text(text = stringResource(R.string.language_label), style = MaterialTheme.typography.titleMedium)
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            FilterChip(
                selected = settings.languageCode == "system",
                onClick = { onLanguageChange("system") },
                label = { Text(stringResource(R.string.lang_system)) },
            )
            FilterChip(
                selected = settings.languageCode == "ar",
                onClick = { onLanguageChange("ar") },
                label = { Text("العربية") },
            )
            FilterChip(
                selected = settings.languageCode == "en",
                onClick = { onLanguageChange("en") },
                label = { Text("English") },
            )
        }

        // Background Polling Interval
        Text(text = stringResource(R.string.bg_poll_interval), style = MaterialTheme.typography.titleMedium)
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            listOf(15L, 30L, 60L).forEach { mins ->
                FilterChip(
                    selected = settings.pollIntervalMinutes == mins,
                    onClick = { onPollIntervalChange(mins) },
                    label = { Text("${mins}m") },
                )
            }
        }

        // Alert Toggles
        Text(text = stringResource(R.string.bg_alerts_title), style = MaterialTheme.typography.titleMedium)
        AlertToggleRow(
            label = stringResource(R.string.alert_offline_device),
            checked = settings.notifyOfflineDevices,
            onCheckedChange = {
                onAlertTogglesChange(it, settings.notifyConflicts, settings.notifyHealthDrop)
            },
        )
        AlertToggleRow(
            label = stringResource(R.string.alert_file_conflicts),
            checked = settings.notifyConflicts,
            onCheckedChange = {
                onAlertTogglesChange(settings.notifyOfflineDevices, it, settings.notifyHealthDrop)
            },
        )
        AlertToggleRow(
            label = stringResource(R.string.alert_health_drop),
            checked = settings.notifyHealthDrop,
            onCheckedChange = {
                onAlertTogglesChange(settings.notifyOfflineDevices, settings.notifyConflicts, it)
            },
        )

        // In-App Auto-Updater Card
        Text(text = stringResource(R.string.app_updates_title), style = MaterialTheme.typography.titleMedium)
        Card(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(12.dp),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
        ) {
            Column(
                modifier = Modifier.padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                LtrText(
                    text = "v${BuildConfig.VERSION_NAME}",
                    style = MaterialTheme.typography.titleMedium,
                )
                if (updateState.updateAvailable) {
                    Text(
                        text = "${stringResource(R.string.update_available)}: ${updateState.latestVersion}",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.primary,
                    )
                    if (updateState.releaseNotes.isNotBlank()) {
                        Text(
                            text = updateState.releaseNotes.take(240),
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                } else if (updateState.checkedOnce && updateState.error == null && !updateState.checking) {
                    Text(
                        text = stringResource(R.string.up_to_date),
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                if (updateState.downloading) {
                    androidx.compose.material3.LinearProgressIndicator(
                        progress = { updateState.downloadProgress },
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
                if (!updateState.error.isNullOrBlank()) {
                    Text(
                        text = updateState.error.orEmpty(),
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.error,
                    )
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Button(
                        onClick = onCheckUpdates,
                        enabled = !updateState.checking && !updateState.downloading,
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = 48.dp),
                    ) {
                        Text(stringResource(R.string.check_updates), maxLines = 1)
                    }
                    if (updateState.updateAvailable) {
                        Button(
                            onClick = onDownloadUpdate,
                            enabled = !updateState.downloading,
                            modifier = Modifier
                                .weight(1f)
                                .heightIn(min = 48.dp),
                        ) {
                            Text(
                                text = if (updateState.needsInstallPermission) {
                                    stringResource(R.string.grant_install_permission)
                                } else {
                                    stringResource(R.string.update_now)
                                },
                                maxLines = 1,
                            )
                        }
                    }
                }
            }
        }
    }

    editingWanServer?.let { srv ->
        AlertDialog(
            onDismissRequest = { editingWanServer = null },
            title = { Text(stringResource(R.string.edit_wan_url)) },
            text = {
                OutlinedTextField(
                    value = wanDraft,
                    onValueChange = { wanDraft = it },
                    label = { Text(stringResource(R.string.fallback_url_label)) },
                    placeholder = { Text("https://my-node.trycloudflare.com") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        onUpdateServerWanUrl(srv.id, wanDraft)
                        editingWanServer = null
                    },
                ) {
                    Text(stringResource(R.string.confirm))
                }
            },
            dismissButton = {
                TextButton(onClick = { editingWanServer = null }) {
                    Text(stringResource(R.string.cancel))
                }
            },
        )
    }
}

@Composable
private fun AlertToggleRow(
    label: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(text = label, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
        Switch(checked = checked, onCheckedChange = onCheckedChange)
    }
}
