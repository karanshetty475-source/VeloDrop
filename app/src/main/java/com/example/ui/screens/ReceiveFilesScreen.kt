package com.example.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material.icons.rounded.WifiTethering
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.example.core.qr.QrCodeUtils
import com.example.ui.components.AlterSendCard
import com.example.ui.components.AlterSendSecondaryButton
import com.example.ui.components.RadarPulseGraphic
import com.example.ui.components.StatusPill
import com.example.ui.theme.WarmIvoryCream
import com.example.viewmodel.PairingSessionInfo

@Composable
fun ReceiveFilesScreen(
    deviceName: String,
    localIp: String,
    listeningPort: Int,
    isReceiving: Boolean,
    pairingInfo: PairingSessionInfo?,
    autoAcceptTrustedOnly: Boolean,
    onToggleReceive: (Boolean) -> Unit,
    onRotateCode: () -> Unit,
    onBack: () -> Unit,
) {
    BackHandler(onBack = onBack)

    LaunchedEffect(Unit) {
        if (!isReceiving) onToggleReceive(true)
    }

    val qrBitmap = remember(pairingInfo?.invite?.sessionId) {
        pairingInfo?.let {
            QrCodeUtils.generateQrBitmap(it.invite.toQrString(), sizePx = 560).asImageBitmap()
        }
    }

    Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .widthIn(max = 580.dp)
                .verticalScroll(rememberScrollState()),
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 8.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                IconButton(onClick = onBack, modifier = Modifier.testTag("receive_back_button")) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                        contentDescription = "Back",
                        tint = MaterialTheme.colorScheme.primary,
                    )
                }
                Text(
                    text = "Receive Files",
                    style = MaterialTheme.typography.headlineMedium,
                    color = MaterialTheme.colorScheme.onBackground,
                )
            }

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                // Receive Mode Toggle Card
                AlterSendCard(contentPadding = 16.dp) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = if (isReceiving) "Receiving Mode Active" else "Receiving Paused",
                                style = MaterialTheme.typography.titleLarge,
                                color = MaterialTheme.colorScheme.onSurface,
                            )
                            Text(
                                text = "$deviceName · $localIp:$listeningPort",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        Switch(
                            checked = isReceiving,
                            onCheckedChange = onToggleReceive,
                            colors = SwitchDefaults.colors(
                                checkedThumbColor = MaterialTheme.colorScheme.onPrimary,
                                checkedTrackColor = MaterialTheme.colorScheme.primary,
                            ),
                            modifier = Modifier.testTag("receive_mode_switch"),
                        )
                    }
                }

                // Live Radar + QR Code Card
                AlterSendCard(contentPadding = 22.dp) {
                    Column(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(14.dp),
                    ) {
                        if (isReceiving && qrBitmap != null && pairingInfo != null) {
                            StatusPill(label = "Visible to nearby devices", active = true)
                            Surface(
                                shape = RoundedCornerShape(20.dp),
                                color = WarmIvoryCream,
                                border = BorderStroke(1.5.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.25f)),
                            ) {
                                Image(
                                    bitmap = qrBitmap,
                                    contentDescription = "Receive pairing QR code",
                                    modifier = Modifier
                                        .size(220.dp)
                                        .padding(10.dp),
                                )
                            }
                            Text(
                                text = "Temporary Pairing Code",
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            Text(
                                text = pairingInfo.pairingCode.chunked(3).joinToString(" "),
                                style = MaterialTheme.typography.displayMedium.copy(fontWeight = FontWeight.Bold),
                                color = MaterialTheme.colorScheme.primary,
                            )
                            val mins = pairingInfo.secondsRemaining / 60
                            val secs = pairingInfo.secondsRemaining % 60
                            Text(
                                text = "Refreshes in %d:%02d".format(mins, secs),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        } else {
                            RadarPulseGraphic(
                                isActive = false,
                                centerIcon = Icons.Rounded.WifiTethering,
                                modifier = Modifier.size(120.dp),
                            )
                            Text(
                                text = "Turn on Receiving Mode to advertise this device on your local Wi-Fi and accept incoming encrypted transfers.",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                textAlign = TextAlign.Center,
                            )
                        }
                    }
                }

                // Security Notice
                AlterSendCard(
                    containerColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.06f),
                    contentPadding = 14.dp,
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Shield,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(20.dp),
                        )
                        Text(
                            text = if (autoAcceptTrustedOnly)
                                "Unknown senders always require your explicit approval. Trusted devices are allowed to send automatically."
                            else
                                "Every incoming transfer requires your explicit Accept / Decline confirmation before any bytes are saved.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }

                if (isReceiving) {
                    AlterSendSecondaryButton(
                        text = "Refresh Pairing Code",
                        icon = Icons.Rounded.Refresh,
                        onClick = onRotateCode,
                        modifier = Modifier.fillMaxWidth(),
                        testTag = "receive_refresh_code_button",
                    )
                }
                Spacer(Modifier.height(16.dp))
            }
        }
    }
}
