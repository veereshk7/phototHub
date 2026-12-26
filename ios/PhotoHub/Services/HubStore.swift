import Foundation
import UIKit

@MainActor
final class HubStore: ObservableObject {
    @Published var serverHost: String {
        didSet { UserDefaults.standard.set(serverHost, forKey: Keys.serverHost) }
    }
    @Published var serverPort: Int {
        didSet { UserDefaults.standard.set(serverPort, forKey: Keys.serverPort) }
    }
    @Published var serverName: String = ""
    @Published var clientIp: String = ""
    @Published var isIsolatedByIp: Bool = false
    @Published var freeSpaceBytes: Int64 = 0
    @Published var folders: [FolderInfo] = []
    @Published var selectedFolder: String = "" // "" = All media
    @Published var uploadFolder: String = "" // "" = root
    @Published var remoteItems: [RemoteMediaItem] = []
    @Published var isLoadingRemote: Bool = false
    @Published var remoteError: String?

    @Published var isUploading: Bool = false
    @Published var uploadStatus: String = "Select your Main Hub and choose photos or videos to send."
    @Published var uploadProgress: Double = 0
    @Published var uploadSpeedText: String = ""
    @Published var uploadCounterText: String = ""

    @Published var verifiedItems: [VerifiedUploadItem] = []
    @Published var showFreeUpSheet: Bool = false
    @Published var statusBanner: String?
    @Published var statusBannerIsError: Bool = false

    let discovery = HubDiscoveryService()
    let api = HubAPIClient()

    private enum Keys {
        static let serverHost = "photohub_server_host"
        static let serverPort = "photohub_server_port"
    }

    init() {
        self.serverHost = UserDefaults.standard.string(forKey: Keys.serverHost) ?? ""
        let savedPort = UserDefaults.standard.integer(forKey: Keys.serverPort)
        self.serverPort = savedPort > 0 ? savedPort : 8989
    }

    var isConfigured: Bool {
        !serverHost.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty
    }

    var pendingReclaimedBytes: Int64 {
        verifiedItems.reduce(0) { $0 + $1.sizeBytes }
    }

    func selectHub(_ hub: DiscoveredHub) {
        serverHost = hub.host
        serverPort = hub.port
        serverName = hub.name
    }

    func clearSavedHub() {
        serverHost = ""
        serverPort = 8989
        serverName = ""
        folders = []
        selectedFolder = ""
        uploadFolder = ""
        remoteItems = []
    }

    func refreshFolders() async {
        let host = serverHost.trimmingCharacters(in: .whitespacesAndNewlines)
        guard !host.isEmpty else { return }
        if let resp = try? await api.fetchFolders(host: host, port: serverPort) {
            folders = resp.folders
            clientIp = resp.clientIp ?? clientIp
            isIsolatedByIp = resp.isolatedByIp ?? isIsolatedByIp
        }
    }

    func createFolder(name: String, selectForUpload: Bool = false) async -> Result<FolderInfo, Error> {
        do {
            let info = try await api.createFolder(host: serverHost, port: serverPort, name: name)
            await refreshFolders()
            if selectForUpload {
                uploadFolder = info.name
            } else {
                selectedFolder = info.name
                await refreshRemoteGallery()
            }
            return .success(info)
        } catch {
            return .failure(error)
        }
    }

    func renameFolder(oldName: String, newName: String) async -> Result<FolderInfo, Error> {
        do {
            let info = try await api.renameFolder(host: serverHost, port: serverPort, oldName: oldName, newName: newName)
            if selectedFolder == oldName { selectedFolder = info.name }
            if uploadFolder == oldName { uploadFolder = info.name }
            await refreshRemoteGallery()
            return .success(info)
        } catch {
            return .failure(error)
        }
    }

    func deleteFolder(name: String) async -> Result<Void, Error> {
        do {
            try await api.deleteFolder(host: serverHost, port: serverPort, name: name)
            if selectedFolder == name { selectedFolder = "" }
            if uploadFolder == name { uploadFolder = "" }
            await refreshRemoteGallery()
            return .success(())
        } catch {
            return .failure(error)
        }
    }

    func refreshRemoteGallery() async {
        let host = serverHost.trimmingCharacters(in: .whitespacesAndNewlines)
        guard !host.isEmpty else { return }

        isLoadingRemote = true
        remoteError = nil
        await refreshFolders()
        do {
            let response = try await api.fetchMediaList(host: host, port: serverPort, folder: selectedFolder)
            remoteItems = response.items
            serverName = response.serverName
            freeSpaceBytes = response.freeSpaceBytes
            clientIp = response.clientIp ?? clientIp
            isIsolatedByIp = response.isolatedByIp ?? isIsolatedByIp
        } catch {
            remoteError = error.localizedDescription
        }
        isLoadingRemote = false
    }

    func uploadSelectedAssetIds(_ ids: [String]) async {
        let host = serverHost.trimmingCharacters(in: .whitespacesAndNewlines)
        guard !host.isEmpty, !ids.isEmpty else { return }

        isUploading = true
        statusBanner = nil
        verifiedItems = []
        uploadProgress = 0
        uploadSpeedText = ""
        uploadCounterText = "0 / \(ids.count)"
        uploadStatus = "Preparing selected media…"

        let status = await PhotoLibraryHelper.requestReadWriteAccess()
        guard status == .authorized || status == .limited else {
            isUploading = false
            statusBannerIsError = true
            statusBanner = "Allow Photos access in Settings to upload and delete media."
            return
        }

        var exported: [ExportedAsset] = []
        defer {
            for item in exported {
                try? FileManager.default.removeItem(at: item.fileURL)
            }
        }

        for id in ids {
            if let asset = try? await PhotoLibraryHelper.exportAsset(localIdentifier: id) {
                exported.append(asset)
            }
        }

        if exported.isEmpty {
            isUploading = false
            statusBannerIsError = true
            statusBanner = "Could not export selected media from Photos."
            return
        }

        let manifests = exported.map { asset in
            MediaItemManifest(
                id: asset.localIdentifier,
                fileName: asset.fileName,
                mimeType: asset.mimeType,
                sizeBytes: asset.sizeBytes,
                dateModified: asset.dateModifiedMs,
                sha256: nil
            )
        }

        do {
            let handshake = try await api.handshake(
                host: host,
                port: serverPort,
                request: HandshakeRequest(
                    deviceName: UIDevice.current.name,
                    deviceId: UIDevice.current.identifierForVendor?.uuidString ?? "ios-client",
                    items: manifests,
                    folder: uploadFolder
                )
            )

            let acceptedSet = Set(handshake.acceptedItemIds)
            let toUpload = exported.filter { acceptedSet.contains($0.localIdentifier) }
            let skipped = handshake.duplicateItemIds.count
            var failed = 0
            var lastError: String?

            if toUpload.isEmpty {
                uploadStatus = "All \(skipped) selected items already exist on Main Hub."
            } else {
                uploadStatus = "Uploading \(toUpload.count) items…"
            }

            for (index, asset) in toUpload.enumerated() {
                uploadCounterText = "\(index + 1) / \(toUpload.count)"
                let manifest = manifests.first { $0.id == asset.localIdentifier }!
                do {
                    let ack = try await api.uploadFile(
                        host: host,
                        port: serverPort,
                        item: manifest,
                        fileURL: asset.fileURL,
                        folder: uploadFolder
                    ) { sent, total, speed in
                        Task { @MainActor in
                            self.uploadProgress = total > 0 ? Double(sent) / Double(total) : 0
                            self.uploadSpeedText = String(format: "%.1f MB/s", speed / (1024 * 1024))
                        }
                    }
                    if ack.status == "VERIFIED" {
                        verifiedItems.append(
                            VerifiedUploadItem(
                                assetLocalIdentifier: asset.localIdentifier,
                                fileName: asset.fileName,
                                sizeBytes: asset.sizeBytes,
                                sha256: ack.serverSha256
                            )
                        )
                    } else {
                        failed += 1
                        lastError = ack.message ?? "Checksum mismatch"
                    }
                } catch {
                    failed += 1
                    lastError = error.localizedDescription
                }
            }

            if failed == 0 {
                uploadProgress = toUpload.isEmpty ? 0 : 1
                uploadStatus = "Done — \(verifiedItems.count) verified with SHA-256" + (skipped > 0 ? " (\(skipped) skipped)." : ".")
            } else {
                uploadStatus = "Finished: \(verifiedItems.count) verified, \(failed) failed (\(lastError ?? "error"))."
            }

            if !verifiedItems.isEmpty {
                showFreeUpSheet = true
            }
            await refreshRemoteGallery()
        } catch {
            uploadStatus = "Connection failed: \(error.localizedDescription)"
            statusBannerIsError = true
            statusBanner = "Check that both devices are on the same Wi-Fi and Main Hub is running."
        }

        isUploading = false
    }

    func deleteVerifiedOriginalsFromPhone() async {
        let ids = verifiedItems.map(\.assetLocalIdentifier)
        let bytesText = ByteCountFormatter.string(fromByteCount: pendingReclaimedBytes, countStyle: .file)
        showFreeUpSheet = false

        do {
            try await PhotoLibraryHelper.deleteAssets(localIdentifiers: ids)
            statusBannerIsError = false
            statusBanner = "Reclaimed \(bytesText) of iPhone storage."
            verifiedItems = []
        } catch {
            statusBannerIsError = true
            statusBanner = error.localizedDescription
        }
    }

    func downloadItem(_ item: RemoteMediaItem) async -> Result<Void, Error> {
        do {
            try await api.downloadAndSaveToPhotos(host: serverHost, port: serverPort, item: item)
            return .success(())
        } catch {
            return .failure(error)
        }
    }

    func deleteRemoteItems(_ items: [RemoteMediaItem]) async -> (Int, Int) {
        var deleted = 0
        var failed = 0
        for item in items {
            do {
                try await api.deleteRemoteMedia(
                    host: serverHost,
                    port: serverPort,
                    fileName: item.name,
                    folder: item.folder ?? ""
                )
                deleted += 1
            } catch {
                failed += 1
            }
        }
        await refreshRemoteGallery()
        return (deleted, failed)
    }
}
