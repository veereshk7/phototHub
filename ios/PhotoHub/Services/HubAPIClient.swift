import CryptoKit
import Foundation
import Photos

enum HubAPIError: LocalizedError {
    case invalidURL
    case badStatus(Int, String)
    case emptyFile

    var errorDescription: String? {
        switch self {
        case .invalidURL: return "Invalid server URL."
        case .badStatus(let code, let msg): return "Server error (\(code)): \(msg)"
        case .emptyFile: return "Selected file could not be read."
        }
    }
}

private final class UploadProgressDelegate: NSObject, URLSessionTaskDelegate {
    private let onProgress: (Int64, Int64, Double) -> Void
    private var lastTime: CFAbsoluteTime = CFAbsoluteTimeGetCurrent()
    private var lastBytes: Int64 = 0

    init(onProgress: @escaping (Int64, Int64, Double) -> Void) {
        self.onProgress = onProgress
    }

    func urlSession(
        _ session: URLSession,
        task: URLSessionTask,
        didSendBodyData bytesSent: Int64,
        totalBytesSent: Int64,
        totalBytesExpectedToSend: Int64
    ) {
        let now = CFAbsoluteTimeGetCurrent()
        let dt = max(now - lastTime, 0.001)
        if dt >= 0.2 || totalBytesSent == totalBytesExpectedToSend {
            let speedBytesPerSec = Double(totalBytesSent - lastBytes) / dt
            onProgress(totalBytesSent, totalBytesExpectedToSend, speedBytesPerSec)
            lastTime = now
            lastBytes = totalBytesSent
        }
    }
}

final class HubAPIClient {
    private let session: URLSession

    init() {
        let config = URLSessionConfiguration.default
        config.timeoutIntervalForRequest = 30
        config.timeoutIntervalForResource = 600
        self.session = URLSession(configuration: config)
    }

    func ping(host: String, port: Int) async -> Bool {
        guard let url = URL(string: "http://\(host):\(port)/api/v1/ping") else { return false }
        do {
            let (_, response) = try await session.data(from: url)
            return (response as? HTTPURLResponse)?.statusCode == 200
        } catch {
            return false
        }
    }

    func fetchFolders(host: String, port: Int) async throws -> FolderListResponse {
        guard let url = URL(string: "http://\(host):\(port)/api/v1/folders") else {
            throw HubAPIError.invalidURL
        }
        let (data, response) = try await session.data(from: url)
        guard let http = response as? HTTPURLResponse, http.statusCode == 200 else {
            let code = (response as? HTTPURLResponse)?.statusCode ?? -1
            throw HubAPIError.badStatus(code, String(data: data, encoding: .utf8) ?? "")
        }
        return try JSONDecoder().decode(FolderListResponse.self, from: data)
    }

    func createFolder(host: String, port: Int, name: String) async throws -> FolderInfo {
        guard let url = URL(string: "http://\(host):\(port)/api/v1/folders") else {
            throw HubAPIError.invalidURL
        }
        var request = URLRequest(url: url)
        request.httpMethod = "POST"
        request.setValue("application/json", forHTTPHeaderField: "Content-Type")
        request.httpBody = try JSONEncoder().encode(CreateFolderRequest(name: name))

        let (data, response) = try await session.data(for: request)
        guard let http = response as? HTTPURLResponse, http.statusCode == 200 else {
            let code = (response as? HTTPURLResponse)?.statusCode ?? -1
            throw HubAPIError.badStatus(code, String(data: data, encoding: .utf8) ?? "")
        }
        return try JSONDecoder().decode(FolderInfo.self, from: data)
    }

    func renameFolder(host: String, port: Int, oldName: String, newName: String) async throws -> FolderInfo {
        let encoded = oldName.addingPercentEncoding(withAllowedCharacters: .urlPathAllowed) ?? oldName
        guard let url = URL(string: "http://\(host):\(port)/api/v1/folders/\(encoded)") else {
            throw HubAPIError.invalidURL
        }
        var request = URLRequest(url: url)
        request.httpMethod = "PUT"
        request.setValue("application/json", forHTTPHeaderField: "Content-Type")
        request.httpBody = try JSONEncoder().encode(RenameFolderRequest(newName: newName))

        let (data, response) = try await session.data(for: request)
        guard let http = response as? HTTPURLResponse, http.statusCode == 200 else {
            let code = (response as? HTTPURLResponse)?.statusCode ?? -1
            throw HubAPIError.badStatus(code, String(data: data, encoding: .utf8) ?? "")
        }
        return try JSONDecoder().decode(FolderInfo.self, from: data)
    }

    func deleteFolder(host: String, port: Int, name: String) async throws {
        let encoded = name.addingPercentEncoding(withAllowedCharacters: .urlPathAllowed) ?? name
        guard let url = URL(string: "http://\(host):\(port)/api/v1/folders/\(encoded)?recursive=1") else {
            throw HubAPIError.invalidURL
        }
        var request = URLRequest(url: url)
        request.httpMethod = "DELETE"
        let (data, response) = try await session.data(for: request)
        guard let http = response as? HTTPURLResponse, http.statusCode == 200 else {
            let code = (response as? HTTPURLResponse)?.statusCode ?? -1
            throw HubAPIError.badStatus(code, String(data: data, encoding: .utf8) ?? "")
        }
    }

    func fetchMediaList(host: String, port: Int, folder: String = "") async throws -> RemoteMediaListResponse {
        var urlString = "http://\(host):\(port)/api/v1/media/list"
        if !folder.isEmpty {
            let encoded = folder.addingPercentEncoding(withAllowedCharacters: .urlQueryAllowed) ?? folder
            urlString += "?folder=\(encoded)"
        }
        guard let url = URL(string: urlString) else {
            throw HubAPIError.invalidURL
        }
        let (data, response) = try await session.data(from: url)
        guard let http = response as? HTTPURLResponse, http.statusCode == 200 else {
            let code = (response as? HTTPURLResponse)?.statusCode ?? -1
            throw HubAPIError.badStatus(code, String(data: data, encoding: .utf8) ?? "")
        }
        return try JSONDecoder().decode(RemoteMediaListResponse.self, from: data)
    }

    func handshake(host: String, port: Int, request: HandshakeRequest) async throws -> HandshakeResponse {
        guard let url = URL(string: "http://\(host):\(port)/api/v1/batch/handshake") else {
            throw HubAPIError.invalidURL
        }
        var urlRequest = URLRequest(url: url)
        urlRequest.httpMethod = "POST"
        urlRequest.setValue("application/json", forHTTPHeaderField: "Content-Type")
        urlRequest.httpBody = try JSONEncoder().encode(request)

        let (data, response) = try await session.data(for: urlRequest)
        guard let http = response as? HTTPURLResponse, http.statusCode == 200 else {
            let code = (response as? HTTPURLResponse)?.statusCode ?? -1
            throw HubAPIError.badStatus(code, String(data: data, encoding: .utf8) ?? "")
        }
        return try JSONDecoder().decode(HandshakeResponse.self, from: data)
    }

    func uploadFile(
        host: String,
        port: Int,
        item: MediaItemManifest,
        fileURL: URL,
        folder: String = "",
        onProgress: @escaping (Int64, Int64, Double) -> Void
    ) async throws -> UploadAck {
        guard let url = URL(string: "http://\(host):\(port)/api/v1/media/upload") else {
            throw HubAPIError.invalidURL
        }

        let sha256 = try computeSHA256(fileURL: fileURL)
        let safeHeaderName = Self.asciiSafeFileName(item.fileName)

        var request = URLRequest(url: url)
        request.httpMethod = "POST"
        request.setValue("application/octet-stream", forHTTPHeaderField: "Content-Type")
        request.setValue(item.id, forHTTPHeaderField: "X-Media-Id")
        request.setValue(safeHeaderName, forHTTPHeaderField: "X-File-Name")
        request.setValue(sha256, forHTTPHeaderField: "X-Expected-Sha256")
        if !folder.isEmpty {
            request.setValue(Self.asciiSafeFileName(folder), forHTTPHeaderField: "X-Folder-Name")
        }
        request.timeoutInterval = 600

        let delegate = UploadProgressDelegate(onProgress: onProgress)
        let (data, response) = try await session.upload(for: request, fromFile: fileURL, delegate: delegate)
        guard let http = response as? HTTPURLResponse, http.statusCode == 200 else {
            let code = (response as? HTTPURLResponse)?.statusCode ?? -1
            throw HubAPIError.badStatus(code, String(data: data, encoding: .utf8) ?? "Upload failed")
        }
        return try JSONDecoder().decode(UploadAck.self, from: data)
    }

    func deleteRemoteMedia(host: String, port: Int, fileName: String, folder: String = "") async throws {
        let encoded = fileName.addingPercentEncoding(withAllowedCharacters: .urlPathAllowed) ?? fileName
        var urlString = "http://\(host):\(port)/api/v1/media/\(encoded)"
        if !folder.isEmpty {
            let fq = folder.addingPercentEncoding(withAllowedCharacters: .urlQueryAllowed) ?? folder
            urlString += "?folder=\(fq)"
        }
        guard let url = URL(string: urlString) else {
            throw HubAPIError.invalidURL
        }
        var request = URLRequest(url: url)
        request.httpMethod = "DELETE"

        let (data, response) = try await session.data(for: request)
        guard let http = response as? HTTPURLResponse, http.statusCode == 200 else {
            let code = (response as? HTTPURLResponse)?.statusCode ?? -1
            throw HubAPIError.badStatus(code, String(data: data, encoding: .utf8) ?? "Delete failed")
        }
    }

    func downloadAndSaveToPhotos(host: String, port: Int, item: RemoteMediaItem) async throws {
        guard let url = URL(string: "http://\(host):\(port)\(item.downloadUrl)") else {
            throw HubAPIError.invalidURL
        }
        let (tempURL, response) = try await session.download(from: url)
        guard let http = response as? HTTPURLResponse, http.statusCode == 200 else {
            let code = (response as? HTTPURLResponse)?.statusCode ?? -1
            throw HubAPIError.badStatus(code, "Download failed")
        }

        // Preserve original file extension so PhotoKit recognizes the media format
        let ext = (item.name as NSString).pathExtension
        let targetURL = FileManager.default.temporaryDirectory
            .appendingPathComponent("\(UUID().uuidString).\(ext.isEmpty ? (item.isVideo ? "mp4" : "jpg") : ext)")
        try? FileManager.default.removeItem(at: targetURL)
        try FileManager.default.moveItem(at: tempURL, to: targetURL)
        defer { try? FileManager.default.removeItem(at: targetURL) }

        try await PhotoLibraryHelper.saveFileToPhotos(fileURL: targetURL, isVideo: item.isVideo)
    }

    private func computeSHA256(fileURL: URL) throws -> String {
        guard let stream = InputStream(url: fileURL) else { throw HubAPIError.emptyFile }
        stream.open()
        defer { stream.close() }

        var hasher = SHA256()
        let bufferSize = 64 * 1024
        var buffer = [UInt8](repeating: 0, count: bufferSize)

        while stream.hasBytesAvailable {
            let read = stream.read(&buffer, maxLength: bufferSize)
            if read < 0 { throw HubAPIError.emptyFile }
            if read == 0 { break }
            hasher.update(data: buffer[0..<read])
        }
        return hasher.finalize().map { String(format: "%02x", $0) }.joined()
    }

    private static func asciiSafeFileName(_ name: String) -> String {
        let filtered = name.unicodeScalars.map { scalar -> Character in
            (scalar.value >= 0x20 && scalar.value <= 0x7E && scalar != "/" && scalar != "\\")
                ? Character(scalar)
                : "_"
        }
        let result = String(filtered).trimmingCharacters(in: .whitespacesAndNewlines)
        return result.isEmpty ? "media.bin" : result
    }
}
