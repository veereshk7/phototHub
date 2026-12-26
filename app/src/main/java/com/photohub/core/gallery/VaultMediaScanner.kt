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

        val files = vaultDirectory.listFiles() ?: emptyArray()
        val scanned = files
            .filter { file ->
                file.isFile &&
                !file.name.endsWith(".transfer_tmp") &&
                validExtensions.contains(file.extension.lowercase(Locale.ROOT))
            }
            .map { file -> VaultMediaItem.fromFile(file) }
            .sortedByDescending { it.dateModified }

        _mediaItems.value = scanned
    }

    suspend fun registerNewMedia(file: File, sha256: String) = withContext(Dispatchers.IO) {
        val newItem = VaultMediaItem.fromFile(file, sha256)
        val currentList = _mediaItems.value.toMutableList()
        // Replace if already exists, else prepend to top
        val existingIndex = currentList.indexOfFirst { it.name == newItem.name }
        if (existingIndex != -1) {
            currentList[existingIndex] = newItem
        } else {
            currentList.add(0, newItem)
        }
        _mediaItems.value = currentList
    }

    suspend fun removeMedia(file: File) = withContext(Dispatchers.IO) {
        _mediaItems.value = _mediaItems.value.filterNot { it.file.absolutePath == file.absolutePath || it.name == file.name }
    }
}
