package com.dataspace.syncds.monitor.ui.screens.folders

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.InsertDriveFile
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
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
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.unit.dp
import com.dataspace.syncds.monitor.R
import com.dataspace.syncds.monitor.ui.components.LtrText
import com.dataspace.syncds.monitor.ui.components.formatBytes
import com.dataspace.syncds.monitor.ui.screens.dashboard.DashboardUiState

@Composable
fun FileBrowserScreen(
    folderId: String,
    uiState: DashboardUiState,
    onBrowse: (folderId: String, prefix: String) -> Unit,
    onDownloadFile: (folderId: String, relPath: String, fileName: String) -> Unit,
    onCreateShareLink: (folderId: String, relPath: String, ttlMinutes: Int, password: String) -> Unit,
    onClearShareLink: () -> Unit,
    onBack: () -> Unit,
) {
    var query by remember { mutableStateOf("") }
    var shareTargetPath by remember { mutableStateOf<String?>(null) }
    var sharePassword by remember { mutableStateOf("") }
    val clipboard = LocalClipboardManager.current

    LaunchedEffect(folderId) {
        onBrowse(folderId, "")
    }

    val filtered = remember(uiState.browseEntries, query) {
        val q = query.trim().lowercase()
        uiState.browseEntries.filter { q.isEmpty() || it.name.lowercase().contains(q) }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            IconButton(
                onClick = {
                    val cur = uiState.browsePrefix.trimEnd('/')
                    if (cur.isEmpty()) {
                        onBack()
                    } else {
                        val parent = cur.substringBeforeLast('/', "")
                        onBrowse(folderId, if (parent.isEmpty()) "" else "$parent/")
                    }
                },
            ) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = null)
            }
            Column(modifier = Modifier.weight(1f)) {
                Text(text = folderId, style = MaterialTheme.typography.titleMedium)
                LtrText(
                    text = "/" + uiState.browsePrefix.trimEnd('/'),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }

        OutlinedTextField(
            value = query,
            onValueChange = { query = it },
            leadingIcon = { Icon(Icons.Default.Search, contentDescription = null) },
            placeholder = { Text(stringResource(R.string.search_hint)) },
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
        )

        if (uiState.browseBusy) {
            LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
        }

        if (!uiState.actionError.isNullOrBlank()) {
            Text(
                text = uiState.actionError,
                color = MaterialTheme.colorScheme.error,
                style = MaterialTheme.typography.bodySmall,
            )
        }

        LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            items(filtered, key = { "${it.type}:${it.name}" }) { entry ->
                val isDir = entry.type.equals("directory", ignoreCase = true)
                val fullRel = uiState.browsePrefix.trimEnd('/').let { p ->
                    if (p.isEmpty()) entry.name else "$p/${entry.name}"
                }
                Card(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable(enabled = isDir) {
                            onBrowse(folderId, "$fullRel/")
                        },
                    shape = RoundedCornerShape(12.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Icon(
                            imageVector = if (isDir) Icons.Default.Folder else Icons.AutoMirrored.Filled.InsertDriveFile,
                            contentDescription = null,
                            tint = if (isDir) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Column(modifier = Modifier.weight(1f)) {
                            LtrText(text = entry.name, style = MaterialTheme.typography.bodyMedium)
                            if (!isDir) {
                                Text(
                                    text = formatBytes(entry.size),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                        if (!isDir) {
                            IconButton(onClick = { onDownloadFile(folderId, fullRel, entry.name) }) {
                                Icon(Icons.Default.Download, contentDescription = stringResource(R.string.download_file))
                            }
                            IconButton(onClick = { shareTargetPath = fullRel }) {
                                Icon(Icons.Default.Share, contentDescription = stringResource(R.string.share_link))
                            }
                        }
                    }
                }
            }
        }
    }

    shareTargetPath?.let { relPath ->
        AlertDialog(
            onDismissRequest = { shareTargetPath = null },
            title = { Text(stringResource(R.string.share_link)) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    LtrText(text = relPath, style = MaterialTheme.typography.labelMedium)
                    OutlinedTextField(
                        value = sharePassword,
                        onValueChange = { sharePassword = it },
                        label = { Text(stringResource(R.string.share_password_optional)) },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        onCreateShareLink(folderId, relPath, 60, sharePassword)
                        shareTargetPath = null
                        sharePassword = ""
                    },
                ) {
                    Text(stringResource(R.string.generate_share_link))
                }
            },
            dismissButton = {
                TextButton(onClick = { shareTargetPath = null }) {
                    Text(stringResource(R.string.cancel))
                }
            },
        )
    }

    uiState.generatedShareUrl?.let { url ->
        AlertDialog(
            onDismissRequest = onClearShareLink,
            title = { Text(stringResource(R.string.share_link_ready)) },
            text = {
                LtrText(text = url, maxLines = 4, style = MaterialTheme.typography.bodySmall)
            },
            confirmButton = {
                Button(
                    onClick = {
                        clipboard.setText(AnnotatedString(url))
                        onClearShareLink()
                    },
                ) {
                    Text(stringResource(R.string.copy_link))
                }
            },
            dismissButton = {
                OutlinedButton(onClick = onClearShareLink) {
                    Text(stringResource(R.string.cancel))
                }
            },
        )
    }
}
