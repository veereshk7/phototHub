package com.photohub.core.model

import kotlinx.serialization.Serializable

@Serializable
data class MediaItemManifest(
    val id: String,
    val fileName: String,
    val mimeType: String,
    val sizeBytes: Long,
    val dateModified: Long,
    val sha256: String? = null
)

@Serializable
data class HandshakeRequest(
    val deviceName: String,
    val deviceId: String,
    val items: List<MediaItemManifest>
)

@Serializable
data class HandshakeResponse(
    val acceptedItemIds: List<String>,
    val duplicateItemIds: List<String>,
    val availableSpaceBytes: Long,
    val message: String = "OK"
)

@Serializable
data class UploadAck(
    val id: String,
    val status: String, // "VERIFIED", "CORRUPTED", "ERROR"
    val writtenBytes: Long,
    val serverSha256: String,
    val message: String = "Success"
)

@Serializable
data class RemoteMediaItem(
    val name: String,
    val sizeBytes: Long,
    val dateModified: Long,
    val isVideo: Boolean,
    val mimeType: String,
    val streamUrl: String,
    val thumbUrl: String,
    val downloadUrl: String
)

@Serializable
data class RemoteMediaListResponse(
    val serverName: String,
    val totalCount: Int,
    val freeSpaceBytes: Long,
    val items: List<RemoteMediaItem>
)

data class TransferProgress(
    val currentFileName: String,
    val currentItemIndex: Int,
    val totalItems: Int,
    val bytesTransferred: Long,
    val totalBytes: Long,
    val transferSpeedBytesPerSec: Long,
    val isFinished: Boolean = false,
    val errorMessage: String? = null
)
