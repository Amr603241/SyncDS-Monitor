package com.dataspace.syncds.monitor.ui.screens.devices

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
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
import com.dataspace.syncds.monitor.R
import com.dataspace.syncds.monitor.data.remote.FleetDeviceDto
import com.dataspace.syncds.monitor.ui.components.LtrText
import com.dataspace.syncds.monitor.ui.components.StatusPill
import com.dataspace.syncds.monitor.ui.components.transportColor
import com.dataspace.syncds.monitor.ui.screens.dashboard.DashboardUiState
import com.dataspace.syncds.monitor.ui.theme.StatusDanger

enum class DeviceFilter { ALL, OFFLINE, ONLINE, RELAY }

@Composable
fun DevicesScreen(
    uiState: DashboardUiState,
    onTogglePause: (String, Boolean) -> Unit,
    onUpgradeLink: (String) -> Unit,
    onSendUrgentPing: (String) -> Unit,
    onGeneratePin: () -> Unit,
    onJoinPin: (String, String) -> Unit,
) {
    var filter by remember { mutableStateOf(DeviceFilter.ALL) }
    var showPinDialog by remember { mutableStateOf(false) }

    val allDevices = uiState.snapshot?.fleet?.devices.orEmpty()
    val filtered = remember(allDevices, filter) {
        when (filter) {
            DeviceFilter.ALL -> allDevices
            DeviceFilter.OFFLINE -> allDevices.filter { !it.connected }
            DeviceFilter.ONLINE -> allDevices.filter { it.connected }
            DeviceFilter.RELAY -> allDevices.filter { it.linkClass.equals("relay", ignoreCase = true) }
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Row(
                modifier = Modifier
                    .weight(1f)
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                FilterChip(
                    selected = filter == DeviceFilter.ALL,
                    onClick = { filter = DeviceFilter.ALL },
                    label = { Text(stringResource(R.string.filter_all)) },
                )
                FilterChip(
                    selected = filter == DeviceFilter.OFFLINE,
                    onClick = { filter = DeviceFilter.OFFLINE },
                    label = { Text(stringResource(R.string.filter_offline)) },
                )
                FilterChip(
                    selected = filter == DeviceFilter.ONLINE,
                    onClick = { filter = DeviceFilter.ONLINE },
                    label = { Text(stringResource(R.string.filter_online)) },
                )
                FilterChip(
                    selected = filter == DeviceFilter.RELAY,
                    onClick = { filter = DeviceFilter.RELAY },
                    label = { Text(stringResource(R.string.filter_relay)) },
                )
            }
            OutlinedButton(
                onClick = { showPinDialog = true },
                modifier = Modifier.heightIn(min = 48.dp),
            ) {
                Text(text = stringResource(R.string.quick_pair_pin), maxLines = 1)
            }
        }

        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            items(filtered, key = { it.deviceID }) { dev ->
                DeviceCard(
                    device = dev,
                    onTogglePause = { onTogglePause(dev.deviceID, !dev.paused) },
                    onUpgradeLink = { onUpgradeLink(dev.deviceID) },
                    onSendUrgentPing = { onSendUrgentPing(dev.deviceID) },
                )
            }
        }
    }

    if (showPinDialog) {
        var joinPin by remember { mutableStateOf("") }
        var hostHint by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { showPinDialog = false },
            title = { Text(stringResource(R.string.quick_pair_pin)) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Button(
                        onClick = onGeneratePin,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text("Generate Host 6-Digit PIN")
                    }
                    if (!uiState.pairPin.isNullOrBlank()) {
                        LtrText(
                            text = "PIN: ${uiState.pairPin}",
                            style = MaterialTheme.typography.headlineSmall,
                        )
                    }
                    OutlinedTextField(
                        value = joinPin,
                        onValueChange = { joinPin = it.take(6) },
                        label = { Text("Enter Remote 6-Digit PIN") },
                        singleLine = true,
                    )
                    OutlinedTextField(
                        value = hostHint,
                        onValueChange = { hostHint = it },
                        label = { Text("Optional LAN IP") },
                        singleLine = true,
                    )
                    if (!uiState.pairMessage.isNullOrBlank()) {
                        Text(text = uiState.pairMessage, style = MaterialTheme.typography.labelMedium)
                    }
                }
            },
            confirmButton = {
                Button(
                    onClick = { onJoinPin(joinPin, hostHint) },
                    enabled = joinPin.length == 6,
                ) {
                    Text("Join")
                }
            },
            dismissButton = {
                TextButton(onClick = { showPinDialog = false }) {
                    Text(stringResource(R.string.cancel))
                }
            },
        )
    }
}

@Composable
private fun DeviceCard(
    device: FleetDeviceDto,
    onTogglePause: () -> Unit,
    onUpgradeLink: () -> Unit,
    onSendUrgentPing: () -> Unit,
) {
    val isOffline = !device.connected
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(14.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(
            width = 1.dp,
            color = if (isOffline) StatusDanger.copy(alpha = 0.7f) else MaterialTheme.colorScheme.outline,
        ),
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
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = device.name.ifBlank { device.deviceID.take(7) },
                        style = MaterialTheme.typography.titleMedium,
                    )
                    LtrText(
                        text = device.deviceID.take(15),
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                StatusPill(
                    label = if (isOffline) "OFFLINE" else device.linkClass.uppercase(),
                    tint = transportColor(if (isOffline) "disconnected" else device.linkClass),
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                OutlinedButton(
                    onClick = onTogglePause,
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 48.dp),
                ) {
                    Text(
                        text = if (device.paused) stringResource(R.string.resume) else stringResource(R.string.pause),
                        maxLines = 1,
                    )
                }
                if (device.linkClass.equals("relay", ignoreCase = true)) {
                    Button(
                        onClick = onUpgradeLink,
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = 48.dp),
                    ) {
                        Text(text = stringResource(R.string.upgrade_direct), maxLines = 1)
                    }
                }
                OutlinedButton(
                    onClick = onSendUrgentPing,
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 48.dp),
                ) {
                    Text(text = stringResource(R.string.urgent_ping), maxLines = 1)
                }
            }
        }
    }
}
