package com.photohub.sender

import android.content.Context
import android.net.Uri
import android.os.Build
import android.provider.OpenableColumns
import com.photohub.core.deletion.MediaDeletionManager
import com.photohub.core.deletion.VerifiedTransferItem
import com.photohub.core.model.HandshakeRequest
import com.photohub.core.model.MediaItemManifest
import com.photohub.sender.client.HubMediaClient
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/**
 * Process-scoped upload manager so switching between Send / Browse / Settings tabs
 * (or rotating the screen) never cancels an active upload or closes the HTTP client.
 */
class ClientTransferManager(private val appContext: Context) {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val client = HubMediaClient(appContext)
    private val deletionManager = MediaDeletionManager(appContext)

    private val _isTransferring = MutableStateFlow(false)
    val isTransferring: StateFlow<Boolean> = _isTransferring.asStateFlow()

    private val _transferStatus = MutableStateFlow("Select your Main Hub and choose photos or videos to send.")
    val transferStatus: StateFlow<String> = _transferStatus.asStateFlow()

    private val _currentFileIndex = MutableStateFlow(0)
    val currentFileIndex: StateFlow<Int> = _currentFileIndex.asStateFlow()

    private val _totalFilesCount = MutableStateFlow(0)
    val totalFilesCount: StateFlow<Int> = _totalFilesCount.asStateFlow()

    private val _progressFraction = MutableStateFlow(0f)
    val progressFraction: StateFlow<Float> = _progressFraction.asStateFlow()

    private val _currentSpeedText = MutableStateFlow("")
    val currentSpeedText: StateFlow<String> = _currentSpeedText.asStateFlow()

    private val _statusBannerText = MutableStateFlow<String?>(null)
    val statusBannerText: StateFlow<String?> = _statusBannerText.asStateFlow()

    private val _statusBannerIsError = MutableStateFlow(false)
    val statusBannerIsError: StateFlow<Boolean> = _statusBannerIsError.asStateFlow()

    private val _verifiedItems = MutableStateFlow<List<VerifiedTransferItem>>(emptyList())
    val verifiedItems: StateFlow<List<VerifiedTransferItem>> = _verifiedItems.asStateFlow()

    private val _showFreeUpSpaceSheet = MutableStateFlow(false)
    val showFreeUpSpaceSheet: StateFlow<Boolean> = _showFreeUpSpaceSheet.asStateFlow()

    private val _pendingReclaimedBytes = MutableStateFlow(0L)
    val pendingReclaimedBytes: StateFlow<Long> = _pendingReclaimedBytes.asStateFlow()

    fun setStatusBanner(message: String?, isError: Boolean = false) {
        _statusBannerIsError.value = isError
        _statusBannerText.value = message
    }

    fun setTransferStatus(message: String) {
        _transferStatus.value = message
    }

    fun setShowFreeUpSpaceSheet(show: Boolean) {
        if (show) {
            _pendingReclaimedBytes.value = _verifiedItems.value.sumOf { it.sizeBytes }
        }
        _showFreeUpSpaceSheet.value = show
    }

    fun clearVerifiedItems() {
        _verifiedItems.value = emptyList()
        _pendingReclaimedBytes.value = 0L
        _showFreeUpSpaceSheet.value = false
    }

    fun startUpload(
        serverIp: String,
        serverPort: Int,
        folder: String,
        uris: List<Uri>
    ) {
        if (uris.isEmpty() || _isTransferring.value) return
        if (serverIp.isBlank()) {
            _transferStatus.value = "Please select a discovered Main Hub or enter an IP address first."
            return
        }

        scope.launch {
            _isTransferring.value = true
            _statusBannerText.value = null
            _verifiedItems.value = emptyList()
            _pendingReclaimedBytes.value = 0L
            _showFreeUpSpaceSheet.value = false
            _progressFraction.value = 0f
            _currentSpeedText.value = ""
            _currentFileIndex.value = 0
            _totalFilesCount.value = uris.size
            _transferStatus.value = "Connecting to $serverIp..."

            val manifests = uris.mapIndexed { idx, uri ->
                var size = 0L
                var name = "media_$idx.jpg"
                appContext.contentResolver.query(uri, null, null, null, null)?.use { cursor ->
                    val sizeIndex = cursor.getColumnIndex(OpenableColumns.SIZE)
                    val nameIndex = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                    if (cursor.moveToFirst()) {
                        if (sizeIndex != -1) size = cursor.getLong(sizeIndex)
                        if (nameIndex != -1) name = cursor.getString(nameIndex)
                    }
                }
                val resolvedUri = deletionManager.resolveToMediaStoreUri(uri, name, size)
                if (resolvedUri != null) {
                    appContext.contentResolver.query(
                        resolvedUri,
                        arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE),
                        null,
                        null,
                        null
                    )?.use { cursor ->
                        if (cursor.moveToFirst()) {
                            val realNameIdx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                            val realSizeIdx = cursor.getColumnIndex(OpenableColumns.SIZE)
                            if (realNameIdx != -1) cursor.getString(realNameIdx)?.let { if (it.isNotBlank()) name = it }
                            if (realSizeIdx != -1 && size <= 0L) size = cursor.getLong(realSizeIdx)
                        }
                    }
                }
                MediaItemManifest(
                    id = uri.toString(),
                    fileName = name,
                    mimeType = appContext.contentResolver.getType(uri) ?: "application/octet-stream",
                    sizeBytes = size,
                    dateModified = System.currentTimeMillis()
                )
            }

            val handshakeResult = client.sendHandshake(
                serverIp = serverIp,
                port = serverPort,
                request = HandshakeRequest(
                    deviceName = Build.MODEL,
                    deviceId = Build.ID,
                    items = manifests,
                    folder = folder
                )
            )

            handshakeResult.onFailure {
                _transferStatus.value = "Connection failed: ${it.message ?: "Unable to reach Main Hub"}"
                _statusBannerIsError.value = true
                _statusBannerText.value = "Check that both devices share the same Wi-Fi network and Main Hub is running."
            }.onSuccess { response ->
                val toUpload = manifests.filter { response.acceptedItemIds.contains(it.id) }
                _totalFilesCount.value = toUpload.size
                val skipped = response.duplicateItemIds.size
                _transferStatus.value = if (toUpload.isEmpty()) {
                    "All $skipped selected items already exist on the Main Hub."
                } else {
                    "Uploading ${toUpload.size} items" + if (skipped > 0) " ($skipped duplicates skipped)" else ""
                }

                val verified = mutableListOf<VerifiedTransferItem>()
                var failedCount = 0
                var lastError: String? = null

                for ((index, item) in toUpload.withIndex()) {
                    _currentFileIndex.value = index + 1
                    val uri = uris.firstOrNull { it.toString() == item.id } ?: continue
                    val uploadResult = client.uploadSingleMedia(
                        serverIp = serverIp,
                        port = serverPort,
                        item = item,
                        contentUri = uri,
                        folder = folder,
                        onProgress = { sent, total, speedBytes ->
                            val speedMB = speedBytes / (1024f * 1024f)
                            _currentSpeedText.value = "%.1f MB/s".format(speedMB)
                            _progressFraction.value = if (total > 0) sent.toFloat() / total.toFloat() else 0f
                        }
                    )

                    uploadResult.onSuccess { ack ->
                        if (ack.status == "VERIFIED") {
                            verified.add(
                                VerifiedTransferItem(
                                    uri = uri,
                                    fileName = item.fileName,
                                    sizeBytes = item.sizeBytes,
                                    sha256 = ack.serverSha256
                                )
                            )
                            _verifiedItems.value = verified.toList()
                        } else {
                            failedCount++
                            lastError = ack.message
                        }
                    }.onFailure { err ->
                        failedCount++
                        lastError = err.message
                    }
                }

                if (toUpload.isNotEmpty() && failedCount == 0) {
                    _progressFraction.value = 1f
                }
                _transferStatus.value = if (failedCount == 0) {
                    "Done — ${verified.size} items verified with SHA-256."
                } else {
                    "Finished: ${verified.size} verified, $failedCount failed (${lastError ?: "unknown error"})."
                }

                if (verified.isNotEmpty()) {
                    _pendingReclaimedBytes.value = verified.sumOf { it.sizeBytes }
                    _showFreeUpSpaceSheet.value = true
                }
            }

            _isTransferring.value = false
        }
    }
}
