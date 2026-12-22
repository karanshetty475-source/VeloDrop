package com.example.core.network

import android.content.Context
import com.example.core.crypto.DeviceIdentity
import com.example.core.crypto.EphemeralKeyPair
import com.example.core.crypto.SecureFrameCodec
import com.example.core.storage.FileStorageHelper
import com.example.data.AlterSendRepository
import com.example.data.DeviceKind
import com.example.data.PreferencesRepository
import com.example.data.TransferDirection
import com.example.data.TransferOutcome
import com.example.data.TransferRecordEntity
import com.example.data.TrustedDeviceEntity
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.File
import java.io.FileOutputStream
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import java.security.MessageDigest
import java.util.UUID
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Real bidirectional peer-to-peer LAN transfer engine.
 * - Uses ephemeral ECDH P-256 + HKDF-SHA256 + AES-256-GCM frame encryption.
 * - Streams files in configurable chunks (default 64 KB) — never loads whole files in RAM.
 * - Supports explicit receiver approval, trusted-device auto-accept, pause/resume, cancel,
 *   SHA-256 file integrity verification, deduplication, and automatic temp file cleanup.
 */
class TransferEngine(
    context: Context,
    private val repository: AlterSendRepository,
    private val preferencesRepository: PreferencesRepository,
    val nsdManager: NsdDiscoveryManager,
) {
    private val appContext = context.applicationContext
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private val _state = MutableStateFlow<TransferSessionState>(TransferSessionState.Idle)
    val state: StateFlow<TransferSessionState> = _state.asStateFlow()

    private val _isReceiving = MutableStateFlow(false)
    val isReceiving: StateFlow<Boolean> = _isReceiving.asStateFlow()

    private val _listeningPort = MutableStateFlow(NetworkInfoHelper.DEFAULT_PORT)
    val listeningPort: StateFlow<Int> = _listeningPort.asStateFlow()

    private var serverSocket: ServerSocket? = null
    private var serverJob: Job? = null
    private var activeTransferJob: Job? = null
    private var activeClientSocket: Socket? = null

    private val isPaused = AtomicBoolean(false)
    private val isCancelled = AtomicBoolean(false)
    private val pauseMonitor = Object()

    private var approvalDeferred: CompletableDeferred<Pair<Boolean, Boolean>>? = null

    val localFingerprint: String = DeviceIdentity.getOrCreateFingerprint()

    init {
        FileStorageHelper.cleanupStaleTempFiles(appContext)
    }

    fun startReceiveMode(deviceName: String) {
        if (_isReceiving.value && serverSocket?.isClosed == false) return
        stopReceiveMode()

        serverJob = scope.launch {
            val bound = runCatching {
                ServerSocket(NetworkInfoHelper.DEFAULT_PORT).apply { reuseAddress = true }
            }.getOrElse {
                ServerSocket(0).apply { reuseAddress = true }
            }
            serverSocket = bound
            _listeningPort.value = bound.localPort
            _isReceiving.value = true
            nsdManager.startAdvertising(deviceName, bound.localPort)

            while (!bound.isClosed) {
                val client = runCatching { bound.accept() }.getOrNull() ?: break
                handleIncomingConnection(client)
            }
            _isReceiving.value = false
        }
    }

    fun stopReceiveMode() {
        nsdManager.stopAdvertising()
        runCatching { serverSocket?.close() }
        serverSocket = null
        serverJob?.cancel()
        serverJob = null
        _isReceiving.value = false
    }

    fun respondToOffer(accept: Boolean, trustSender: Boolean = false) {
        approvalDeferred?.complete(accept to trustSender)
    }

    fun togglePause() {
        val next = !isPaused.get()
        isPaused.set(next)
        val cur = _state.value
        if (cur is TransferSessionState.Transferring) {
            _state.value = cur.copy(isPaused = next)
        }
        if (!next) {
            synchronized(pauseMonitor) { pauseMonitor.notifyAll() }
        }
    }

    fun cancelActiveTransfer() {
        isCancelled.set(true)
        isPaused.set(false)
        synchronized(pauseMonitor) { pauseMonitor.notifyAll() }
        approvalDeferred?.complete(false to false)
        runCatching { activeClientSocket?.close() }
        activeTransferJob?.cancel()
        FileStorageHelper.cleanupStaleTempFiles(appContext)
        val peerName = when (val cur = _state.value) {
            is TransferSessionState.Connecting -> cur.peerName
            is TransferSessionState.WaitingForApproval -> cur.peerName
            is TransferSessionState.Transferring -> cur.peerName
            is TransferSessionState.Verifying -> cur.peerName
            else -> null
        }
        _state.value = TransferSessionState.Cancelled(peerName)
    }

    fun resetState() {
        _state.value = TransferSessionState.Idle
    }

    fun sendFiles(peer: PeerDevice, files: List<SelectedFileItem>) {
        if (files.isEmpty()) {
            _state.value = TransferSessionState.Failed("Select at least one file before sending.")
            return
        }
        isPaused.set(false)
        isCancelled.set(false)
        activeTransferJob?.cancel()

        activeTransferJob = scope.launch {
            val prefs = preferencesRepository.preferencesFlow.first()
            val startedAt = System.currentTimeMillis()
            val totalBytes = files.sumOf { it.sizeBytes.coerceAtLeast(0L) }
            val socket = Socket()
            activeClientSocket = socket

            try {
                _state.value = TransferSessionState.Connecting(peer.name)
                socket.connect(InetSocketAddress(peer.host, peer.port), 10_000)
                socket.tcpNoDelay = true
                socket.soTimeout = 30_000

                val input = DataInputStream(socket.getInputStream())
                val output = DataOutputStream(socket.getOutputStream())

                // 1. Ephemeral ECDH handshake
                val eph = EphemeralKeyPair()
                val helloOut = JSONObject().apply {
                    put("v", 1)
                    put("name", prefs.deviceName)
                    put("fp", localFingerprint)
                    put("kind", DeviceKind.PHONE.name)
                    put("pub", eph.publicKeyBase64)
                    put("nonce", eph.nonceBase64)
                }
                writePlainJson(output, helloOut)
                val helloIn = readPlainJson(input)
                val peerName = helloIn.optString("name", peer.name).take(28)
                val peerFp = helloIn.optString("fp", peer.fingerprint)

                val codec = eph.deriveSession(
                    peerPublicKeyBase64 = helloIn.getString("pub"),
                    peerNonceBase64 = helloIn.getString("nonce"),
                    isInitiator = true,
                )

                // 2. Send encrypted file offer
                val sessionId = UUID.randomUUID().toString()
                val filesJson = JSONArray()
                files.forEach { file ->
                    filesJson.put(
                        JSONObject().apply {
                            put("name", file.displayName)
                            put("mime", file.mimeType)
                            put("size", file.sizeBytes)
                            put("folder", file.relativeFolder)
                        },
                    )
                }
                val offerJson = JSONObject().apply {
                    put("type", "OFFER")
                    put("sid", sessionId)
                    put("files", filesJson)
                    put("totalBytes", totalBytes)
                }
                codec.write(output, SecureFrameCodec.TYPE_CONTROL, offerJson.toString().toByteArray(Charsets.UTF_8))

                _state.value = TransferSessionState.WaitingForApproval(
                    peerName = peerName,
                    isReceiver = false,
                    sasCode = codec.sasCode,
                )

                // 3. Await explicit receiver decision
                val (_, approvalBytes) = codec.read(input)
                val approval = JSONObject(String(approvalBytes, Charsets.UTF_8))
                if (approval.optString("type") != "APPROVAL" || !approval.optBoolean("accepted", false)) {
                    val reason = approval.optString("reason", "Transfer declined by $peerName.")
                    recordHistory(
                        direction = TransferDirection.SENT,
                        peerName = peerName,
                        peerFp = peerFp,
                        files = files.map { OfferFileMeta(it.displayName, it.mimeType, it.sizeBytes) },
                        totalBytes = totalBytes,
                        durationMs = System.currentTimeMillis() - startedAt,
                        outcome = TransferOutcome.DECLINED,
                        verified = false,
                        destLabel = peerName,
                        lastUri = files.firstOrNull()?.uri?.toString(),
                    )
                    _state.value = TransferSessionState.Failed(reason, peerName)
                    return@launch
                }

                // 4. Stream files in chunks with SHA-256 integrity computation
                val chunkSize = prefs.chunkSizeKb * 1024
                var globalTransferred = 0L
                var speedWindowBytes = 0L
                var speedWindowStart = System.currentTimeMillis()
                var currentSpeedBps = 0L

                for ((index, item) in files.withIndex()) {
                    checkCancelled()
                    val digest = MessageDigest.getInstance("SHA-256")
                    val startMsg = JSONObject().apply {
                        put("type", "FILE_START")
                        put("idx", index)
                        put("name", item.displayName)
                        put("mime", item.mimeType)
                        put("size", item.sizeBytes)
                    }
                    codec.write(output, SecureFrameCodec.TYPE_CONTROL, startMsg.toString().toByteArray(Charsets.UTF_8))

                    val buffer = ByteArray(chunkSize)
                    var fileBytes = 0L
                    appContext.contentResolver.openInputStream(item.uri)?.use { stream ->
                        while (true) {
                            checkCancelled()
                            waitIfPaused()
                            val read = stream.read(buffer)
                            if (read <= 0) break
                            val chunk = if (read == buffer.size) buffer else buffer.copyOf(read)
                            digest.update(chunk)
                            codec.write(output, SecureFrameCodec.TYPE_CHUNK, chunk)
                            fileBytes += read
                            globalTransferred += read
                            speedWindowBytes += read

                            val now = System.currentTimeMillis()
                            val elapsed = now - speedWindowStart
                            if (elapsed >= 250L) {
                                currentSpeedBps = (speedWindowBytes * 1000L) / elapsed.coerceAtLeast(1L)
                                speedWindowBytes = 0L
                                speedWindowStart = now
                                val remaining = (totalBytes - globalTransferred).coerceAtLeast(0L)
                                val eta = if (currentSpeedBps > 0) remaining / currentSpeedBps else 0L
                                _state.value = TransferSessionState.Transferring(
                                    direction = TransferDirection.SENT,
                                    peerName = peerName,
                                    fileIndex = index + 1,
                                    fileCount = files.size,
                                    currentFileName = item.displayName,
                                    bytesTransferred = globalTransferred,
                                    totalBytes = totalBytes.coerceAtLeast(globalTransferred),
                                    speedBps = currentSpeedBps,
                                    etaSeconds = eta,
                                    isPaused = isPaused.get(),
                                    sasCode = codec.sasCode,
                                )
                            }
                        }
                    } ?: error("Cannot read ${item.displayName}")

                    val shaHex = digest.digest().joinToString("") { "%02x".format(it) }
                    _state.value = TransferSessionState.Verifying(
                        direction = TransferDirection.SENT,
                        peerName = peerName,
                        currentFileName = item.displayName,
                        fileIndex = index + 1,
                        fileCount = files.size,
                    )
                    val doneMsg = JSONObject().apply {
                        put("type", "FILE_DONE")
                        put("idx", index)
                        put("sha256", shaHex)
                        put("bytes", fileBytes)
                    }
                    codec.write(output, SecureFrameCodec.TYPE_CONTROL, doneMsg.toString().toByteArray(Charsets.UTF_8))

                    val (_, ackBytes) = codec.read(input)
                    val ack = JSONObject(String(ackBytes, Charsets.UTF_8))
                    if (!ack.optBoolean("verified", false)) {
                        error("Integrity verification failed on receiver for ${item.displayName}")
                    }
                }

                val durationMs = System.currentTimeMillis() - startedAt
                recordHistory(
                    direction = TransferDirection.SENT,
                    peerName = peerName,
                    peerFp = peerFp,
                    files = files.map { OfferFileMeta(it.displayName, it.mimeType, it.sizeBytes) },
                    totalBytes = globalTransferred,
                    durationMs = durationMs,
                    outcome = TransferOutcome.COMPLETED,
                    verified = true,
                    destLabel = "Sent to $peerName",
                    lastUri = files.firstOrNull()?.uri?.toString(),
                )
                _state.value = TransferSessionState.Completed(
                    TransferSummary(
                        direction = TransferDirection.SENT,
                        peerName = peerName,
                        peerFingerprint = peerFp,
                        fileCount = files.size,
                        primaryFileName = files.first().displayName,
                        primaryMimeType = files.first().mimeType,
                        totalBytes = globalTransferred,
                        durationMs = durationMs,
                        destinationLabel = "Delivered securely to $peerName",
                        verifiedChecksum = true,
                        lastFileUri = files.first().uri.toString(),
                    ),
                )
            } catch (e: Throwable) {
                if (!isCancelled.get()) {
                    _state.value = TransferSessionState.Failed(
                        reason = e.message ?: "Connection lost during transfer.",
                        peerName = peer.name,
                    )
                }
            } finally {
                runCatching { socket.close() }
                activeClientSocket = null
            }
        }
    }

    private suspend fun handleIncomingConnection(socket: Socket) {
        activeClientSocket = socket
        isPaused.set(false)
        isCancelled.set(false)
        val startedAt = System.currentTimeMillis()
        var currentTempFile: File? = null

        try {
            socket.tcpNoDelay = true
            socket.soTimeout = 45_000
            val input = DataInputStream(socket.getInputStream())
            val output = DataOutputStream(socket.getOutputStream())
            val prefs = preferencesRepository.preferencesFlow.first()

            // 1. Handshake
            val helloIn = readPlainJson(input)
            val senderName = helloIn.optString("name", "Unknown Device").take(28)
            val senderFp = helloIn.optString("fp", "UNKNOWN")
            val senderKind = runCatching {
                DeviceKind.valueOf(helloIn.optString("kind", DeviceKind.PHONE.name))
            }.getOrDefault(DeviceKind.PHONE)

            val eph = EphemeralKeyPair()
            val helloOut = JSONObject().apply {
                put("v", 1)
                put("name", prefs.deviceName)
                put("fp", localFingerprint)
                put("kind", DeviceKind.PHONE.name)
                put("pub", eph.publicKeyBase64)
                put("nonce", eph.nonceBase64)
            }
            writePlainJson(output, helloOut)
            val codec = eph.deriveSession(
                peerPublicKeyBase64 = helloIn.getString("pub"),
                peerNonceBase64 = helloIn.getString("nonce"),
                isInitiator = false,
            )

            // 2. Receive encrypted offer
            val (_, offerBytes) = codec.read(input)
            val offerJson = JSONObject(String(offerBytes, Charsets.UTF_8))
            if (offerJson.optString("type") != "OFFER") error("Unexpected handshake payload")

            val sid = offerJson.optString("sid", UUID.randomUUID().toString())
            val totalBytes = offerJson.optLong("totalBytes", 0L)
            val arr = offerJson.getJSONArray("files")
            val metas = buildList {
                for (i in 0 until arr.length()) {
                    val o = arr.getJSONObject(i)
                    add(
                        OfferFileMeta(
                            name = FileStorageHelper.sanitizeFileName(o.getString("name")),
                            mimeType = o.optString("mime", "application/octet-stream"),
                            sizeBytes = o.optLong("size", 0L).coerceAtLeast(0L),
                            relativeFolder = o.optString("folder", ""),
                        ),
                    )
                }
            }

            if (!FileStorageHelper.hasSufficientSpace(appContext, totalBytes)) {
                val deny = JSONObject().apply {
                    put("type", "APPROVAL")
                    put("accepted", false)
                    put("reason", "Receiver has insufficient free storage.")
                }
                codec.write(output, SecureFrameCodec.TYPE_CONTROL, deny.toString().toByteArray(Charsets.UTF_8))
                _state.value = TransferSessionState.Failed("Insufficient storage space to receive files.", senderName)
                return
            }

            // 3. Explicit user approval unless auto-accept + trusted fingerprint match
            val trusted = repository.isDeviceTrusted(senderFp)
            val shouldAutoAccept = prefs.autoAcceptTrustedOnly && trusted
            val accepted: Boolean
            val trustSender: Boolean
            if (shouldAutoAccept) {
                accepted = true
                trustSender = false
            } else {
                val offer = IncomingFileOffer(
                    sessionId = sid,
                    senderName = senderName,
                    senderFingerprint = senderFp,
                    senderKind = senderKind,
                    sasCode = codec.sasCode,
                    files = metas,
                    totalBytes = totalBytes,
                )
                val deferred = CompletableDeferred<Pair<Boolean, Boolean>>()
                approvalDeferred = deferred
                _state.value = TransferSessionState.WaitingForApproval(
                    peerName = senderName,
                    isReceiver = true,
                    sasCode = codec.sasCode,
                    incomingOffer = offer,
                )
                val decision = deferred.await()
                approvalDeferred = null
                accepted = decision.first
                trustSender = decision.second
            }

            if (!accepted) {
                val deny = JSONObject().apply {
                    put("type", "APPROVAL")
                    put("accepted", false)
                    put("reason", "Transfer declined.")
                }
                codec.write(output, SecureFrameCodec.TYPE_CONTROL, deny.toString().toByteArray(Charsets.UTF_8))
                recordHistory(
                    direction = TransferDirection.RECEIVED,
                    peerName = senderName,
                    peerFp = senderFp,
                    files = metas,
                    totalBytes = totalBytes,
                    durationMs = System.currentTimeMillis() - startedAt,
                    outcome = TransferOutcome.DECLINED,
                    verified = false,
                    destLabel = "Declined",
                    lastUri = null,
                )
                _state.value = TransferSessionState.Idle
                return
            }

            if (trustSender && senderFp.isNotBlank() && senderFp != "UNKNOWN") {
                repository.trustDevice(
                    TrustedDeviceEntity(
                        fingerprint = senderFp,
                        deviceName = senderName,
                        deviceKind = senderKind.name,
                    ),
                )
            }

            val approveMsg = JSONObject().apply {
                put("type", "APPROVAL")
                put("accepted", true)
            }
            codec.write(output, SecureFrameCodec.TYPE_CONTROL, approveMsg.toString().toByteArray(Charsets.UTF_8))

            // 4. Receive encrypted chunks into temp .part file, verify SHA-256, commit safely
            var globalBytes = 0L
            var speedWindowBytes = 0L
            var speedWindowStart = System.currentTimeMillis()
            var currentSpeedBps = 0L
            var lastCommittedUri: String? = null
            var lastDestLabel = prefs.downloadFolderLabel

            for ((index, meta) in metas.withIndex()) {
                checkCancelled()
                val (_, startBytes) = codec.read(input)
                val startJson = JSONObject(String(startBytes, Charsets.UTF_8))
                if (startJson.optString("type") != "FILE_START") error("Expected FILE_START")

                val tempFile = File(
                    FileStorageHelper.getReceivedTempDir(appContext),
                    "${UUID.randomUUID()}.part",
                )
                currentTempFile = tempFile
                val digest = MessageDigest.getInstance("SHA-256")
                var fileBytes = 0L
                val expectedSha: String

                FileOutputStream(tempFile).use { fos ->
                    while (true) {
                        checkCancelled()
                        waitIfPaused()
                        val (frameType, body) = codec.read(input)
                        if (frameType == SecureFrameCodec.TYPE_CHUNK) {
                            digest.update(body)
                            fos.write(body)
                            fileBytes += body.size
                            globalBytes += body.size
                            speedWindowBytes += body.size

                            val now = System.currentTimeMillis()
                            val elapsed = now - speedWindowStart
                            if (elapsed >= 250L) {
                                currentSpeedBps = (speedWindowBytes * 1000L) / elapsed.coerceAtLeast(1L)
                                speedWindowBytes = 0L
                                speedWindowStart = now
                                val remaining = (totalBytes - globalBytes).coerceAtLeast(0L)
                                val eta = if (currentSpeedBps > 0) remaining / currentSpeedBps else 0L
                                _state.value = TransferSessionState.Transferring(
                                    direction = TransferDirection.RECEIVED,
                                    peerName = senderName,
                                    fileIndex = index + 1,
                                    fileCount = metas.size,
                                    currentFileName = meta.name,
                                    bytesTransferred = globalBytes,
                                    totalBytes = totalBytes.coerceAtLeast(globalBytes),
                                    speedBps = currentSpeedBps,
                                    etaSeconds = eta,
                                    isPaused = isPaused.get(),
                                    sasCode = codec.sasCode,
                                )
                            }
                        } else {
                            val done = JSONObject(String(body, Charsets.UTF_8))
                            if (done.optString("type") != "FILE_DONE") error("Expected FILE_DONE")
                            expectedSha = done.getString("sha256")
                            break
                        }
                    }
                    fos.flush()
                }

                _state.value = TransferSessionState.Verifying(
                    direction = TransferDirection.RECEIVED,
                    peerName = senderName,
                    currentFileName = meta.name,
                    fileIndex = index + 1,
                    fileCount = metas.size,
                )
                val actualSha = digest.digest().joinToString("") { "%02x".format(it) }
                val ok = actualSha.equals(expectedSha, ignoreCase = true)
                val ack = JSONObject().apply {
                    put("type", "FILE_ACK")
                    put("verified", ok)
                }
                codec.write(output, SecureFrameCodec.TYPE_CONTROL, ack.toString().toByteArray(Charsets.UTF_8))

                if (!ok) {
                    tempFile.delete()
                    currentTempFile = null
                    error("SHA-256 checksum mismatch for ${meta.name}. File discarded safely.")
                }

                val (uri, destLabel) = FileStorageHelper.commitVerifiedFile(
                    context = appContext,
                    tempFile = tempFile,
                    desiredName = meta.name,
                    mimeType = meta.mimeType,
                    downloadTreeUri = prefs.downloadTreeUri,
                )
                currentTempFile = null
                lastCommittedUri = uri?.toString()
                lastDestLabel = destLabel
            }

            val durationMs = System.currentTimeMillis() - startedAt
            recordHistory(
                direction = TransferDirection.RECEIVED,
                peerName = senderName,
                peerFp = senderFp,
                files = metas,
                totalBytes = globalBytes,
                durationMs = durationMs,
                outcome = TransferOutcome.COMPLETED,
                verified = true,
                destLabel = lastDestLabel,
                lastUri = lastCommittedUri,
            )
            _state.value = TransferSessionState.Completed(
                TransferSummary(
                    direction = TransferDirection.RECEIVED,
                    peerName = senderName,
                    peerFingerprint = senderFp,
                    fileCount = metas.size,
                    primaryFileName = metas.first().name,
                    primaryMimeType = metas.first().mimeType,
                    totalBytes = globalBytes,
                    durationMs = durationMs,
                    destinationLabel = lastDestLabel,
                    verifiedChecksum = true,
                    lastFileUri = lastCommittedUri,
                ),
            )
        } catch (e: Throwable) {
            currentTempFile?.delete()
            if (!isCancelled.get()) {
                _state.value = TransferSessionState.Failed(
                    reason = e.message ?: "Incoming transfer interrupted.",
                )
            }
        } finally {
            runCatching { socket.close() }
            activeClientSocket = null
        }
    }

    private fun writePlainJson(out: DataOutputStream, json: JSONObject) {
        val bytes = json.toString().toByteArray(Charsets.UTF_8)
        out.writeInt(bytes.size)
        out.write(bytes)
        out.flush()
    }

    private fun readPlainJson(input: DataInputStream): JSONObject {
        val length = input.readInt()
        if (length <= 2 || length > 64 * 1024) error("Invalid handshake frame size")
        val bytes = ByteArray(length)
        input.readFully(bytes)
        return JSONObject(String(bytes, Charsets.UTF_8))
    }

    private fun checkCancelled() {
        if (isCancelled.get()) throw InterruptedException("Cancelled")
    }

    private fun waitIfPaused() {
        while (isPaused.get() && !isCancelled.get()) {
            synchronized(pauseMonitor) { pauseMonitor.wait(200L) }
        }
    }

    private suspend fun recordHistory(
        direction: TransferDirection,
        peerName: String,
        peerFp: String,
        files: List<OfferFileMeta>,
        totalBytes: Long,
        durationMs: Long,
        outcome: TransferOutcome,
        verified: Boolean,
        destLabel: String,
        lastUri: String?,
    ) {
        val first = files.firstOrNull() ?: return
        repository.recordTransfer(
            TransferRecordEntity(
                direction = direction.name,
                peerName = peerName,
                peerFingerprint = peerFp,
                fileCount = files.size,
                primaryFileName = first.name,
                primaryMimeType = first.mimeType,
                totalBytes = totalBytes,
                durationMs = durationMs.coerceAtLeast(0L),
                outcome = outcome.name,
                verifiedChecksum = verified,
                destinationLabel = destLabel,
                lastFileUri = lastUri,
            ),
        )
    }
}
