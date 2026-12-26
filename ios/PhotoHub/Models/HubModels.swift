import Foundation

struct DiscoveredHub: Identifiable, Hashable {
    let id: String
    let name: String
    let host: String
    let port: Int

    var baseURLString: String {
        "http://\(host):\(port)"
    }
}

struct MediaItemManifest: Codable {
    let id: String
    let fileName: String
    let mimeType: String
    let sizeBytes: Int64
    let dateModified: Int64
    let sha256: String?
}

struct HandshakeRequest: Codable {
    let deviceName: String
    let deviceId: String
    let items: [MediaItemManifest]
    let folder: String?
}

struct HandshakeResponse: Codable {
    let acceptedItemIds: [String]
    let duplicateItemIds: [String]
    let availableSpaceBytes: Int64
    let message: String?
}

struct UploadAck: Codable {
    let id: String
    let status: String
    let writtenBytes: Int64
    let serverSha256: String
    let message: String?
}

struct RemoteMediaItem: Codable, Identifiable, Hashable {
    var id: String { "\(folder ?? "")::\(name)" }
    let name: String
    let sizeBytes: Int64
    let dateModified: Int64
    let isVideo: Bool
    let mimeType: String
    let streamUrl: String
    let thumbUrl: String
    let downloadUrl: String
    let folder: String?

    var modifiedDate: Date {
        Date(timeIntervalSince1970: TimeInterval(dateModified) / 1000.0)
    }

    var formattedSize: String {
        ByteCountFormatter.string(fromByteCount: sizeBytes, countStyle: .file)
    }

    var headerDateString: String {
        let calendar = Calendar.current
        if calendar.isDateInToday(modifiedDate) { return "Today" }
        if calendar.isDateInYesterday(modifiedDate) { return "Yesterday" }
        let formatter = DateFormatter()
        if calendar.component(.year, from: modifiedDate) == calendar.component(.year, from: Date()) {
            formatter.dateFormat = "EEEE, MMMM d"
        } else {
            formatter.dateFormat = "MMMM d, yyyy"
        }
        return formatter.string(from: modifiedDate)
    }
}

struct RemoteMediaListResponse: Codable {
    let serverName: String
    let totalCount: Int
    let freeSpaceBytes: Int64
    let items: [RemoteMediaItem]
    let clientIp: String?
    let isolatedByIp: Bool?
}

struct FolderInfo: Codable, Identifiable, Hashable {
    var id: String { name }
    let name: String
    let itemCount: Int
    let totalBytes: Int64
}

struct FolderListResponse: Codable {
    let clientIp: String?
    let isolatedByIp: Bool?
    let folders: [FolderInfo]
}

struct CreateFolderRequest: Codable {
    let name: String
}

struct RenameFolderRequest: Codable {
    let newName: String
}

struct VerifiedUploadItem: Identifiable {
    var id: String { assetLocalIdentifier }
    let assetLocalIdentifier: String
    let fileName: String
    let sizeBytes: Int64
    let sha256: String
}

enum MediaFilter: String, CaseIterable, Identifiable {
    case all = "All"
    case photos = "Photos"
    case videos = "Videos"

    var id: String { rawValue }
}
