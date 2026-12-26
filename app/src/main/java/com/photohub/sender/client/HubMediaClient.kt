package com.photohub.sender.client

import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import com.photohub.core.model.CreateFolderRequest
import com.photohub.core.model.FolderInfo
import com.photohub.core.model.FolderListResponse
import com.photohub.core.model.HandshakeRequest
import com.photohub.core.model.HandshakeResponse
import com.photohub.core.model.MediaItemManifest
import com.photohub.core.model.RemoteMediaItem
import com.photohub.core.model.RemoteMediaListResponse
import com.photohub.core.model.RenameFolderRequest
import com.photohub.core.model.UploadAck
import io.ktor.client.HttpClient
import io.ktor.client.call.body
import io.ktor.client.engine.cio.CIO
import io.ktor.client.plugins.HttpTimeout
import io.ktor.client.plugins.contentnegotiation.ContentNegotiation
import io.ktor.client.request.delete
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.request.post
import io.ktor.client.request.prepareGet
import io.ktor.client.request.put
import io.ktor.client.request.setBody
import io.ktor.client.statement.HttpResponse
import io.ktor.client.statement.bodyAsChannel
import io.ktor.http.ContentType
import io.ktor.http.HttpStatusCode
import io.ktor.http.content.OutgoingContent
import io.ktor.http.contentType
import io.ktor.serialization.kotlinx.json.json
import io.ktor.utils.io.ByteWriteChannel
import io.ktor.utils.io.readAvailable
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import java.io.InputStream
import java.net.URLEncoder
import java.security.MessageDigest

class HubMediaClient(private val context: Context) {

    private val client = HttpClient(CIO) {
        install(ContentNegotiation) {
            json(Json {
                ignoreUnknownKeys = true
                isLenient = true
            })
        }
        install(HttpTimeout) {
            connectTimeoutMillis = 15_000
            socketTimeoutMillis = 120_000
            requestTimeoutMillis = 600_000
        }
    }

    suspend fun pingTablet(serverIp: String, port: Int = 8989): Boolean = withContext(Dispatchers.IO) {
        try {
            val response: HttpResponse = client.get("http://$serverIp:$port/api/v1/ping")
            response.status == HttpStatusCode.OK
        } catch (_: Exception) {
            false
        }
    }

    suspend fun fetchFolders(serverIp: String, port: Int = 8989): Result<FolderListResponse> = withContext(Dispatchers.IO) {
        try {
            val response: HttpResponse = client.get("http://$serverIp:$port/api/v1/folders")
            if (response.status == HttpStatusCode.OK) {
                Result.success(response.body<FolderListResponse>())
            } else {
                Result.failure(Exception("Server returned status ${response.status}"))
            }
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    suspend fun createFolder(serverIp: String, port: Int = 8989, name: String): Result<FolderInfo> = withContext(Dispatchers.IO) {
        try {
            val response: HttpResponse = client.post("http://$serverIp:$port/api/v1/folders") {
                contentType(ContentType.Application.Json)
                setBody(CreateFolderRequest(name = name))
            }
            if (response.status == HttpStatusCode.OK) {
                Result.success(response.body<FolderInfo>())
            } else {
                Result.failure(Exception(response.body<String>().ifBlank { "Status ${response.status}" }))
            }
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    suspend fun renameFolder(serverIp: String, port: Int = 8989, oldName: String, newName: String): Result<FolderInfo> = withContext(Dispatchers.IO) {
        try {
            val encoded = encodePath(oldName)
            val response: HttpResponse = client.put("http://$serverIp:$port/api/v1/folders/$encoded") {
                contentType(ContentType.Application.Json)
                setBody(RenameFolderRequest(newName = newName))
            }
            if (response.status == HttpStatusCode.OK) {
                Result.success(response.body<FolderInfo>())
            } else {
                Result.failure(Exception(response.body<String>().ifBlank { "Status ${response.status}" }))
            }
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    suspend fun deleteFolder(serverIp: String, port: Int = 8989, name: String, recursive: Boolean = true): Result<Unit> = withContext(Dispatchers.IO) {
        try {
            val encoded = encodePath(name)
            val query = if (recursive) "?recursive=1" else ""
            val response: HttpResponse = client.delete("http://$serverIp:$port/api/v1/folders/$encoded$query")
            if (response.status == HttpStatusCode.OK) {
                Result.success(Unit)
            } else {
                Result.failure(Exception(response.body<String>().ifBlank { "Status ${response.status}" }))
            }
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    suspend fun fetchRemoteMediaList(
        serverIp: String,
        port: Int = 8989,
        folder: String = ""
    ): Result<RemoteMediaListResponse> = withContext(Dispatchers.IO) {
        try {
            val query = if (folder.isNotBlank()) "?folder=${URLEncoder.encode(folder, "UTF-8")}" else ""
            val response: HttpResponse = client.get("http://$serverIp:$port/api/v1/media/list$query")
            if (response.status == HttpStatusCode.OK) {
                Result.success(response.body<RemoteMediaListResponse>())
            } else {
                Result.failure(Exception("Server returned status ${response.status}"))
            }
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    suspend fun deleteRemoteMedia(
        serverIp: String,
        port: Int = 8989,
        fileName: String,
        folder: String = ""
    ): Result<Unit> = withContext(Dispatchers.IO) {
        try {
            val encoded = encodePath(fileName)
            val query = if (folder.isNotBlank()) "?folder=${URLEncoder.encode(folder, "UTF-8")}" else ""
            val response: HttpResponse = client.delete("http://$serverIp:$port/api/v1/media/$encoded$query")
            if (response.status == HttpStatusCode.OK) {
                Result.success(Unit)
            } else {
                Result.failure(Exception("Delete failed: ${response.status}"))
            }
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    suspend fun downloadMediaToDevice(
        serverIp: String,
        port: Int = 8989,
        item: RemoteMediaItem,
        onProgress: (bytesDownloaded: Long, totalBytes: Long) -> Unit = { _, _ -> }
    ): Result<Uri> = withContext(Dispatchers.IO) {
        val resolver = context.contentResolver
        val collection = if (item.isVideo) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                MediaStore.Video.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
            } else {
                MediaStore.Video.Media.EXTERNAL_CONTENT_URI
            }
        } else {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                MediaStore.Images.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
            } else {
                MediaStore.Images.Media.EXTERNAL_CONTENT_URI
            }
        }

        val relativeDir = if (item.isVideo) {
            "${Environment.DIRECTORY_MOVIES}/PhotoHub"
        } else {
            "${Environment.DIRECTORY_PICTURES}/PhotoHub"
        }

        val values = ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, item.name)
            put(MediaStore.MediaColumns.MIME_TYPE, item.mimeType)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                put(MediaStore.MediaColumns.RELATIVE_PATH, relativeDir)
                put(MediaStore.MediaColumns.IS_PENDING, 1)
            }
        }

        val targetUri = resolver.insert(collection, values)
            ?: return@withContext Result.failure(Exception("Could not create MediaStore entry for ${item.name}"))

        try {
            val url = "http://$serverIp:$port${item.downloadUrl}"
            client.prepareGet(url).execute { response ->
                if (response.status != HttpStatusCode.OK) {
                    throw Exception("Download failed with status ${response.status}")
                }
                val channel = response.bodyAsChannel()
                val total = item.sizeBytes.coerceAtLeast(1L)
                var downloaded = 0L
                val buffer = ByteArray(64 * 1024)

                resolver.openOutputStream(targetUri)?.use { out ->
                    while (true) {
                        val read = channel.readAvailable(buffer)
                        if (read <= 0) break
                        out.write(buffer, 0, read)
                        downloaded += read
                        onProgress(downloaded, total)
                    }
                    out.flush()
                } ?: throw Exception("Could not open output stream for $targetUri")
            }

            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                val doneValues = ContentValues().apply {
                    put(MediaStore.MediaColumns.IS_PENDING, 0)
                }
                resolver.update(targetUri, doneValues, null, null)
            }

            Result.success(targetUri)
        } catch (e: Exception) {
            try {
                resolver.delete(targetUri, null, null)
            } catch (_: Exception) {}
            Result.failure(e)
        }
    }

    suspend fun sendHandshake(
        serverIp: String,
        port: Int = 8989,
        request: HandshakeRequest
    ): Result<HandshakeResponse> = withContext(Dispatchers.IO) {
        try {
            val response: HttpResponse = client.post("http://$serverIp:$port/api/v1/batch/handshake") {
                contentType(ContentType.Application.Json)
                setBody(request)
            }
            if (response.status == HttpStatusCode.OK) {
                Result.success(response.body<HandshakeResponse>())
            } else {
                Result.failure(Exception("Server returned status ${response.status}"))
            }
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    suspend fun uploadSingleMedia(
        serverIp: String,
        port: Int = 8989,
        item: MediaItemManifest,
        contentUri: Uri,
        folder: String = "",
        onProgress: (bytesSent: Long, totalBytes: Long, speedBytesPerSec: Long) -> Unit
    ): Result<UploadAck> = withContext(Dispatchers.IO) {
        try {
            val sha256 = calculateUriSha256(contentUri)
                ?: return@withContext Result.failure(Exception("Cannot read media uri $contentUri"))

            val totalBytes = item.sizeBytes
            val startTime = System.currentTimeMillis()
            var lastReportTime = startTime
            var lastReportedBytes = 0L

            val inputStream: InputStream = context.contentResolver.openInputStream(contentUri)
                ?: return@withContext Result.failure(Exception("Failed to open input stream for $contentUri"))

            val response: HttpResponse = client.post("http://$serverIp:$port/api/v1/media/upload") {
                header("X-Media-Id", item.id)
                header("X-File-Name", item.fileName)
                header("X-Expected-Sha256", sha256)
                if (folder.isNotBlank()) {
                    header("X-Folder-Name", folder)
                }

                setBody(object : OutgoingContent.WriteChannelContent() {
                    override val contentLength: Long? = if (totalBytes > 0) totalBytes else null
                    override val contentType: ContentType = ContentType.Application.OctetStream

                    override suspend fun writeTo(channel: ByteWriteChannel) {
                        val buffer = ByteArray(64 * 1024)
                        var bytesSent = 0L

                        inputStream.use { stream ->
                            var read: Int
                            while (stream.read(buffer).also { read = it } != -1) {
                                channel.writeFully(buffer, 0, read)
                                bytesSent += read

                                val now = System.currentTimeMillis()
                                if (now - lastReportTime >= 250 || bytesSent == totalBytes) {
                                    val deltaBytes = bytesSent - lastReportedBytes
                                    val deltaTime = (now - lastReportTime).coerceAtLeast(1)
                                    val speed = (deltaBytes * 1000) / deltaTime
                                    onProgress(bytesSent, totalBytes, speed)
                                    lastReportTime = now
                                    lastReportedBytes = bytesSent
                                }
                            }
                        }
                    }
                })
            }

            if (response.status == HttpStatusCode.OK) {
                Result.success(response.body<UploadAck>())
            } else {
                Result.failure(Exception("Upload failed with status ${response.status}: ${response.body<String>()}"))
            }
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    private fun calculateUriSha256(uri: Uri): String? {
        return try {
            val digest = MessageDigest.getInstance("SHA-256")
            val stream = context.contentResolver.openInputStream(uri) ?: return null
            stream.use { input ->
                val buffer = ByteArray(64 * 1024)
                var read: Int
                while (input.read(buffer).also { read = it } != -1) {
                    digest.update(buffer, 0, read)
                }
            }
            digest.digest().joinToString("") { "%02x".format(it) }
        } catch (_: Exception) {
            null
        }
    }

    private fun encodePath(value: String): String =
        URLEncoder.encode(value, "UTF-8").replace("+", "%20")

    fun close() {
        client.close()
    }
}
