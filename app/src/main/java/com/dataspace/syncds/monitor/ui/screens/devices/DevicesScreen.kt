package com.dataspace.syncds.monitor.ui.screens.devices

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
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
) {
    if (devices.isEmpty()) {
        Column(
            modifier = Modifier.fillMaxSize(),
            verticalArrangement = Arrangement.Center,
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text("لا توجد أجهزة مرتبطة بعد", color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        return
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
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
                OutlinedButton(
                    onClick = { onTogglePause(dev.id, !dev.paused) },
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(if (dev.paused) "استئناف المزامنة" else "إيقاف مؤقت")
                }
            }
        }
    }
}
