package com.photohub.core.discovery

import android.content.Context
import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import android.net.wifi.WifiManager
import android.util.Log
import kotlinx.coroutines.*
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.net.InetAddress

class NsdPhoneBrowser(private val context: Context) {

    private val nsdManager = context.getSystemService(Context.NSD_SERVICE) as? NsdManager
    private val wifiManager = context.applicationContext.getSystemService(Context.WIFI_SERVICE) as? WifiManager

    private var multicastLock: WifiManager.MulticastLock? = null
    private var discoveryListener: NsdManager.DiscoveryListener? = null
    private val browserScope = CoroutineScope(Dispatchers.IO + SupervisorJob())

    private val _discoveredHubs = MutableStateFlow<List<DiscoveredHub>>(emptyList())
    val discoveredHubs: StateFlow<List<DiscoveredHub>> = _discoveredHubs.asStateFlow()

    private val resolveQueue = Channel<NsdServiceInfo>(Channel.UNLIMITED)
    var isBrowsing: Boolean = false
        private set

    init {
        startResolveWorker()
    }

    private fun startResolveWorker() {
        browserScope.launch {
            for (service in resolveQueue) {
                resolveServiceSequentially(service)
            }
        }
    }

    fun startBrowsing() {
        if (isBrowsing || nsdManager == null) return

        // Acquire Multicast lock to ensure router mDNS packets reach the phone
        try {
            multicastLock = wifiManager?.createMulticastLock("PhotoHub::NsdBrowserMulticast")?.apply {
                setReferenceCounted(true)
                acquire()
            }
        } catch (e: Exception) {
            Log.w(TAG, "Could not acquire MulticastLock", e)
        }

        _discoveredHubs.value = emptyList()

        discoveryListener = object : NsdManager.DiscoveryListener {
            override fun onDiscoveryStarted(regType: String) {
                isBrowsing = true
                Log.d(TAG, "Service discovery started: $regType")
            }

            override fun onServiceFound(service: NsdServiceInfo) {
                Log.d(TAG, "Discovered potential service: ${service.serviceName}")
                if (service.serviceType.contains("photohub")) {
                    resolveQueue.trySend(service)
                }
            }

            override fun onServiceLost(service: NsdServiceInfo) {
                Log.d(TAG, "Service lost: ${service.serviceName}")
                val cleanName = service.serviceName.removePrefix("PhotoHub-")
                val current = _discoveredHubs.value.toMutableList()
                current.removeAll { it.name == cleanName }
                _discoveredHubs.value = current
            }

            override fun onDiscoveryStopped(serviceType: String) {
                isBrowsing = false
                Log.d(TAG, "Discovery stopped: $serviceType")
            }

            override fun onStartDiscoveryFailed(serviceType: String, errorCode: Int) {
                isBrowsing = false
                Log.e(TAG, "Start discovery failed: $errorCode")
                stopBrowsing()
            }

            override fun onStopDiscoveryFailed(serviceType: String, errorCode: Int) {
                isBrowsing = false
                Log.e(TAG, "Stop discovery failed: $errorCode")
            }
        }

        try {
            nsdManager.discoverServices(
                NsdHubBroadcaster.SERVICE_TYPE,
                NsdManager.PROTOCOL_DNS_SD,
                discoveryListener
            )
        } catch (e: Exception) {
            Log.e(TAG, "Error initiating discoverServices", e)
            isBrowsing = false
        }
    }

    private suspend fun resolveServiceSequentially(service: NsdServiceInfo) = withContext(Dispatchers.IO) {
        val completable = CompletableDeferred<Unit>()

        val resolveListener = object : NsdManager.ResolveListener {
            override fun onResolveFailed(serviceInfo: NsdServiceInfo, errorCode: Int) {
                Log.w(TAG, "Resolve failed for ${serviceInfo.serviceName}: code $errorCode")
                completable.complete(Unit)
            }

            override fun onServiceResolved(serviceInfo: NsdServiceInfo) {
                val host: InetAddress? = serviceInfo.host
                val port: Int = serviceInfo.port
                val hostAddress = host?.hostAddress

                if (!hostAddress.isNullOrBlank() && port > 0) {
                    val cleanName = serviceInfo.serviceName.removePrefix("PhotoHub-")
                    val hub = DiscoveredHub(
                        id = "$hostAddress:$port",
                        name = cleanName,
                        host = hostAddress,
                        port = port
                    )

                    val current = _discoveredHubs.value.toMutableList()
                    val existingIdx = current.indexOfFirst { it.id == hub.id }
                    if (existingIdx != -1) {
                        current[existingIdx] = hub
                    } else {
                        current.add(hub)
                    }
                    _discoveredHubs.value = current
                    Log.d(TAG, "Resolved hub: ${hub.name} at ${hub.host}:${hub.port}")
                }
                completable.complete(Unit)
            }
        }

        try {
            nsdManager?.resolveService(service, resolveListener)
            // Wait with a 3-second safety timeout so one stalled resolution never blocks the queue
            withTimeoutOrNull(3000) { completable.await() }
        } catch (e: Exception) {
            Log.w(TAG, "Exception resolving service", e)
        }
    }

    fun stopBrowsing() {
        if (discoveryListener != null && nsdManager != null) {
            try {
                nsdManager.stopServiceDiscovery(discoveryListener)
            } catch (e: Exception) {
                Log.w(TAG, "Error stopping discovery", e)
            } finally {
                discoveryListener = null
                isBrowsing = false
            }
        }

        try {
            multicastLock?.let { if (it.isHeld) it.release() }
            multicastLock = null
        } catch (_: Exception) {}
    }

    fun destroy() {
        stopBrowsing()
        resolveQueue.close()
        browserScope.cancel()
    }

    companion object {
        private const val TAG = "NsdPhoneBrowser"
    }
}
