package com.photohub.core.gallery

import java.io.File
import java.text.SimpleDateFormat
import java.util.*

data class VaultMediaItem(
    val file: File,
    val name: String,
    val sizeBytes: Long,
    val dateModified: Long,
    val isVideo: Boolean,
    val sha256: String? = null
) {
    val formattedDate: String
        get() {
            val sdf = SimpleDateFormat("MMM d, yyyy", Locale.getDefault())
            return sdf.format(Date(dateModified))
        }

    val formattedHeaderDate: String
        get() {
            val now = Calendar.getInstance()
            val itemDate = Calendar.getInstance().apply { timeInMillis = dateModified }

            return when {
                now.get(Calendar.YEAR) == itemDate.get(Calendar.YEAR) &&
                now.get(Calendar.DAY_OF_YEAR) == itemDate.get(Calendar.DAY_OF_YEAR) -> "Today"

                now.get(Calendar.YEAR) == itemDate.get(Calendar.YEAR) &&
                now.get(Calendar.DAY_OF_YEAR) - itemDate.get(Calendar.DAY_OF_YEAR) == 1 -> "Yesterday"

                now.get(Calendar.YEAR) == itemDate.get(Calendar.YEAR) -> {
                    SimpleDateFormat("EEEE, MMMM d", Locale.getDefault()).format(Date(dateModified))
                }
                else -> {
                    SimpleDateFormat("MMMM d, yyyy", Locale.getDefault()).format(Date(dateModified))
                }
            }
        }

    val formattedSize: String
        get() {
            if (sizeBytes <= 0) return "0 B"
            val units = arrayOf("B", "KB", "MB", "GB")
            val digitGroups = (Math.log10(sizeBytes.toDouble()) / Math.log10(1024.0)).toInt()
            val value = sizeBytes / Math.pow(1024.0, digitGroups.toDouble())
            return "%.1f %s".format(value, units[digitGroups])
        }

    companion object {
        private val VIDEO_EXTENSIONS = setOf("mp4", "mkv", "mov", "webm", "avi", "3gp", "ts")

        fun fromFile(file: File, sha256: String? = null): VaultMediaItem {
            val ext = file.extension.lowercase(Locale.ROOT)
            return VaultMediaItem(
                file = file,
                name = file.name,
                sizeBytes = file.length(),
                dateModified = file.lastModified(),
                isVideo = VIDEO_EXTENSIONS.contains(ext),
                sha256 = sha256
            )
        }
    }
}
