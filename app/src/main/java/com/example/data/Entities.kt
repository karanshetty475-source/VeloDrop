package com.example.data

import androidx.room.Entity
import androidx.room.PrimaryKey

enum class TransferDirection { SENT, RECEIVED }

enum class TransferOutcome { COMPLETED, FAILED, CANCELLED, DECLINED }

enum class DeviceKind { PHONE, TABLET, DESKTOP, UNKNOWN }

enum class ThemeMode { LIGHT, DARK, SYSTEM }

@Entity(tableName = "transfer_records")
data class TransferRecordEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val direction: String,
    val peerName: String,
    val peerFingerprint: String,
    val fileCount: Int,
    val primaryFileName: String,
    val primaryMimeType: String,
    val totalBytes: Long,
    val durationMs: Long,
    val outcome: String,
    val verifiedChecksum: Boolean,
    val destinationLabel: String,
    val lastFileUri: String?,
    val timestamp: Long = System.currentTimeMillis(),
)

@Entity(tableName = "trusted_devices")
data class TrustedDeviceEntity(
    @PrimaryKey val fingerprint: String,
    val deviceName: String,
    val deviceKind: String,
    val trustedAt: Long = System.currentTimeMillis(),
)

data class AppPreferences(
    val deviceName: String,
    val avatarId: Int,
    val themeMode: ThemeMode,
    val autoAcceptTrustedOnly: Boolean,
    val downloadTreeUri: String?,
    val downloadFolderLabel: String,
    val onboardingCompleted: Boolean,
    val chunkSizeKb: Int,
)
