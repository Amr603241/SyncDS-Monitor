package com.dataspace.syncds.monitor.ui.screens.issues

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.dataspace.syncds.monitor.R
import com.dataspace.syncds.monitor.ui.components.LtrText
import com.dataspace.syncds.monitor.ui.components.StatusPill
import com.dataspace.syncds.monitor.ui.components.formatBytes
import com.dataspace.syncds.monitor.ui.screens.dashboard.DashboardUiState
import com.dataspace.syncds.monitor.ui.theme.StatusDanger
import com.dataspace.syncds.monitor.ui.theme.StatusWarning

@Composable
fun IssuesScreen(
    uiState: DashboardUiState,
    onFixAllHealth: () -> Unit,
    onResolveConflict: (folderId: String, conflictPath: String, strategy: String) -> Unit,
) {
    var selectedTab by remember { mutableIntStateOf(0) }
    val warnings = uiState.snapshot?.health?.warnings.orEmpty()
    val conflicts = uiState.conflicts
    val activity = uiState.activityItems
    val audit = uiState.auditEntries

    Column(modifier = Modifier.fillMaxSize()) {
        TabRow(selectedTabIndex = selectedTab) {
            Tab(
                selected = selectedTab == 0,
                onClick = { selectedTab = 0 },
                text = { Text("${stringResource(R.string.tab_health)} (${warnings.size})", maxLines = 1) },
            )
            Tab(
                selected = selectedTab == 1,
                onClick = { selectedTab = 1 },
                text = { Text("${stringResource(R.string.conflicts_label)} (${conflicts.size})", maxLines = 1) },
            )
            Tab(
                selected = selectedTab == 2,
                onClick = { selectedTab = 2 },
                text = { Text(stringResource(R.string.tab_activity), maxLines = 1) },
            )
        }

        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            when (selectedTab) {
                0 -> {
                    if ((uiState.snapshot?.health?.autoFixableCount ?: 0) > 0) {
                        item {
                            Button(
                                onClick = onFixAllHealth,
                                enabled = !uiState.fixingHealth,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .heightIn(min = 48.dp),
                            ) {
                                Text(stringResource(R.string.fix_all))
                            }
                        }
                    }
                    if (warnings.isEmpty()) {
                        item {
                            Text(
                                text = stringResource(R.string.no_health_warnings),
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    } else {
                        items(warnings, key = { it.id }) { w ->
                            Card(
                                modifier = Modifier.fillMaxWidth(),
                                shape = RoundedCornerShape(14.dp),
                                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                            ) {
                                Column(
                                    modifier = Modifier.padding(14.dp),
                                    verticalArrangement = Arrangement.spacedBy(6.dp),
                                ) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                    ) {
                                        Text(
                                            text = w.title,
                                            style = MaterialTheme.typography.titleMedium,
                                            modifier = Modifier.weight(1f),
                                        )
                                        StatusPill(
                                            label = w.severity.uppercase(),
                                            tint = if (w.severity == "critical") StatusDanger else StatusWarning,
                                        )
                                    }
                                    if (w.detail.isNotBlank()) {
                                        Text(
                                            text = w.detail,
                                            style = MaterialTheme.typography.bodyMedium,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        )
                                    }
                                }
                            }
                        }
                    }
                }

                1 -> {
                    if (conflicts.isEmpty()) {
                        item {
                            Text(
                                text = stringResource(R.string.no_conflicts),
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    } else {
                        items(conflicts, key = { "${it.folderID}:${it.conflictPath}" }) { c ->
                            Card(
                                modifier = Modifier.fillMaxWidth(),
                                shape = RoundedCornerShape(14.dp),
                                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                                border = BorderStroke(1.dp, StatusWarning.copy(alpha = 0.6f)),
                            ) {
                                Column(
                                    modifier = Modifier.padding(14.dp),
                                    verticalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    Text(
                                        text = c.folderLabel.ifBlank { c.folderID },
                                        style = MaterialTheme.typography.titleMedium,
                                    )
                                    LtrText(
                                        text = c.conflictPath,
                                        maxLines = 2,
                                        style = MaterialTheme.typography.labelMedium,
                                    )
                                    LtrText(
                                        text = "${formatBytes(c.sizeBytes)} • ${c.modifiedAt}",
                                        style = MaterialTheme.typography.labelMedium,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    ) {
                                        OutlinedButton(
                                            onClick = { onResolveConflict(c.folderID, c.conflictPath, "keep_original") },
                                            modifier = Modifier
                                                .weight(1f)
                                                .heightIn(min = 48.dp),
                                        ) {
                                            Text(stringResource(R.string.keep_original), maxLines = 1)
                                        }
                                        Button(
                                            onClick = { onResolveConflict(c.folderID, c.conflictPath, "keep_conflict") },
                                            modifier = Modifier
                                                .weight(1f)
                                                .heightIn(min = 48.dp),
                                        ) {
                                            Text(stringResource(R.string.keep_conflict), maxLines = 1)
                                        }
                                    }
                                }
                            }
                        }
                    }
                }

                else -> {
                    items(activity) { act ->
                        Card(
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(12.dp),
                            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                        ) {
                            Column(modifier = Modifier.padding(12.dp)) {
                                Text(text = act.message.ifBlank { act.type }, style = MaterialTheme.typography.bodyMedium)
                                LtrText(
                                    text = act.time,
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                    }
                    items(audit) { au ->
                        Card(
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(12.dp),
                            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                        ) {
                            Column(modifier = Modifier.padding(12.dp)) {
                                Text(text = "${au.action} (${au.outcome})", style = MaterialTheme.typography.labelMedium)
                                LtrText(
                                    text = "${au.target} • ${au.timestamp}",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}
