package com.dataspace.syncds.monitor.ui.screens.folders

import android.content.Intent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.dataspace.syncds.monitor.data.repository.FolderItem
import com.dataspace.syncds.monitor.ui.components.SectionCard

@Composable
fun MobileBackupCard(
    folders: List<FolderItem>,
    onScheduleBackup: (sourceDir: String, targetFolder: String, wifiOnly: Boolean, treeUri: String, cleanupAfter: Boolean) -> Unit,
    onCancelBackup: () -> Unit,
) {
    val context = LocalContext.current
    var selectedSources by remember { mutableStateOf(setOf("DCIM/Camera")) }
    var customTreeUri by remember { mutableStateOf("") }
    var backupTarget by remember(folders) { mutableStateOf(folders.firstOrNull()?.id.orEmpty()) }
    var backupWifiOnly by remember { mutableStateOf(true) }
    var cleanupAfter by remember { mutableStateOf(false) }

    val treePicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        if (uri != null) {
            runCatching {
                context.contentResolver.takePersistableUriPermission(
                    uri,
                    Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION,
                )
            }
            customTreeUri = uri.toString()
        }
    }

    SectionCard {
        Text("النسخ الاحتياطي التلقائي للكمبيوتر", style = MaterialTheme.typography.titleMedium)
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            listOf("DCIM/Camera" to "الكاميرا", "Documents" to "المستندات", "Download" to "التنزيلات").forEach { (dir, label) ->
                FilterChip(
                    selected = dir in selectedSources,
                    onClick = {
                        selectedSources = if (dir in selectedSources && selectedSources.size > 1) {
                            selectedSources - dir
                        } else {
                            selectedSources + dir
                        }
                    },
                    label = { Text(label) },
                )
            }
        }
        OutlinedButton(
            onClick = { treePicker.launch(null) },
            modifier = Modifier.fillMaxWidth(),
        ) {
            Text(if (customTreeUri.isBlank()) "اختيار مجلد مخصص (SAF)" else "تم تحديد مجلد مخصص ✓")
        }
        if (folders.isNotEmpty()) {
            LazyRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                items(folders, key = { it.id }) { f ->
                    FilterChip(
                        selected = backupTarget == f.id,
                        onClick = { backupTarget = f.id },
                        label = { Text(f.label, maxLines = 1) },
                    )
                }
            }
        }
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text("عند توفر Wi-Fi فقط", style = MaterialTheme.typography.bodyMedium)
            Switch(checked = backupWifiOnly, onCheckedChange = { backupWifiOnly = it })
        }
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text("تنظيف آمن للصور بعد تأكيد النسخ", style = MaterialTheme.typography.bodyMedium)
            Switch(checked = cleanupAfter, onCheckedChange = { cleanupAfter = it })
        }
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Button(
                onClick = {
                    onScheduleBackup(
                        selectedSources.joinToString(","),
                        backupTarget,
                        backupWifiOnly,
                        customTreeUri,
                        cleanupAfter,
                    )
                },
                enabled = backupTarget.isNotBlank(),
                modifier = Modifier.weight(1f),
            ) {
                Text("جدولة")
            }
            OutlinedButton(
                onClick = onCancelBackup,
                modifier = Modifier.weight(1f),
            ) {
                Text("إيقاف")
            }
        }
    }
}
