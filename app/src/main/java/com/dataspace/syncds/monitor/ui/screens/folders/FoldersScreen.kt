package com.dataspace.syncds.monitor.ui.screens.folders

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
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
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
    onBrowse: (String, String) -> Unit,
    onCloseBrowser: () -> Unit,
    onDownloadFile: (String, String) -> Unit,
    onShareFile: (String, String, (String) -> Unit) -> Unit,
) {
    @Suppress("DEPRECATION")
    val clipboard = LocalClipboardManager.current

    if (folders.isEmpty()) {
        Column(
            modifier = Modifier.fillMaxSize(),
            verticalArrangement = Arrangement.Center,
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text("لا توجد مجلدات مشتركة", color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    } else {
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            items(folders, key = { it.id }) { folder ->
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
                            }
                            LtrText(
                                text = folder.path,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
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
                            Text("تصفح")
                        }
                        OutlinedButton(onClick = { onRescan(folder.id) }, modifier = Modifier.weight(1f)) {
                            Text("فحص")
                        }
                        OutlinedButton(
                            onClick = { onTogglePause(folder.id, !folder.paused) },
                            modifier = Modifier.weight(1f),
                        ) {
                            Text(if (folder.paused) "استئناف" else "إيقاف")
                        }
                    }
                }
            }
        }
    }

    if (browsingFolderId != null) {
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
                    )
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
                LazyColumn(
                    modifier = Modifier.fillMaxWidth(),
                    contentPadding = PaddingValues(bottom = 24.dp),
                ) {
                    items(browseEntries, key = { it.name + it.type }) { entry ->
                        val isDir = entry.type.contains("DIRECTORY", ignoreCase = true)
                        val relPath = if (browsingPrefix.isBlank()) entry.name else "$browsingPrefix${entry.name}"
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
                                IconButton(onClick = { onDownloadFile(browsingFolderId, relPath) }) {
                                    Icon(Icons.Default.Download, contentDescription = "تنزيل")
                                }
                                IconButton(onClick = {
                                    onShareFile(browsingFolderId, relPath) { link ->
                                        clipboard.setText(AnnotatedString(link))
                                    }
                                }) {
                                    Icon(Icons.Default.Share, contentDescription = "مشاركة")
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
