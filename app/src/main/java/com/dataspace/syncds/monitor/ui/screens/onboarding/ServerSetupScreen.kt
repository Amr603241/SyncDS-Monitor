package com.dataspace.syncds.monitor.ui.screens.onboarding

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ContentPaste
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.QrCodeScanner
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.WifiFind
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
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
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import com.dataspace.syncds.monitor.R
import com.dataspace.syncds.monitor.ui.components.LtrText

@Composable
fun ServerSetupScreen(
    onConnected: () -> Unit,
    initialInviteUri: String? = null,
    viewModel: ServerSetupViewModel = hiltViewModel(),
) {
    val state by viewModel.uiState.collectAsState()
    var showQr by remember { mutableStateOf(false) }
    var showManual by remember { mutableStateOf(false) }
    @Suppress("DEPRECATION")
    val clipboard = LocalClipboardManager.current

    LaunchedEffect(initialInviteUri) {
        if (!initialInviteUri.isNullOrBlank()) {
            viewModel.applyQrPayload(initialInviteUri)
        }
    }

    LaunchedEffect(state.connected) {
        if (state.connected) {
            onConnected()
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .statusBarsPadding()
            .navigationBarsPadding()
            .imePadding()
            .verticalScroll(rememberScrollState())
            .padding(start = 20.dp, end = 20.dp, top = 12.dp, bottom = 24.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Text(
            text = stringResource(R.string.server_setup_title),
            style = MaterialTheme.typography.headlineSmall,
        )

        // Card 1: 6-Digit Quick Pair
        Card(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(14.dp),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
        ) {
            Column(
                modifier = Modifier.padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Text(
                    text = stringResource(R.string.quick_pair_pin),
                    style = MaterialTheme.typography.titleMedium,
                )
                CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                    OutlinedTextField(
                        value = state.quickPin,
                        onValueChange = viewModel::updateQuickPin,
                        placeholder = {
                            Text(
                                text = "123456",
                                modifier = Modifier.fillMaxWidth(),
                                textAlign = TextAlign.Center,
                            )
                        },
                        textStyle = MaterialTheme.typography.headlineMedium.copy(textAlign = TextAlign.Center),
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
                Text(
                    text = stringResource(R.string.quick_pair_hint),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                if (state.discoveredLan.isEmpty()) {
                    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                        OutlinedTextField(
                            value = state.fallbackUrl,
                            onValueChange = viewModel::updateFallbackUrl,
                            label = { Text("رابط النفق الخارجي (Cloudflare / EasyTier)") },
                            placeholder = { Text("https://xxx.trycloudflare.com") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                }
                Button(
                    onClick = { viewModel.connectWithPin() },
                    enabled = !state.busy && state.quickPin.length == 6,
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp),
                ) {
                    if (state.busy) {
                        CircularProgressIndicator(strokeWidth = 2.dp)
                    } else {
                        Text(text = stringResource(R.string.instant_pair_btn), maxLines = 1)
                    }
                }
            }
        }

        // Card 2: Scan QR or Paste STINV1 Invite
        Card(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(14.dp),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
        ) {
            Column(
                modifier = Modifier.padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Text(
                    text = stringResource(R.string.scan_qr),
                    style = MaterialTheme.typography.titleMedium,
                )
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
                        Text(text = " " + stringResource(R.string.scan_with_camera), maxLines = 1)
                    }
                    OutlinedButton(
                        onClick = {
                            val clip = clipboard.getText()?.text
                            if (!clip.isNullOrBlank()) {
                                viewModel.applyQrPayload(clip)
                            } else {
                                viewModel.showError("الحافظة فارغة؛ انسخ رابط STINV1 من Sync DS أولاً.")
                            }
                        },
                        enabled = !state.busy,
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = 48.dp),
                    ) {
                        Icon(Icons.Default.ContentPaste, contentDescription = null)
                        Text(text = " " + stringResource(R.string.paste_invite), maxLines = 1)
                    }
                }
            }
        }

        // Card 3: Auto-Discover LAN
        Card(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(14.dp),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
        ) {
            Column(
                modifier = Modifier.padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = stringResource(R.string.discover_lan),
                        style = MaterialTheme.typography.titleMedium,
                    )
                    TextButton(
                        onClick = viewModel::scanLanServers,
                        enabled = !state.scanningLan,
                    ) {
                        Icon(Icons.Default.WifiFind, contentDescription = null)
                        Text(
                            text = " " + if (state.scanningLan) {
                                stringResource(R.string.scanning_lan)
                            } else {
                                stringResource(R.string.retry)
                            },
                        )
                    }
                }
                if (state.discoveredLan.isNotEmpty()) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        state.discoveredLan.forEach { srv ->
                            AssistChip(
                                onClick = {
                                    viewModel.selectDiscoveredServer(srv)
                                    showManual = true
                                },
                                label = { LtrText(text = srv.url) },
                            )
                        }
                    }
                } else if (state.lanScanDone) {
                    Text(
                        text = stringResource(R.string.no_lan_servers_found),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }

        // Quiet Error Card with Retry Button
        if (!state.error.isNullOrBlank()) {
            Card(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(12.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer),
            ) {
                Column(
                    modifier = Modifier.padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text(
                        text = state.error.orEmpty(),
                        color = MaterialTheme.colorScheme.onErrorContainer,
                        style = MaterialTheme.typography.bodyMedium,
                    )
                    OutlinedButton(
                        onClick = {
                            if (state.quickPin.length == 6) {
                                viewModel.connectWithPin()
                            } else {
                                viewModel.testAndSave()
                            }
                        },
                        enabled = !state.busy,
                    ) {
                        Icon(Icons.Default.Refresh, contentDescription = null)
                        Text(text = " " + stringResource(R.string.retry), maxLines = 1)
                    }
                }
            }
        }

        // Collapsible Advanced Manual Section
        TextButton(
            onClick = { showManual = !showManual },
            modifier = Modifier.fillMaxWidth(),
        ) {
            Text(text = stringResource(R.string.advanced_manual_toggle))
            Icon(
                imageVector = if (showManual) Icons.Default.ExpandLess else Icons.Default.ExpandMore,
                contentDescription = null,
            )
        }

        AnimatedVisibility(visible = showManual) {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(
                    value = state.name,
                    onValueChange = viewModel::updateName,
                    label = { Text(stringResource(R.string.server_name_label)) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                    OutlinedTextField(
                        value = state.baseUrl,
                        onValueChange = viewModel::updateBaseUrl,
                        label = { Text(stringResource(R.string.server_url_label)) },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    OutlinedTextField(
                        value = state.fallbackUrl,
                        onValueChange = viewModel::updateFallbackUrl,
                        label = { Text(stringResource(R.string.fallback_url_label)) },
                        placeholder = { Text("https://sync.example.com") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    OutlinedTextField(
                        value = state.apiKey,
                        onValueChange = viewModel::updateApiKey,
                        label = { Text(stringResource(R.string.api_key_label)) },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
                Button(
                    onClick = { viewModel.testAndSave(isPinTab = false) },
                    enabled = !state.busy,
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp),
                ) {
                    Text(text = stringResource(R.string.test_and_save), maxLines = 1)
                }
            }
        }
    }

    if (showQr) {
        QrScannerSheet(
            onScanned = { raw ->
                showQr = false
                viewModel.applyQrPayload(raw)
            },
            onDismiss = { showQr = false },
        )
    }

    state.pendingCert?.let { cert ->
        AlertDialog(
            onDismissRequest = viewModel::dismissCertDialog,
            title = { Text(stringResource(R.string.trust_cert_title)) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(text = cert.subject, style = MaterialTheme.typography.bodyMedium)
                    LtrText(
                        text = "SHA-256: ${cert.fingerprint}",
                        maxLines = 3,
                        style = MaterialTheme.typography.labelMedium,
                    )
                }
            },
            confirmButton = {
                Button(onClick = { viewModel.testAndSave(pinnedFingerprint = cert.fingerprint) }) {
                    Text(stringResource(R.string.trust_cert_action))
                }
            },
            dismissButton = {
                TextButton(onClick = viewModel::dismissCertDialog) {
                    Text(stringResource(R.string.cancel))
                }
            },
        )
    }
}
