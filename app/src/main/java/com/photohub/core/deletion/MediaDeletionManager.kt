package com.photohub.core.deletion

import android.Manifest
import android.app.PendingIntent
import android.app.RecoverableSecurityException
import android.content.ContentResolver
import android.content.ContentUris
import android.content.Context
import android.content.IntentSender
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import android.util.Log
import androidx.activity.result.IntentSenderRequest
import androidx.core.content.ContextCompat
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

sealed class DeletionAction {
    /** On Android 11+ (API 30+), system requires launching this IntentSenderRequest */
    data class RequiresUserConsent(val intentSenderRequest: IntentSenderRequest) : DeletionAction()
    /** On Android 8 - 9 (or Android 10 owned files), deleted directly */
    data class Completed(val deletedCount: Int, val reclaimedBytes: Long) : DeletionAction()
    /** General error */
    data class Error(val message: String) : DeletionAction()
}

class MediaDeletionManager(private val context: Context) {

    private val contentResolver: ContentResolver = context.contentResolver

    /**
     * Prepares deletion for a list of verified media items.
     * Resolves Photo Picker URIs (`content://media/picker/...`) to concrete MediaStore URIs
     * before calling [MediaStore.createDeleteRequest] on Android 11+ (API 30+).
     */
    suspend fun requestDeletionForItems(
        items: List<VerifiedTransferItem>,
        totalBytesToReclaim: Long = items.sumOf { it.sizeBytes }
    ): DeletionAction = withContext(Dispatchers.IO) {
        if (items.isEmpty()) {
            return@withContext DeletionAction.Completed(0, 0L)
        }

        val resolvedUris = mutableListOf<Uri>()
        val unresolvedNames = mutableListOf<String>()

        for (item in items) {
            val resolved = resolveToMediaStoreUri(
                uri = item.uri,
                fileName = item.fileName,
                sizeBytes = item.sizeBytes
            )
            if (resolved != null) {
                resolvedUris.add(resolved)
            } else {
                unresolvedNames.add(item.fileName)
            }
        }

        if (resolvedUris.isEmpty()) {
            val sample = unresolvedNames.take(2).joinToString(", ")
            val sampleUri = items.firstOrNull()?.uri?.toString().orEmpty()
            return@withContext DeletionAction.Error(
                "Could not locate media in MediaStore ($sample). URI: $sampleUri. " +
                    "If this photo is cloud-only (Google Photos) it cannot be deleted locally."
            )
        }

        return@withContext requestDeletion(resolvedUris.distinct(), totalBytesToReclaim)
    }

    suspend fun requestDeletion(
        uris: List<Uri>,
        totalBytesToReclaim: Long = 0L
    ): DeletionAction = withContext(Dispatchers.IO) {
        if (uris.isEmpty()) {
            return@withContext DeletionAction.Completed(0, 0L)
        }

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) { // Android 11+ (API 30+)
            try {
                val pendingIntent: PendingIntent = MediaStore.createDeleteRequest(contentResolver, uris)
                val request = IntentSenderRequest.Builder(pendingIntent.intentSender).build()
                return@withContext DeletionAction.RequiresUserConsent(request)
            } catch (e: Exception) {
                Log.e(TAG, "createDeleteRequest failed for URIs: $uris", e)
                return@withContext DeletionAction.Error(
                    "Delete failed: ${e.message ?: "Unable to request media deletion"}. Check Photos & Videos permission in Settings."
                )
            }
        } else { // Android 8 through 10
            var deletedCount = 0
            for (uri in uris) {
                try {
                    val rowsDeleted = contentResolver.delete(uri, null, null)
                    if (rowsDeleted > 0) deletedCount++
                } catch (securityException: SecurityException) {
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q && securityException is RecoverableSecurityException) {
                        val intentSender: IntentSender = securityException.userAction.actionIntent.intentSender
                        val request = IntentSenderRequest.Builder(intentSender).build()
                        return@withContext DeletionAction.RequiresUserConsent(request)
                    } else {
                        return@withContext DeletionAction.Error("Permission denied to delete $uri: ${securityException.message}")
                    }
                } catch (e: Exception) {
                    return@withContext DeletionAction.Error("Error deleting $uri: ${e.message}")
                }
            }
            return@withContext DeletionAction.Completed(deletedCount, totalBytesToReclaim)
        }
    }

    fun resolveToMediaStoreUri(uri: Uri, fileName: String = "", sizeBytes: Long = 0L): Uri? {
        // 1. Already a concrete MediaStore external image/video item URI
        val path = uri.path.orEmpty()
        if (uri.authority == MediaStore.AUTHORITY &&
            (path.startsWith("/external/images/media/") || path.startsWith("/external/video/media/")) &&
            path.substringAfterLast('/').toLongOrNull() != null
        ) {
            return uri
        }

        // 2. Android Photo Picker URIs embed the exact MediaStore._ID as the last path segment
        //    e.g. content://media/picker/0/com.android.providers.media.photopicker/media/1000058401
        val candidateIds = buildList {
            uri.lastPathSegment?.toLongOrNull()?.let { add(it) }
            fileName.substringBeforeLast('.').toLongOrNull()?.let { if (!contains(it)) add(it) }
        }
        for (id in candidateIds) {
            val byId = findMediaStoreUriById(id)
            if (byId != null) return byId
        }

        // 3. Try MediaStore.getMediaUri (API 29+)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            try {
                val mediaUri = MediaStore.getMediaUri(context, uri)
                if (mediaUri != null) {
                    val mediaPath = mediaUri.path.orEmpty()
                    if (!mediaPath.contains("/picker")) {
                        return mediaUri
                    }
                }
            } catch (e: Exception) {
                Log.w(TAG, "MediaStore.getMediaUri failed for $uri: ${e.message}")
            }
        }

        // 4. Fallback: match in MediaStore Images and Video by DISPLAY_NAME (+ SIZE when known)
        val collections = listOf(
            MediaStore.Images.Media.EXTERNAL_CONTENT_URI,
            MediaStore.Video.Media.EXTERNAL_CONTENT_URI
        )
        for (collection in collections) {
            val found = queryMediaStoreMatch(collection, fileName, sizeBytes)
            if (found != null) return found
        }

        // 5. Last fallback: match by exact SIZE + mimeType? Only if size > 0 and unique
        if (sizeBytes > 0L) {
            for (collection in collections) {
                val unique = queryUniqueMediaStoreBySize(collection, sizeBytes)
                if (unique != null) return unique
            }
        }

        return null
    }

    private fun findMediaStoreUriById(id: Long): Uri? {
        val collections = listOf(
            MediaStore.Images.Media.EXTERNAL_CONTENT_URI,
            MediaStore.Video.Media.EXTERNAL_CONTENT_URI
        )
        val projection = arrayOf(MediaStore.MediaColumns._ID)
        for (collection in collections) {
            val candidate = ContentUris.withAppendedId(collection, id)
            try {
                contentResolver.query(candidate, projection, null, null, null)?.use { cursor ->
                    if (cursor.moveToFirst()) return candidate
                }
            } catch (_: Exception) {}
        }
        // Also check MediaStore.Files in case volume/table lookup differs
        try {
            val filesUri = MediaStore.Files.getContentUri("external")
            val filesProjection = arrayOf(
                MediaStore.Files.FileColumns._ID,
                MediaStore.Files.FileColumns.MEDIA_TYPE
            )
            contentResolver.query(
                filesUri,
                filesProjection,
                "${MediaStore.Files.FileColumns._ID} = ?",
                arrayOf(id.toString()),
                null
            )?.use { cursor ->
                if (cursor.moveToFirst()) {
                    val mediaType = cursor.getInt(cursor.getColumnIndexOrThrow(MediaStore.Files.FileColumns.MEDIA_TYPE))
                    return when (mediaType) {
                        MediaStore.Files.FileColumns.MEDIA_TYPE_IMAGE ->
                            ContentUris.withAppendedId(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, id)
                        MediaStore.Files.FileColumns.MEDIA_TYPE_VIDEO ->
                            ContentUris.withAppendedId(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, id)
                        else -> null
                    }
                }
            }
        } catch (e: Exception) {
            Log.w(TAG, "MediaStore.Files lookup failed for id=$id: ${e.message}")
        }
        return null
    }

    private fun queryMediaStoreMatch(collection: Uri, fileName: String, sizeBytes: Long): Uri? {
        if (fileName.isBlank()) return null

        val projection = arrayOf(MediaStore.MediaColumns._ID)
        val selection = if (sizeBytes > 0L) {
            "${MediaStore.MediaColumns.DISPLAY_NAME} = ? AND ${MediaStore.MediaColumns.SIZE} = ?"
        } else {
            "${MediaStore.MediaColumns.DISPLAY_NAME} = ?"
        }
        val selectionArgs = if (sizeBytes > 0L) {
            arrayOf(fileName, sizeBytes.toString())
        } else {
            arrayOf(fileName)
        }

        return try {
            contentResolver.query(
                collection,
                projection,
                selection,
                selectionArgs,
                "${MediaStore.MediaColumns.DATE_MODIFIED} DESC"
            )?.use { cursor ->
                if (cursor.moveToFirst()) {
                    val id = cursor.getLong(cursor.getColumnIndexOrThrow(MediaStore.MediaColumns._ID))
                    ContentUris.withAppendedId(collection, id)
                } else {
                    null
                }
            }
        } catch (e: Exception) {
            Log.w(TAG, "MediaStore fallback query failed for $fileName: ${e.message}")
            null
        }
    }

    private fun queryUniqueMediaStoreBySize(collection: Uri, sizeBytes: Long): Uri? {
        val projection = arrayOf(MediaStore.MediaColumns._ID)
        return try {
            contentResolver.query(
                collection,
                projection,
                "${MediaStore.MediaColumns.SIZE} = ?",
                arrayOf(sizeBytes.toString()),
                null
            )?.use { cursor ->
                if (cursor.count == 1 && cursor.moveToFirst()) {
                    val id = cursor.getLong(cursor.getColumnIndexOrThrow(MediaStore.MediaColumns._ID))
                    ContentUris.withAppendedId(collection, id)
                } else {
                    null
                }
            }
        } catch (_: Exception) {
            null
        }
    }

    companion object {
        private const val TAG = "MediaDeletionManager"

        fun requiredMediaPermissions(): Array<String> {
            return when {
                Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE -> arrayOf(
                    Manifest.permission.READ_MEDIA_IMAGES,
                    Manifest.permission.READ_MEDIA_VIDEO,
                    Manifest.permission.READ_MEDIA_VISUAL_USER_SELECTED
                )
                Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU -> arrayOf(
                    Manifest.permission.READ_MEDIA_IMAGES,
                    Manifest.permission.READ_MEDIA_VIDEO
                )
                else -> arrayOf(
                    Manifest.permission.READ_EXTERNAL_STORAGE
                )
            }
        }

        fun hasFullMediaReadPermission(context: Context): Boolean {
            return when {
                Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU -> {
                    val images = ContextCompat.checkSelfPermission(context, Manifest.permission.READ_MEDIA_IMAGES) == PackageManager.PERMISSION_GRANTED
                    val videos = ContextCompat.checkSelfPermission(context, Manifest.permission.READ_MEDIA_VIDEO) == PackageManager.PERMISSION_GRANTED
                    images && videos
                }
                else -> {
                    ContextCompat.checkSelfPermission(context, Manifest.permission.READ_EXTERNAL_STORAGE) == PackageManager.PERMISSION_GRANTED
                }
            }
        }

        fun hasAnyMediaReadPermission(context: Context): Boolean {
            if (hasFullMediaReadPermission(context)) return true
            return Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE &&
                ContextCompat.checkSelfPermission(context, Manifest.permission.READ_MEDIA_VISUAL_USER_SELECTED) == PackageManager.PERMISSION_GRANTED
        }

        fun mediaPermissionStatusLabel(context: Context): String {
            return when {
                hasFullMediaReadPermission(context) -> "Full access granted"
                hasAnyMediaReadPermission(context) -> "Limited (selected items only)"
                else -> "Not granted"
            }
        }

        fun formatBytes(bytes: Long): String {
            if (bytes <= 0) return "0 B"
            val units = arrayOf("B", "KB", "MB", "GB", "TB")
            val digitGroups = (Math.log10(bytes.toDouble()) / Math.log10(1024.0)).toInt()
            val value = bytes / Math.pow(1024.0, digitGroups.toDouble())
            return "%.1f %s".format(value, units[digitGroups])
        }
    }
}
