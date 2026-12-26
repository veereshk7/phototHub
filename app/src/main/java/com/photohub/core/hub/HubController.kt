package com.photohub.core.hub

import android.content.Context
import android.os.Environment
import android.util.Log
import com.photohub.core.discovery.NsdHubBroadcaster
import com.photohub.core.gallery.VaultMediaScanner
import com.photohub.core.network.NetworkUtils
import com.photohub.core.service.MediaTransferService
import com.photohub.core.settings.AppPreferences
import com.photohub.hub.server.HubMediaServer
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import java.io.File

class HubController(
    private val appContext: Context,
    private val appPreferences: AppPreferences
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    val port: Int = DEFAULT_PORT

    val storageDir: File = run {
        val picturesDir = appContext.getExternalFilesDir(Environment.DIRECTORY_PICTURES)
            ?: File(appContext.filesDir, "PhotoHubStorage")
        File(picturesDir, "PhotoHubVault").apply { mkdirs() }
    }

    val mediaScanner = VaultMediaScanner(storageDir)

    private val nsdBroadcaster = NsdHubBroadcaster(appContext)
    private var hubServer: HubMediaServer? = null

    private val _isRunning = MutableStateFlow(false)
    val isRunning: StateFlow<Boolean> = _isRunning.asStateFlow()

    private val _localIp = MutableStateFlow("127.0.0.1")
    val localIp: StateFlow<String> = _localIp.asStateFlow()

    private val _lastError = MutableStateFlow<String?>(null)
    val lastError: StateFlow<String?> = _lastError.asStateFlow()

    /** Called by UI or Settings to start the Hub inside the foreground service (survives lock screen). */
    fun startHub() {
        _lastError.value = null
        refreshNetworkAndScan()
        try {
            MediaTransferService.start(appContext)
        } catch (t: Throwable) {
            Log.e(TAG, "Foreground service start failed; falling back to in-process server", t)
            _lastError.value = "Background service warning: ${t.javaClass.simpleName}: ${t.message}"
            // Still try to run server in-process so Main Hub stays usable while app is open
            startServerAsync()
        }
    }

    /** Called by UI, Settings, or Notification Stop action to shut down the Hub. */
    fun stopHub() {
        scope.launch {
            stopServerInternal()
        }
        try {
            MediaTransferService.stop(appContext)
        } catch (t: Throwable) {
            Log.w(TAG, "Error stopping MediaTransferService", t)
        }
    }

    /** Starts the HTTP stream server & mDNS broadcaster safely on a background thread. */
    fun startServerAsync(onReady: (ip: String, port: Int, error: String?) -> Unit = { _, _, _ -> }) {
        scope.launch {
            val error = startServerInternal()
            onReady(_localIp.value, port, error)
        }
    }

    /** Must be called off the main thread. Returns error message on failure, or null on success. */
    @Synchronized
    fun startServerInternal(): String? {
        return try {
            val ip = NetworkUtils.getLocalIpAddress()
            _localIp.value = ip

            if (hubServer?.isRunning == true) {
                _isRunning.value = true
                _lastError.value = null
                return null
            }

            val serverName = appPreferences.deviceName.value
            val server = HubMediaServer(
                port = port,
                storageDirectory = storageDir,
                serverNameProvider = { appPreferences.deviceName.value },
                isolateByIpProvider = { appPreferences.isolateByClientIp.value },
                webAssetReader = { assetName ->
                    runCatching {
                        appContext.assets.open("web/$assetName").use { it.readBytes() }
                    }.getOrNull()
                },
                onMediaReceived = { file, _, sha256 ->
                    mediaScanner.registerNewMedia(file, sha256)
                },
                onMediaDeleted = { file ->
                    mediaScanner.removeMedia(file)
                },
                onVaultChanged = {
                    mediaScanner.scanVault()
                }
            )
            server.start()
            hubServer = server

            try {
                nsdBroadcaster.startBroadcasting(port = port, customDeviceName = serverName)
            } catch (nsdErr: Throwable) {
                Log.w(TAG, "NSD broadcast failed", nsdErr)
            }

            _isRunning.value = true
            _lastError.value = null
            scope.launch { mediaScanner.scanVault() }
            null
        } catch (t: Throwable) {
            Log.e(TAG, "Failed to start HubMediaServer", t)
            hubServer = null
            _isRunning.value = false
            val msg = "Hub server failed to start: ${t.javaClass.simpleName}: ${t.message}"
            _lastError.value = msg
            msg
        }
    }

    /** Detaches the current server & stops NSD synchronously so a background thread can stop it without racing restarts. */
    @Synchronized
    fun detachAndStopNsd(): HubMediaServer? {
        try {
            nsdBroadcaster.stopBroadcasting()
        } catch (t: Throwable) {
            Log.w(TAG, "Error stopping NSD broadcaster", t)
        }
        val old = hubServer
        hubServer = null
        _isRunning.value = false
        return old
    }

    /** Must be called off the main thread when possible. */
    fun stopServerInternal() {
        val old = detachAndStopNsd()
        try {
            old?.stop()
        } catch (t: Throwable) {
            Log.w(TAG, "Error stopping HubMediaServer", t)
        }
    }

    fun refreshNetworkAndScan() {
        scope.launch {
            _localIp.value = NetworkUtils.getLocalIpAddress()
            mediaScanner.scanVault()
        }
    }

    companion object {
        private const val TAG = "HubController"
        const val DEFAULT_PORT = 8989
    }
}
