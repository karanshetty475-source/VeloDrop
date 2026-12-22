package com.example.core.crypto

import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import java.nio.ByteBuffer
import java.security.KeyFactory
import java.security.KeyPair
import java.security.KeyPairGenerator
import java.security.KeyStore
import java.security.MessageDigest
import java.security.PublicKey
import java.security.SecureRandom
import java.security.spec.ECGenParameterSpec
import java.security.spec.X509EncodedKeySpec
import java.util.Arrays
import javax.crypto.KeyAgreement
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec

/**
 * Manages AlterSend's persistent Android Keystore device identity fingerprint
 * and ephemeral per-session ECDH P-256 + HKDF-SHA256 + AES-256-GCM transport security.
 */
object DeviceIdentity {
    private const val KEYSTORE_PROVIDER = "AndroidKeyStore"
    private const val ALIAS = "altersend_device_identity_v1"

    @Volatile
    private var cachedFingerprint: String? = null

    fun getOrCreateFingerprint(): String {
        cachedFingerprint?.let { return it }
        synchronized(this) {
            cachedFingerprint?.let { return it }
            val fp = runCatching {
                val ks = KeyStore.getInstance(KEYSTORE_PROVIDER).apply { load(null) }
                val entry = if (ks.containsAlias(ALIAS)) {
                    ks.getCertificate(ALIAS)?.publicKey?.encoded
                } else {
                    val kpg = KeyPairGenerator.getInstance(
                        KeyProperties.KEY_ALGORITHM_EC,
                        KEYSTORE_PROVIDER,
                    )
                    val spec = KeyGenParameterSpec.Builder(
                        ALIAS,
                        KeyProperties.PURPOSE_SIGN or KeyProperties.PURPOSE_VERIFY,
                    )
                        .setDigests(KeyProperties.DIGEST_SHA256)
                        .setAlgorithmParameterSpec(ECGenParameterSpec("secp256r1"))
                        .build()
                    kpg.initialize(spec)
                    kpg.generateKeyPair().public.encoded
                }
                val digest = MessageDigest.getInstance("SHA-256").digest(entry ?: ByteArray(0))
                formatFingerprint(digest)
            }.getOrElse {
                val fallback = ByteArray(16).also { SecureRandom().nextBytes(it) }
                formatFingerprint(fallback)
            }
            cachedFingerprint = fp
            return fp
        }
    }

    fun shortFingerprint(full: String): String = full.replace("-", "").take(8).uppercase()

    private fun formatFingerprint(bytes: ByteArray): String {
        val hex = bytes.take(6).joinToString("") { "%02X".format(it) }
        return "${hex.substring(0, 4)}-${hex.substring(4, 8)}-${hex.substring(8, 12)}"
    }
}

class EphemeralKeyPair {
    val keyPair: KeyPair = KeyPairGenerator.getInstance("EC").apply {
        initialize(ECGenParameterSpec("secp256r1"), SecureRandom())
    }.generateKeyPair()

    val publicKeyBase64: String
        get() = Base64.encodeToString(keyPair.public.encoded, Base64.NO_WRAP)

    val nonceBytes: ByteArray = ByteArray(32).also { SecureRandom().nextBytes(it) }

    val nonceBase64: String
        get() = Base64.encodeToString(nonceBytes, Base64.NO_WRAP)

    fun deriveSession(
        peerPublicKeyBase64: String,
        peerNonceBase64: String,
        isInitiator: Boolean,
    ): SecureFrameCodec {
        val peerKeyBytes = Base64.decode(peerPublicKeyBase64, Base64.NO_WRAP)
        val peerNonce = Base64.decode(peerNonceBase64, Base64.NO_WRAP)
        val peerPublicKey: PublicKey = KeyFactory.getInstance("EC")
            .generatePublic(X509EncodedKeySpec(peerKeyBytes))

        val agreement = KeyAgreement.getInstance("ECDH")
        agreement.init(keyPair.private)
        agreement.doPhase(peerPublicKey, true)
        val sharedSecret = agreement.generateSecret()

        val clientNonce = if (isInitiator) nonceBytes else peerNonce
        val serverNonce = if (isInitiator) peerNonce else nonceBytes
        val salt = MessageDigest.getInstance("SHA-256").apply {
            update("AlterSend-v1".toByteArray(Charsets.UTF_8))
            update(clientNonce)
            update(serverNonce)
        }.digest()

        val okm = hkdfSha256(
            ikm = sharedSecret,
            salt = salt,
            info = "altersend-aes-256-gcm-session".toByteArray(Charsets.UTF_8),
            length = 72,
        )
        Arrays.fill(sharedSecret, 0.toByte())

        val c2sKey = okm.copyOfRange(0, 32)
        val s2cKey = okm.copyOfRange(32, 64)
        val sasSeed = okm.copyOfRange(64, 72)
        val sasValue = (ByteBuffer.wrap(sasSeed).long and 0x7FFFFFFFFFFFFFFFL) % 1_000_000L
        val sasCode = "%06d".format(sasValue)

        return SecureFrameCodec(
            txKey = SecretKeySpec(if (isInitiator) c2sKey else s2cKey, "AES"),
            rxKey = SecretKeySpec(if (isInitiator) s2cKey else c2sKey, "AES"),
            sasCode = sasCode,
        )
    }

    private fun hkdfSha256(
        ikm: ByteArray,
        salt: ByteArray,
        info: ByteArray,
        length: Int,
    ): ByteArray {
        val mac = Mac.getInstance("HmacSHA256")
        mac.init(SecretKeySpec(salt, "HmacSHA256"))
        val prk = mac.doFinal(ikm)

        val result = ByteArray(length)
        var t = ByteArray(0)
        var offset = 0
        var counter: Byte = 1
        while (offset < length) {
            mac.init(SecretKeySpec(prk, "HmacSHA256"))
            mac.update(t)
            mac.update(info)
            mac.update(counter)
            t = mac.doFinal()
            val toCopy = minOf(t.size, length - offset)
            System.arraycopy(t, 0, result, offset, toCopy)
            offset += toCopy
            counter++
        }
        return result
    }
}

fun sha256Hex(bytes: ByteArray): String {
    val digest = MessageDigest.getInstance("SHA-256").digest(bytes)
    return digest.joinToString("") { "%02x".format(it) }
}

fun sha256Hex(text: String): String = sha256Hex(text.toByteArray(Charsets.UTF_8))

fun generatePairingCode(): String = "%06d".format(SecureRandom().nextInt(1_000_000))
