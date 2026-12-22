package com.example.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Cancel
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.OpenInNew
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Repeat
import androidx.compose.material.icons.rounded.VerifiedUser
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathMeasure
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.core.network.TransferSessionState
import com.example.core.network.TransferSummary
import com.example.core.storage.FileStorageHelper
import com.example.data.TransferDirection
import com.example.ui.components.AlterSendCard
import com.example.ui.components.AlterSendPrimaryButton
import com.example.ui.components.AlterSendSecondaryButton
import com.example.ui.components.StatusPill
import com.example.ui.theme.StatusError
import com.example.ui.theme.StatusSuccess

@Composable
fun LiveTransferScreen(
    state: TransferSessionState,
    localDeviceName: String,
    onTogglePause: () -> Unit,
    onCancel: () -> Unit,
    onDismissToHome: () -> Unit,
) {
    BackHandler {
        if (state is TransferSessionState.Failed || state is TransferSessionState.Cancelled || state is TransferSessionState.Idle) {
            onDismissToHome()
        } else {
            onCancel()
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .padding(20.dp),
        contentAlignment = Alignment.Center,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .widthIn(max = 520.dp)
                .verticalScroll(rememberScrollState()),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(18.dp),
        ) {
            when (state) {
                is TransferSessionState.Connecting -> {
                    CircularProgressIndicator(
                        color = MaterialTheme.colorScheme.primary,
                        strokeWidth = 4.dp,
                        modifier = Modifier.size(64.dp),
                    )
                    Text(
                        text = "Securing Connection",
                        style = MaterialTheme.typography.displayMedium,
                        color = MaterialTheme.colorScheme.onBackground,
                        textAlign = TextAlign.Center,
                    )
                    Text(
                        text = "Establishing ECDH P-256 encrypted channel with ${state.peerName}…",
                        style = MaterialTheme.typography.bodyLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = TextAlign.Center,
                    )
                    AlterSendSecondaryButton(
                        text = "Cancel",
                        icon = Icons.Rounded.Cancel,
                        onClick = onCancel,
                        modifier = Modifier.fillMaxWidth(),
                        testTag = "cancel_transfer_button",
                    )
                }

                is TransferSessionState.WaitingForApproval -> {
                    CircularProgressIndicator(
                        color = MaterialTheme.colorScheme.primary,
                        strokeWidth = 4.dp,
                        modifier = Modifier.size(64.dp),
                    )
                    Text(
                        text = "Waiting for Approval",
                        style = MaterialTheme.typography.displayMedium,
                        color = MaterialTheme.colorScheme.onBackground,
                        textAlign = TextAlign.Center,
                    )
                    Text(
                        text = "Ask ${state.peerName} to accept this encrypted transfer.",
                        style = MaterialTheme.typography.bodyLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = TextAlign.Center,
                    )
                    AlterSendCard(contentPadding = 16.dp) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Lock,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(18.dp),
                                )
                                Text("Security Code", style = MaterialTheme.typography.bodyMedium)
                            }
                            Text(
                                text = state.sasCode.chunked(3).joinToString(" "),
                                style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold),
                                color = MaterialTheme.colorScheme.primary,
                            )
                        }
                    }
                    AlterSendSecondaryButton(
                        text = "Cancel",
                        icon = Icons.Rounded.Cancel,
                        onClick = onCancel,
                        modifier = Modifier.fillMaxWidth(),
                        testTag = "cancel_transfer_button",
                    )
                }

                is TransferSessionState.Transferring -> {
                    val progress = if (state.totalBytes > 0) {
                        (state.bytesTransferred.toFloat() / state.totalBytes.toFloat()).coerceIn(0f, 1f)
                    } else 0f
                    val animatedProgress by animateFloatAsState(
                        targetValue = progress,
                        animationSpec = tween(220),
                        label = "transfer_progress",
                    )
                    val pct = (animatedProgress * 100).toInt()
                    val senderLabel = if (state.direction == TransferDirection.SENT) localDeviceName else state.peerName
                    val receiverLabel = if (state.direction == TransferDirection.SENT) state.peerName else localDeviceName

                    StatusPill(
                        label = if (state.isPaused) "Paused"
                        else if (state.direction == TransferDirection.SENT) "Sending Encrypted"
                        else "Receiving Encrypted",
                        active = !state.isPaused,
                    )

                    Text(
                        text = "$pct%",
                        style = MaterialTheme.typography.displayLarge,
                        color = MaterialTheme.colorScheme.primary,
                    )

                    AlterSendCard(contentPadding = 20.dp) {
                        Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
                            Text(
                                text = "$senderLabel  →  $receiverLabel",
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Text(
                                text = state.currentFileName,
                                style = MaterialTheme.typography.titleLarge,
                                color = MaterialTheme.colorScheme.onSurface,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                            )
                            LinearProgressIndicator(
                                progress = { animatedProgress },
                                color = MaterialTheme.colorScheme.primary,
                                trackColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.16f),
                                strokeCap = StrokeCap.Round,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(10.dp)
                                    .clip(RoundedCornerShape(8.dp)),
                            )
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                            ) {
                                Text(
                                    text = "${FileStorageHelper.formatBytes(state.bytesTransferred)} / ${FileStorageHelper.formatBytes(state.totalBytes)}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurface,
                                )
                                Text(
                                    text = "File ${state.fileIndex} of ${state.fileCount}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                            ) {
                                Text(
                                    text = if (state.speedBps > 0) "${FileStorageHelper.formatBytes(state.speedBps)}/s" else "Measuring…",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.primary,
                                )
                                Text(
                                    text = if (state.isPaused) "Paused" else FileStorageHelper.formatEta(state.etaSeconds),
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        AlterSendSecondaryButton(
                            text = if (state.isPaused) "Resume" else "Pause",
                            icon = if (state.isPaused) Icons.Rounded.PlayArrow else Icons.Rounded.Pause,
                            onClick = onTogglePause,
                            modifier = Modifier.weight(1f),
                            testTag = "pause_resume_button",
                        )
                        AlterSendSecondaryButton(
                            text = "Cancel",
                            icon = Icons.Rounded.Cancel,
                            onClick = onCancel,
                            modifier = Modifier.weight(1f),
                            testTag = "cancel_transfer_button",
                        )
                    }
                }

                is TransferSessionState.Verifying -> {
                    CircularProgressIndicator(
                        color = MaterialTheme.colorScheme.primary,
                        strokeWidth = 4.dp,
                        modifier = Modifier.size(64.dp),
                    )
                    Text(
                        text = "Verifying Integrity",
                        style = MaterialTheme.typography.displayMedium,
                        color = MaterialTheme.colorScheme.onBackground,
                        textAlign = TextAlign.Center,
                    )
                    Text(
                        text = "Checking SHA-256 digest for ${state.currentFileName} (${state.fileIndex}/${state.fileCount})…",
                        style = MaterialTheme.typography.bodyLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = TextAlign.Center,
                    )
                }

                is TransferSessionState.Failed -> {
                    Box(
                        modifier = Modifier
                            .size(72.dp)
                            .clip(CircleShape)
                            .background(StatusError.copy(alpha = 0.14f)),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.ErrorOutline,
                            contentDescription = null,
                            tint = StatusError,
                            modifier = Modifier.size(38.dp),
                        )
                    }
                    Text(
                        text = "Transfer Interrupted",
                        style = MaterialTheme.typography.displayMedium,
                        color = MaterialTheme.colorScheme.onBackground,
                        textAlign = TextAlign.Center,
                    )
                    Text(
                        text = state.reason,
                        style = MaterialTheme.typography.bodyLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = TextAlign.Center,
                    )
                    Text(
                        text = "Incomplete temporary files have been cleaned up automatically.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = TextAlign.Center,
                    )
                    AlterSendPrimaryButton(
                        text = "Return Home",
                        icon = Icons.Rounded.Home,
                        onClick = onDismissToHome,
                        modifier = Modifier.fillMaxWidth(),
                        testTag = "transfer_error_home_button",
                    )
                }

                is TransferSessionState.Cancelled -> {
                    Text(
                        text = "Transfer Cancelled",
                        style = MaterialTheme.typography.displayMedium,
                        color = MaterialTheme.colorScheme.onBackground,
                        textAlign = TextAlign.Center,
                    )
                    Text(
                        text = "The session was aborted cleanly and temporary files were removed.",
                        style = MaterialTheme.typography.bodyLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = TextAlign.Center,
                    )
                    AlterSendPrimaryButton(
                        text = "Return Home",
                        icon = Icons.Rounded.Home,
                        onClick = onDismissToHome,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }

                else -> {
                    AlterSendPrimaryButton(
                        text = "Return Home",
                        icon = Icons.Rounded.Home,
                        onClick = onDismissToHome,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            }
        }
    }
}

@Composable
fun TransferCompleteScreen(
    summary: TransferSummary,
    onOpenFile: () -> Unit,
    onShareAgain: () -> Unit,
    onReturnHome: () -> Unit,
) {
    BackHandler(onBack = onReturnHome)

    val checkProgress = remember { Animatable(0f) }
    LaunchedEffect(Unit) {
        checkProgress.animateTo(
            targetValue = 1f,
            animationSpec = tween(durationMillis = 650, easing = FastOutSlowInEasing),
        )
    }

    val primary = MaterialTheme.colorScheme.primary
    val onPrimary = MaterialTheme.colorScheme.onPrimary

    Box(
        modifier = Modifier
            .fillMaxSize()
            .padding(20.dp),
        contentAlignment = Alignment.Center,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .widthIn(max = 520.dp)
                .verticalScroll(rememberScrollState()),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(18.dp),
        ) {
            Box(
                modifier = Modifier
                    .size(96.dp)
                    .clip(CircleShape)
                    .background(primary),
                contentAlignment = Alignment.Center,
            ) {
                Canvas(modifier = Modifier.size(48.dp)) {
                    val path = Path().apply {
                        moveTo(size.width * 0.16f, size.height * 0.54f)
                        lineTo(size.width * 0.40f, size.height * 0.78f)
                        lineTo(size.width * 0.84f, size.height * 0.24f)
                    }
                    val measure = PathMeasure()
                    measure.setPath(path, false)
                    val segment = Path()
                    measure.getSegment(0f, measure.length * checkProgress.value, segment, true)
                    drawPath(
                        path = segment,
                        color = onPrimary,
                        style = Stroke(width = 10f, cap = StrokeCap.Round, join = StrokeJoin.Round),
                    )
                }
            }

            Text(
                text = if (summary.direction == TransferDirection.SENT) "Sent Securely" else "Received Securely",
                style = MaterialTheme.typography.displayMedium,
                color = MaterialTheme.colorScheme.onBackground,
                textAlign = TextAlign.Center,
            )

            StatusPill(
                label = if (summary.verifiedChecksum) "SHA-256 Verified" else "Completed",
                active = true,
                tint = StatusSuccess,
            )

            AlterSendCard(contentPadding = 20.dp) {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    SummaryRow(
                        label = "Files Transferred",
                        value = "${summary.fileCount} (${summary.primaryFileName}${if (summary.fileCount > 1) " +${summary.fileCount - 1}" else ""})",
                    )
                    SummaryRow(
                        label = "Total Size",
                        value = FileStorageHelper.formatBytes(summary.totalBytes),
                    )
                    SummaryRow(
                        label = "Duration",
                        value = FileStorageHelper.formatDuration(summary.durationMs),
                    )
                    SummaryRow(
                        label = if (summary.direction == TransferDirection.SENT) "Recipient" else "Sender",
                        value = summary.peerName,
                    )
                    SummaryRow(
                        label = "Destination",
                        value = summary.destinationLabel,
                    )
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                if (!summary.lastFileUri.isNullOrBlank()) {
                    AlterSendSecondaryButton(
                        text = "Open File",
                        icon = Icons.Rounded.OpenInNew,
                        onClick = onOpenFile,
                        modifier = Modifier.weight(1f),
                        testTag = "complete_open_file_button",
                    )
                }
                AlterSendSecondaryButton(
                    text = "Share Again",
                    icon = Icons.Rounded.Repeat,
                    onClick = onShareAgain,
                    modifier = Modifier.weight(1f),
                    testTag = "complete_share_again_button",
                )
            }

            AlterSendPrimaryButton(
                text = "Return Home",
                icon = Icons.Rounded.Home,
                onClick = onReturnHome,
                modifier = Modifier.fillMaxWidth(),
                testTag = "complete_return_home_button",
            )
        }
    }
}

@Composable
private fun SummaryRow(label: String, value: String) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.Top,
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Text(
            text = value,
            style = MaterialTheme.typography.titleSmall,
            color = MaterialTheme.colorScheme.onSurface,
            textAlign = TextAlign.End,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier
                .padding(start = 16.dp)
                .weight(1f, fill = false),
        )
    }
}
