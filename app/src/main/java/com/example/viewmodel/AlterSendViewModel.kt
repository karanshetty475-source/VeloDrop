package com.example.viewmodel

import android.app.Application
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.AlterSendApp
import com.example.core.crypto.DeviceIdentity
import com.example.core.crypto.generatePairingCode
import com.example.core.network.NetworkInfoHelper
import com.example.core.network.PairingInvite
import com.example.core.network.PeerDevice
import com.example.core.network.SelectedFileItem
import com.example.core.network.TransferSessionState
import com.example.core.network.TransferSummary
import com.example.core.storage.DeviceNameHelper
import com.example.core.storage.FileStorageHelper
import com.example.data.AppPreferences
import com.example.data.DeviceKind
import com.example.data.ThemeMode
import com.example.data.TransferDirection
import com.example.data.TransferRecordEntity
import com.example.data.TrustedDeviceEntity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

enum class HistoryFilter { ALL, SENT, RECEIVED }

data class PairingSessionInfo(
    val pairingCode: String,
    val invite: PairingInvite,
    val secondsRemaining: Long,
)

class AlterSendViewModel(application: Application) : AndroidViewModel(application) {
    private val app = application as AlterSendApp
    private val prefsRepo = app.preferencesRepository
    private val repository = app.repository
    private val nsd = app.nsdManager
    private val engine = app.transferEngine

    val systemDeviceName: String = DeviceNameHelper.getSystemDeviceName(application)

    val preferences: StateFlow<AppPreferences> = prefsRepo.preferencesFlow.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5000),
        initialValue = AppPreferences(
            deviceName = systemDeviceName,
            avatarId = 0,
            themeMode = ThemeMode.LIGHT,
            autoAcceptTrustedOnly = false,
            downloadTreeUri = null,
            downloadFolderLabel = "Downloads / VeloDrop",
            onboardingCompleted = false,
            chunkSizeKb = 64,
        ),
    )

    val allHistory: StateFlow<List<TransferRecordEntity>> = repository.allHistory.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5000),
        initialValue = emptyList(),
    )

    val recentHistory: StateFlow<List<TransferRecordEntity>> = repository.recentHistory.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5000),
        initialValue = emptyList(),
    )

    val trustedDevices: StateFlow<List<TrustedDeviceEntity>> = repository.trustedDevices.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5000),
        initialValue = emptyList(),
    )

    private val _historyFilter = MutableStateFlow(HistoryFilter.ALL)
    val historyFilter: StateFlow<HistoryFilter> = _historyFilter.asStateFlow()

    val filteredHistory: StateFlow<List<TransferRecordEntity>> = combine(
        allHistory,
        _historyFilter,
    ) { list, filter ->
        when (filter) {
            HistoryFilter.ALL -> list
            HistoryFilter.SENT -> list.filter { it.direction == TransferDirection.SENT.name }
            HistoryFilter.RECEIVED -> list.filter { it.direction == TransferDirection.RECEIVED.name }
        }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val discoveredPeers: StateFlow<List<PeerDevice>> = nsd.peers
    val isDiscovering: StateFlow<Boolean> = nsd.isDiscovering
    val isAdvertising: StateFlow<Boolean> = nsd.isAdvertising
    val isReceiving: StateFlow<Boolean> = engine.isReceiving
    val listeningPort: StateFlow<Int> = engine.listeningPort
    val transferState: StateFlow<TransferSessionState> = engine.state
    val localFingerprint: String = engine.localFingerprint

    private val _selectedFiles = MutableStateFlow<List<SelectedFileItem>>(emptyList())
    val selectedFiles: StateFlow<List<SelectedFileItem>> = _selectedFiles.asStateFlow()

    private val _localIp = MutableStateFlow(NetworkInfoHelper.getLocalIpv4Address())
    val localIp: StateFlow<String> = _localIp.asStateFlow()

    private val _pairingInfo = MutableStateFlow<PairingSessionInfo?>(null)
    val pairingInfo: StateFlow<PairingSessionInfo?> = _pairingInfo.asStateFlow()

    private val _pendingScannedInvite = MutableStateFlow<PairingInvite?>(null)
    val pendingScannedInvite: StateFlow<PairingInvite?> = _pendingScannedInvite.asStateFlow()

    private val _uiMessage = MutableStateFlow<String?>(null)
    val uiMessage: StateFlow<String?> = _uiMessage.asStateFlow()

    private val _lastCompletedSummary = MutableStateFlow<TransferSummary?>(null)
    val lastCompletedSummary: StateFlow<TransferSummary?> = _lastCompletedSummary.asStateFlow()

    init {
        viewModelScope.launch {
            transferState.collect { st ->
                if (st is TransferSessionState.Completed) {
                    _lastCompletedSummary.value = st.summary
                }
            }
        }
        viewModelScope.launch {
            while (true) {
                delay(1000L)
                _pairingInfo.update { info ->
                    if (info == null) {
                        null
                    } else {
                        val rem = ((info.invite.expiresAtMs - System.currentTimeMillis()) / 1000L)
                            .coerceAtLeast(0L)
                        if (rem == 0L) createNewPairingSession(preferences.value.deviceName, listeningPort.value)
                        else info.copy(secondsRemaining = rem)
                    }
                }
            }
        }
    }

    fun refreshLocalIp() {
        _localIp.value = NetworkInfoHelper.getLocalIpv4Address()
    }

    fun completeOnboarding() {
        viewModelScope.launch { prefsRepo.setOnboardingCompleted(true) }
    }

    fun startDiscovery() {
        refreshLocalIp()
        nsd.startDiscovery()
    }

    fun refreshDiscovery() {
        refreshLocalIp()
        nsd.refreshDiscovery()
    }

    fun stopDiscovery() {
        nsd.stopDiscovery()
    }

    fun setReceiveMode(enabled: Boolean) {
        if (enabled) {
            refreshLocalIp()
            engine.startReceiveMode(preferences.value.deviceName)
            rotatePairingInvite()
        } else {
            engine.stopReceiveMode()
        }
    }

    fun rotatePairingInvite() {
        refreshLocalIp()
        _pairingInfo.value = createNewPairingSession(preferences.value.deviceName, listeningPort.value)
    }

    private fun createNewPairingSession(deviceName: String, port: Int): PairingSessionInfo {
        val code = generatePairingCode()
        val invite = PairingInvite.create(
            host = NetworkInfoHelper.getLocalIpv4Address(),
            port = port,
            deviceName = deviceName,
            fingerprint = localFingerprint,
            pairingCode = code,
            ttlMinutes = 5,
        )
        return PairingSessionInfo(
            pairingCode = code,
            invite = invite,
            secondsRemaining = 300L,
        )
    }

    fun addFilesFromUris(uris: List<Uri>) {
        if (uris.isEmpty()) return
        viewModelScope.launch(Dispatchers.IO) {
            val resolved = uris.mapNotNull { FileStorageHelper.resolveFileMetadata(app, it) }
            _selectedFiles.update { current ->
                val existingUris = current.map { it.uri.toString() }.toSet()
                current + resolved.filterNot { it.uri.toString() in existingUris }
            }
            if (resolved.isNotEmpty()) {
                _uiMessage.value = "Added ${resolved.size} file${if (resolved.size == 1) "" else "s"}."
            }
        }
    }

    fun addFolderTree(treeUri: Uri) {
        viewModelScope.launch(Dispatchers.IO) {
            val resolved = FileStorageHelper.resolveFolderFiles(app, treeUri)
            if (resolved.isEmpty()) {
                _uiMessage.value = "Selected folder has no readable files."
                return@launch
            }
            _selectedFiles.update { current ->
                val existingUris = current.map { it.uri.toString() }.toSet()
                current + resolved.filterNot { it.uri.toString() in existingUris }
            }
            _uiMessage.value = "Added ${resolved.size} files from folder."
        }
    }

    fun removeSelectedFile(id: String) {
        _selectedFiles.update { list -> list.filterNot { it.id == id } }
    }

    fun clearSelectedFiles() {
        _selectedFiles.value = emptyList()
    }

    fun sendToPeer(peer: PeerDevice): Boolean {
        val files = _selectedFiles.value
        if (files.isEmpty()) {
            _uiMessage.value = "Select files to send first."
            return false
        }
        engine.sendFiles(peer, files)
        return true
    }

    fun handleQrPayload(raw: String) {
        val invite = PairingInvite.parse(raw)
        if (invite == null) {
            _uiMessage.value = "Invalid VeloDrop QR code."
            return
        }
        if (invite.isExpired) {
            _uiMessage.value = "This pairing invitation has expired. Ask the receiver to refresh."
            return
        }
        if (invite.fingerprint == localFingerprint) {
            _uiMessage.value = "That QR code belongs to this device."
            return
        }
        _pendingScannedInvite.value = invite
    }

    fun dismissScannedInvite() {
        _pendingScannedInvite.value = null
    }

    fun confirmManualOrQrConnect(host: String, portText: String, code: String, alias: String = "Paired Device"): PeerDevice? {
        val cleanHost = host.trim()
        val port = portText.trim().toIntOrNull() ?: NetworkInfoHelper.DEFAULT_PORT
        if (cleanHost.isBlank() || port !in 1024..65535) {
            _uiMessage.value = "Enter a valid local IP address and port."
            return null
        }
        val cleanCode = code.filter { it.isDigit() }
        if (cleanCode.isNotEmpty() && cleanCode.length != 6) {
            _uiMessage.value = "Pairing code must be 6 digits."
            return null
        }
        return PeerDevice(
            id = "manual-$cleanHost:$port",
            name = alias.ifBlank { "Device at $cleanHost" },
            host = cleanHost,
            port = port,
            kind = DeviceKind.PHONE,
            fingerprint = "MANUAL-${cleanCode.ifBlank { "LAN" }}",
            isManualInvite = true,
        )
    }

    fun respondToIncomingOffer(accept: Boolean, trustSender: Boolean) {
        engine.respondToOffer(accept, trustSender)
    }

    fun togglePauseTransfer() {
        engine.togglePause()
    }

    fun cancelTransfer() {
        engine.cancelActiveTransfer()
    }

    fun resetTransferState() {
        engine.resetState()
    }

    fun setHistoryFilter(filter: HistoryFilter) {
        _historyFilter.value = filter
    }

    fun deleteHistoryItem(id: Long) {
        viewModelScope.launch { repository.deleteHistoryItem(id) }
    }

    fun clearHistory() {
        viewModelScope.launch {
            repository.clearHistory()
            _uiMessage.value = "Transfer history cleared."
        }
    }

    fun updateDeviceName(name: String) {
        val sanitized = DeviceNameHelper.sanitize(name)
        if (sanitized == null) {
            _uiMessage.value = "Device name cannot be empty."
            return
        }
        viewModelScope.launch {
            prefsRepo.setDeviceName(sanitized)
            if (isReceiving.value) {
                nsd.startAdvertising(sanitized, listeningPort.value)
                _pairingInfo.value = createNewPairingSession(sanitized, listeningPort.value)
            }
        }
    }

    fun resetDeviceNameToSystem() {
        viewModelScope.launch {
            prefsRepo.resetDeviceNameToSystem()
            if (isReceiving.value) {
                nsd.startAdvertising(systemDeviceName, listeningPort.value)
                _pairingInfo.value = createNewPairingSession(systemDeviceName, listeningPort.value)
            }
            _uiMessage.value = "Device name reset to $systemDeviceName."
        }
    }

    fun updateAvatarId(id: Int) {
        viewModelScope.launch { prefsRepo.setAvatarId(id) }
    }

    fun updateThemeMode(mode: ThemeMode) {
        viewModelScope.launch { prefsRepo.setThemeMode(mode) }
    }

    fun updateAutoAcceptTrustedOnly(enabled: Boolean) {
        viewModelScope.launch { prefsRepo.setAutoAcceptTrustedOnly(enabled) }
    }

    fun updateChunkSizeKb(kb: Int) {
        viewModelScope.launch { prefsRepo.setChunkSizeKb(kb) }
    }

    fun updateDownloadTree(uri: Uri?) {
        viewModelScope.launch {
            if (uri == null) {
                prefsRepo.setDownloadLocation(null, "Downloads / VeloDrop")
            } else {
                val label = uri.lastPathSegment?.substringAfterLast(':')?.ifBlank { "Custom Folder" }
                    ?: "Custom Folder"
                prefsRepo.setDownloadLocation(uri.toString(), label)
            }
        }
    }

    fun removeTrustedDevice(fingerprint: String) {
        viewModelScope.launch {
            repository.removeTrustedDevice(fingerprint)
            _uiMessage.value = "Device removed from trusted list."
        }
    }

    fun clearUiMessage() {
        _uiMessage.value = null
    }

    fun openFile(uriString: String?, mimeType: String) {
        FileStorageHelper.openFileIntent(app, uriString, mimeType)
    }

    fun shortFingerprint(): String = DeviceIdentity.shortFingerprint(localFingerprint)

    override fun onCleared() {
        super.onCleared()
        nsd.stopDiscovery()
        engine.stopReceiveMode()
    }
}
