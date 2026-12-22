package com.example.core.network

import android.net.Uri
import com.example.core.crypto.sha256Hex
import com.example.data.DeviceKind
import com.example.data.TransferDirection
import org.json.JSONObject
import java.net.Inet4Address
import java.net.NetworkInterface
import java.util.UUID

data class PeerDevice(
    val id: String,
    val name: String,
    val host: String,
    val port: Int,
    val kind: DeviceKind = DeviceKind.PHONE,
    val fingerprint: String,
    val lastSeenMs: Long = System.currentTimeMillis(),
    val isManualInvite: Boolean = false,
)

data class SelectedFileItem(
    val id: String = UUID.randomUUID().toString(),
    val uri: Uri,
    val displayName: String,
    val mimeType: String,
    val sizeBytes: Long,
    val relativeFolder: String = "",
)

data class OfferFileMeta(
    val name: String,
    val mimeType: String,
    val sizeBytes: Long,
    val relativeFolder: String = "",
)

data class IncomingFileOffer(
    val sessionId: String,
    val senderName: String,
    val senderFingerprint: String,
    val senderKind: DeviceKind,
    val sasCode: String,
    val files: List<OfferFileMeta>,
    val totalBytes: Long,
)

data class TransferSummary(
    val direction: TransferDirection,
    val peerName: String,
    val peerFingerprint: String,
    val fileCount: Int,
    val primaryFileName: String,
    val primaryMimeType: String,
    val totalBytes: Long,
    val durationMs: Long,
    val destinationLabel: String,
    val verifiedChecksum: Boolean,
    val lastFileUri: String?,
)

sealed interface TransferSessionState {
    data object Idle : TransferSessionState
    data object Discovering : TransferSessionState
    data class Connecting(val peerName: String) : TransferSessionState
    data class WaitingForApproval(
        val peerName: String,
        val isReceiver: Boolean,
        val sasCode: String,
        val incomingOffer: IncomingFileOffer? = null,
    ) : TransferSessionState

    data class Transferring(
        val direction: TransferDirection,
        val peerName: String,
        val fileIndex: Int,
        val fileCount: Int,
        val currentFileName: String,
        val bytesTransferred: Long,
        val totalBytes: Long,
        val speedBps: Long,
        val etaSeconds: Long,
        val isPaused: Boolean,
        val sasCode: String,
    ) : TransferSessionState

    data class Verifying(
        val direction: TransferDirection,
        val peerName: String,
        val currentFileName: String,
        val fileIndex: Int,
        val fileCount: Int,
    ) : TransferSessionState

    data class Completed(val summary: TransferSummary) : TransferSessionState
    data class Failed(val reason: String, val peerName: String? = null) : TransferSessionState
    data class Cancelled(val peerName: String? = null) : TransferSessionState
}

/**
 * Short-lived QR/pairing invitation payload.
 * Never embeds private encryption keys — only host, port, session ID, expiry,
 * pairing code SHA-256 hash, and public identity fingerprint.
 */
data class PairingInvite(
    val host: String,
    val port: Int,
    val deviceName: String,
    val fingerprint: String,
    val kind: DeviceKind,
    val codeHash: String,
    val sessionId: String,
    val expiresAtMs: Long,
) {
    val isExpired: Boolean get() = System.currentTimeMillis() > expiresAtMs

    fun matchesCode(rawCode: String): Boolean {
        val cleaned = rawCode.filter { it.isDigit() }
        if (cleaned.length != 6) return false
        return sha256Hex("$sessionId:$cleaned").equals(codeHash, ignoreCase = true)
    }

    fun toQrString(): String {
        val json = JSONObject().apply {
            put("v", 1)
            put("h", host)
            put("p", port)
            put("n", deviceName)
            put("fp", fingerprint)
            put("k", kind.name)
            put("ch", codeHash)
            put("sid", sessionId)
            put("exp", expiresAtMs)
        }
        return "altersend://pair#$json"
    }

    companion object {
        fun create(
            host: String,
            port: Int,
            deviceName: String,
            fingerprint: String,
            pairingCode: String,
            ttlMinutes: Long = 5,
        ): PairingInvite {
            val sid = UUID.randomUUID().toString().take(12)
            return PairingInvite(
                host = host,
                port = port,
                deviceName = deviceName,
                fingerprint = fingerprint,
                kind = DeviceKind.PHONE,
                codeHash = sha256Hex("$sid:$pairingCode"),
                sessionId = sid,
                expiresAtMs = System.currentTimeMillis() + (ttlMinutes * 60_000L),
            )
        }

        fun parse(raw: String): PairingInvite? {
            val jsonPart = if (raw.startsWith("altersend://pair#")) {
                raw.removePrefix("altersend://pair#")
            } else {
                raw.trim()
            }
            return runCatching {
                val obj = JSONObject(jsonPart)
                if (obj.optInt("v", 0) != 1) return null
                val host = obj.getString("h").takeIf { it.isNotBlank() } ?: return null
                val port = obj.getInt("p").takeIf { it in 1024..65535 } ?: return null
                val name = obj.getString("n").take(28)
                val fp = obj.getString("fp").take(24)
                val kindStr = obj.optString("k", DeviceKind.PHONE.name)
                val kind = runCatching { DeviceKind.valueOf(kindStr) }.getOrDefault(DeviceKind.PHONE)
                val ch = obj.getString("ch")
                val sid = obj.getString("sid")
                val exp = obj.getLong("exp")
                PairingInvite(host, port, name, fp, kind, ch, sid, exp)
            }.getOrNull()
        }
    }
}

object NetworkInfoHelper {
    const val DEFAULT_PORT = 53317
    const val SERVICE_TYPE = "_altersend._tcp."

    fun getLocalIpv4Address(): String {
        return runCatching {
            val interfaces = NetworkInterface.getNetworkInterfaces() ?: return "127.0.0.1"
            for (intf in interfaces) {
                if (!intf.isUp || intf.isLoopback) continue
                val addrs = intf.inetAddresses
                while (addrs.hasMoreElements()) {
                    val addr = addrs.nextElement()
                    if (!addr.isLoopbackAddress && addr is Inet4Address) {
                        val ip = addr.hostAddress ?: continue
                        if (!ip.startsWith("169.254.")) return ip
                    }
                }
            }
            "127.0.0.1"
        }.getOrDefault("127.0.0.1")
    }
}
