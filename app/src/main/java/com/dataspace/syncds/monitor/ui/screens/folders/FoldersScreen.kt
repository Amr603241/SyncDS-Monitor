package com.dataspace.syncds.monitor.ui.screens.folders

import android.content.Intent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CloudDownload
import androidx.compose.material.icons.filled.CloudOff
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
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
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import com.dataspace.syncds.monitor.data.remote.BrowseEntryDto
import com.dataspace.syncds.monitor.data.repository.FolderItem
import com.dataspace.syncds.monitor.ui.components.DotState
import com.dataspace.syncds.monitor.ui.components.LiveStatusDot
import com.dataspace.syncds.monitor.ui.components.LtrText
import com.dataspace.syncds.monitor.ui.components.SectionCard
import com.dataspace.syncds.monitor.ui.components.StatusPill
import com.dataspace.syncds.monitor.ui.components.formatBytes

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun FoldersScreen(
    folders: List<FolderItem>,
    browsingFolderId: String?,
    browsingPrefix: String,
    browseEntries: List<BrowseEntryDto>,
    browseBusy: Boolean,
    onRescan: (String) -> Unit,
    onTogglePause: (String, Boolean) -> Unit,
    onAddFolder: (String, String, String) -> Unit,
    onBrowse: (String, String) -> Unit,
    onCloseBrowser: () -> Unit,
    onDownloadFile: (String, String) -> Unit,
    onUploadFile: (String, String, android.net.Uri) -> Unit,
    onHydrateFile: (String, String) -> Unit,
    onDehydrateFile: (String, String) -> Unit,
    onShareFile: (String, String, String, (String) -> Unit) -> Unit,
    onScheduleBackup: (String, String, Boolean) -> Unit,
    onCancelBackup: () -> Unit,
    versions: List<com.dataspace.syncds.monitor.data.remote.StVersionEntryDto> = emptyList(),
    scheduler: com.dataspace.syncds.monitor.data.remote.SchedulerResponseDto? = null,
    folderEncryption: Map<String, com.dataspace.syncds.monitor.data.remote.FolderEncryptionStatusDto> = emptyMap(),
    onLoadVersions: (String) -> Unit = {},
    onRestoreVersion: (String, String) -> Unit = { _, _ -> },
    onSaveScheduler: (com.dataspace.syncds.monitor.data.remote.SyncScheduleConfigDto) -> Unit = {},
    onLoadEncryption: () -> Unit = {},
    onSetFolderEncryption: (String, String, String, Boolean?) -> Unit = { _, _, _, _ -> },
) {
    @Suppress("DEPRECATION")
    val clipboard = LocalClipboardManager.current
    val context = LocalContext.current
    var showAddFolder by remember { mutableStateOf(false) }
    var shareTarget by remember { mutableStateOf<Pair<String, String>?>(null) }
    var encryptingFolderId by remember { mutableStateOf<String?>(null) }
    var encPassword by remember { mutableStateOf("") }
    var encDeviceId by remember { mutableStateOf("") }
    var encUntrusted by remember { mutableStateOf(true) }

    androidx.compose.runtime.LaunchedEffect(Unit) {
        onLoadEncryption()
    }
    var selectedSources by remember { mutableStateOf(setOf("DCIM/Camera")) }
    val backupSource = selectedSources.joinToString(",")
    var backupTarget by remember(folders) { mutableStateOf(folders.firstOrNull()?.id.orEmpty()) }
    var backupWifiOnly by remember { mutableStateOf(true) }
    var showVersionsTab by remember { mutableStateOf(false) }
    var schedEnabled by remember(scheduler) { mutableStateOf(scheduler?.schedule?.enabled == true) }
    var schedStart by remember(scheduler) { mutableStateOf(scheduler?.schedule?.quietStart ?: "23:00") }
    var schedEnd by remember(scheduler) { mutableStateOf(scheduler?.schedule?.quietEnd ?: "07:00") }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item {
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
                if (folders.isNotEmpty()) {
                    androidx.compose.foundation.lazy.LazyRow(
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
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Button(
                        onClick = { onScheduleBackup(backupSource, backupTarget, backupWifiOnly) },
                        enabled = backupTarget.isNotBlank(),
                        modifier = Modifier.weight(1f),
                    ) {
                        Text("تفعيل الجدولة")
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
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text("المجلدات (${folders.size})", style = MaterialTheme.typography.titleMedium)
                Button(onClick = { showAddFolder = true }) { Text("إضافة مجلد") }
            }
        }

        if (folders.isEmpty()) {
            item {
                SectionCard {
                    Text("لا توجد مجلدات مشتركة", color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        } else {
            item {
            SectionCard {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text("جدولة المزامنة الذكية", style = MaterialTheme.typography.titleMedium)
                    Switch(checked = schedEnabled, onCheckedChange = { schedEnabled = it })
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    OutlinedTextField(
                        value = schedStart,
                        onValueChange = { schedStart = it },
                        label = { Text("بدء الهدوء") },
                        singleLine = true,
                        modifier = Modifier.weight(1f),
                    )
                    OutlinedTextField(
                        value = schedEnd,
                        onValueChange = { schedEnd = it },
                        label = { Text("نهاية الهدوء") },
                        singleLine = true,
                        modifier = Modifier.weight(1f),
                    )
                }
                Button(
                    onClick = {
                        onSaveScheduler(
                            com.dataspace.syncds.monitor.data.remote.SyncScheduleConfigDto(
                                enabled = schedEnabled,
                                quietStart = schedStart,
                                quietEnd = schedEnd,
                            ),
                        )
                    },
                    modifier = Modifier.fillMaxWidth(),
                ) { Text("حفظ الجدولة") }
            }
        }

        items(folders, key = { it.id }) { folder ->
                val encInfo = folderEncryption[folder.id]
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
                                        folder.paused -> DotState.MUTED
                                        folder.errors > 0 -> DotState.WARN
                                        folder.state == "syncing" -> DotState.ACTIVE
                                        else -> DotState.HEALTHY
                                    },
                                )
                                Text(folder.label, style = MaterialTheme.typography.titleMedium)
                                if (encInfo?.isEncrypted == true) {
                                    StatusPill(
                                        text = "مشفر E2EE",
                                        containerColor = MaterialTheme.colorScheme.secondaryContainer,
                                        contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
                                    )
                                }
                            }
                            LtrText(
                                text = folder.path,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            encInfo?.devices?.firstOrNull { it.passwordToken.isNotBlank() }?.let { tokDev ->
                                LtrText(
                                    text = "Token: ${tokDev.passwordToken.take(16)}...",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                        StatusPill(
                            text = "${folder.inSyncPct}%",
                            containerColor = MaterialTheme.colorScheme.primaryContainer,
                            contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                        )
                    }
                    LinearProgressIndicator(
                        progress = { folder.inSyncPct / 100f },
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        OutlinedButton(onClick = { onBrowse(folder.id, "") }, modifier = Modifier.weight(1f)) {
                            Text("تصفح", maxLines = 1)
                        }
                        OutlinedButton(onClick = { onRescan(folder.id) }, modifier = Modifier.weight(1f)) {
                            Text("فحص", maxLines = 1)
                        }
                        OutlinedButton(
                            onClick = { onTogglePause(folder.id, !folder.paused) },
                            modifier = Modifier.weight(1f),
                        ) {
                            Text(if (folder.paused) "استئناف" else "إيقاف", maxLines = 1)
                        }
                    }
                    OutlinedButton(
                        onClick = {
                            val act = context as? androidx.fragment.app.FragmentActivity
                            val openDialog = {
                                encDeviceId = encInfo?.devices?.firstOrNull()?.deviceID.orEmpty()
                                encPassword = ""
                                encUntrusted = encInfo?.devices?.firstOrNull()?.untrusted ?: true
                                encryptingFolderId = folder.id
                            }
                            if (act != null) {
                                com.dataspace.syncds.monitor.core.security.BiometricHelper.authenticate(
                                    activity = act,
                                    title = "إدارة تشفير المجلد",
                                    subtitle = "تأكيد الهوية لتعديل مفاتيح E2EE",
                                    onSuccess = openDialog,
                                    onError = {},
                                )
                            } else {
                                openDialog()
                            }
                        },
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text("إدارة التشفير (E2EE)")
                    }
                }
            }
        }
    }

    if (encryptingFolderId != null) {
        val fId = encryptingFolderId!!
        AlertDialog(
            onDismissRequest = { encryptingFolderId = null },
            title = { Text("تشفير المجلد ($fId)") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = encDeviceId,
                        onValueChange = { encDeviceId = it },
                        label = { Text("معرّف الجهاز البعيد (Device ID)") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    OutlinedTextField(
                        value = encPassword,
                        onValueChange = { encPassword = it },
                        label = { Text("كلمة مرور التشفير (12+ محرفاً)") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    TextButton(onClick = {
                        encPassword = com.dataspace.syncds.monitor.core.security.SyncDsCrypto.generateStrongE2eePassword(24)
                    }) { Text("توليد مفتاح قوي تلقائياً") }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text("جهاز غير موثوق (Untrusted)")
                        Switch(checked = encUntrusted, onCheckedChange = { encUntrusted = it })
                    }
                }
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        encryptingFolderId = null
                        onSetFolderEncryption(fId, encDeviceId.trim(), encPassword, encUntrusted)
                    },
                    enabled = encPassword.length >= 12,
                ) { Text("حفظ التشفير") }
            },
            dismissButton = {
                TextButton(onClick = { encryptingFolderId = null }) { Text("إلغاء") }
            },
        )
    }

    if (browsingFolderId != null) {
        val uploadPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
            if (uri != null) {
                onUploadFile(browsingFolderId, browsingPrefix, uri)
            }
        }
        ModalBottomSheet(onDismissRequest = onCloseBrowser) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = browsingPrefix.ifBlank { "جذر المجلد" },
                        style = MaterialTheme.typography.titleMedium,
                        modifier = Modifier.weight(1f),
                    )
                    TextButton(onClick = {
                        showVersionsTab = !showVersionsTab
                        if (showVersionsTab) onLoadVersions(browsingFolderId)
                    }) {
                        Text(if (showVersionsTab) "الملفات" else "الإصدارات")
                    }
                    TextButton(onClick = { uploadPicker.launch(arrayOf("*/*")) }, enabled = !browseBusy) {
                        Text("رفع ملف للحاسوب")
                    }
                    if (browsingPrefix.isNotBlank()) {
                        val parent = browsingPrefix.trimEnd('/').substringBeforeLast('/', "")
                        TextButton(onClick = {
                            onBrowse(browsingFolderId, if (parent.isBlank()) "" else "$parent/")
                        }) {
                            Text("أعلى")
                        }
                    }
                }
                if (browseBusy) {
                    LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                }
                if (!browseBusy && browseEntries.isEmpty()) {
                    Text(
                        "هذا المجلد فارغ.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(vertical = 24.dp),
                    )
                }
                if (showVersionsTab) {
                    if (!browseBusy && versions.isEmpty()) {
                        Text(
                            "لا توجد نسخ سابقة (.stversions) لهذا المجلد.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(vertical = 24.dp),
                        )
                    } else {
                        LazyColumn(
                            modifier = Modifier.fillMaxWidth(),
                            contentPadding = PaddingValues(bottom = 24.dp),
                        ) {
                            items(versions, key = { it.versionFile }) { ver ->
                                Row(
                                    modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(ver.relativePath, style = MaterialTheme.typography.bodyMedium)
                                        Text(
                                            "${formatBytes(ver.size)} · ${ver.modTime}",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        )
                                    }
                                    TextButton(onClick = { onRestoreVersion(browsingFolderId, ver.versionFile) }) {
                                        Text("استعادة")
                                    }
                                }
                                HorizontalDivider()
                            }
                        }
                    }
                } else {
                LazyColumn(
                    modifier = Modifier.fillMaxWidth(),
                    contentPadding = PaddingValues(bottom = 24.dp),
                ) {
                    items(browseEntries, key = { it.name + it.type }) { entry ->
                        val isDir = entry.type.contains("DIRECTORY", ignoreCase = true)
                        val relPath = if (browsingPrefix.isBlank()) entry.name else "$browsingPrefix${entry.name}"
                        var menuOpen by remember(entry.name) { mutableStateOf(false) }
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    if (isDir) onBrowse(browsingFolderId, "$relPath/")
                                    else onDownloadFile(browsingFolderId, relPath)
                                }
                                .padding(vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            if (isDir) {
                                Icon(Icons.Default.Folder, contentDescription = null)
                            }
                            Column(
                                modifier = Modifier
                                    .weight(1f)
                                    .padding(horizontal = 10.dp),
                            ) {
                                Text(entry.name, style = MaterialTheme.typography.bodyMedium)
                                if (!isDir) {
                                    Text(
                                        formatBytes(entry.size),
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                            }
                            if (!isDir) {
                                androidx.compose.foundation.layout.Box {
                                    IconButton(onClick = { menuOpen = true }) {
                                        Icon(androidx.compose.material.icons.Icons.Default.MoreVert, contentDescription = "إجراءات الملف")
                                    }
                                    androidx.compose.material3.DropdownMenu(
                                        expanded = menuOpen,
                                        onDismissRequest = { menuOpen = false },
                                    ) {
                                        androidx.compose.material3.DropdownMenuItem(
                                            text = { Text("تنزيل للهاتف") },
                                            onClick = {
                                                menuOpen = false
                                                onDownloadFile(browsingFolderId, relPath)
                                            },
                                        )
                                        androidx.compose.material3.DropdownMenuItem(
                                            text = { Text("ترطيب على الحاسوب") },
                                            onClick = {
                                                menuOpen = false
                                                onHydrateFile(browsingFolderId, relPath)
                                            },
                                        )
                                        androidx.compose.material3.DropdownMenuItem(
                                            text = { Text("تحرير المساحة") },
                                            onClick = {
                                                menuOpen = false
                                                onDehydrateFile(browsingFolderId, relPath)
                                            },
                                        )
                                        androidx.compose.material3.DropdownMenuItem(
                                            text = { Text("مشاركة رابط مؤقت") },
                                            onClick = {
                                                menuOpen = false
                                                shareTarget = browsingFolderId to relPath
                                            },
                                        )
                                    }
                                }
                            }
                        }
                        HorizontalDivider()
                    }
                }
                }
            }
        }
    }

    shareTarget?.let { (folderId, relPath) ->
        var sharePassword by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { shareTarget = null },
            title = { Text("إنشاء رابط مشاركة مؤقت") },
            text = {
                OutlinedTextField(
                    value = sharePassword,
                    onValueChange = { sharePassword = it },
                    label = { Text("كلمة مرور اختيارية") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
            },
            confirmButton = {
                Button(onClick = {
                    val pwd = sharePassword
                    shareTarget = null
                    onShareFile(folderId, relPath, pwd) { link ->
                        clipboard.setText(AnnotatedString(link))
                        val sendIntent = Intent(Intent.ACTION_SEND).apply {
                            type = "text/plain"
                            putExtra(Intent.EXTRA_TEXT, link)
                            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                        }
                        context.startActivity(Intent.createChooser(sendIntent, "مشاركة الرابط"))
                    }
                }) { Text("نسخ الرابط") }
            },
            dismissButton = {
                TextButton(onClick = { shareTarget = null }) { Text("إلغاء") }
            },
        )
    }

    if (showAddFolder) {
        var fId by remember { mutableStateOf("") }
        var fLabel by remember { mutableStateOf("") }
        var fPath by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { showAddFolder = false },
            title = { Text("إضافة مجلد جديد على الخادم") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(value = fLabel, onValueChange = { fLabel = it }, label = { Text("اسم المجلد") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                        OutlinedTextField(value = fPath, onValueChange = { fPath = it }, label = { Text("المسار على الحاسوب") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                        OutlinedTextField(value = fId, onValueChange = { fId = it }, label = { Text("المعرّف (اختياري)") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                    }
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        val id = fId.ifBlank { fLabel.lowercase().replace(" ", "-") }
                        showAddFolder = false
                        onAddFolder(id, fLabel, fPath)
                    },
                    enabled = fLabel.isNotBlank() && fPath.isNotBlank(),
                ) { Text("إضافة") }
            },
            dismissButton = {
                TextButton(onClick = { showAddFolder = false }) { Text("إلغاء") }
            },
        )
    }
}
