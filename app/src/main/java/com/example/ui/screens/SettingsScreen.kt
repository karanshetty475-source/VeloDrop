package com.example.ui.screens

import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Code
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.Palette
import androidx.compose.material.icons.rounded.Security
import androidx.compose.material.icons.rounded.Speed
import androidx.compose.material.icons.rounded.VerifiedUser
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.example.data.AppPreferences
import com.example.data.ThemeMode
import com.example.data.TrustedDeviceEntity
import com.example.ui.components.AlterSendCard
import com.example.ui.components.AvatarBadge
import com.example.ui.components.avatarIconById

@Composable
fun SettingsScreen(
    prefs: AppPreferences,
    systemDeviceName: String,
    localFingerprint: String,
    trustedDevices: List<TrustedDeviceEntity>,
    onUpdateDeviceName: (String) -> Unit,
    onResetDeviceName: () -> Unit,
    onUpdateAvatarId: (Int) -> Unit,
    onUpdateTheme: (ThemeMode) -> Unit,
    onToggleAutoAcceptTrusted: (Boolean) -> Unit,
    onUpdateChunkSizeKb: (Int) -> Unit,
    onUpdateDownloadFolder: (Uri?) -> Unit,
    onRemoveTrustedDevice: (String) -> Unit,
) {
    val context = LocalContext.current
    var showRenameDialog by remember { mutableStateOf(false) }
    var showPrivacyDialog by remember { mutableStateOf(false) }
    var showLicensesDialog by remember { mutableStateOf(false) }
    var showAboutDialog by remember { mutableStateOf(false) }

    val folderPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocumentTree(),
    ) { uri ->
        if (uri != null) {
            runCatching {
                context.contentResolver.takePersistableUriPermission(
                    uri,
                    Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION,
                )
            }
            onUpdateDownloadFolder(uri)
        }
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
                Text(
                    text = "Settings",
                    style = MaterialTheme.typography.displayMedium,
                    color = MaterialTheme.colorScheme.onBackground,
                )
            }

            // Device Identity Card
            item {
                AlterSendCard(contentPadding = 18.dp) {
                    Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(14.dp),
                        ) {
                            AvatarBadge(avatarId = prefs.avatarId, size = 54.dp)
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = prefs.deviceName,
                                    style = MaterialTheme.typography.titleLarge,
                                    color = MaterialTheme.colorScheme.onSurface,
                                )
                                Text(
                                    text = "Key ID: $localFingerprint",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            IconButton(
                                onClick = { showRenameDialog = true },
                                modifier = Modifier.testTag("settings_rename_button"),
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Edit,
                                    contentDescription = "Edit device name",
                                    tint = MaterialTheme.colorScheme.primary,
                                )
                            }
                        }

                        Text(
                            text = "Profile Icon",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        LazyRow(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            items(6) { idx ->
                                val selected = prefs.avatarId == idx
                                Surface(
                                    shape = CircleShape,
                                    color = if (selected) MaterialTheme.colorScheme.primary
                                    else MaterialTheme.colorScheme.primary.copy(alpha = 0.08f),
                                    border = if (selected) null else BorderStroke(
                                        1.dp,
                                        MaterialTheme.colorScheme.primary.copy(alpha = 0.25f),
                                    ),
                                    onClick = { onUpdateAvatarId(idx) },
                                    modifier = Modifier.size(48.dp),
                                ) {
                                    Box(contentAlignment = Alignment.Center) {
                                        Icon(
                                            imageVector = avatarIconById(idx),
                                            contentDescription = "Select icon $idx",
                                            tint = if (selected) MaterialTheme.colorScheme.onPrimary
                                            else MaterialTheme.colorScheme.primary,
                                            modifier = Modifier.size(22.dp),
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }

            // Appearance (Strictly #790B13 & #FFF0DC light/dark)
            item {
                AlterSendCard(contentPadding = 18.dp) {
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Palette,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                            )
                            Text(
                                text = "Appearance",
                                style = MaterialTheme.typography.titleMedium,
                                color = MaterialTheme.colorScheme.onSurface,
                            )
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            ThemeMode.entries.forEach { mode ->
                                FilterChip(
                                    selected = prefs.themeMode == mode,
                                    onClick = { onUpdateTheme(mode) },
                                    label = {
                                        Text(
                                            when (mode) {
                                                ThemeMode.LIGHT -> "Ivory Light"
                                                ThemeMode.DARK -> "Crimson Dark"
                                                ThemeMode.SYSTEM -> "System"
                                            },
                                        )
                                    },
                                    shape = RoundedCornerShape(14.dp),
                                    colors = FilterChipDefaults.filterChipColors(
                                        selectedContainerColor = MaterialTheme.colorScheme.primary,
                                        selectedLabelColor = MaterialTheme.colorScheme.onPrimary,
                                    ),
                                    modifier = Modifier.testTag("theme_chip_${mode.name.lowercase()}"),
                                )
                            }
                        }
                    }
                }
            }

            // Transfer & Storage
            item {
                AlterSendCard(contentPadding = 18.dp) {
                    Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "Auto-Accept Trusted Only",
                                    style = MaterialTheme.typography.titleMedium,
                                    color = MaterialTheme.colorScheme.onSurface,
                                )
                                Text(
                                    text = "Unknown devices always require manual approval.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            Switch(
                                checked = prefs.autoAcceptTrustedOnly,
                                onCheckedChange = onToggleAutoAcceptTrusted,
                                colors = SwitchDefaults.colors(
                                    checkedThumbColor = MaterialTheme.colorScheme.onPrimary,
                                    checkedTrackColor = MaterialTheme.colorScheme.primary,
                                ),
                                modifier = Modifier.testTag("auto_accept_switch"),
                            )
                        }

                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(14.dp))
                                .clickable { folderPicker.launch(null) }
                                .padding(vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.FolderOpen,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                            )
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "Download Location",
                                    style = MaterialTheme.typography.titleMedium,
                                    color = MaterialTheme.colorScheme.onSurface,
                                )
                                Text(
                                    text = prefs.downloadFolderLabel,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            Text("Change", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
                        }

                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Speed,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(18.dp),
                                )
                                Text(
                                    text = "Streaming Chunk Size",
                                    style = MaterialTheme.typography.titleSmall,
                                    color = MaterialTheme.colorScheme.onSurface,
                                )
                            }
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                listOf(32, 64, 128).forEach { kb ->
                                    FilterChip(
                                        selected = prefs.chunkSizeKb == kb,
                                        onClick = { onUpdateChunkSizeKb(kb) },
                                        label = { Text("$kb KB") },
                                        shape = RoundedCornerShape(12.dp),
                                        colors = FilterChipDefaults.filterChipColors(
                                            selectedContainerColor = MaterialTheme.colorScheme.primary,
                                            selectedLabelColor = MaterialTheme.colorScheme.onPrimary,
                                        ),
                                    )
                                }
                            }
                        }
                    }
                }
            }

            // Trusted Devices
            item {
                AlterSendCard(contentPadding = 18.dp) {
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.VerifiedUser,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                            )
                            Text(
                                text = "Trusted Devices (${trustedDevices.size})",
                                style = MaterialTheme.typography.titleMedium,
                                color = MaterialTheme.colorScheme.onSurface,
                            )
                        }
                        if (trustedDevices.isEmpty()) {
                            Text(
                                text = "No trusted devices saved yet. Tick \"Trust this device fingerprint\" when accepting an incoming transfer.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        } else {
                            trustedDevices.forEach { dev ->
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                ) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(dev.deviceName, style = MaterialTheme.typography.titleSmall)
                                        Text(
                                            dev.fingerprint,
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        )
                                    }
                                    IconButton(onClick = { onRemoveTrustedDevice(dev.fingerprint) }) {
                                        Icon(
                                            imageVector = Icons.Rounded.DeleteOutline,
                                            contentDescription = "Remove ${dev.deviceName}",
                                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }

            // Permissions, Privacy & Info
            item {
                AlterSendCard(contentPadding = 6.dp) {
                    SettingsRowItem(
                        icon = Icons.Rounded.Security,
                        title = "App Permissions",
                        subtitle = "Manage Camera, Wi-Fi & Notifications",
                        onClick = {
                            runCatching {
                                val intent = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
                                    data = Uri.fromParts("package", context.packageName, null)
                                }
                                context.startActivity(intent)
                            }
                        },
                    )
                    SettingsRowItem(
                        icon = Icons.Rounded.Lock,
                        title = "Privacy & Encryption",
                        subtitle = "ECDH P-256 · HKDF-SHA256 · AES-256-GCM",
                        onClick = { showPrivacyDialog = true },
                    )
                    SettingsRowItem(
                        icon = Icons.Rounded.Code,
                        title = "Open-Source Licenses",
                        subtitle = "AndroidX, Compose, CameraX, ZXing, Room, Coil",
                        onClick = { showLicensesDialog = true },
                    )
                    SettingsRowItem(
                        icon = Icons.Rounded.Info,
                        title = "About VeloDrop",
                        subtitle = "Version 1.0.0 · Local Peer-to-Peer",
                        onClick = { showAboutDialog = true },
                    )
                }
            }

            item { Spacer(Modifier.height(12.dp)) }
        }
    }

    if (showRenameDialog) {
        var nameInput by remember { mutableStateOf(prefs.deviceName) }
        AlertDialog(
            onDismissRequest = { showRenameDialog = false },
            shape = RoundedCornerShape(24.dp),
            containerColor = MaterialTheme.colorScheme.surface,
            title = { Text("Device Name", style = MaterialTheme.typography.headlineSmall) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedTextField(
                        value = nameInput,
                        onValueChange = { nameInput = it.take(28) },
                        label = { Text("Visible to nearby devices") },
                        singleLine = true,
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier.fillMaxWidth().testTag("rename_device_input"),
                    )
                    if (prefs.deviceName != systemDeviceName) {
                        TextButton(
                            onClick = {
                                onResetDeviceName()
                                showRenameDialog = false
                            },
                            modifier = Modifier.testTag("reset_device_name_button"),
                        ) {
                            Text(
                                text = "Use phone name ($systemDeviceName)",
                                color = MaterialTheme.colorScheme.primary,
                            )
                        }
                    } else {
                        Text(
                            text = "Currently synced with your device's system name.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        onUpdateDeviceName(nameInput)
                        showRenameDialog = false
                    },
                    modifier = Modifier.testTag("rename_device_confirm"),
                ) {
                    Text("Save", color = MaterialTheme.colorScheme.primary)
                }
            },
            dismissButton = {
                TextButton(onClick = { showRenameDialog = false }) {
                    Text("Cancel", color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            },
        )
    }

    if (showPrivacyDialog) {
        InfoDialog(
            title = "Privacy & Cryptography",
            body = "VeloDrop never uploads files to the cloud and requires zero accounts.\n\n" +
                "• Device Identity: EC P-256 key stored in Android Keystore.\n" +
                "• Key Exchange: Fresh ephemeral ECDH P-256 + HKDF-SHA256 per session.\n" +
                "• Encryption: AES-256-GCM authenticated frames with monotonic 64-bit replay counters.\n" +
                "• Integrity: End-to-end SHA-256 checksum verification before committing any file.\n" +
                "• Permissions: Uses Android Photo Picker and SAF instead of broad storage access.",
            onDismiss = { showPrivacyDialog = false },
        )
    }

    if (showLicensesDialog) {
        InfoDialog(
            title = "Open-Source Licenses",
            body = "• Jetpack Compose, Material 3, Navigation, Room, DataStore, CameraX (Apache 2.0)\n" +
                "• ZXing Core QR Engine (Apache 2.0)\n" +
                "• Coil Image Loader (Apache 2.0)\n" +
                "• Google Fonts: Playfair Display, Plus Jakarta Sans, JetBrains Mono (SIL OFL 1.1)",
            onDismiss = { showLicensesDialog = false },
        )
    }

    if (showAboutDialog) {
        InfoDialog(
            title = "VeloDrop 1.0.0",
            body = "Share freely. Connect instantly.\n\nBuilt natively for Android with Kotlin and Jetpack Compose for fast, private, direct local-network file sharing.",
            onDismiss = { showAboutDialog = false },
        )
    }
}

@Composable
private fun SettingsRowItem(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    title: String,
    subtitle: String,
    onClick: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.primary,
            modifier = Modifier.size(22.dp),
        )
        Column(modifier = Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onSurface)
            Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
private fun InfoDialog(title: String, body: String, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        shape = RoundedCornerShape(24.dp),
        containerColor = MaterialTheme.colorScheme.surface,
        title = { Text(title, style = MaterialTheme.typography.headlineSmall) },
        text = { Text(body, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant) },
        confirmButton = {
            TextButton(onClick = onDismiss) {
                Text("Close", color = MaterialTheme.colorScheme.primary)
            }
        },
    )
}
