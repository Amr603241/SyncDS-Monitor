package com.dataspace.syncds.monitor.ui.screens.remote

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
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.dataspace.syncds.monitor.data.remote.RemoteAuditEntryDto
import com.dataspace.syncds.monitor.data.remote.RemoteTelemetryDto
import com.dataspace.syncds.monitor.ui.components.LtrText
import com.dataspace.syncds.monitor.ui.components.SectionCard

@Composable
fun RemoteControlScreen(
    telemetry: RemoteTelemetryDto?,
    auditEntries: List<RemoteAuditEntryDto>,
    busy: Boolean,
    onRefresh: () -> Unit,
    onPowerCommand: (String) -> Unit,
    onWakeOnLan: () -> Unit,
    onSendClipboard: (String) -> Unit = {},
    onFetchClipboard: ((String) -> Unit) -> Unit = {},
) {
    var pendingConfirm by remember { mutableStateOf<Pair<String, String>?>(null) }
    var clipboardText by remember { mutableStateOf("") }

    LaunchedEffect(Unit) {
        onRefresh()
    }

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
                    Text(telemetry?.hostname ?: "الحاسوب البعيد", style = MaterialTheme.typography.titleMedium)
                    OutlinedButton(onClick = onRefresh, enabled = !busy) { Text("تحديث") }
                }
                if (telemetry != null) {
                    Text(
                        text = "المعالج: ${telemetry.cpuCores} أنوية · الذاكرة: ${telemetry.memoryPct}% (${telemetry.memoryUsedMb}/${telemetry.memoryTotalMb} MB)",
                        style = MaterialTheme.typography.bodySmall,
                    )
                    LinearProgressIndicator(
                        progress = { (telemetry.memoryPct / 100f).coerceIn(0f, 1f) },
                        modifier = Modifier.fillMaxWidth(),
                    )
                    telemetry.disks.forEach { disk ->
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            LtrText("${disk.mount} (${disk.freeGb} GB حر)", style = MaterialTheme.typography.labelSmall)
                            Text("${disk.usedPct}%", style = MaterialTheme.typography.labelSmall)
                        }
                        LinearProgressIndicator(
                            progress = { (disk.usedPct / 100f).coerceIn(0f, 1f) },
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                    if (telemetry.macAddress.isNotBlank()) {
                        LtrText("MAC: ${telemetry.macAddress}", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
        }

        item {
            SectionCard {
                Text("أوامر الطاقة والتحكم", style = MaterialTheme.typography.titleMedium)
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    OutlinedButton(onClick = { pendingConfirm = "lock" to "قفل شاشة الحاسوب" }, modifier = Modifier.weight(1f)) {
                        Text("قفل الشاشة", maxLines = 1)
                    }
                    OutlinedButton(onClick = { pendingConfirm = "sleep" to "وضع السكون" }, modifier = Modifier.weight(1f)) {
                        Text("سكون", maxLines = 1)
                    }
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    OutlinedButton(onClick = { pendingConfirm = "restart" to "إعادة تشغيل الحاسوب" }, modifier = Modifier.weight(1f)) {
                        Text("إعادة تشغيل", maxLines = 1)
                    }
                    OutlinedButton(onClick = { pendingConfirm = "shutdown" to "إيقاف تشغيل الحاسوب" }, modifier = Modifier.weight(1f)) {
                        Text("إيقاف التشغيل", maxLines = 1)
                    }
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    OutlinedButton(onClick = { pendingConfirm = "restart_syncds" to "إعادة تشغيل خدمة Sync DS" }, modifier = Modifier.weight(1f)) {
                        Text("إعادة Sync DS", maxLines = 1)
                    }
                    if (!telemetry?.macAddress.isNullOrBlank()) {
                        Button(onClick = onWakeOnLan, modifier = Modifier.weight(1f)) {
                            Text("Wake-on-LAN", maxLines = 1)
                        }
                    }
                }
            }
        }

        item {
            SectionCard {
                Text("الحافظة المشفرة (E2EE Clipboard)", style = MaterialTheme.typography.titleMedium)
                OutlinedTextField(
                    value = clipboardText,
                    onValueChange = { clipboardText = it },
                    label = { Text("نص أو رابط مشفّر (ينتهي خلال 5 دقائق)") },
                    modifier = Modifier.fillMaxWidth(),
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Button(
                        onClick = { onSendClipboard(clipboardText) },
                        enabled = clipboardText.isNotBlank(),
                        modifier = Modifier.weight(1f),
                    ) { Text("إرسال للحاسوب") }
                    OutlinedButton(
                        onClick = { onFetchClipboard { loaded -> clipboardText = loaded } },
                        modifier = Modifier.weight(1f),
                    ) { Text("جلب من الحاسوب") }
                }
            }
        }

        if (auditEntries.isNotEmpty()) {
            item {
                Text("سجل التدقيق (${auditEntries.size})", style = MaterialTheme.typography.titleSmall)
            }
            items(auditEntries, key = { it.id }) { entry ->
                SectionCard {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        LtrText(entry.command, style = MaterialTheme.typography.bodyMedium)
                        Text(entry.status, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    LtrText("${entry.remoteAddr} · ${entry.timestamp}", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
    }

    pendingConfirm?.let { (cmd, title) ->
        AlertDialog(
            onDismissRequest = { pendingConfirm = null },
            title = { Text("تأكيد الأمر الأمني") },
            text = { Text("هل أنت متأكد من تنفيذ: $title؟") },
            confirmButton = {
                Button(onClick = {
                    pendingConfirm = null
                    onPowerCommand(cmd)
                }) { Text("تأكيد التنفيذ") }
            },
            dismissButton = {
                TextButton(onClick = { pendingConfirm = null }) { Text("إلغاء") }
            },
        )
    }
}
