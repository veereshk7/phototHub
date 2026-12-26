package com.photohub.core.discovery

import android.content.Context
import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import android.os.Build
import android.util.Log

class NsdHubBroadcaster(private val context: Context) {

    private val nsdManager = context.getSystemService(Context.NSD_SERVICE) as? NsdManager
    private var registrationListener: NsdManager.RegistrationListener? = null
    var isBroadcasting: Boolean = false
        private set

    fun startBroadcasting(port: Int = 8989, customDeviceName: String? = null) {
        if (isBroadcasting || nsdManager == null) return

        val deviceName = customDeviceName ?: "${Build.MANUFACTURER} ${Build.MODEL}"
        val serviceName = "PhotoHub-$deviceName"

        val serviceInfo = NsdServiceInfo().apply {
            this.serviceName = serviceName
            this.serviceType = SERVICE_TYPE
            this.port = port
        }

        registrationListener = object : NsdManager.RegistrationListener {
            override fun onServiceRegistered(registeredService: NsdServiceInfo) {
                isBroadcasting = true
                Log.d(TAG, "NSD Service registered successfully: ${registeredService.serviceName}")
            }

            override fun onRegistrationFailed(serviceInfo: NsdServiceInfo, errorCode: Int) {
                isBroadcasting = false
                Log.e(TAG, "NSD Registration failed with errorCode: $errorCode")
            }

            override fun onServiceUnregistered(arg0: NsdServiceInfo) {
                isBroadcasting = false
                Log.d(TAG, "NSD Service unregistered successfully")
            }

            override fun onUnregistrationFailed(serviceInfo: NsdServiceInfo, errorCode: Int) {
                isBroadcasting = false
                Log.e(TAG, "NSD Unregistration failed with errorCode: $errorCode")
            }
        }

        try {
            nsdManager.registerService(serviceInfo, NsdManager.PROTOCOL_DNS_SD, registrationListener)
        } catch (e: Exception) {
            Log.e(TAG, "Failed to register NSD service", e)
            isBroadcasting = false
        }
    }

    fun stopBroadcasting() {
        if (!isBroadcasting || nsdManager == null || registrationListener == null) return
        try {
            nsdManager.unregisterService(registrationListener)
        } catch (e: Exception) {
            Log.e(TAG, "Failed to unregister NSD service", e)
        } finally {
            registrationListener = null
            isBroadcasting = false
        }
    }

    companion object {
        const val SERVICE_TYPE = "_photohub._tcp."
        private const val TAG = "NsdHubBroadcaster"
    }
}
