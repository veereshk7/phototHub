import Foundation
import Photos
import UniformTypeIdentifiers

struct ExportedAsset {
    let localIdentifier: String
    let fileURL: URL
    let fileName: String
    let mimeType: String
    let sizeBytes: Int64
    let dateModifiedMs: Int64
}

enum PhotoLibraryHelper {

    static func authorizationStatus() -> PHAuthorizationStatus {
        PHPhotoLibrary.authorizationStatus(for: .readWrite)
    }

    static func requestReadWriteAccess() async -> PHAuthorizationStatus {
        await PHPhotoLibrary.requestAuthorization(for: .readWrite)
    }

    static func statusDescription(_ status: PHAuthorizationStatus) -> String {
        switch status {
        case .authorized: return "Full access granted"
        case .limited: return "Limited (selected photos)"
        case .denied, .restricted: return "Denied"
        case .notDetermined: return "Not requested"
        @unknown default: return "Unknown"
        }
    }

    static func exportAsset(localIdentifier: String) async throws -> ExportedAsset {
        let fetchResult = PHAsset.fetchAssets(withLocalIdentifiers: [localIdentifier], options: nil)
        guard let asset = fetchResult.firstObject else {
            throw NSError(domain: "PhotoHub", code: 404, userInfo: [NSLocalizedDescriptionKey: "Asset not found in Photos"])
        }

        let resources = PHAssetResource.assetResources(for: asset)
        let preferredResource: PHAssetResource? =
            resources.first(where: { $0.type == .fullSizePhoto || $0.type == .fullSizeVideo })
            ?? resources.first(where: { $0.type == .photo || $0.type == .video })
            ?? resources.first

        guard let resource = preferredResource else {
            throw NSError(domain: "PhotoHub", code: 404, userInfo: [NSLocalizedDescriptionKey: "No media resource found"])
        }

        let rawName = resource.originalFilename.isEmpty
            ? "\(UUID().uuidString).\(asset.mediaType == .video ? "mp4" : "jpg")"
            : resource.originalFilename
        let ext = (rawName as NSString).pathExtension
        let tempURL = FileManager.default.temporaryDirectory
            .appendingPathComponent("\(UUID().uuidString).\(ext.isEmpty ? "bin" : ext)")
        try? FileManager.default.removeItem(at: tempURL)

        let options = PHAssetResourceRequestOptions()
        options.isNetworkAccessAllowed = true // Supports iCloud Photos downloads seamlessly

        try await withCheckedThrowingContinuation { (continuation: CheckedContinuation<Void, Error>) in
            PHAssetResourceManager.default().writeData(for: resource, toFile: tempURL, options: options) { error in
                if let error {
                    continuation.resume(throwing: error)
                } else {
                    continuation.resume()
                }
            }
        }

        let attrs = try FileManager.default.attributesOfItem(atPath: tempURL.path)
        let size = (attrs[.size] as? NSNumber)?.int64Value ?? 0
        let mime = UTType(resource.uniformTypeIdentifier)?.preferredMIMEType
            ?? (asset.mediaType == .video ? "video/mp4" : "image/jpeg")
        let modifiedMs = Int64((asset.modificationDate ?? asset.creationDate ?? Date()).timeIntervalSince1970 * 1000.0)

        return ExportedAsset(
            localIdentifier: localIdentifier,
            fileURL: tempURL,
            fileName: rawName,
            mimeType: mime,
            sizeBytes: size,
            dateModifiedMs: modifiedMs
        )
    }

    /// Triggers the official iOS "Allow PhotoHub to delete X Photos?" confirmation dialog.
    static func deleteAssets(localIdentifiers: [String]) async throws {
        guard !localIdentifiers.isEmpty else { return }
        let fetchResult = PHAsset.fetchAssets(withLocalIdentifiers: localIdentifiers, options: nil)
        guard fetchResult.count > 0 else {
            throw NSError(domain: "PhotoHub", code: 404, userInfo: [NSLocalizedDescriptionKey: "No matching photos found to delete."])
        }

        try await withCheckedThrowingContinuation { (continuation: CheckedContinuation<Void, Error>) in
            PHPhotoLibrary.shared().performChanges({
                PHAssetChangeRequest.deleteAssets(fetchResult)
            }) { success, error in
                if let error {
                    continuation.resume(throwing: error)
                } else if success {
                    continuation.resume()
                } else {
                    continuation.resume(throwing: NSError(
                        domain: "PhotoHub",
                        code: -1,
                        userInfo: [NSLocalizedDescriptionKey: "Deletion cancelled."]
                    ))
                }
            }
        }
    }

    static func saveFileToPhotos(fileURL: URL, isVideo: Bool) async throws {
        let status = await requestReadWriteAccess()
        guard status == .authorized || status == .limited else {
            throw NSError(
                domain: "PhotoHub",
                code: 403,
                userInfo: [NSLocalizedDescriptionKey: "Photo Library permission denied. Enable it in Settings."]
            )
        }

        try await withCheckedThrowingContinuation { (continuation: CheckedContinuation<Void, Error>) in
            PHPhotoLibrary.shared().performChanges({
                if isVideo {
                    PHAssetChangeRequest.creationRequestForAssetFromVideo(atFileURL: fileURL)
                } else {
                    PHAssetChangeRequest.creationRequestForAssetFromImage(atFileURL: fileURL)
                }
            }) { success, error in
                if let error {
                    continuation.resume(throwing: error)
                } else if success {
                    continuation.resume()
                } else {
                    continuation.resume(throwing: NSError(
                        domain: "PhotoHub",
                        code: -1,
                        userInfo: [NSLocalizedDescriptionKey: "Could not save item to Photos."]
                    ))
                }
            }
        }
    }
}
