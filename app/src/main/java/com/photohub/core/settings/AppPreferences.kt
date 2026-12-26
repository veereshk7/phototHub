package com.photohub.core.settings

import android.content.Context
import android.os.Build
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

enum class DeviceRole(val title: String, val subtitle: String) {
    MAIN(
        title = "Main Hub",
        subtitle = "Receive, store, and stream media over Wi-Fi (even when locked)"
    ),
    CLIENT(
        title = "Client",
        subtitle = "Send media to Main, view streams, and download back"
    );

    companion object {
        fun fromKey(value: String?): DeviceRole? = when (value) {
            MAIN.name -> MAIN
            CLIENT.name -> CLIENT
            else -> null
        }
    }
}

class AppPreferences(context: Context) {

    private val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    private val _deviceRole = MutableStateFlow(DeviceRole.fromKey(prefs.getString(KEY_DEVICE_ROLE, null)))
    val deviceRole: StateFlow<DeviceRole?> = _deviceRole.asStateFlow()

    private val _deviceName = MutableStateFlow(
        prefs.getString(KEY_DEVICE_NAME, null)?.takeIf { it.isNotBlank() } ?: Build.MODEL
    )
    val deviceName: StateFlow<String> = _deviceName.asStateFlow()

    private val _lastServerIp = MutableStateFlow(prefs.getString(KEY_LAST_SERVER_IP, "") ?: "")
    val lastServerIp: StateFlow<String> = _lastServerIp.asStateFlow()

    private val _isolateByClientIp = MutableStateFlow(prefs.getBoolean(KEY_ISOLATE_BY_IP, true))
    val isolateByClientIp: StateFlow<Boolean> = _isolateByClientIp.asStateFlow()

    fun setDeviceRole(role: DeviceRole) {
        prefs.edit().putString(KEY_DEVICE_ROLE, role.name).apply()
        _deviceRole.value = role
    }

    fun setDeviceName(name: String) {
        val clean = name.trim().ifBlank { Build.MODEL }
        prefs.edit().putString(KEY_DEVICE_NAME, clean).apply()
        _deviceName.value = clean
    }

    fun setLastServerIp(ip: String) {
        val clean = ip.trim()
        prefs.edit().putString(KEY_LAST_SERVER_IP, clean).apply()
        _lastServerIp.value = clean
    }

    fun setIsolateByClientIp(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_ISOLATE_BY_IP, enabled).apply()
        _isolateByClientIp.value = enabled
    }

    companion object {
        private const val PREFS_NAME = "photohub_prefs"
        private const val KEY_DEVICE_ROLE = "device_role"
        private const val KEY_DEVICE_NAME = "device_name"
        private const val KEY_LAST_SERVER_IP = "last_server_ip"
        private const val KEY_ISOLATE_BY_IP = "isolate_by_client_ip"
    }
}
