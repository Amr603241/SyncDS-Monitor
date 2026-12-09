package com.dataspace.syncds.monitor.ui.screens.connect

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ContentPaste
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.QrCodeScanner
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import com.dataspace.syncds.monitor.ui.components.LtrText
import com.dataspace.syncds.monitor.ui.components.QrScannerDialog
import com.dataspace.syncds.monitor.ui.components.SectionCard

@Composable
fun ConnectScreen(
    initialInvite: String? = null,
    onConnected: () -> Unit,
    viewModel: ConnectViewModel = hiltViewModel(),
) {
    val state by viewModel.uiState.collectAsState()
    var showQr by remember { mutableStateOf(false) }
    var showManual by remember { mutableStateOf(false) }
    @Suppress("DEPRECATION")
    val clipboard = LocalClipboardManager.current
    var detectedClipInvite by remember { mutableStateOf<String?>(null) }

    val notifPermLauncher = androidx.activity.compose.rememberLauncherForActivityResult(
        androidx.activity.result.contract.ActivityResultContracts.RequestPermission(),
    ) { }

    LaunchedEffect(Unit) {
        if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.TIRAMISU) {
            notifPermLauncher.launch(android.Manifest.permission.POST_NOTIFICATIONS)
        }
    }

    LaunchedEffect(initialInvite) {
        if (!initialInvite.isNullOrBlank()) {
            viewModel.applyInvitePayload(initialInvite)
        }
    }

    LaunchedEffect(state.connected) {
        if (state.connected) onConnected()
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .statusBarsPadding()
            .navigationBarsPadding()
            .imePadding()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp, vertical = 16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Text(
            text = "ربط خادم Sync DS",
            style = MaterialTheme.typography.headlineSmall,
        )

        if (!detectedClipInvite.isNullOrBlank()) {
            SectionCard {
                Text("تم اكتشاف دعوة جاهزة في الحافظة", style = MaterialTheme.typography.titleSmall)
                Button(
                    onClick = {
                        val inv = detectedClipInvite.orEmpty()
                        detectedClipInvite = null
                        viewModel.applyInvitePayload(inv)
                    },
                    enabled = !state.busy,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text("اضغط للربط الآن")
                }
            }
        }

        // Action 1 & 2: Scan QR + Paste STINV1 Invite
        SectionCard {
            Text("ربط فوري بضغطة واحدة", style = MaterialTheme.typography.titleMedium)
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Button(
                    onClick = { showQr = true },
                    enabled = !state.busy,
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 48.dp),
                ) {
                    Icon(Icons.Default.QrCodeScanner, contentDescription = null)
                    Text(" مسح QR من الويندوز", maxLines = 1)
                }
                OutlinedButton(
                    onClick = {
                        val text = clipboard.getText()?.text
                        if (!text.isNullOrBlank()) viewModel.applyInvitePayload(text)
                    },
                    enabled = !state.busy,
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 48.dp),
                ) {
                    Icon(Icons.Default.ContentPaste, contentDescription = null)
                    Text(" لصق دعوة STINV1", maxLines = 1)
                }
            }
        }

        // Action 3: 6-Digit PIN + Auto LAN + Optional WAN Tunnel
        SectionCard {
            Text("الاقتران برمز 6 أرقام", style = MaterialTheme.typography.titleMedium)
            CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                OutlinedTextField(
                    value = state.pin,
                    onValueChange = viewModel::updatePin,
                    placeholder = {
                        Text("123456", modifier = Modifier.fillMaxWidth(), textAlign = TextAlign.Center)
                    },
                    textStyle = MaterialTheme.typography.headlineMedium.copy(textAlign = TextAlign.Center),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
            if (state.discovered.isEmpty()) {
                CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                    OutlinedTextField(
                        value = state.wanUrl,
                        onValueChange = viewModel::updateWanUrl,
                        label = { Text("رابط النفق الخارجي (Cloudflare / EasyTier)") },
                        placeholder = { Text("https://xxx.trycloudflare.com") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            } else {
                LtrText(
                    text = "تم اكتشاف الخادم محلياً: ${state.discovered.first().url}",
                    color = MaterialTheme.colorScheme.secondary,
                    style = MaterialTheme.typography.bodySmall,
                )
            }
            Button(
                onClick = { viewModel.connectWithPin() },
                enabled = !state.busy && state.pin.length == 6,
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 48.dp),
            ) {
                if (state.busy) {
                    CircularProgressIndicator(modifier = Modifier.size(20.dp), strokeWidth = 2.dp)
                } else {
                    Text("اقتران فوري")
                }
            }
        }

        if (!state.error.isNullOrBlank()) {
            Card(
                modifier = Modifier.fillMaxWidth(),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer),
            ) {
                Column(
                    modifier = Modifier.padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text(state.error.orEmpty(), color = MaterialTheme.colorScheme.onErrorContainer)
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        OutlinedButton(
                            onClick = { viewModel.scanLan() },
                            enabled = !state.busy,
                            modifier = Modifier.weight(1f),
                        ) {
                            Icon(Icons.Default.Refresh, contentDescription = null)
                            Text(" إعادة المحاولة", maxLines = 1)
                        }
                        OutlinedButton(
                            onClick = {
                                if (state.wanUrl.isNotBlank() && state.pin.length == 6) {
                                    viewModel.connectWithPin()
                                } else {
                                    showManual = true
                                }
                            },
                            enabled = !state.busy,
                            modifier = Modifier.weight(1f),
                        ) {
                            Text("عبر النفق الخارجي", maxLines = 1)
                        }
                    }
                }
            }
        }

        TextButton(onClick = { showManual = !showManual }, modifier = Modifier.fillMaxWidth()) {
            Text("ربط يدوي متقدم")
            Icon(if (showManual) Icons.Default.ExpandLess else Icons.Default.ExpandMore, contentDescription = null)
        }

        AnimatedVisibility(visible = showManual) {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(
                    value = state.serverName,
                    onValueChange = viewModel::updateServerName,
                    label = { Text("اسم الخادم") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                    OutlinedTextField(
                        value = state.lanUrl,
                        onValueChange = viewModel::updateLanUrl,
                        label = { Text("عنوان LAN (مثال http://192.168.8.101:8384)") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    OutlinedTextField(
                        value = state.wanUrl,
                        onValueChange = viewModel::updateWanUrl,
                        label = { Text("عنوان WAN / Tunnel") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    OutlinedTextField(
                        value = state.apiKey,
                        onValueChange = viewModel::updateApiKey,
                        label = { Text("مفتاح API") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
                Button(
                    onClick = { viewModel.connectManual() },
                    enabled = !state.busy,
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp),
                ) {
                    Text("اتصال وحفظ")
                }
            }
        }
    }

    if (showQr) {
        QrScannerDialog(
            onScanned = { raw ->
                showQr = false
                viewModel.applyInvitePayload(raw)
            },
            onDismiss = { showQr = false },
        )
    }

    state.pendingCert?.let { cert ->
        AlertDialog(
            onDismissRequest = viewModel::dismissCertPrompt,
            title = { Text("تأكيد شهادة الأمان (TOFU)") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(cert.subject)
                    LtrText(text = "SHA-256: ${cert.fingerprint}", maxLines = 3)
                }
            },
            confirmButton = {
                Button(onClick = {
                    if (cert.retryPin) viewModel.connectWithPin(cert.fingerprint)
                    else viewModel.connectManual(cert.fingerprint)
                }) {
                    Text("وثوق واتصال")
                }
            },
            dismissButton = {
                TextButton(onClick = viewModel::dismissCertPrompt) { Text("إلغاء") }
            },
        )
    }
}
