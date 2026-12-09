package com.dataspace.syncds.monitor.ui.screens.dashboard

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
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
                        val (label, bg, fg) = when (activePath) {
                            PathKind.LAN -> Triple("متصل محلياً LAN", MaterialTheme.colorScheme.primaryContainer, MaterialTheme.colorScheme.onPrimaryContainer)
                            PathKind.WAN -> Triple("متصل عن بُعد WAN", MaterialTheme.colorScheme.surfaceVariant, MaterialTheme.colorScheme.onSurfaceVariant)
                            null -> Triple("بانتظار الاتصال", MaterialTheme.colorScheme.errorContainer, MaterialTheme.colorScheme.onErrorContainer)
                        }
                        StatusPill(text = label, containerColor = bg, contentColor = fg)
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
                        Text(" طبيب الاتصال")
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
                    Text(
                        text = "حجم البيانات المتبادلة",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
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
