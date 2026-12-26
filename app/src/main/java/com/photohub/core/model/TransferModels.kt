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
    val items: List<MediaItemManifest>,
    val folder: String = ""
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
    val message: String = "Success",
    val folder: String = ""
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
    val downloadUrl: String,
    val folder: String = ""
)

@Serializable
data class RemoteMediaListResponse(
    val serverName: String,
    val totalCount: Int,
    val freeSpaceBytes: Long,
    val items: List<RemoteMediaItem>,
    val clientIp: String = "",
    val isolatedByIp: Boolean = false
)

@Serializable
data class FolderInfo(
    val name: String,
    val itemCount: Int,
    val totalBytes: Long
)

@Serializable
data class FolderListResponse(
    val clientIp: String = "",
    val isolatedByIp: Boolean = false,
    val folders: List<FolderInfo>
)

@Serializable
data class CreateFolderRequest(
    val name: String
)

@Serializable
data class RenameFolderRequest(
    val newName: String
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
