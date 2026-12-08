package com.dataspace.syncds.monitor.ui.screens.dashboard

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
import androidx.compose.material.icons.filled.Build
import androidx.compose.material.icons.filled.CloudDownload
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.dataspace.syncds.monitor.R
import com.dataspace.syncds.monitor.core.update.AppUpdateState
import com.dataspace.syncds.monitor.data.repository.ConnectionPathType
import com.dataspace.syncds.monitor.ui.components.LtrText
import com.dataspace.syncds.monitor.ui.components.StatusPill
import com.dataspace.syncds.monitor.ui.components.formatBytes
import com.dataspace.syncds.monitor.ui.theme.CyanTelemetry
import com.dataspace.syncds.monitor.ui.theme.StatusDanger
import com.dataspace.syncds.monitor.ui.theme.StatusSuccess
import com.dataspace.syncds.monitor.ui.theme.StatusWarning

@Composable
fun DashboardScreen(
    uiState: DashboardUiState,
    updateState: AppUpdateState,
    onRefresh: () -> Unit,
    onFixAll: () -> Unit,
    onRunDoctor: () -> Unit,
    onSetTurboMode: (String) -> Unit,
    onDownloadUpdate: () -> Unit,
    onOpenCommandCenter: () -> Unit,
) {
    val snap = uiState.snapshot

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        if (uiState.loading) {
            LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
        }

        if (!uiState.actionError.isNullOrBlank()) {
            Card(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(12.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer),
            ) {
                Text(
                    text = uiState.actionError,
                    modifier = Modifier.padding(12.dp),
                    color = MaterialTheme.colorScheme.onErrorContainer,
                    style = MaterialTheme.typography.bodySmall,
                )
            }
        }

        // Top Connection Status Banner (LAN / WAN / Offline)
        val isOffline = snap == null || !uiState.error.isNullOrBlank()
        val connTint = when {
            isOffline -> StatusDanger
            snap?.activePathType == ConnectionPathType.LAN -> StatusSuccess
            else -> CyanTelemetry
        }
        val connLabel = when {
            isOffline -> stringResource(R.string.status_offline)
            snap?.activePathType == ConnectionPathType.LAN -> stringResource(R.string.connected_lan)
            else -> stringResource(R.string.connected_wan)
        }
        Card(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(12.dp),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
            border = BorderStroke(1.dp, connTint.copy(alpha = 0.6f)),
        ) {
            Column(
                modifier = Modifier.padding(12.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    StatusPill(label = connLabel, tint = connTint)
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        OutlinedButton(onClick = onRefresh) {
                            Icon(Icons.Default.Refresh, contentDescription = null)
                            Text(" " + stringResource(R.string.refresh), maxLines = 1)
                        }
                        if (snap != null) {
                            OutlinedButton(onClick = onRunDoctor, enabled = !uiState.fixingHealth) {
                                Icon(Icons.Default.Build, contentDescription = null)
                                Text(" " + stringResource(R.string.connection_doctor), maxLines = 1)
                            }
                        }
                    }
                }
                if (!uiState.error.isNullOrBlank()) {
                    Text(
                        text = uiState.error,
                        color = StatusDanger,
                        style = MaterialTheme.typography.bodyMedium,
                    )
                }
            }
        }

        // In-App Auto-Update Banner
        if (updateState.updateAvailable) {
            Card(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(14.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary),
            ) {
                Column(
                    modifier = Modifier.padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = "${stringResource(R.string.update_available)}: ${updateState.latestVersion}",
                            style = MaterialTheme.typography.titleMedium,
                        )
                        Button(
                            onClick = onDownloadUpdate,
                            enabled = !updateState.downloading,
                        ) {
                            Icon(Icons.Default.CloudDownload, contentDescription = null)
                            Text(
                                text = " " + if (updateState.needsInstallPermission) {
                                    stringResource(R.string.grant_install_permission)
                                } else {
                                    stringResource(R.string.update_now)
                                },
                                maxLines = 1,
                            )
                        }
                    }
                    if (updateState.downloading) {
                        LinearProgressIndicator(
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
                }
            }
        }

        if (snap != null) {
            val healthScore = snap.health.score
            val healthTint = when {
                healthScore >= 85 -> StatusSuccess
                healthScore >= 70 -> StatusWarning
                else -> StatusDanger
            }

            // Hero Node & Health Card
            Card(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(16.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = snap.server.name,
                                style = MaterialTheme.typography.titleMedium,
                            )
                            LtrText(
                                text = snap.activeUrl,
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        IconButton(onClick = onRefresh) {
                            Icon(Icons.Default.Refresh, contentDescription = stringResource(R.string.refresh))
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        StatusPill(
                            label = "${stringResource(R.string.sync_health)}: $healthScore%",
                            tint = healthTint,
                        )
                        StatusPill(
                            label = snap.turboMode.mode.uppercase(),
                            tint = CyanTelemetry,
                        )
                    }

                    // 1-Tap Turbo Transfer Mode Switcher
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        listOf(
                            "balanced" to stringResource(R.string.mode_balanced),
                            "turbo" to stringResource(R.string.mode_turbo),
                            "low_power" to stringResource(R.string.mode_low_power),
                        ).forEach { (modeKey, label) ->
                            FilterChip(
                                selected = snap.turboMode.mode == modeKey,
                                onClick = { onSetTurboMode(modeKey) },
                                label = { Text(label, maxLines = 1) },
                                modifier = Modifier.weight(1f),
                            )
                        }
                    }

                    if (snap.health.autoFixableCount > 0) {
                        Button(
                            onClick = onFixAll,
                            enabled = !uiState.fixingHealth,
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 48.dp),
                        ) {
                            Text(text = "${stringResource(R.string.fix_all)} (${snap.health.autoFixableCount})")
                        }
                    }
                }
            }

            // Live Transfer Rate Card
            Card(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(16.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Text(
                        text = stringResource(R.string.transfer_rate),
                        style = MaterialTheme.typography.titleMedium,
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = stringResource(R.string.download),
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            LtrText(
                                text = "${formatBytes(snap.connections.total.inbps)}/s",
                                style = MaterialTheme.typography.headlineSmall.copy(fontWeight = FontWeight.Bold),
                                color = StatusSuccess,
                            )
                        }
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = stringResource(R.string.upload),
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            LtrText(
                                text = "${formatBytes(snap.connections.total.outbps)}/s",
                                style = MaterialTheme.typography.headlineSmall.copy(fontWeight = FontWeight.Bold),
                                color = MaterialTheme.colorScheme.primary,
                            )
                        }
                    }
                }
            }

            // 3-Metric Bento Row
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                BentoMetricCard(
                    title = stringResource(R.string.online_peers),
                    value = "${snap.fleet.devices.count { it.connected }}/${snap.fleet.devices.size}",
                    modifier = Modifier.weight(1f),
                )
                BentoMetricCard(
                    title = stringResource(R.string.offline_peers),
                    value = "${snap.fleet.disconnectedCount}",
                    modifier = Modifier.weight(1f),
                    highlightDanger = snap.fleet.disconnectedCount > 0,
                )
                BentoMetricCard(
                    title = stringResource(R.string.conflicts_label),
                    value = "${snap.fleet.conflictCount}",
                    modifier = Modifier.weight(1f),
                    highlightDanger = snap.fleet.conflictCount > 0,
                )
            }

            // Daily Fleet Digest
            if (snap.digest.summary.isNotBlank()) {
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(14.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                ) {
                    Column(
                        modifier = Modifier.padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Text(
                            text = stringResource(R.string.daily_digest),
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        LtrText(
                            text = snap.digest.summary,
                            maxLines = 3,
                            style = MaterialTheme.typography.bodyMedium,
                        )
                    }
                }
            }

            // Open Remote Command Center
            OutlinedButton(
                onClick = onOpenCommandCenter,
                modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
            ) {
                Text(text = stringResource(R.string.command_center_title), maxLines = 1)
            }
        }
    }
}

@Composable
private fun BentoMetricCard(
    title: String,
    value: String,
    modifier: Modifier = Modifier,
    highlightDanger: Boolean = false,
) {
    Card(
        modifier = modifier,
        shape = RoundedCornerShape(14.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(
            width = 1.dp,
            color = if (highlightDanger) StatusDanger else MaterialTheme.colorScheme.outline,
        ),
    ) {
        Column(
            modifier = Modifier.padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Text(
                text = title,
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
            )
            LtrText(
                text = value,
                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                color = if (highlightDanger) StatusDanger else MaterialTheme.colorScheme.onSurface,
            )
        }
    }
}
