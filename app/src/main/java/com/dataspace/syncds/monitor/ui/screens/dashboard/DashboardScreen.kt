package com.dataspace.syncds.monitor.ui.screens.dashboard

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.HealthAndSafety
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.dataspace.syncds.monitor.core.network.PathKind
import com.dataspace.syncds.monitor.ui.components.SectionCard
import com.dataspace.syncds.monitor.ui.components.StatusPill
import com.dataspace.syncds.monitor.ui.components.formatBytes
import com.dataspace.syncds.monitor.ui.screens.MainUiState

@Composable
fun DashboardScreen(
    state: MainUiState,
    activePath: PathKind?,
    onRefresh: () -> Unit,
    onRunDoctor: () -> Unit,
) {
    val snap = state.snapshot
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item {
            SectionCard {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column {
                        Text(snap?.serverName ?: "Sync DS", style = MaterialTheme.typography.titleLarge)
                        Text(
                            text = if (snap != null) "نسبة الصحة ${snap.healthScore}%" else "جاري الاتصال...",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    val (label, bg, fg) = when (activePath) {
                        PathKind.LAN -> Triple("متصل LAN", MaterialTheme.colorScheme.primaryContainer, MaterialTheme.colorScheme.onPrimaryContainer)
                        PathKind.WAN -> Triple("متصل WAN", MaterialTheme.colorScheme.surfaceVariant, MaterialTheme.colorScheme.onSurfaceVariant)
                        null -> Triple("غير متصل", MaterialTheme.colorScheme.errorContainer, MaterialTheme.colorScheme.onErrorContainer)
                    }
                    StatusPill(text = label, containerColor = bg, contentColor = fg)
                }

                if (snap?.summary?.isNotBlank() == true) {
                    Text(snap.summary, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Button(onClick = onRunDoctor, enabled = !state.loading, modifier = Modifier.weight(1f)) {
                        Icon(Icons.Default.HealthAndSafety, contentDescription = null)
                        Text(" طبيب الاتصال")
                    }
                    OutlinedButton(onClick = onRefresh, enabled = !state.loading, modifier = Modifier.weight(1f)) {
                        if (state.loading) {
                            CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                        } else {
                            Icon(Icons.Default.Refresh, contentDescription = null)
                            Text(" تحديث")
                        }
                    }
                }
            }
        }

        if (snap != null) {
            item {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    SectionCard(modifier = Modifier.weight(1f)) {
                        Text("الأجهزة", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Text("${snap.connectedDevices} / ${snap.totalDevices}", style = MaterialTheme.typography.headlineSmall)
                    }
                    SectionCard(modifier = Modifier.weight(1f)) {
                        Text("المجلدات", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Text("${snap.totalFolders} (${snap.syncingFolders} نشط)", style = MaterialTheme.typography.headlineSmall)
                    }
                }
            }

            item {
                SectionCard {
                    Text("حركة البيانات الإجمالية", style = MaterialTheme.typography.titleMedium)
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Text("التنزيل: ${formatBytes(snap.inBytesTotal)}", style = MaterialTheme.typography.bodyMedium)
                        Text("الرفع: ${formatBytes(snap.outBytesTotal)}", style = MaterialTheme.typography.bodyMedium)
                    }
                }
            }
        }
    }
}
