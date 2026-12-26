package com.photohub.hub.server

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.media.MediaMetadataRetriever
import android.os.Build
import com.photohub.core.model.CreateFolderRequest
import com.photohub.core.model.FolderInfo
import com.photohub.core.model.FolderListResponse
import com.photohub.core.model.HandshakeRequest
import com.photohub.core.model.HandshakeResponse
import com.photohub.core.model.RemoteMediaItem
import com.photohub.core.model.RemoteMediaListResponse
import com.photohub.core.model.RenameFolderRequest
import com.photohub.core.model.UploadAck
import io.ktor.http.ContentDisposition
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.content.OutgoingContent
import io.ktor.serialization.kotlinx.json.json
import io.ktor.server.application.ApplicationCall
import io.ktor.server.application.call
import io.ktor.server.application.install
import io.ktor.server.engine.embeddedServer
import io.ktor.server.netty.Netty
import io.ktor.server.netty.NettyApplicationEngine
import io.ktor.server.plugins.contentnegotiation.ContentNegotiation
import io.ktor.server.plugins.origin
import io.ktor.server.request.receive
import io.ktor.server.request.receiveChannel
import io.ktor.server.response.header
import io.ktor.server.response.respond
import io.ktor.server.response.respondBytes
import io.ktor.server.response.respondText
import io.ktor.server.routing.delete
import io.ktor.server.routing.get
import io.ktor.server.routing.post
import io.ktor.server.routing.put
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
    private val isolateByIpProvider: () -> Boolean = { true },
    private val webAssetReader: (String) -> ByteArray? = { null },
    private val onMediaReceived: suspend (savedFile: File, originalName: String, sha256: String) -> Unit = { _, _, _ -> },
    private val onMediaDeleted: suspend (deletedFile: File) -> Unit = {},
    private val onVaultChanged: suspend () -> Unit = {}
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
                    webAssetReader("index.html")?.let { call.respondBytes(it, ContentType.Text.Html, HttpStatusCode.OK) }
                        ?: call.respond(HttpStatusCode.NotFound)
                }
                get("/styles.css") {
                    webAssetReader("styles.css")?.let { call.respondBytes(it, ContentType.Text.CSS, HttpStatusCode.OK) }
                        ?: call.respond(HttpStatusCode.NotFound)
                }
                get("/app.js") {
                    webAssetReader("app.js")?.let { call.respondBytes(it, ContentType.Application.JavaScript, HttpStatusCode.OK) }
                        ?: call.respond(HttpStatusCode.NotFound)
                }
                get("/manifest.json") {
                    webAssetReader("manifest.json")?.let { call.respondBytes(it, ContentType.Application.Json, HttpStatusCode.OK) }
                        ?: call.respond(HttpStatusCode.NotFound)
                }
                get("/icon.svg") {
                    webAssetReader("icon.svg")?.let { call.respondBytes(it, ContentType.Image.SVG, HttpStatusCode.OK) }
                        ?: call.respond(HttpStatusCode.NotFound)
                }

                // Ping endpoint for connectivity checks
                get("/api/v1/ping") {
                    call.respondText("PhotoHub Ready: ${serverNameProvider()}", status = HttpStatusCode.OK)
                }

                // --- Folder CRUD (Strictly scoped to client's IP bucket when isolation is enabled) ---
                get("/api/v1/folders") {
                    val (clientIp, isolated, clientRoot) = resolveClientScope(call)
                    val folders = withContext(Dispatchers.IO) {
                        val list = mutableListOf<FolderInfo>()
                        if (clientRoot.exists()) {
                            (clientRoot.listFiles() ?: emptyArray())
                                .filter { dir ->
                                    dir.isDirectory && !(!isolated && dir.name == CLIENTS_DIR_NAME)
                                }
                                .sortedBy { it.name.lowercase(Locale.ROOT) }
                                .mapTo(list) { dir ->
                                    val media = listMediaFilesInDir(dir)
                                    FolderInfo(
                                        name = dir.name,
                                        itemCount = media.size,
                                        totalBytes = media.sumOf { it.length() }
                                    )
                                }
                        }
                        if (isolated) {
                            val legacy = listMediaFilesInDir(storageDirectory)
                            if (legacy.isNotEmpty()) {
                                list.add(
                                    FolderInfo(
                                        name = SHARED_FOLDER_NAME,
                                        itemCount = legacy.size,
                                        totalBytes = legacy.sumOf { it.length() }
                                    )
                                )
                            }
                        }
                        list
                    }
                    call.respond(
                        FolderListResponse(
                            clientIp = clientIp,
                            isolatedByIp = isolated,
                            folders = folders
                        )
                    )
                }

                post("/api/v1/folders") {
                    val (_, _, clientRoot) = resolveClientScope(call)
                    val req = call.receive<CreateFolderRequest>()
                    val safeFolder = sanitizeFolderName(req.name) ?: run {
                        call.respond(HttpStatusCode.BadRequest, "Invalid folder name")
                        return@post
                    }

                    val targetDir = File(clientRoot, safeFolder)
                    if (!isInside(targetDir, clientRoot)) {
                        call.respond(HttpStatusCode.Forbidden, "Forbidden folder path")
                        return@post
                    }

                    val created = withContext(Dispatchers.IO) {
                        if (!clientRoot.exists()) clientRoot.mkdirs()
                        targetDir.exists() || targetDir.mkdirs()
                    }
                    if (created) {
                        call.respond(HttpStatusCode.OK, FolderInfo(safeFolder, 0, 0L))
                    } else {
                        call.respond(HttpStatusCode.InternalServerError, "Could not create folder")
                    }
                }

                put("/api/v1/folders/{folderName}") {
                    val (_, _, clientRoot) = resolveClientScope(call)
                    val oldName = sanitizeFolderName(call.parameters["folderName"]) ?: run {
                        call.respond(HttpStatusCode.BadRequest, "Invalid folder name")
                        return@put
                    }
                    val req = call.receive<RenameFolderRequest>()
                    val newName = sanitizeFolderName(req.newName) ?: run {
                        call.respond(HttpStatusCode.BadRequest, "Invalid new folder name")
                        return@put
                    }

                    val oldDir = File(clientRoot, oldName)
                    val newDir = File(clientRoot, newName)
                    if (!isInside(oldDir, clientRoot) || !isInside(newDir, clientRoot)) {
                        call.respond(HttpStatusCode.Forbidden, "Forbidden folder path")
                        return@put
                    }
                    if (!oldDir.exists() || !oldDir.isDirectory) {
                        call.respond(HttpStatusCode.NotFound, "Folder not found")
                        return@put
                    }
                    if (newDir.exists()) {
                        call.respond(HttpStatusCode.Conflict, "A folder with that name already exists")
                        return@put
                    }

                    val renamed = withContext(Dispatchers.IO) { oldDir.renameTo(newDir) }
                    if (renamed) {
                        onVaultChanged()
                        val media = listMediaFilesInDir(newDir)
                        call.respond(HttpStatusCode.OK, FolderInfo(newName, media.size, media.sumOf { it.length() }))
                    } else {
                        call.respond(HttpStatusCode.InternalServerError, "Failed to rename folder")
                    }
                }

                delete("/api/v1/folders/{folderName}") {
                    val (_, _, clientRoot) = resolveClientScope(call)
                    val folderName = sanitizeFolderName(call.parameters["folderName"]) ?: run {
                        call.respond(HttpStatusCode.BadRequest, "Invalid folder name")
                        return@delete
                    }
                    val recursive = call.request.queryParameters["recursive"] == "1"
                    val targetDir = File(clientRoot, folderName)
                    if (!isInside(targetDir, clientRoot)) {
                        call.respond(HttpStatusCode.Forbidden, "Forbidden folder path")
                        return@delete
                    }
                    if (!targetDir.exists() || !targetDir.isDirectory) {
                        call.respond(HttpStatusCode.NotFound, "Folder not found")
                        return@delete
                    }

                    val hasFiles = (targetDir.listFiles() ?: emptyArray()).isNotEmpty()
                    if (hasFiles && !recursive) {
                        call.respond(HttpStatusCode.Conflict, "Folder is not empty")
                        return@delete
                    }

                    val deleted = withContext(Dispatchers.IO) { targetDir.deleteRecursively() }
                    if (deleted) {
                        onVaultChanged()
                        call.respond(HttpStatusCode.OK, "Folder deleted")
                    } else {
                        call.respond(HttpStatusCode.InternalServerError, "Could not delete folder")
                    }
                }

                // --- Remote Gallery Listing (Client's private files + pre-update Shared root files) ---
                get("/api/v1/media/list") {
                    val (clientIp, isolated, clientRoot) = resolveClientScope(call)
                    val rawFolder = call.request.queryParameters["folder"]?.trim().orEmpty()
                    val isSharedFilter = isolated && rawFolder.equals(SHARED_FOLDER_NAME, ignoreCase = true)
                    val selectedFolder = if (rawFolder.isNotEmpty() && rawFolder != ROOT_FOLDER_TOKEN && !isSharedFilter) {
                        sanitizeFolderName(rawFolder) ?: run {
                            call.respond(HttpStatusCode.BadRequest, "Invalid folder parameter")
                            return@get
                        }
                    } else ""

                    val scopedPairs = withContext(Dispatchers.IO) {
                        when {
                            isSharedFilter -> {
                                listMediaFilesInDir(storageDirectory).map { SHARED_FOLDER_NAME to it }
                            }
                            rawFolder == ROOT_FOLDER_TOKEN -> {
                                if (!clientRoot.exists()) emptyList() else listMediaFilesInDir(clientRoot).map { "" to it }
                            }
                            selectedFolder.isNotEmpty() -> {
                                val dir = File(clientRoot, selectedFolder)
                                if (clientRoot.exists() && isInside(dir, clientRoot) && dir.exists() && dir.isDirectory) {
                                    listMediaFilesInDir(dir).map { selectedFolder to it }
                                } else emptyList()
                            }
                            else -> {
                                buildList {
                                    if (clientRoot.exists()) {
                                        listMediaFilesInDir(clientRoot).forEach { add("" to it) }
                                        (clientRoot.listFiles() ?: emptyArray())
                                            .filter { it.isDirectory && !(!isolated && it.name == CLIENTS_DIR_NAME) }
                                            .forEach { dir ->
                                                listMediaFilesInDir(dir).forEach { add(dir.name to it) }
                                            }
                                    }
                                    // Include pre-privacy root files as read-only Shared items
                                    if (isolated) {
                                        listMediaFilesInDir(storageDirectory).forEach { add(SHARED_FOLDER_NAME to it) }
                                    }
                                }.sortedByDescending { it.second.lastModified() }
                            }
                        }
                    }

                    val items = scopedPairs.map { (folder, file) ->
                        val encodedFile = encodePathSegment(file.name)
                        val folderQuery = if (folder.isNotEmpty()) "?folder=${URLEncoder.encode(folder, "UTF-8")}" else ""
                        val dlQuery = if (folder.isNotEmpty()) "?download=1&folder=${URLEncoder.encode(folder, "UTF-8")}" else "?download=1"
                        val isVideo = videoExtensions.contains(file.extension.lowercase(Locale.ROOT))
                        RemoteMediaItem(
                            name = file.name,
                            sizeBytes = file.length(),
                            dateModified = file.lastModified(),
                            isVideo = isVideo,
                            mimeType = mimeTypeForFile(file),
                            streamUrl = "/api/v1/media/$encodedFile$folderQuery",
                            thumbUrl = "/api/v1/media/$encodedFile/thumb$folderQuery",
                            downloadUrl = "/api/v1/media/$encodedFile$dlQuery",
                            folder = folder
                        )
                    }

                    call.respond(
                        RemoteMediaListResponse(
                            serverName = serverNameProvider(),
                            totalCount = items.size,
                            freeSpaceBytes = storageDirectory.usableSpace,
                            items = items,
                            clientIp = clientIp,
                            isolatedByIp = isolated
                        )
                    )
                }

                // Thumbnail endpoint (client's IP bucket or read-only Shared legacy root)
                get("/api/v1/media/{fileName}/thumb") {
                    val (_, isolated, clientRoot) = resolveClientScope(call)
                    val raw = call.parameters["fileName"] ?: run {
                        call.respond(HttpStatusCode.BadRequest, "Missing fileName")
                        return@get
                    }
                    val target = resolveSafeReadableFile(clientRoot, isolated, call.request.queryParameters["folder"], raw) ?: run {
                        call.respond(HttpStatusCode.NotFound, "File not found")
                        return@get
                    }

                    val thumbBytes = withContext(Dispatchers.IO) { generateThumbnailJpeg(target) }
                    if (thumbBytes != null) {
                        call.response.header(HttpHeaders.CacheControl, "private, max-age=3600")
                        call.respondBytes(thumbBytes, ContentType.Image.JPEG, HttpStatusCode.OK)
                    } else {
                        call.respond(HttpStatusCode.NotFound, "Thumbnail unavailable")
                    }
                }

                // Streaming & Download endpoint with HTTP Range (206 Partial Content) support
                get("/api/v1/media/{fileName}") {
                    val (_, isolated, clientRoot) = resolveClientScope(call)
                    val raw = call.parameters["fileName"] ?: run {
                        call.respond(HttpStatusCode.BadRequest, "Missing fileName")
                        return@get
                    }
                    val target = resolveSafeReadableFile(clientRoot, isolated, call.request.queryParameters["folder"], raw) ?: run {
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

                // Delete an item (strictly inside client's IP bucket; blocks deleting Shared legacy files)
                delete("/api/v1/media/{fileName}") {
                    val (_, isolated, clientRoot) = resolveClientScope(call)
                    val rawFolder = call.request.queryParameters["folder"]
                    if (isolated && rawFolder?.trim().equals(SHARED_FOLDER_NAME, ignoreCase = true)) {
                        call.respond(HttpStatusCode.Forbidden, "Shared pre-update files can only be deleted from the Main Hub tablet")
                        return@delete
                    }
                    val raw = call.parameters["fileName"] ?: run {
                        call.respond(HttpStatusCode.BadRequest, "Missing fileName")
                        return@delete
                    }
                    val target = resolveSafeClientFile(clientRoot, rawFolder, raw) ?: run {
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

                // Batch Handshake: Deduplication scoped to client IP + target folder
                post("/api/v1/batch/handshake") {
                    val (_, _, clientRoot) = resolveClientScope(call)
                    val request = call.receive<HandshakeRequest>()
                    val targetDir = resolveUploadDir(clientRoot, request.folder) ?: run {
                        call.respond(HttpStatusCode.BadRequest, "Invalid folder name")
                        return@post
                    }

                    val accepted = mutableListOf<String>()
                    val duplicates = mutableListOf<String>()

                    for (item in request.items) {
                        val safeName = File(item.fileName).name
                        val existingFile = File(targetDir, safeName)
                        if (existingFile.exists() && existingFile.length() == item.sizeBytes) {
                            duplicates.add(item.id)
                        } else {
                            accepted.add(item.id)
                        }
                    }

                    call.respond(
                        HandshakeResponse(
                            acceptedItemIds = accepted,
                            duplicateItemIds = duplicates,
                            availableSpaceBytes = storageDirectory.usableSpace
                        )
                    )
                }

                // High-Speed Zero-OOM Streaming Media Upload (scoped to client IP + optional X-Folder-Name)
                post("/api/v1/media/upload") {
                    val (_, _, clientRoot) = resolveClientScope(call)
                    val mediaId = call.request.headers["X-Media-Id"]
                    val rawFileName = call.request.headers["X-File-Name"]
                    val expectedSha256 = call.request.headers["X-Expected-Sha256"]
                    val rawFolder = call.request.headers["X-Folder-Name"]

                    if (mediaId.isNullOrBlank() || rawFileName.isNullOrBlank()) {
                        call.respond(HttpStatusCode.BadRequest, "Missing X-Media-Id or X-File-Name headers")
                        return@post
                    }

                    val fileName = File(rawFileName).name
                    if (fileName.isBlank() || fileName == "." || fileName == "..") {
                        call.respond(HttpStatusCode.BadRequest, "Invalid X-File-Name header")
                        return@post
                    }

                    val targetDir = resolveUploadDir(clientRoot, rawFolder) ?: run {
                        call.respond(HttpStatusCode.BadRequest, "Invalid X-Folder-Name header")
                        return@post
                    }
                    val folderLabel = if (targetDir.canonicalPath == clientRoot.canonicalPath) "" else targetDir.name

                    val tempFile = File(targetDir, "$fileName.transfer_tmp")
                    val digest = MessageDigest.getInstance("SHA-256")

                    try {
                        withContext(Dispatchers.IO) {
                            if (!targetDir.exists()) targetDir.mkdirs()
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
                                    message = "SHA-256 mismatch: client=$expectedSha256 server=$computedHash",
                                    folder = folderLabel
                                )
                            )
                            return@post
                        }

                        val finalDestination = File(targetDir, fileName)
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
                                message = "File safely stored and verified",
                                folder = folderLabel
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

    private data class ClientScope(
        val clientIp: String,
        val isolated: Boolean,
        val rootDir: File
    )

    private fun resolveClientScope(call: ApplicationCall): ClientScope {
        val rawHost = try {
            call.request.origin.remoteHost
        } catch (_: Exception) {
            "unknown"
        }
        val cleanIp = rawHost
            .substringBefore('%')
            .removePrefix("::ffff:")
            .removePrefix("::FFFF:")
            .ifBlank { "unknown" }

        val isolated = isolateByIpProvider()
        val rootDir = if (isolated) {
            val safeIpFolder = cleanIp.replace(Regex("[^a-zA-Z0-9_-]"), "_").trim('_').ifBlank { "unknown" }
            File(File(storageDirectory, CLIENTS_DIR_NAME), safeIpFolder)
        } else {
            storageDirectory
        }
        return ClientScope(cleanIp, isolated, rootDir)
    }

    private fun resolveUploadDir(clientRoot: File, rawFolder: String?): File? {
        val trimmed = rawFolder?.trim().orEmpty()
        if (trimmed.isEmpty() || trimmed == ROOT_FOLDER_TOKEN) return clientRoot
        val safeFolder = sanitizeFolderName(trimmed) ?: return null
        val targetDir = File(clientRoot, safeFolder)
        return if (isInside(targetDir, clientRoot)) targetDir else null
    }

    private fun sanitizeFolderName(raw: String?): String? {
        if (raw.isNullOrBlank()) return null
        val decoded = try {
            URLDecoder.decode(raw, "UTF-8")
        } catch (_: Exception) {
            raw
        }
        val cleaned = decoded
            .replace(Regex("[\\u0000-\\u001F]"), "")
            .trim()
            .take(60)
        if (cleaned.isEmpty() ||
            cleaned == "." ||
            cleaned == ".." ||
            cleaned == ROOT_FOLDER_TOKEN ||
            cleaned.equals(CLIENTS_DIR_NAME, ignoreCase = true) ||
            cleaned.equals(SHARED_FOLDER_NAME, ignoreCase = true) ||
            cleaned.contains('/') ||
            cleaned.contains('\\') ||
            cleaned.contains("..")
        ) {
            return null
        }
        return cleaned
    }

    private fun isInside(child: File, parent: File): Boolean {
        val parentPath = parent.canonicalPath
        val childPath = child.canonicalPath
        return childPath == parentPath || childPath.startsWith(parentPath + File.separator)
    }

    private fun listMediaFilesInDir(dir: File): List<File> {
        if (!dir.exists() || !dir.isDirectory) return emptyList()
        return (dir.listFiles() ?: emptyArray())
            .filter { file ->
                file.isFile &&
                    !file.name.endsWith(".transfer_tmp") &&
                    validExtensions.contains(file.extension.lowercase(Locale.ROOT))
            }
            .sortedByDescending { it.lastModified() }
    }

    private fun resolveSafeReadableFile(
        clientRoot: File,
        isolated: Boolean,
        rawFolder: String?,
        rawFileName: String
    ): File? {
        if (isolated && rawFolder?.trim().equals(SHARED_FOLDER_NAME, ignoreCase = true)) {
            val decodedFile = try {
                URLDecoder.decode(rawFileName, "UTF-8")
            } catch (_: Exception) {
                rawFileName
            }
            val safeName = File(decodedFile).name
            if (safeName.isBlank() || safeName == "." || safeName == "..") return null
            val candidate = File(storageDirectory, safeName)
            // Direct child of vault root only — never exposes clients/<other_ip>/
            if (candidate.canonicalFile.parentFile?.canonicalPath != storageDirectory.canonicalPath) return null
            return if (candidate.exists() && candidate.isFile) candidate else null
        }
        return resolveSafeClientFile(clientRoot, rawFolder, rawFileName)
    }

    private fun resolveSafeClientFile(clientRoot: File, rawFolder: String?, rawFileName: String): File? {
        val decodedFile = try {
            URLDecoder.decode(rawFileName, "UTF-8")
        } catch (_: Exception) {
            rawFileName
        }
        val safeName = File(decodedFile).name
        if (safeName.isBlank() || safeName == "." || safeName == "..") return null

        val targetDir = if (!rawFolder.isNullOrBlank() && rawFolder != ROOT_FOLDER_TOKEN) {
            val safeFolder = sanitizeFolderName(rawFolder) ?: return null
            File(clientRoot, safeFolder)
        } else {
            clientRoot
        }

        val candidate = File(targetDir, safeName)
        if (!isInside(candidate, clientRoot)) return null
        return if (candidate.exists() && candidate.isFile) candidate else null
    }

    private fun encodePathSegment(name: String): String =
        URLEncoder.encode(name, "UTF-8").replace("+", "%20")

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

    companion object {
        private const val CLIENTS_DIR_NAME = "clients"
        private const val ROOT_FOLDER_TOKEN = "__root__"
        private const val SHARED_FOLDER_NAME = "Shared"
    }
}
