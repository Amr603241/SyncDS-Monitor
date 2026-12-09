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
import androidx.compose.material.icons.filled.Cloud
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.HealthAndSafety
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.PowerSettingsNew
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.SwapHoriz
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.TextButton
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.dataspace.syncds.monitor.core.network.PathKind
import com.dataspace.syncds.monitor.ui.components.DotState
import com.dataspace.syncds.monitor.ui.components.HealthRingGauge
import com.dataspace.syncds.monitor.ui.components.LiveStatusDot
import com.dataspace.syncds.monitor.ui.components.SectionCard
import com.dataspace.syncds.monitor.ui.components.StatusPill
import com.dataspace.syncds.monitor.ui.components.formatBytes
import com.dataspace.syncds.monitor.ui.screens.MainUiState

@Composable
fun DashboardScreen(
    state: MainUiState,
    activePath: PathKind?,
    latencyMs: Long?,
    onRefresh: () -> Unit,
    onRunDoctor: () -> Unit,
    onGlobalCommand: (String) -> Unit,
    onSwitchPath: (PathKind) -> Unit,
    onToggleTunnel: (Boolean) -> Unit,
    onWakeOnLan: () -> Unit,
    onRestoreQuarantined: (String) -> Unit,
    onInstallUpdate: () -> Unit,
    onOpenUpdateBrowser: () -> Unit,
    onDismissUpdate: () -> Unit,
) {
    val snap = state.snapshot
    @Suppress("DEPRECATION")
    val clipboard = LocalClipboardManager.current
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        if (state.updateInfo != null && !state.updateDismissed) {
            item {
                SectionCard {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = "يتوفر تحديث جديد v${state.updateInfo.latestVersion}",
                            style = MaterialTheme.typography.titleSmall,
                        )
                        TextButton(onClick = onDismissUpdate) { Text("إغلاق") }
                    }
                    if (state.updateProgress != null) {
                        LinearProgressIndicator(progress = { state.updateProgress }, modifier = Modifier.fillMaxWidth())
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Button(
                            onClick = onInstallUpdate,
                            enabled = state.updateProgress == null,
                            modifier = Modifier.weight(1f),
                        ) {
                            Text("تنزيل وتثبيت")
                        }
                        OutlinedButton(onClick = onOpenUpdateBrowser, modifier = Modifier.weight(1f)) {
                            Text("صفحة الإصدار")
                        }
                    }
                }
            }
        }

        if (snap != null && snap.shield.quarantinedFolders.isNotEmpty()) {
            item {
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer),
                ) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Text(
                            text = "تنبيه حارس الفدية: تم عزل ${snap.shield.quarantinedFolders.size} مجلد",
                            color = MaterialTheme.colorScheme.onErrorContainer,
                            style = MaterialTheme.typography.titleSmall,
                        )
                        snap.shield.quarantinedFolders.forEach { folderId ->
                            Button(
                                onClick = { onRestoreQuarantined(folderId) },
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Text("استعادة فورية للمجلد: $folderId")
                            }
                        }
                    }
                }
            }
        }

        item {
            SectionCard {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(16.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    HealthRingGauge(score = snap?.healthScore ?: 0)
                    Column(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            LiveStatusDot(
                                state = when (activePath) {
                                    PathKind.LAN -> DotState.HEALTHY
                                    PathKind.WAN -> DotState.ACTIVE
                                    null -> DotState.WARN
                                },
                            )
                            Text(
                                text = snap?.serverName ?: "Sync DS",
                                style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Medium),
                            )
                        }
                        val msText = latencyMs?.let { " · ${it}ms" } ?: ""
                        val (label, bg, fg) = when (activePath) {
                            PathKind.LAN -> Triple("LAN مباشر$msText", MaterialTheme.colorScheme.primaryContainer, MaterialTheme.colorScheme.onPrimaryContainer)
                            PathKind.WAN -> Triple("نفق WAN$msText", MaterialTheme.colorScheme.surfaceVariant, MaterialTheme.colorScheme.onSurfaceVariant)
                            null -> Triple("إعادة اتصال", MaterialTheme.colorScheme.errorContainer, MaterialTheme.colorScheme.onErrorContainer)
                        }
                        StatusPill(text = label, containerColor = bg, contentColor = fg)
                    }
                }

                if (snap?.hasWanFallback == true && activePath != null) {
                    val nextPath = if (activePath == PathKind.LAN) PathKind.WAN else PathKind.LAN
                    OutlinedButton(
                        onClick = { onSwitchPath(nextPath) },
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Icon(Icons.Default.SwapHoriz, contentDescription = null)
                        Text(if (nextPath == PathKind.WAN) " التبديل إلى نفق WAN" else " التبديل إلى LAN مباشر")
                    }
                }

                if (snap?.summary?.isNotBlank() == true) {
                    Text(
                        text = snap.summary,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Button(onClick = onRunDoctor, enabled = !state.loading, modifier = Modifier.weight(1f)) {
                        Icon(Icons.Default.HealthAndSafety, contentDescription = null)
                        Text(" إصلاح الكل")
                    }
                    OutlinedButton(onClick = onRefresh, enabled = !state.loading, modifier = Modifier.weight(1f)) {
                        if (state.loading) {
                            CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                        } else {
                            Icon(Icons.Default.Refresh, contentDescription = null)
                            Text(" تحديث")
                        }
                    }
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    val tunnelOn = snap?.tunnel?.active == true
                    val tunnelBusy = snap?.tunnel?.installing == true
                    OutlinedButton(
                        onClick = { onToggleTunnel(!tunnelOn) },
                        enabled = !state.loading && !tunnelBusy,
                        modifier = Modifier.weight(1f),
                    ) {
                        Icon(Icons.Default.Cloud, contentDescription = null)
                        Text(
                            when {
                                tunnelBusy -> " جاري التجهيز..."
                                tunnelOn -> " إيقاف النفق"
                                else -> " تشغيل النفق"
                            },
                        )
                    }
                    if (snap?.macAddress?.isNotBlank() == true) {
                        OutlinedButton(
                            onClick = onWakeOnLan,
                            modifier = Modifier.weight(1f),
                        ) {
                            Icon(Icons.Default.PowerSettingsNew, contentDescription = null)
                            Text(" إيقاظ الحاسوب")
                        }
                    }
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    var confirmPauseAll by remember { mutableStateOf(false) }
                    if (confirmPauseAll) {
                        androidx.compose.material3.AlertDialog(
                            onDismissRequest = { confirmPauseAll = false },
                            title = { Text("إيقاف جميع المزامنات") },
                            text = { Text("هل تريد إيقاف المزامنة مؤقتاً لجميع الأجهزة والمجلدات؟") },
                            confirmButton = {
                                TextButton(onClick = {
                                    confirmPauseAll = false
                                    onGlobalCommand("pause_all")
                                }) { Text("إيقاف الكل") }
                            },
                            dismissButton = {
                                TextButton(onClick = { confirmPauseAll = false }) { Text("إلغاء") }
                            },
                        )
                    }
                    OutlinedButton(
                        onClick = { confirmPauseAll = true },
                        enabled = !state.loading,
                        modifier = Modifier.weight(1f),
                    ) {
                        Icon(Icons.Default.Pause, contentDescription = null)
                        Text(" إيقاف الكل", maxLines = 1)
                    }
                    OutlinedButton(
                        onClick = { onGlobalCommand("resume_all") },
                        enabled = !state.loading,
                        modifier = Modifier.weight(1f),
                    ) {
                        Icon(Icons.Default.PlayArrow, contentDescription = null)
                        Text(" استئناف الكل", maxLines = 1)
                    }
                }
                if (snap?.tunnel?.wanUrl?.isNotBlank() == true) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = "النفق النشط: ${snap.tunnel.wanUrl}",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.weight(1f),
                        )
                        IconButton(onClick = { clipboard.setText(AnnotatedString(snap.tunnel.wanUrl)) }) {
                            Icon(Icons.Default.ContentCopy, contentDescription = "نسخ")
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
                        Text(
                            text = "الأجهزة المتصلة",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Text(
                            text = "${snap.connectedDevices} / ${snap.totalDevices}",
                            style = MaterialTheme.typography.headlineSmall.copy(
                                fontWeight = FontWeight.Medium,
                                fontFeatureSettings = "tnum",
                            ),
                        )
                    }
                    SectionCard(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "المجلدات النشطة",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Text(
                            text = "${snap.syncingFolders} / ${snap.totalFolders}",
                            style = MaterialTheme.typography.headlineSmall.copy(
                                fontWeight = FontWeight.Medium,
                                fontFeatureSettings = "tnum",
                            ),
                        )
                    }
                }
            }

            item {
                SectionCard {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text("حارس الفدية", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            LiveStatusDot(state = if (snap.shield.quarantinedFolders.isEmpty()) DotState.HEALTHY else DotState.WARN)
                            Text(if (snap.shield.quarantinedFolders.isEmpty()) "آمن" else "تنبيه", style = MaterialTheme.typography.bodySmall)
                        }
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Text(
                            text = "التنزيل ${formatBytes(snap.inBytesTotal)}",
                            style = MaterialTheme.typography.bodyLarge.copy(fontFeatureSettings = "tnum"),
                        )
                        Text(
                            text = "الرفع ${formatBytes(snap.outBytesTotal)}",
                            style = MaterialTheme.typography.bodyLarge.copy(fontFeatureSettings = "tnum"),
                        )
                    }
                }
            }
        }
    }
}
