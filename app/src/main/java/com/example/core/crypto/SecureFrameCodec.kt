package com.example.core.crypto

import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.IOException
import java.nio.ByteBuffer
import java.util.concurrent.atomic.AtomicLong
import javax.crypto.Cipher
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

/**
 * Corrected AAD-bound frame codec where the 8-byte monotonic sequence number
 * is authenticated as GCM AAD on both sides, and the 1-byte frame type is
 * sealed inside the ciphertext payload.
 */
class SecureFrameCodec(
    private val txKey: SecretKeySpec,
    private val rxKey: SecretKeySpec,
    val sasCode: String,
) {
    private val txSeq = AtomicLong(0)
    private val rxSeq = AtomicLong(0)
    private val txLock = Any()
    private val rxLock = Any()

    companion object {
        const val TYPE_CONTROL: Byte = 0x01
        const val TYPE_CHUNK: Byte = 0x02
        private const val MAX_FRAME_BYTES = 2 * 1024 * 1024
    }

    fun write(out: DataOutputStream, type: Byte, payload: ByteArray) {
        synchronized(txLock) {
            val seq = txSeq.getAndIncrement()
            val seqBytes = ByteBuffer.allocate(8).putLong(seq).array()
            val nonce = ByteBuffer.allocate(12)
                .putInt(0x41534E44)
                .putLong(seq)
                .array()

            val plaintext = ByteArray(1 + payload.size)
            plaintext[0] = type
            System.arraycopy(payload, 0, plaintext, 1, payload.size)

            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.ENCRYPT_MODE, txKey, GCMParameterSpec(128, nonce))
            cipher.updateAAD(seqBytes)
            val encrypted = cipher.doFinal(plaintext)

            out.writeLong(seq)
            out.writeInt(encrypted.size)
            out.write(encrypted)
            out.flush()
        }
    }

    fun read(input: DataInputStream): Pair<Byte, ByteArray> {
        synchronized(rxLock) {
            val seq = input.readLong()
            val expected = rxSeq.getAndIncrement()
            if (seq != expected) {
                throw IOException("Replay or out-of-order frame (expected $expected, got $seq)")
            }
            val length = input.readInt()
            if (length <= 17 || length > MAX_FRAME_BYTES) {
                throw IOException("Invalid encrypted frame size: $length")
            }
            val encrypted = ByteArray(length)
            input.readFully(encrypted)

            val seqBytes = ByteBuffer.allocate(8).putLong(seq).array()
            val nonce = ByteBuffer.allocate(12)
                .putInt(0x41534E44)
                .putLong(seq)
                .array()

            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.DECRYPT_MODE, rxKey, GCMParameterSpec(128, nonce))
            cipher.updateAAD(seqBytes)
            val plaintext = cipher.doFinal(encrypted)
            val type = plaintext[0]
            val body = plaintext.copyOfRange(1, plaintext.size)
            return type to body
        }
    }
}
