package com.photohub

import android.app.Application
import android.app.NotificationChannel
import android.app.NotificationManager
import android.os.Build
import coil.ImageLoader
import coil.ImageLoaderFactory
import coil.decode.VideoFrameDecoder
import com.photohub.core.hub.HubController
import com.photohub.core.settings.AppPreferences
import com.photohub.sender.ClientTransferManager

class PhotoHubApp : Application(), ImageLoaderFactory {

    lateinit var appPreferences: AppPreferences
        private set

    lateinit var hubController: HubController
        private set

    lateinit var transferManager: ClientTransferManager
        private set

    companion object {
        const val CHANNEL_TRANSFER_ID = "channel_transfer"
    }

    override fun onCreate() {
        super.onCreate()
        appPreferences = AppPreferences(this)
        hubController = HubController(this, appPreferences)
        transferManager = ClientTransferManager(this)
        createNotificationChannels()
    }

    override fun newImageLoader(): ImageLoader {
        return ImageLoader.Builder(this)
            .components {
                add(VideoFrameDecoder.Factory())
            }
            .crossfade(true)
            .build()
    }

    private fun createNotificationChannels() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val transferChannel = NotificationChannel(
                CHANNEL_TRANSFER_ID,
                "Media Transfer & Hub Service",
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                description = "Keeps the PhotoHub receiver and streaming server running even when the screen is locked."
            }

            val manager = getSystemService(NotificationManager::class.java)
            manager.createNotificationChannel(transferChannel)
        }
    }
}
