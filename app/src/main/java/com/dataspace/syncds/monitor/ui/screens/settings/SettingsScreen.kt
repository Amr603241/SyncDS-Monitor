package com.dataspace.syncds.monitor.ui.screens.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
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
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import com.dataspace.syncds.monitor.BuildConfig
import com.dataspace.syncds.monitor.core.network.EndpointProbeResult
import com.dataspace.syncds.monitor.core.security.ThemeMode
import com.dataspace.syncds.monitor.core.update.AppUpdateInfo
import com.dataspace.syncds.monitor.data.local.ServerProfileEntity
import com.dataspace.syncds.monitor.ui.components.DotState
import com.dataspace.syncds.monitor.ui.components.LiveStatusDot
import com.dataspace.syncds.monitor.ui.components.LtrText
import com.dataspace.syncds.monitor.ui.components.SectionCard

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SettingsScreen(
    servers: List<ServerProfileEntity>,
    probeResults: Map<String, List<EndpointProbeResult>>,
    actionBusy: Boolean,
    themeMode: ThemeMode,
    updateInfo: AppUpdateInfo?,
    updateProgress: Float?,
    onSelectServer: (String) -> Unit,
    onProbeServer: (String) -> Unit,
    onRefreshServer: (String) -> Unit,
    onSaveWanUrl: (String, String) -> Unit,
    onConfigurePersistentTunnel: (String, String) -> Unit,
    onDeleteServer: (String) -> Unit,
    onAddServer: () -> Unit,
    onRestartPcService: () -> Unit,
    onCheckUpdates: () -> Unit,
    onInstallUpdate: () -> Unit,
    onOpenUpdateBrowser: () -> Unit,
    onThemeChange: (ThemeMode) -> Unit,
    onGetRecoveryKey: (() -> String)? = null,
    onRotateRecoveryKey: (() -> String)? = null,
    onExportVault: ((android.net.Uri) -> Unit)? = null,
    onImportVault: ((String, android.net.Uri) -> Unit)? = null,
) {
    var pendingDeleteId by remember { mutableStateOf<String?>(null) }
    var revealedRecoveryKey by remember { mutableStateOf<String?>(null) }
    var importKeyInput by remember { mutableStateOf("") }
    var pendingImportUri by remember { mutableStateOf<android.net.Uri?>(null) }
    val ctx = androidx.compose.ui.platform.LocalContext.current

    val exportLauncher = androidx.activity.compose.rememberLauncherForActivityResult(
        androidx.activity.result.contract.ActivityResultContracts.CreateDocument("application/octet-stream"),
    ) { uri ->
        if (uri != null) onExportVault?.invoke(uri)
    }
    val importLauncher = androidx.activity.compose.rememberLauncherForActivityResult(
        androidx.activity.result.contract.ActivityResultContracts.OpenDocument(),
    ) { uri ->
        if (uri != null) pendingImportUri = uri
    }

    if (pendingImportUri != null) {
        AlertDialog(
            onDismissRequest = { pendingImportUri = null },
            title = { Text("استيراد الخزنة المشفرة (.syncds-vault)") },
            text = {
                OutlinedTextField(
                    value = importKeyInput,
                    onValueChange = { importKeyInput = it },
                    label = { Text("مفتاح الاسترداد (Recovery Key)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    val u = pendingImportUri
                    pendingImportUri = null
                    if (u != null && importKeyInput.isNotBlank()) {
                        onImportVault?.invoke(importKeyInput.trim(), u)
                    }
                }) { Text("استيراد") }
            },
            dismissButton = {
                TextButton(onClick = { pendingImportUri = null }) { Text("إلغاء") }
            },
        )
    }

    if (pendingDeleteId != null) {
        AlertDialog(
            onDismissRequest = { pendingDeleteId = null },
            title = { Text("تأكيد حذف الخادم") },
            text = { Text("سيتم حذف بيانات الخادم ومفاتيح API الخاصة به من هذا الجهاز.") },
            confirmButton = {
                TextButton(onClick = {
                    val target = pendingDeleteId
                    pendingDeleteId = null
                    if (target != null) onDeleteServer(target)
                }) { Text("حذف") }
            },
            dismissButton = {
                TextButton(onClick = { pendingDeleteId = null }) { Text("إلغاء") }
            },
        )
    }
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text("الخوادم المحفوظة", style = MaterialTheme.typography.titleMedium)
                Button(onClick = onAddServer) { Text("إضافة خادم") }
            }
        }

        items(servers, key = { it.id }) { srv ->
            var editingWan by remember(srv.id, srv.wanUrls, srv.wanUrl) {
                mutableStateOf(srv.wanUrls.ifBlank { srv.wanUrl })
            }
            var tunnelToken by remember(srv.id) { mutableStateOf("") }
            var namedDomain by remember(srv.id) { mutableStateOf("") }
            SectionCard {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            LiveStatusDot(state = if (srv.isActive) DotState.HEALTHY else DotState.MUTED)
                            Text(srv.name, style = MaterialTheme.typography.titleMedium)
                        }
                        if (srv.lanUrl.isNotBlank()) {
                            LtrText("LAN: ${srv.lanUrl}", style = MaterialTheme.typography.bodySmall)
                        }
                    }
                    if (srv.isActive) {
                        Text("نشط", color = MaterialTheme.colorScheme.primary)
                    } else {
                        TextButton(onClick = { onSelectServer(srv.id) }) { Text("تفعيل") }
                    }
                }
                CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                    OutlinedTextField(
                        value = editingWan,
                        onValueChange = { editingWan = it },
                        label = { Text("رابط النفق الخارجي (WAN / Tunnel)") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
                FlowRow(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    OutlinedButton(
                        onClick = { onProbeServer(srv.id) },
                        enabled = !actionBusy,
                    ) {
                        Text("اختبار الاتصال", maxLines = 1)
                    }
                    OutlinedButton(
                        onClick = { onRefreshServer(srv.id) },
                    ) {
                        Text("تحديث البيانات", maxLines = 1)
                    }
                    OutlinedButton(
                        onClick = { onSaveWanUrl(srv.id, editingWan) },
                    ) {
                        Text("حفظ", maxLines = 1)
                    }
                    OutlinedButton(
                        onClick = { pendingDeleteId = srv.id },
                    ) {
                        Text("حذف", maxLines = 1)
                    }
                }
                probeResults[srv.id]?.forEach { probe ->
                    val statusColor = if (probe.reachable) MaterialTheme.colorScheme.secondary else MaterialTheme.colorScheme.error
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        LtrText(probe.url, style = MaterialTheme.typography.labelSmall, modifier = Modifier.weight(1f))
                        Text(
                            text = if (probe.reachable) "✓ ${probe.detail}" else "✗ ${probe.detail}",
                            color = statusColor,
                            style = MaterialTheme.typography.labelSmall,
                        )
                    }
                }
                if (srv.isActive) {
                    Text(
                        text = "تثبيت عنوان خارجي دائم (EasyTier / Cloudflare Token)",
                        style = MaterialTheme.typography.labelMedium,
                    )
                    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                        OutlinedTextField(
                            value = namedDomain,
                            onValueChange = { namedDomain = it },
                            label = { Text("الرابط الدائم (مثال https://sync.domain.com أو EasyTier)") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth(),
                        )
                        OutlinedTextField(
                            value = tunnelToken,
                            onValueChange = { tunnelToken = it },
                            label = { Text("Cloudflare Tunnel Token (اختياري)") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                    Button(
                        onClick = { onConfigurePersistentTunnel(tunnelToken, namedDomain) },
                        enabled = tunnelToken.isNotBlank() || namedDomain.isNotBlank(),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text("تفعيل النفق الدائم على الحاسوب")
                    }
                }
            }
        }

        item {
            SectionCard {
                Text("التحديث التلقائي (v${BuildConfig.VERSION_NAME})", style = MaterialTheme.typography.titleMedium)
                if (updateProgress != null) {
                    LinearProgressIndicator(progress = { updateProgress }, modifier = Modifier.fillMaxWidth())
                }
                if (updateInfo != null) {
                    Text("إصدار جديد متاح: v${updateInfo.latestVersion}")
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Button(
                            onClick = onInstallUpdate,
                            enabled = updateProgress == null,
                            modifier = Modifier.weight(1f),
                        ) {
                            Text("تنزيل وتثبيت")
                        }
                        OutlinedButton(
                            onClick = onOpenUpdateBrowser,
                            modifier = Modifier.weight(1f),
                        ) {
                            Text("صفحة الإصدار")
                        }
                    }
                } else {
                    OutlinedButton(
                        onClick = onCheckUpdates,
                        enabled = updateProgress == null,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text("فحص التحديثات")
                    }
                }
                OutlinedButton(
                    onClick = onRestartPcService,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text("إعادة تشغيل خدمة Sync DS على الحاسوب")
                }
            }
        }

        if (onGetRecoveryKey != null) {
            item {
                SectionCard {
                    Text("مفتاح الاسترداد الآمن (Recovery Key)", style = MaterialTheme.typography.titleMedium)
                    Text(
                        "يحمي النسخة الاحتياطية لخوادمك ومفاتيحك عند التحديث. يتطلب عرض المفتاح مصادقة البصمة أو قفل الجهاز.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    if (!revealedRecoveryKey.isNullOrBlank()) {
                        LtrText(
                            text = revealedRecoveryKey.orEmpty(),
                            style = MaterialTheme.typography.labelLarge,
                        )
                    }
                    FlowRow(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        OutlinedButton(onClick = {
                            val act = ctx as? androidx.fragment.app.FragmentActivity
                            if (act != null) {
                                com.dataspace.syncds.monitor.core.security.BiometricHelper.authenticate(
                                    activity = act,
                                    title = "تأكيد الهوية",
                                    subtitle = "عرض مفتاح الاسترداد الآمن",
                                    onSuccess = { revealedRecoveryKey = onGetRecoveryKey() },
                                    onError = {},
                                )
                            } else {
                                revealedRecoveryKey = onGetRecoveryKey()
                            }
                        }) {
                            Text(if (revealedRecoveryKey == null) "عرض مفتاح الاسترداد" else "تحديث العرض")
                        }
                        if (onRotateRecoveryKey != null && revealedRecoveryKey != null) {
                            OutlinedButton(onClick = { revealedRecoveryKey = onRotateRecoveryKey() }) {
                                Text("تدوير المفتاح")
                            }
                        }
                        if (onExportVault != null) {
                            OutlinedButton(onClick = { exportLauncher.launch("backup.syncds-vault") }) {
                                Text("تصدير (.syncds-vault)")
                            }
                        }
                        if (onImportVault != null) {
                            OutlinedButton(onClick = { importLauncher.launch(arrayOf("*/*")) }) {
                                Text("استيراد خزنة")
                            }
                        }
                    }
                }
            }
        }

        item {
            SectionCard {
                Text("المظهر", style = MaterialTheme.typography.titleMedium)
                FlowRow(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    listOf(
                        ThemeMode.SYSTEM to "تلقائي",
                        ThemeMode.LIGHT to "فاتح",
                        ThemeMode.DARK to "داكن",
                        ThemeMode.AMOLED to "OLED",
                    ).forEach { (mode, label) ->
                        FilterChip(
                            selected = themeMode == mode,
                            onClick = { onThemeChange(mode) },
                            label = { Text(label) },
                        )
                    }
                }
            }
        }
    }
}
