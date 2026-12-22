package com.example.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Dialpad
import androidx.compose.material.icons.rounded.QrCode2
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Send
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.core.network.NetworkInfoHelper
import com.example.core.network.PeerDevice
import com.example.core.storage.FileStorageHelper
import com.example.ui.components.AlterSendCard
import com.example.ui.components.AlterSendPrimaryButton
import com.example.ui.components.AlterSendSecondaryButton
import com.example.ui.components.RadarPulseGraphic
import com.example.ui.components.StatusPill
import com.example.ui.components.deviceKindIcon

@Composable
fun NearbyDevicesScreen(
    peers: List<PeerDevice>,
    isDiscovering: Boolean,
    stagedFileCount: Int,
    stagedTotalBytes: Long,
    localIp: String,
    onStartDiscovery: () -> Unit,
    onRefreshDiscovery: () -> Unit,
    onStopDiscovery: () -> Unit,
    onOpenQrPairing: () -> Unit,
    onPeerSelected: (PeerDevice) -> Unit,
    onManualConnect: (host: String, port: String, code: String) -> Unit,
) {
    var showManualDialog by remember { mutableStateOf(false) }

    DisposableEffect(Unit) {
        onStartDiscovery()
        onDispose { onStopDiscovery() }
    }

    Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .widthIn(max = 640.dp),
            contentPadding = PaddingValues(horizontal = 20.dp, vertical = 16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            item {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Nearby Devices",
                            style = MaterialTheme.typography.displayMedium,
                            color = MaterialTheme.colorScheme.onBackground,
                        )
                        Text(
                            text = "mDNS (_altersend._tcp.) · LAN $localIp",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    IconButton(
                        onClick = onRefreshDiscovery,
                        modifier = Modifier.testTag("refresh_devices_button"),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Refresh,
                            contentDescription = "Refresh discovery",
                            tint = MaterialTheme.colorScheme.primary,
                        )
                    }
                }
            }

            if (stagedFileCount > 0) {
                item {
                    AlterSendCard(
                        containerColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.08f),
                        contentPadding = 14.dp,
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Send,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(20.dp),
                            )
                            Text(
                                text = "Ready to send $stagedFileCount file${if (stagedFileCount == 1) "" else "s"} (${FileStorageHelper.formatBytes(stagedTotalBytes)}). Tap a peer below.",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurface,
                            )
                        }
                    }
                }
            }

            // Quick Pairing Options Row
            item {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    AlterSendPrimaryButton(
                        text = "QR Pairing",
                        icon = Icons.Rounded.QrCode2,
                        onClick = onOpenQrPairing,
                        modifier = Modifier.weight(1f),
                        testTag = "devices_qr_button",
                    )
                    AlterSendSecondaryButton(
                        text = "Enter Code",
                        icon = Icons.Rounded.Dialpad,
                        onClick = { showManualDialog = true },
                        modifier = Modifier.weight(1f),
                        testTag = "devices_manual_code_button",
                    )
                }
            }

            // Radar Status Card
            item {
                AlterSendCard(contentPadding = 22.dp) {
                    Column(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        RadarPulseGraphic(
                            isActive = isDiscovering,
                            modifier = Modifier.size(132.dp),
                        )
                        Spacer(Modifier.height(12.dp))
                        StatusPill(
                            label = if (isDiscovering) "Searching local Wi-Fi…" else "Discovery paused",
                            active = isDiscovering,
                        )
                        if (peers.isEmpty()) {
                            Spacer(Modifier.height(10.dp))
                            Text(
                                text = "No nearby VeloDrop devices discovered on this network yet.",
                                style = MaterialTheme.typography.titleMedium,
                                color = MaterialTheme.colorScheme.onSurface,
                            )
                            Spacer(Modifier.height(4.dp))
                            Text(
                                text = "Ensure both devices share the same Wi-Fi or hotspot with Receive Mode open, or connect directly using QR Pairing / IP & Pairing Code.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
            }

            if (peers.isNotEmpty()) {
                item {
                    Text(
                        text = "Discovered (${peers.size})",
                        style = MaterialTheme.typography.titleLarge,
                        color = MaterialTheme.colorScheme.onBackground,
                    )
                }
                items(peers, key = { it.id }) { peer ->
                    AlterSendCard(
                        onClick = { onPeerSelected(peer) },
                        contentPadding = 16.dp,
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(14.dp),
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(48.dp)
                                    .clip(CircleShape)
                                    .background(MaterialTheme.colorScheme.primary),
                                contentAlignment = Alignment.Center,
                            ) {
                                Icon(
                                    imageVector = deviceKindIcon(peer.kind),
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.onPrimary,
                                    modifier = Modifier.size(24.dp),
                                )
                            }
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = peer.name,
                                    style = MaterialTheme.typography.titleMedium,
                                    color = MaterialTheme.colorScheme.onSurface,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                Text(
                                    text = "${peer.host}:${peer.port} · ${peer.fingerprint.take(12)}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                            StatusPill(label = "Tap to send", active = true)
                        }
                    }
                }
            }
            item { Spacer(Modifier.height(12.dp)) }
        }
    }

    if (showManualDialog) {
        ManualPairingDialog(
            onDismiss = { showManualDialog = false },
            onConnect = { host, port, code ->
                showManualDialog = false
                onManualConnect(host, port, code)
            },
        )
    }
}

@Composable
private fun ManualPairingDialog(
    onDismiss: () -> Unit,
    onConnect: (host: String, port: String, code: String) -> Unit,
) {
    var host by remember { mutableStateOf("") }
    var port by remember { mutableStateOf(NetworkInfoHelper.DEFAULT_PORT.toString()) }
    var code by remember { mutableStateOf("") }

    AlertDialog(
        onDismissRequest = onDismiss,
        shape = RoundedCornerShape(24.dp),
        containerColor = MaterialTheme.colorScheme.surface,
        title = {
            Text(
                text = "Manual Pairing",
                style = MaterialTheme.typography.headlineSmall,
                color = MaterialTheme.colorScheme.onSurface,
            )
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(
                    text = "Enter the receiver's local IP address, port, and optional 6-digit pairing code shown on their Receive screen.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                OutlinedTextField(
                    value = host,
                    onValueChange = { host = it },
                    label = { Text("Local IP (e.g. 192.168.1.42)") },
                    singleLine = true,
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier.fillMaxWidth().testTag("manual_host_input"),
                )
                OutlinedTextField(
                    value = port,
                    onValueChange = { port = it.filter { ch -> ch.isDigit() }.take(5) },
                    label = { Text("Port") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier.fillMaxWidth().testTag("manual_port_input"),
                )
                OutlinedTextField(
                    value = code,
                    onValueChange = { code = it.filter { ch -> ch.isDigit() }.take(6) },
                    label = { Text("6-Digit Code (optional)") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier.fillMaxWidth().testTag("manual_code_input"),
                )
            }
        },
        confirmButton = {
            TextButton(
                onClick = { onConnect(host, port, code) },
                modifier = Modifier.testTag("manual_connect_confirm"),
            ) {
                Text("Connect", color = MaterialTheme.colorScheme.primary)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Cancel", color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        },
    )
}
