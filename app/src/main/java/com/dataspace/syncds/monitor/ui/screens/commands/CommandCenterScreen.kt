package com.dataspace.syncds.monitor.ui.screens.commands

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
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Link
import androidx.compose.material.icons.filled.RestartAlt
import androidx.compose.material.icons.filled.Speed
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.runtime.CompositionLocalProvider
import com.dataspace.syncds.monitor.R
import com.dataspace.syncds.monitor.ui.screens.dashboard.DashboardUiState

@Composable
fun CommandCenterScreen(
    uiState: DashboardUiState,
    onAddFolder: (id: String, label: String, path: String) -> Unit,
    onJoinPin: (pin: String, hostHint: String) -> Unit,
    onSetCustomBandwidth: (mode: String, sendKbps: Int, recvKbps: Int) -> Unit,
    onRestartServer: () -> Unit,
    onClearFeedback: () -> Unit,
) {
    var folderId by remember { mutableStateOf("") }
    var folderLabel by remember { mutableStateOf("") }
    var folderPath by remember { mutableStateOf("") }
    var pinInput by remember { mutableStateOf("") }
    var hostHint by remember { mutableStateOf("") }
    var sendKbps by remember { mutableStateOf("0") }
    var recvKbps by remember { mutableStateOf("0") }
    var confirmRestart by remember { mutableStateOf(false) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Text(text = stringResource(R.string.command_center_title), style = MaterialTheme.typography.headlineSmall)

        if (!uiState.actionMessage.isNullOrBlank()) {
            Card(
                modifier = Modifier.fillMaxWidth(),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer),
            ) {
                Text(
                    text = uiState.actionMessage,
                    modifier = Modifier.padding(12.dp),
                    color = MaterialTheme.colorScheme.onPrimaryContainer,
                )
            }
        }
        if (!uiState.actionError.isNullOrBlank()) {
            Card(
                modifier = Modifier.fillMaxWidth(),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer),
            ) {
                Text(
                    text = uiState.actionError,
                    modifier = Modifier.padding(12.dp),
                    color = MaterialTheme.colorScheme.onErrorContainer,
                )
            }
        }

        // Add Remote Folder
        Card(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(14.dp),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
        ) {
            Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(text = stringResource(R.string.add_remote_folder), style = MaterialTheme.typography.titleMedium)
                OutlinedTextField(
                    value = folderLabel,
                    onValueChange = { folderLabel = it },
                    label = { Text(stringResource(R.string.folder_label_hint)) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                    OutlinedTextField(
                        value = folderId,
                        onValueChange = { folderId = it },
                        label = { Text("Folder ID") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    OutlinedTextField(
                        value = folderPath,
                        onValueChange = { folderPath = it },
                        label = { Text("Path (e.g. D:\\Sync\\Docs)") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
                Button(
                    onClick = {
                        onClearFeedback()
                        onAddFolder(folderId.ifBlank { folderLabel.lowercase().replace(" ", "-") }, folderLabel, folderPath)
                        folderId = ""
                        folderLabel = ""
                        folderPath = ""
                    },
                    enabled = folderPath.isNotBlank(),
                    modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                ) {
                    Icon(Icons.Default.Add, contentDescription = null)
                    Text(" " + stringResource(R.string.add_remote_folder))
                }
            }
        }

        // Pair Device via 6-Digit PIN from Phone
        Card(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(14.dp),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
        ) {
            Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(text = stringResource(R.string.join_with_pin), style = MaterialTheme.typography.titleMedium)
                CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                    OutlinedTextField(
                        value = pinInput,
                        onValueChange = { pinInput = it.filter { ch -> ch.isDigit() }.take(6) },
                        label = { Text(stringResource(R.string.quick_pair_pin)) },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    OutlinedTextField(
                        value = hostHint,
                        onValueChange = { hostHint = it },
                        label = { Text(stringResource(R.string.optional_host_hint)) },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
                Button(
                    onClick = {
                        onJoinPin(pinInput, hostHint)
                        pinInput = ""
                    },
                    enabled = pinInput.length == 6,
                    modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                ) {
                    Icon(Icons.Default.Link, contentDescription = null)
                    Text(" " + stringResource(R.string.connect_device_btn))
                }
            }
        }

        // Custom Speed Limits
        Card(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(14.dp),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
        ) {
            Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(text = stringResource(R.string.speed_limits_title), style = MaterialTheme.typography.titleMedium)
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = sendKbps,
                        onValueChange = { sendKbps = it.filter { c -> c.isDigit() } },
                        label = { Text("Upload KiB/s") },
                        singleLine = true,
                        modifier = Modifier.weight(1f),
                    )
                    OutlinedTextField(
                        value = recvKbps,
                        onValueChange = { recvKbps = it.filter { c -> c.isDigit() } },
                        label = { Text("Download KiB/s") },
                        singleLine = true,
                        modifier = Modifier.weight(1f),
                    )
                }
                Button(
                    onClick = {
                        onSetCustomBandwidth("balanced", sendKbps.toIntOrNull() ?: 0, recvKbps.toIntOrNull() ?: 0)
                    },
                    modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                ) {
                    Icon(Icons.Default.Speed, contentDescription = null)
                    Text(" " + stringResource(R.string.apply_limits))
                }
            }
        }

        // Remote Restart Service
        Button(
            onClick = { confirmRestart = true },
            colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error),
            modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
        ) {
            Icon(Icons.Default.RestartAlt, contentDescription = null)
            Text(" " + stringResource(R.string.restart_syncds_service))
        }
    }

    if (confirmRestart) {
        AlertDialog(
            onDismissRequest = { confirmRestart = false },
            title = { Text(stringResource(R.string.restart_syncds_service)) },
            text = { Text(stringResource(R.string.restart_confirm_msg)) },
            confirmButton = {
                Button(
                    onClick = {
                        confirmRestart = false
                        onRestartServer()
                    },
                ) {
                    Text(stringResource(R.string.confirm))
                }
            },
            dismissButton = {
                TextButton(onClick = { confirmRestart = false }) {
                    Text(stringResource(R.string.cancel))
                }
            },
        )
    }
}
