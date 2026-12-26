package com.photohub.core.service

import android.app.Notification
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.net.wifi.WifiManager
import android.os.Binder
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import android.util.Log
import androidx.core.app.NotificationCompat
import com.photohub.MainActivity
import com.photohub.PhotoHubApp
import com.photohub.core.hub.HubController
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

class MediaTransferService : Service() {

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val binder = LocalBinder()
    private var wakeLock: PowerManager.WakeLock? = null
    private var wifiLock: WifiManager.WifiLock? = null
    private var multicastLock: WifiManager.MulticastLock? = null

    private val hubController: HubController
        get() = (application as PhotoHubApp).hubController

    inner class LocalBinder : Binder() {
        fun getService(): MediaTransferService = this@MediaTransferService
    }

    override fun onCreate() {
        super.onCreate()
        // ALWAYS call startForeground() first inside onCreate() before locks/network/server startup
        startAsForegroundService("Starting PhotoHub streaming server...")
        acquirePowerLocks()
        startHubServerInBackground()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP_SERVICE) {
            serviceScope.launch {
                hubController.stopServerInternal()
                stopSelf()
            }
            return START_NOT_STICKY
        }

        // Re-assert foreground state safely on restart
        startAsForegroundService("PhotoHub Main Server running...")
        acquirePowerLocks()
        startHubServerInBackground()
        return START_STICKY
    }

    private fun startHubServerInBackground() {
        hubController.startServerAsync { ip, port, error ->
            val text = if (error == null) {
                "Receiving & streaming at http://$ip:$port"
            } else {
                "Server error: $error"
            }
            updateNotification(text)
        }
    }

    fun updateNotification(contentText: String, progress: Int = 0, max: Int = 0) {
        try {
            val notification = createNotification(contentText, progress, max)
            val manager = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            manager.notify(NOTIFICATION_ID, notification)
        } catch (t: Throwable) {
            Log.w(TAG, "Failed to update notification", t)
        }
    }

    private fun startAsForegroundService(contentText: String) {
        try {
            val notification = createNotification(contentText, 0, 0)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                startForeground(
                    NOTIFICATION_ID,
                    notification,
                    ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC
                )
            } else {
                startForeground(NOTIFICATION_ID, notification)
            }
        } catch (t: Throwable) {
            Log.e(TAG, "startForeground failed", t)
        }
    }

    private fun createNotification(contentText: String, progress: Int, max: Int): Notification {
        val openAppIntent = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val stopIntent = PendingIntent.getService(
            this,
            1,
            Intent(this, MediaTransferService::class.java).apply { action = ACTION_STOP_SERVICE },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val builder = NotificationCompat.Builder(this, PhotoHubApp.CHANNEL_TRANSFER_ID)
            .setContentTitle("PhotoHub Main Server Active")
            .setContentText(contentText)
            .setSmallIcon(android.R.drawable.stat_sys_upload)
            .setContentIntent(openAppIntent)
            .addAction(android.R.drawable.ic_menu_close_clear_cancel, "Stop Hub", stopIntent)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)

        if (max > 0) {
            builder.setProgress(max, progress, false)
        }
        return builder.build()
    }

    @Suppress("DEPRECATION")
    private fun acquirePowerLocks() {
        try {
            if (wakeLock?.isHeld != true) {
                val powerManager = getSystemService(Context.POWER_SERVICE) as PowerManager
                wakeLock = powerManager.newWakeLock(
                    PowerManager.PARTIAL_WAKE_LOCK,
                    "PhotoHub::HubServerWakeLock"
                ).apply {
                    setReferenceCounted(false)
                    acquire(12 * 60 * 60 * 1000L) // 12-hour safe timeout
                }
            }
        } catch (t: Throwable) {
            Log.w(TAG, "Could not acquire WakeLock", t)
        }

        try {
            val wifiManager = applicationContext.getSystemService(Context.WIFI_SERVICE) as WifiManager
            if (wifiLock?.isHeld != true) {
                wifiLock = wifiManager.createWifiLock(
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                        WifiManager.WIFI_MODE_FULL_LOW_LATENCY
                    } else {
                        WifiManager.WIFI_MODE_FULL_HIGH_PERF
                    },
                    "PhotoHub::HubWifiLock"
                ).apply {
                    setReferenceCounted(false)
                    acquire()
                }
            }

            if (multicastLock?.isHeld != true) {
                multicastLock = wifiManager.createMulticastLock("PhotoHub::HubMulticastLock").apply {
                    setReferenceCounted(false)
                    acquire()
                }
            }
        } catch (t: Throwable) {
            Log.w(TAG, "Could not acquire Wi-Fi/Multicast locks", t)
        }
    }

    private fun releasePowerLocks() {
        try {
            wakeLock?.let { if (it.isHeld) it.release() }
        } catch (_: Exception) {}
        try {
            wifiLock?.let { if (it.isHeld) it.release() }
        } catch (_: Exception) {}
        try {
            multicastLock?.let { if (it.isHeld) it.release() }
        } catch (_: Exception) {}
    }

    override fun onDestroy() {
        serviceScope.cancel()
        // Detach synchronously so a restart won't race with stopping the old server instance
        val oldServer = hubController.detachAndStopNsd()
        if (oldServer != null) {
            Thread {
                try {
                    oldServer.stop()
                } catch (_: Throwable) {}
            }.start()
        }
        releasePowerLocks()
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder = binder

    companion object {
        private const val TAG = "MediaTransferService"
        const val NOTIFICATION_ID = 1001
        const val ACTION_STOP_SERVICE = "com.photohub.ACTION_STOP_SERVICE"

        fun start(context: Context) {
            val intent = Intent(context, MediaTransferService::class.java)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                context.startForegroundService(intent)
            } else {
                context.startService(intent)
            }
        }

        fun stop(context: Context) {
            val intent = Intent(context, MediaTransferService::class.java)
            context.stopService(intent)
        }
    }
}
