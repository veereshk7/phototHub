package com.photohub.core.gallery

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import java.io.File
import java.util.Locale

class VaultMediaScanner(private val vaultDirectory: File) {

    private val _mediaItems = MutableStateFlow<List<VaultMediaItem>>(emptyList())
    val mediaItems: StateFlow<List<VaultMediaItem>> = _mediaItems.asStateFlow()

    private val validExtensions = setOf(
        "jpg", "jpeg", "png", "webp", "gif", "bmp", "heic",
        "mp4", "mkv", "mov", "webm", "avi", "3gp"
    )

    suspend fun scanVault() = withContext(Dispatchers.IO) {
        if (!vaultDirectory.exists()) {
            vaultDirectory.mkdirs()
        }

        val scanned = vaultDirectory.walkTopDown()
            .filter { file ->
                file.isFile &&
                    !file.name.endsWith(".transfer_tmp") &&
                    validExtensions.contains(file.extension.lowercase(Locale.ROOT))
            }
            .map { file -> VaultMediaItem.fromFile(file) }
            .sortedByDescending { it.dateModified }
            .toList()

        _mediaItems.value = scanned
    }

    suspend fun registerNewMedia(file: File, sha256: String) = withContext(Dispatchers.IO) {
        val newItem = VaultMediaItem.fromFile(file, sha256)
        val currentList = _mediaItems.value.toMutableList()
        val existingIndex = currentList.indexOfFirst { it.file.absolutePath == newItem.file.absolutePath }
        if (existingIndex != -1) {
            currentList[existingIndex] = newItem
        } else {
            currentList.add(0, newItem)
        }
        _mediaItems.value = currentList
    }

    suspend fun removeMedia(file: File) = withContext(Dispatchers.IO) {
        _mediaItems.value = _mediaItems.value.filterNot { it.file.absolutePath == file.absolutePath }
    }
}
