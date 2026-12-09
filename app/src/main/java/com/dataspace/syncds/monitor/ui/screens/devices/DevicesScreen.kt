package com.dataspace.syncds.monitor.ui.screens.devices

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import com.dataspace.syncds.monitor.data.repository.DeviceItem
import com.dataspace.syncds.monitor.ui.components.DotState
import com.dataspace.syncds.monitor.ui.components.LiveStatusDot
import com.dataspace.syncds.monitor.ui.components.LtrText
import com.dataspace.syncds.monitor.ui.components.SectionCard
import com.dataspace.syncds.monitor.ui.components.StatusPill

@Composable
fun DevicesScreen(
    devices: List<DeviceItem>,
    onTogglePause: (String, Boolean) -> Unit,
    onUrgentSync: (String) -> Unit,
    onPairRemoteDevice: (String, String) -> Unit,
) {
    var showPairDialog by remember { mutableStateOf(false) }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text("الأجهزة المرتبطة (${devices.size})", style = MaterialTheme.typography.titleMedium)
                Button(onClick = { showPairDialog = true }) { Text("ربط جهاز جديد") }
            }
        }

        if (devices.isEmpty()) {
            item {
                SectionCard {
                    Text("لا توجد أجهزة مرتبطة بعد", color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        } else {
            items(devices, key = { it.id }) { dev ->
                SectionCard {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                LiveStatusDot(
                                    state = when {
                                        dev.paused -> DotState.WARN
                                        dev.connected -> DotState.HEALTHY
                                        else -> DotState.MUTED
                                    },
                                )
                                Text(dev.name, style = MaterialTheme.typography.titleMedium)
                            }
                            LtrText(
                                text = dev.address.ifBlank { dev.id.take(15) },
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        StatusPill(
                            text = if (dev.paused) "متوقف" else dev.transport,
                            containerColor = if (dev.connected) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceVariant,
                            contentColor = if (dev.connected) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        OutlinedButton(
                            onClick = { onUrgentSync(dev.id) },
                            modifier = Modifier.weight(1f),
                        ) {
                            Text("مزامنة عاجلة")
                        }
                        OutlinedButton(
                            onClick = { onTogglePause(dev.id, !dev.paused) },
                            modifier = Modifier.weight(1f),
                        ) {
                            Text(if (dev.paused) "استئناف" else "إيقاف مؤقت")
                        }
                    }
                }
            }
        }
    }

    if (showPairDialog) {
        var pin by remember { mutableStateOf("") }
        var hostHint by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { showPairDialog = false },
            title = { Text("ربط جهاز بعيد بالخادم") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                        OutlinedTextField(
                            value = pin,
                            onValueChange = { pin = it.filter(Char::isDigit).take(6) },
                            label = { Text("رمز 6 أرقام") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth(),
                        )
                        OutlinedTextField(
                            value = hostHint,
                            onValueChange = { hostHint = it },
                            label = { Text("عنوان اختياري (LAN/IP)") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        showPairDialog = false
                        onPairRemoteDevice(pin, hostHint)
                    },
                    enabled = pin.length == 6,
                ) { Text("ربط") }
            },
            dismissButton = {
                TextButton(onClick = { showPairDialog = false }) { Text("إلغاء") }
            },
        )
    }
}
