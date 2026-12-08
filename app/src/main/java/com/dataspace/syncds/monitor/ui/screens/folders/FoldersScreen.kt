package com.dataspace.syncds.monitor.ui.screens.folders

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.dataspace.syncds.monitor.R
import com.dataspace.syncds.monitor.data.remote.DbStatusDto
import com.dataspace.syncds.monitor.data.remote.FolderConfigDto
import com.dataspace.syncds.monitor.ui.components.LtrText
import com.dataspace.syncds.monitor.ui.components.StatusPill
import com.dataspace.syncds.monitor.ui.components.formatBytes
import com.dataspace.syncds.monitor.ui.screens.dashboard.DashboardUiState
import com.dataspace.syncds.monitor.ui.theme.StatusDanger
import com.dataspace.syncds.monitor.ui.theme.StatusSuccess
import com.dataspace.syncds.monitor.ui.theme.StatusWarning

enum class FolderFilter { ALL, SYNCING, OUT_OF_SYNC, PAUSED, VAULT }

@Composable
fun FoldersScreen(
    uiState: DashboardUiState,
    onRescanFolder: (String) -> Unit,
    onTogglePauseFolder: (String, Boolean) -> Unit,
    onBrowseFolder: (String) -> Unit,
) {
    var query by remember { mutableStateOf("") }
    var filter by remember { mutableStateOf(FolderFilter.ALL) }

    val folders = uiState.snapshot?.config?.folders.orEmpty()
    val statuses = uiState.folderStatuses

    val filtered = remember(folders, statuses, query, filter) {
        folders.filter { f ->
            val q = query.trim().lowercase()
            val matchesQuery = q.isEmpty() ||
                f.label.lowercase().contains(q) ||
                f.id.lowercase().contains(q) ||
                f.path.lowercase().contains(q)
            val st = statuses[f.id]
            val matchesFilter = when (filter) {
                FolderFilter.ALL -> true
                FolderFilter.SYNCING -> st?.state == "syncing" || st?.state == "scanning"
                FolderFilter.OUT_OF_SYNC -> (st?.needBytes ?: 0L) > 0L
                FolderFilter.PAUSED -> f.paused
                FolderFilter.VAULT -> f.sensitiveVault
            }
            matchesQuery && matchesFilter
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        OutlinedTextField(
            value = query,
            onValueChange = { query = it },
            leadingIcon = { Icon(Icons.Default.Search, contentDescription = null) },
            placeholder = { Text(stringResource(R.string.search_folders_hint)) },
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
        )

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            FilterChip(
                selected = filter == FolderFilter.ALL,
                onClick = { filter = FolderFilter.ALL },
                label = { Text(stringResource(R.string.filter_all)) },
            )
            FilterChip(
                selected = filter == FolderFilter.SYNCING,
                onClick = { filter = FolderFilter.SYNCING },
                label = { Text(stringResource(R.string.filter_syncing)) },
            )
            FilterChip(
                selected = filter == FolderFilter.OUT_OF_SYNC,
                onClick = { filter = FolderFilter.OUT_OF_SYNC },
                label = { Text(stringResource(R.string.filter_out_of_sync)) },
            )
            FilterChip(
                selected = filter == FolderFilter.PAUSED,
                onClick = { filter = FolderFilter.PAUSED },
                label = { Text(stringResource(R.string.filter_paused)) },
            )
            FilterChip(
                selected = filter == FolderFilter.VAULT,
                onClick = { filter = FolderFilter.VAULT },
                label = { Text(stringResource(R.string.filter_vault)) },
            )
        }

        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            items(filtered, key = { it.id }) { folder ->
                FolderCard(
                    folder = folder,
                    status = statuses[folder.id],
                    onRescan = { onRescanFolder(folder.id) },
                    onTogglePause = { onTogglePauseFolder(folder.id, !folder.paused) },
                    onBrowse = { onBrowseFolder(folder.id) },
                )
            }
        }
    }
}

@Composable
private fun FolderCard(
    folder: FolderConfigDto,
    status: DbStatusDto?,
    onRescan: () -> Unit,
    onTogglePause: () -> Unit,
    onBrowse: () -> Unit,
) {
    val globalBytes = status?.globalBytes ?: 0L
    val needBytes = status?.needBytes ?: 0L
    val pct = if (globalBytes > 0L) {
        ((globalBytes - needBytes).coerceAtLeast(0L).toFloat() / globalBytes.toFloat()).coerceIn(0f, 1f)
    } else {
        1f
    }
    val tint = when {
        folder.paused -> StatusWarning
        needBytes > 0L -> StatusDanger
        else -> StatusSuccess
    }
    val statusText = when {
        folder.paused -> stringResource(R.string.filter_paused)
        status?.state == "syncing" -> stringResource(R.string.filter_syncing)
        needBytes > 0L -> stringResource(R.string.filter_out_of_sync)
        else -> stringResource(R.string.status_up_to_date)
    }

    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(14.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Text(
                            text = folder.label.ifBlank { folder.id },
                            style = MaterialTheme.typography.titleMedium,
                        )
                        if (folder.sensitiveVault) {
                            Icon(
                                Icons.Default.Lock,
                                contentDescription = stringResource(R.string.filter_vault),
                                tint = StatusWarning,
                            )
                        }
                    }
                    LtrText(
                        text = folder.path,
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                StatusPill(label = statusText, tint = tint)
            }

            LinearProgressIndicator(
                progress = { pct },
                modifier = Modifier.fillMaxWidth(),
                color = tint,
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                LtrText(
                    text = "${status?.localFiles ?: 0} files • ${formatBytes(status?.localBytes ?: 0L)}",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                OutlinedButton(
                    onClick = onBrowse,
                    modifier = Modifier.weight(1f).heightIn(min = 44.dp),
                ) {
                    Icon(Icons.Default.FolderOpen, contentDescription = null)
                    Text(text = " " + stringResource(R.string.browse_files), maxLines = 1)
                }
                OutlinedButton(
                    onClick = onTogglePause,
                    modifier = Modifier.heightIn(min = 44.dp),
                ) {
                    Icon(if (folder.paused) Icons.Default.PlayArrow else Icons.Default.Pause, contentDescription = null)
                }
                OutlinedButton(
                    onClick = onRescan,
                    enabled = !folder.paused,
                    modifier = Modifier.heightIn(min = 44.dp),
                ) {
                    Icon(Icons.Default.Refresh, contentDescription = null)
                }
            }
        }
    }
}
