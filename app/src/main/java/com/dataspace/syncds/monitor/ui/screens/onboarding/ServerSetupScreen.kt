package com.dataspace.syncds.monitor.ui.screens.onboarding

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ContentPaste
import androidx.compose.material.icons.filled.QrCodeScanner
import androidx.compose.material.icons.filled.WifiFind
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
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
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.stringResource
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
    var methodTab by remember { mutableIntStateOf(0) } // 0=LAN, 1=PIN, 2=QR/Invite, 3=Manual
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
            .verticalScroll(rememberScrollState())
            .padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Text(
            text = stringResource(R.string.server_setup_title),
            style = MaterialTheme.typography.headlineSmall,
        )

        // 4 One-Tap Connection Method Chips
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            FilterChip(
                selected = methodTab == 0,
                onClick = { methodTab = 0 },
                label = { Text(stringResource(R.string.discover_lan)) },
            )
            FilterChip(
                selected = methodTab == 1,
                onClick = { methodTab = 1 },
                label = { Text(stringResource(R.string.quick_pair_pin)) },
            )
            FilterChip(
                selected = methodTab == 2,
                onClick = { methodTab = 2 },
                label = { Text(stringResource(R.string.scan_qr)) },
            )
            FilterChip(
                selected = methodTab == 3,
                onClick = { methodTab = 3 },
                label = { Text(stringResource(R.string.manual_connect)) },
            )
        }

        Card(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(14.dp),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
        ) {
            Column(
                modifier = Modifier.padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                when (methodTab) {
                    0 -> {
                        Button(
                            onClick = viewModel::scanLanServers,
                            enabled = !state.scanningLan,
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 48.dp),
                        ) {
                            Icon(Icons.Default.WifiFind, contentDescription = null)
                            Text(
                                text = " " + if (state.scanningLan) {
                                    stringResource(R.string.scanning_lan)
                                } else {
                                    stringResource(R.string.discover_lan)
                                },
                            )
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
                                        onClick = { viewModel.selectDiscoveredServer(srv) },
                                        label = { LtrText(text = srv.url) },
                                    )
                                }
                            }
                        } else if (state.lanScanDone) {
                            Text(
                                text = stringResource(R.string.no_lan_servers_found),
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }

                    1 -> {
                        CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                            OutlinedTextField(
                                value = state.quickPin,
                                onValueChange = viewModel::updateQuickPin,
                                label = { Text(stringResource(R.string.quick_pair_pin)) },
                                placeholder = { Text("123456") },
                                singleLine = true,
                                modifier = Modifier.fillMaxWidth(),
                            )
                        }
                        Text(
                            text = stringResource(R.string.quick_pair_hint),
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        OutlinedButton(
                            onClick = {
                                val clip = clipboard.getText()?.text
                                if (!clip.isNullOrBlank()) {
                                    viewModel.applyQrPayload(clip)
                                }
                            },
                            modifier = Modifier.fillMaxWidth().heightIn(min = 44.dp),
                        ) {
                            Icon(Icons.Default.ContentPaste, contentDescription = null)
                            Text(text = " " + stringResource(R.string.paste_invite), maxLines = 1)
                        }
                    }

                    2 -> {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Button(
                                onClick = { showQr = true },
                                modifier = Modifier
                                    .weight(1f)
                                    .heightIn(min = 48.dp),
                            ) {
                                Icon(Icons.Default.QrCodeScanner, contentDescription = null)
                                Text(text = " " + stringResource(R.string.scan_qr), maxLines = 1)
                            }
                            OutlinedButton(
                                onClick = {
                                    val clip = clipboard.getText()?.text
                                    if (!clip.isNullOrBlank()) {
                                        viewModel.applyQrPayload(clip)
                                    }
                                },
                                modifier = Modifier
                                    .weight(1f)
                                    .heightIn(min = 48.dp),
                            ) {
                                Icon(Icons.Default.ContentPaste, contentDescription = null)
                                Text(text = " " + stringResource(R.string.paste_invite), maxLines = 1)
                            }
                        }
                    }

                    else -> {
                        Text(
                            text = stringResource(R.string.manual_connect_hint),
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
        }

        if (methodTab == 3) {
            OutlinedTextField(
                value = state.name,
                onValueChange = viewModel::updateName,
                label = { Text(stringResource(R.string.server_name_label)) },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
        }

        if (methodTab == 1 || methodTab == 3) {
            CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                OutlinedTextField(
                    value = state.baseUrl,
                    onValueChange = viewModel::updateBaseUrl,
                    label = { Text(stringResource(R.string.server_url_label)) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        }

        if (methodTab == 3) {
            CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                OutlinedTextField(
                    value = state.fallbackUrl,
                    onValueChange = viewModel::updateFallbackUrl,
                    label = { Text(stringResource(R.string.fallback_url_label)) },
                    placeholder = { Text("https://sync.example.com") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        }

        if (methodTab == 0 || methodTab == 3) {
            CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                OutlinedTextField(
                    value = state.apiKey,
                    onValueChange = viewModel::updateApiKey,
                    label = { Text(stringResource(R.string.api_key_label)) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        }

        if (!state.error.isNullOrBlank()) {
            Card(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(12.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer),
            ) {
                Text(
                    text = state.error.orEmpty(),
                    modifier = Modifier.padding(12.dp),
                    color = MaterialTheme.colorScheme.onErrorContainer,
                    style = MaterialTheme.typography.bodyMedium,
                )
            }
        }

        Button(
            onClick = { viewModel.testAndSave(isPinTab = (methodTab == 1)) },
            enabled = !state.busy,
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 48.dp),
        ) {
            if (state.busy) {
                CircularProgressIndicator(strokeWidth = 2.dp)
            } else {
                Text(text = stringResource(R.string.test_and_save), maxLines = 1)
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
                Button(onClick = { viewModel.testAndSave(pinnedFingerprint = cert.fingerprint, isPinTab = (methodTab == 1)) }) {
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
