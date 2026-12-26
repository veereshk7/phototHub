package com.photohub.hub.server

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.media.MediaMetadataRetriever
import android.os.Build
import com.photohub.core.model.HandshakeRequest
import com.photohub.core.model.HandshakeResponse
import com.photohub.core.model.RemoteMediaItem
import com.photohub.core.model.RemoteMediaListResponse
import com.photohub.core.model.UploadAck
import io.ktor.http.ContentDisposition
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.content.OutgoingContent
import io.ktor.serialization.kotlinx.json.json
import io.ktor.server.application.call
import io.ktor.server.application.install
import io.ktor.server.engine.embeddedServer
import io.ktor.server.netty.Netty
import io.ktor.server.netty.NettyApplicationEngine
import io.ktor.server.plugins.contentnegotiation.ContentNegotiation
import io.ktor.server.request.receive
import io.ktor.server.request.receiveChannel
import io.ktor.server.response.header
import io.ktor.server.response.respond
import io.ktor.server.response.respondBytes
import io.ktor.server.response.respondText
import io.ktor.server.routing.delete
import io.ktor.server.routing.get
import io.ktor.server.routing.post
import io.ktor.server.routing.routing
import io.ktor.utils.io.ByteWriteChannel
import io.ktor.utils.io.jvm.javaio.toInputStream
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import java.io.RandomAccessFile
import java.net.URLDecoder
import java.net.URLEncoder
import java.security.DigestOutputStream
import java.security.MessageDigest
import java.util.Locale

class HubMediaServer(
    private val port: Int = 8989,
    private val storageDirectory: File,
    private val serverNameProvider: () -> String = { Build.MODEL },
    private val webAssetReader: (String) -> ByteArray? = { null },
    private val onMediaReceived: suspend (savedFile: File, originalName: String, sha256: String) -> Unit = { _, _, _ -> },
    private val onMediaDeleted: suspend (deletedFile: File) -> Unit = {}
) {
    private var engine: NettyApplicationEngine? = null
    var isRunning: Boolean = false
        private set

    private val imageExtensions = setOf("jpg", "jpeg", "png", "webp", "gif", "bmp", "heic")
    private val videoExtensions = setOf("mp4", "mkv", "mov", "webm", "avi", "3gp")
    private val validExtensions = imageExtensions + videoExtensions

    fun start() {
        if (isRunning) return
        if (!storageDirectory.exists()) {
            storageDirectory.mkdirs()
        }

        val server = embeddedServer(Netty, host = "0.0.0.0", port = port) {
            install(ContentNegotiation) {
                json(Json {
                    ignoreUnknownKeys = true
                    prettyPrint = true
                })
            }

            routing {
                // Full-featured iOS/desktop PWA served from assets/web/
                get("/") {
                    val bytes = webAssetReader("index.html")
                    if (bytes != null) {
                        call.respondBytes(bytes, ContentType.Text.Html, HttpStatusCode.OK)
                    } else {
                        call.respondText("PhotoHub web client missing", ContentType.Text.Plain, HttpStatusCode.NotFound)
                    }
                }
                get("/index.html") {
                    val bytes = webAssetReader("index.html")
                    if (bytes != null) {
                        call.respondBytes(bytes, ContentType.Text.Html, HttpStatusCode.OK)
                    } else {
                        call.respond(HttpStatusCode.NotFound)
                    }
                }
                get("/styles.css") {
                    val bytes = webAssetReader("styles.css")
                    if (bytes != null) {
                        call.respondBytes(bytes, ContentType.Text.CSS, HttpStatusCode.OK)
                    } else {
                        call.respond(HttpStatusCode.NotFound)
                    }
                }
                get("/app.js") {
                    val bytes = webAssetReader("app.js")
                    if (bytes != null) {
                        call.respondBytes(bytes, ContentType.Application.JavaScript, HttpStatusCode.OK)
                    } else {
                        call.respond(HttpStatusCode.NotFound)
                    }
                }
                get("/manifest.json") {
                    val bytes = webAssetReader("manifest.json")
                    if (bytes != null) {
                        call.respondBytes(bytes, ContentType.Application.Json, HttpStatusCode.OK)
                    } else {
                        call.respond(HttpStatusCode.NotFound)
                    }
                }
                get("/icon.svg") {
                    val bytes = webAssetReader("icon.svg")
                    if (bytes != null) {
                        call.respondBytes(bytes, ContentType.Image.SVG, HttpStatusCode.OK)
                    } else {
                        call.respond(HttpStatusCode.NotFound)
                    }
                }

                // Ping endpoint for connectivity checks
                get("/api/v1/ping") {
                    call.respondText("PhotoHub Ready: ${serverNameProvider()}", status = HttpStatusCode.OK)
                }

                // Remote Gallery Listing for connected Clients
                get("/api/v1/media/list") {
                    val files = withContext(Dispatchers.IO) { listVaultFiles() }
                    val items = files.map { file ->
                        val encoded = URLEncoder.encode(file.name, "UTF-8").replace("+", "%20")
                        val isVideo = videoExtensions.contains(file.extension.lowercase(Locale.ROOT))
                        RemoteMediaItem(
                            name = file.name,
                            sizeBytes = file.length(),
                            dateModified = file.lastModified(),
                            isVideo = isVideo,
                            mimeType = mimeTypeForFile(file),
                            streamUrl = "/api/v1/media/$encoded",
                            thumbUrl = "/api/v1/media/$encoded/thumb",
                            downloadUrl = "/api/v1/media/$encoded?download=1"
                        )
                    }
                    call.respond(
                        RemoteMediaListResponse(
                            serverName = serverNameProvider(),
                            totalCount = items.size,
                            freeSpaceBytes = storageDirectory.usableSpace,
                            items = items
                        )
                    )
                }

                // Thumbnail endpoint for smooth remote scrolling
                get("/api/v1/media/{fileName}/thumb") {
                    val raw = call.parameters["fileName"] ?: run {
                        call.respond(HttpStatusCode.BadRequest, "Missing fileName")
                        return@get
                    }
                    val target = resolveSafeVaultFile(raw) ?: run {
                        call.respond(HttpStatusCode.NotFound, "File not found")
                        return@get
                    }

                    val thumbBytes = withContext(Dispatchers.IO) { generateThumbnailJpeg(target) }
                    if (thumbBytes != null) {
                        call.response.header(HttpHeaders.CacheControl, "public, max-age=86400")
                        call.respondBytes(thumbBytes, ContentType.Image.JPEG, HttpStatusCode.OK)
                    } else {
                        call.respond(HttpStatusCode.NotFound, "Thumbnail unavailable")
                    }
                }

                // Streaming & Download endpoint with HTTP Range (206 Partial Content) support
                get("/api/v1/media/{fileName}") {
                    val raw = call.parameters["fileName"] ?: run {
                        call.respond(HttpStatusCode.BadRequest, "Missing fileName")
                        return@get
                    }
                    val target = resolveSafeVaultFile(raw) ?: run {
                        call.respond(HttpStatusCode.NotFound, "File not found")
                        return@get
                    }

                    val totalLength = target.length()
                    val contentType = ContentType.parse(mimeTypeForFile(target))
                    val asDownload = call.request.queryParameters["download"] == "1"

                    call.response.header(HttpHeaders.AcceptRanges, "bytes")
                    if (asDownload) {
                        call.response.header(
                            HttpHeaders.ContentDisposition,
                            ContentDisposition.Attachment.withParameter(
                                ContentDisposition.Parameters.FileName,
                                target.name
                            ).toString()
                        )
                    }

                    val rangeHeader = call.request.headers[HttpHeaders.Range]
                    if (rangeHeader != null && rangeHeader.startsWith("bytes=")) {
                        val parsed = parseByteRange(rangeHeader, totalLength)
                        if (parsed == null) {
                            call.response.header(HttpHeaders.ContentRange, "bytes */$totalLength")
                            call.respond(HttpStatusCode.RequestedRangeNotSatisfiable)
                            return@get
                        }
                        val (start, end) = parsed
                        val chunkLength = end - start + 1
                        call.response.header(HttpHeaders.ContentRange, "bytes $start-$end/$totalLength")
                        call.respond(
                            object : OutgoingContent.WriteChannelContent() {
                                override val status: HttpStatusCode = HttpStatusCode.PartialContent
                                override val contentType: ContentType = contentType
                                override val contentLength: Long = chunkLength
                                override suspend fun writeTo(channel: ByteWriteChannel) {
                                    streamFileRange(target, start, chunkLength, channel)
                                }
                            }
                        )
                    } else {
                        call.respond(
                            object : OutgoingContent.WriteChannelContent() {
                                override val status: HttpStatusCode = HttpStatusCode.OK
                                override val contentType: ContentType = contentType
                                override val contentLength: Long = totalLength
                                override suspend fun writeTo(channel: ByteWriteChannel) {
                                    streamFileRange(target, 0L, totalLength, channel)
                                }
                            }
                        )
                    }
                }

                // Delete an item from the Main Hub vault (used by web/iOS client)
                delete("/api/v1/media/{fileName}") {
                    val raw = call.parameters["fileName"] ?: run {
                        call.respond(HttpStatusCode.BadRequest, "Missing fileName")
                        return@delete
                    }
                    val target = resolveSafeVaultFile(raw) ?: run {
                        call.respond(HttpStatusCode.NotFound, "File not found")
                        return@delete
                    }
                    val deleted = withContext(Dispatchers.IO) { target.delete() }
                    if (deleted) {
                        onMediaDeleted(target)
                        call.respond(HttpStatusCode.OK, "Deleted")
                    } else {
                        call.respond(HttpStatusCode.InternalServerError, "Failed to delete file")
                    }
                }

                // Batch Handshake: Deduplication & Free Space Verification
                post("/api/v1/batch/handshake") {
                    val request = call.receive<HandshakeRequest>()
                    val accepted = mutableListOf<String>()
                    val duplicates = mutableListOf<String>()

                    for (item in request.items) {
                        val safeName = File(item.fileName).name
                        val existingFile = File(storageDirectory, safeName)
                        if (existingFile.exists() && existingFile.length() == item.sizeBytes) {
                            duplicates.add(item.id)
                        } else {
                            accepted.add(item.id)
                        }
                    }

                    val availableSpace = storageDirectory.usableSpace
                    call.respond(
                        HandshakeResponse(
                            acceptedItemIds = accepted,
                            duplicateItemIds = duplicates,
                            availableSpaceBytes = availableSpace
                        )
                    )
                }

                // High-Speed Zero-OOM Streaming Media Upload
                post("/api/v1/media/upload") {
                    val mediaId = call.request.headers["X-Media-Id"]
                    val rawFileName = call.request.headers["X-File-Name"]
                    val expectedSha256 = call.request.headers["X-Expected-Sha256"]

                    if (mediaId.isNullOrBlank() || rawFileName.isNullOrBlank()) {
                        call.respond(HttpStatusCode.BadRequest, "Missing X-Media-Id or X-File-Name headers")
                        return@post
                    }

                    val fileName = File(rawFileName).name
                    if (fileName.isBlank() || fileName == "." || fileName == "..") {
                        call.respond(HttpStatusCode.BadRequest, "Invalid X-File-Name header")
                        return@post
                    }

                    val tempFile = File(storageDirectory, "$fileName.transfer_tmp")
                    val digest = MessageDigest.getInstance("SHA-256")

                    try {
                        withContext(Dispatchers.IO) {
                            val inputStream = call.receiveChannel().toInputStream()
                            FileOutputStream(tempFile).use { fileOut ->
                                DigestOutputStream(fileOut, digest).use { digestStream ->
                                    val buffer = ByteArray(64 * 1024)
                                    var read: Int
                                    while (inputStream.read(buffer).also { read = it } != -1) {
                                        digestStream.write(buffer, 0, read)
                                    }
                                    digestStream.flush()
                                }
                            }
                        }

                        val computedHash = digest.digest().joinToString("") { "%02x".format(it) }

                        if (!expectedSha256.isNullOrBlank() && !expectedSha256.equals(computedHash, ignoreCase = true)) {
                            tempFile.delete()
                            call.respond(
                                HttpStatusCode.Conflict,
                                UploadAck(
                                    id = mediaId,
                                    status = "CORRUPTED",
                                    writtenBytes = 0,
                                    serverSha256 = computedHash,
                                    message = "SHA-256 mismatch: client=$expectedSha256 server=$computedHash"
                                )
                            )
                            return@post
                        }

                        val finalDestination = File(storageDirectory, fileName)
                        if (finalDestination.exists()) {
                            finalDestination.delete()
                        }
                        if (!tempFile.renameTo(finalDestination)) {
                            tempFile.copyTo(finalDestination, overwrite = true)
                            tempFile.delete()
                        }

                        onMediaReceived(finalDestination, fileName, computedHash)

                        call.respond(
                            HttpStatusCode.OK,
                            UploadAck(
                                id = mediaId,
                                status = "VERIFIED",
                                writtenBytes = finalDestination.length(),
                                serverSha256 = computedHash,
                                message = "File safely stored and verified"
                            )
                        )
                    } catch (e: Exception) {
                        if (tempFile.exists()) tempFile.delete()
                        call.respond(HttpStatusCode.InternalServerError, "Error writing media: ${e.message}")
                    }
                }
            }
        }
        server.start(wait = false)
        engine = server
        isRunning = true
    }

    private fun listVaultFiles(): List<File> {
        if (!storageDirectory.exists()) return emptyList()
        return (storageDirectory.listFiles() ?: emptyArray())
            .filter { file ->
                file.isFile &&
                    !file.name.endsWith(".transfer_tmp") &&
                    validExtensions.contains(file.extension.lowercase(Locale.ROOT))
            }
            .sortedByDescending { it.lastModified() }
    }

    private fun resolveSafeVaultFile(rawParam: String): File? {
        val decoded = try {
            URLDecoder.decode(rawParam, "UTF-8")
        } catch (_: Exception) {
            rawParam
        }
        val safeName = File(decoded).name
        if (safeName.isBlank() || safeName == "." || safeName == "..") return null
        val candidate = File(storageDirectory, safeName)
        return if (candidate.exists() && candidate.isFile) candidate else null
    }

    private suspend fun streamFileRange(
        file: File,
        start: Long,
        length: Long,
        channel: ByteWriteChannel
    ) = withContext(Dispatchers.IO) {
        RandomAccessFile(file, "r").use { raf ->
            raf.seek(start)
            val buffer = ByteArray(64 * 1024)
            var remaining = length
            while (remaining > 0) {
                val toRead = minOf(buffer.size.toLong(), remaining).toInt()
                val read = raf.read(buffer, 0, toRead)
                if (read == -1) break
                channel.writeFully(buffer, 0, read)
                remaining -= read
            }
        }
    }

    private fun parseByteRange(rangeHeader: String, totalLength: Long): Pair<Long, Long>? {
        if (totalLength <= 0L) return null
        val rangeSpec = rangeHeader.removePrefix("bytes=").substringBefore(",").trim()
        val parts = rangeSpec.split("-")
        if (parts.size != 2) return null

        val startStr = parts[0].trim()
        val endStr = parts[1].trim()

        return if (startStr.isEmpty()) {
            val suffix = endStr.toLongOrNull() ?: return null
            if (suffix <= 0) return null
            val start = (totalLength - suffix).coerceAtLeast(0L)
            start to (totalLength - 1)
        } else {
            val start = startStr.toLongOrNull() ?: return null
            val end = if (endStr.isEmpty()) totalLength - 1 else (endStr.toLongOrNull() ?: return null)
            if (start < 0 || start >= totalLength || end < start) return null
            start to minOf(end, totalLength - 1)
        }
    }

    private fun generateThumbnailJpeg(file: File): ByteArray? {
        return try {
            val ext = file.extension.lowercase(Locale.ROOT)
            val bitmap: Bitmap? = if (videoExtensions.contains(ext)) {
                val retriever = MediaMetadataRetriever()
                try {
                    retriever.setDataSource(file.absolutePath)
                    retriever.getFrameAtTime(1_000_000L, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
                        ?: retriever.frameAtTime
                } finally {
                    retriever.release()
                }
            } else {
                val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                BitmapFactory.decodeFile(file.absolutePath, bounds)
                var sample = 1
                val maxDim = maxOf(bounds.outWidth, bounds.outHeight)
                while (maxDim / sample > 480) {
                    sample *= 2
                }
                val decodeOpts = BitmapFactory.Options().apply { inSampleSize = sample }
                BitmapFactory.decodeFile(file.absolutePath, decodeOpts)
            }

            bitmap?.let { bmp ->
                val out = ByteArrayOutputStream()
                bmp.compress(Bitmap.CompressFormat.JPEG, 78, out)
                bmp.recycle()
                out.toByteArray()
            }
        } catch (_: Exception) {
            null
        }
    }

    private fun mimeTypeForFile(file: File): String = when (file.extension.lowercase(Locale.ROOT)) {
        "jpg", "jpeg" -> "image/jpeg"
        "png" -> "image/png"
        "webp" -> "image/webp"
        "gif" -> "image/gif"
        "bmp" -> "image/bmp"
        "heic" -> "image/heic"
        "mp4" -> "video/mp4"
        "mkv" -> "video/x-matroska"
        "mov" -> "video/quicktime"
        "webm" -> "video/webm"
        "avi" -> "video/x-msvideo"
        "3gp" -> "video/3gpp"
        else -> "application/octet-stream"
    }

    fun stop() {
        if (!isRunning) return
        engine?.stop(gracePeriodMillis = 1000, timeoutMillis = 3000)
        engine = null
        isRunning = false
    }
}
