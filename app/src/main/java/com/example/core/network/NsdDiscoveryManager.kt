package com.example.core.network

import android.content.Context
import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import android.net.wifi.WifiManager
import android.os.Build
import com.example.data.DeviceKind
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import java.util.concurrent.ConcurrentLinkedQueue
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Real Android NSD (mDNS / Bonjour-compatible `_altersend._tcp.`) local-network
 * service registration and discovery manager with MulticastLock lifecycle
 * and serialized service resolution.
 */
class NsdDiscoveryManager(
    context: Context,
    private val localFingerprint: String,
) {
    private val appContext = context.applicationContext
    private val nsdManager = appContext.getSystemService(Context.NSD_SERVICE) as? NsdManager
    private val wifiManager = appContext.getSystemService(Context.WIFI_SERVICE) as? WifiManager
    private var multicastLock: WifiManager.MulticastLock? = null

    private val _peers = MutableStateFlow<List<PeerDevice>>(emptyList())
    val peers: StateFlow<List<PeerDevice>> = _peers.asStateFlow()

    private val _isDiscovering = MutableStateFlow(false)
    val isDiscovering: StateFlow<Boolean> = _isDiscovering.asStateFlow()

    private val _isAdvertising = MutableStateFlow(false)
    val isAdvertising: StateFlow<Boolean> = _isAdvertising.asStateFlow()

    private var discoveryListener: NsdManager.DiscoveryListener? = null
    private var registrationListener: NsdManager.RegistrationListener? = null
    private var registeredServiceName: String? = null

    private val resolveQueue = ConcurrentLinkedQueue<NsdServiceInfo>()
    private val isResolving = AtomicBoolean(false)

    fun startDiscovery() {
        val manager = nsdManager ?: return
        if (_isDiscovering.value) return
        acquireMulticastLock()

        val listener = object : NsdManager.DiscoveryListener {
            override fun onDiscoveryStarted(regType: String) {
                _isDiscovering.value = true
            }

            override fun onServiceFound(service: NsdServiceInfo) {
                if (service.serviceType?.contains("altersend") != true) return
                if (service.serviceName == registeredServiceName) return
                resolveQueue.add(service)
                drainResolveQueue()
            }

            override fun onServiceLost(service: NsdServiceInfo) {
                val lostName = service.serviceName ?: return
                _peers.update { list -> list.filterNot { it.id == lostName } }
            }

            override fun onDiscoveryStopped(serviceType: String) {
                _isDiscovering.value = false
            }

            override fun onStartDiscoveryFailed(serviceType: String, errorCode: Int) {
                _isDiscovering.value = false
            }

            override fun onStopDiscoveryFailed(serviceType: String, errorCode: Int) {
                _isDiscovering.value = false
            }
        }
        discoveryListener = listener
        runCatching {
            manager.discoverServices(NetworkInfoHelper.SERVICE_TYPE, NsdManager.PROTOCOL_DNS_SD, listener)
        }.onFailure {
            _isDiscovering.value = false
        }
    }

    fun stopDiscovery() {
        val manager = nsdManager ?: return
        val listener = discoveryListener ?: return
        discoveryListener = null
        runCatching { manager.stopServiceDiscovery(listener) }
        _isDiscovering.value = false
        releaseMulticastLockIfIdle()
    }

    fun startAdvertising(deviceName: String, port: Int, deviceKind: DeviceKind = DeviceKind.PHONE) {
        val manager = nsdManager ?: return
        stopAdvertising()
        acquireMulticastLock()

        val shortFp = localFingerprint.replace("-", "").take(6)
        val serviceInfo = NsdServiceInfo().apply {
            serviceName = "VeloDrop-$shortFp"
            serviceType = NetworkInfoHelper.SERVICE_TYPE
            setPort(port)
            setAttribute("name", deviceName.take(24))
            setAttribute("kind", deviceKind.name)
            setAttribute("fp", localFingerprint)
            setAttribute("v", "1")
        }

        val listener = object : NsdManager.RegistrationListener {
            override fun onServiceRegistered(info: NsdServiceInfo) {
                registeredServiceName = info.serviceName
                _isAdvertising.value = true
            }

            override fun onRegistrationFailed(serviceInfo: NsdServiceInfo, errorCode: Int) {
                _isAdvertising.value = false
            }

            override fun onServiceUnregistered(serviceInfo: NsdServiceInfo) {
                registeredServiceName = null
                _isAdvertising.value = false
            }

            override fun onUnregistrationFailed(serviceInfo: NsdServiceInfo, errorCode: Int) {
                _isAdvertising.value = false
            }
        }
        registrationListener = listener
        runCatching {
            manager.registerService(serviceInfo, NsdManager.PROTOCOL_DNS_SD, listener)
        }.onFailure {
            _isAdvertising.value = false
        }
    }

    fun stopAdvertising() {
        val manager = nsdManager ?: return
        val listener = registrationListener ?: return
        registrationListener = null
        runCatching { manager.unregisterService(listener) }
        _isAdvertising.value = false
        registeredServiceName = null
        releaseMulticastLockIfIdle()
    }

    fun refreshDiscovery() {
        stopDiscovery()
        _peers.value = emptyList()
        startDiscovery()
    }

    private fun drainResolveQueue() {
        val manager = nsdManager ?: return
        if (!isResolving.compareAndSet(false, true)) return
        val next = resolveQueue.poll()
        if (next == null) {
            isResolving.set(false)
            return
        }

        @Suppress("DEPRECATION")
        val resolveListener = object : NsdManager.ResolveListener {
            override fun onResolveFailed(serviceInfo: NsdServiceInfo, errorCode: Int) {
                isResolving.set(false)
                drainResolveQueue()
            }

            override fun onServiceResolved(serviceInfo: NsdServiceInfo) {
                val attrs = serviceInfo.attributes
                val fp = attrs["fp"]?.toString(Charsets.UTF_8) ?: ""
                if (fp.isNotBlank() && fp == localFingerprint) {
                    isResolving.set(false)
                    drainResolveQueue()
                    return
                }
                val hostAddr = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                    serviceInfo.hostAddresses.firstOrNull()?.hostAddress
                } else {
                    serviceInfo.host?.hostAddress
                }
                if (!hostAddr.isNullOrBlank() && serviceInfo.port > 0) {
                    val peerName = attrs["name"]?.toString(Charsets.UTF_8)
                        ?.takeIf { it.isNotBlank() } ?: serviceInfo.serviceName
                    val kindRaw = attrs["kind"]?.toString(Charsets.UTF_8) ?: DeviceKind.PHONE.name
                    val kind = runCatching { DeviceKind.valueOf(kindRaw) }.getOrDefault(DeviceKind.PHONE)
                    val peer = PeerDevice(
                        id = serviceInfo.serviceName,
                        name = peerName,
                        host = hostAddr,
                        port = serviceInfo.port,
                        kind = kind,
                        fingerprint = fp.ifBlank { serviceInfo.serviceName.takeLast(8) },
                        lastSeenMs = System.currentTimeMillis(),
                    )
                    _peers.update { existing ->
                        (existing.filterNot { it.id == peer.id || (it.host == peer.host && it.port == peer.port) } + peer)
                            .sortedBy { it.name.lowercase() }
                    }
                }
                isResolving.set(false)
                drainResolveQueue()
            }
        }
        runCatching {
            @Suppress("DEPRECATION")
            manager.resolveService(next, resolveListener)
        }.onFailure {
            isResolving.set(false)
            drainResolveQueue()
        }
    }

    private fun acquireMulticastLock() {
        runCatching {
            if (multicastLock == null) {
                multicastLock = wifiManager?.createMulticastLock("altersend_mdns")?.apply {
                    setReferenceCounted(false)
                }
            }
            if (multicastLock?.isHeld == false) {
                multicastLock?.acquire()
            }
        }
    }

    private fun releaseMulticastLockIfIdle() {
        if (!_isDiscovering.value && !_isAdvertising.value) {
            runCatching {
                if (multicastLock?.isHeld == true) {
                    multicastLock?.release()
                }
            }
        }
    }
}
