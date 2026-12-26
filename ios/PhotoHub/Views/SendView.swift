import PhotosUI
import SwiftUI

struct SendView: View {
    @EnvironmentObject private var store: HubStore
    var onOpenBrowse: () -> Void

    @State private var connectionMode: Int = 0 // 0 = Auto, 1 = Manual
    @State private var showPicker: Bool = false
    @State private var showNewFolderAlert: Bool = false
    @State private var newFolderName: String = ""

    var body: some View {
        NavigationStack {
            ScrollView {
                VStack(spacing: 16) {
                    targetHubCard
                    uploadCard

                    if let banner = store.statusBanner {
                        HStack(spacing: 12) {
                            Image(systemName: store.statusBannerIsError ? "exclamationmark.triangle.fill" : "checkmark.shield.fill")
                                .foregroundStyle(store.statusBannerIsError ? Color.red : Color.green)
                            Text(banner)
                                .font(.subheadline.weight(.medium))
                                .frame(maxWidth: .infinity, alignment: .leading)
                        }
                        .padding()
                        .background(
                            (store.statusBannerIsError ? Color.red : Color.green).opacity(0.14),
                            in: RoundedRectangle(cornerRadius: 16, style: .continuous)
                        )
                    }

                    if !store.verifiedItems.isEmpty && !store.showFreeUpSheet {
                        Button {
                            store.showFreeUpSheet = true
                        } label: {
                            Label(
                                "Free Up \(ByteCountFormatter.string(fromByteCount: store.pendingReclaimedBytes, countStyle: .file))",
                                systemImage: "trash"
                            )
                            .font(.headline)
                            .frame(maxWidth: .infinity)
                            .padding(.vertical, 12)
                        }
                        .buttonStyle(.bordered)
                        .tint(.blue)
                        .clipShape(Capsule())
                    }
                }
                .padding()
            }
            .navigationTitle("PhotoHub")
            .onAppear {
                if store.isConfigured && store.discovery.discoveredHubs.isEmpty {
                    connectionMode = 1
                }
                Task { await store.refreshFolders() }
            }
            .alert("New Folder", isPresented: $showNewFolderAlert) {
                TextField("Folder name", text: $newFolderName)
                Button("Create") {
                    let name = newFolderName.trimmingCharacters(in: .whitespacesAndNewlines)
                    guard !name.isEmpty else { return }
                    Task {
                        _ = await store.createFolder(name: name, selectForUpload: true)
                    }
                }
                Button("Cancel", role: .cancel) {}
            }
            .sheet(isPresented: $showPicker) {
                MultiPhotoPicker { assetIds in
                    guard !assetIds.isEmpty else { return }
                    Task {
                        await store.uploadSelectedAssetIds(assetIds)
                    }
                }
            }
            .confirmationDialog(
                "Free Up Local Storage?",
                isPresented: $store.showFreeUpSheet,
                titleVisibility: .visible
            ) {
                let bytesText = ByteCountFormatter.string(fromByteCount: store.pendingReclaimedBytes, countStyle: .file)
                Button("Delete \(store.verifiedItems.count) Verified Items (\(bytesText))", role: .destructive) {
                    Task {
                        await store.deleteVerifiedOriginalsFromPhone()
                    }
                }
                Button("Keep on iPhone", role: .cancel) {}
            } message: {
                Text("These photos and videos are safely verified with SHA-256 on your Main Hub. Deleting removes the local copies via the official iOS Photos prompt.")
            }
        }
    }

    private var targetHubCard: some View {
        VStack(alignment: .leading, spacing: 14) {
            HStack(spacing: 12) {
                Image(systemName: "externaldrive.connected.to.line.below")
                    .font(.title3)
                    .foregroundStyle(.blue)
                    .frame(width: 40, height: 40)
                    .background(Color.blue.opacity(0.14), in: Circle())
                VStack(alignment: .leading, spacing: 2) {
                    Text("Main Hub")
                        .font(.headline)
                    Text(store.isConfigured ? "\(store.serverHost):\(store.serverPort)" : "Choose how to connect")
                        .font(.caption)
                        .foregroundStyle(.secondary)
                }
                Spacer()
            }

            Picker("Connection Mode", selection: $connectionMode) {
                Text("Auto-Discover").tag(0)
                Text("Manual IP").tag(1)
            }
            .pickerStyle(.segmented)

            if connectionMode == 0 {
                if store.discovery.discoveredHubs.isEmpty {
                    HStack(spacing: 12) {
                        ProgressView()
                        VStack(alignment: .leading, spacing: 2) {
                            Text("Scanning local Wi-Fi…")
                                .font(.subheadline.weight(.medium))
                            Text("Ensure Main Hub is running on your tablet.")
                                .font(.caption)
                                .foregroundStyle(.secondary)
                        }
                    }
                    .padding()
                    .frame(maxWidth: .infinity, alignment: .leading)
                    .background(Color(.tertiarySystemBackground), in: RoundedRectangle(cornerRadius: 12, style: .continuous))
                } else {
                    ForEach(store.discovery.discoveredHubs) { hub in
                        let selected = store.serverHost == hub.host && store.serverPort == hub.port
                        Button {
                            store.selectHub(hub)
                        } label: {
                            HStack(spacing: 12) {
                                Circle()
                                    .fill(.green)
                                    .frame(width: 10, height: 10)
                                VStack(alignment: .leading, spacing: 2) {
                                    Text(hub.name)
                                        .font(.subheadline.weight(.semibold))
                                        .foregroundStyle(.primary)
                                    Text("\(hub.host):\(hub.port)")
                                        .font(.caption)
                                        .foregroundStyle(.secondary)
                                }
                                Spacer()
                                if selected {
                                    Image(systemName: "checkmark.circle.fill")
                                        .foregroundStyle(.blue)
                                }
                            }
                            .padding(12)
                            .background(
                                (selected ? Color.blue.opacity(0.14) : Color(.tertiarySystemBackground)),
                                in: RoundedRectangle(cornerRadius: 12, style: .continuous)
                            )
                        }
                        .buttonStyle(.plain)
                    }
                }
            } else {
                TextField("Main Hub IP (e.g. 192.168.0.3)", text: $store.serverHost)
                    .textInputAutocapitalization(.never)
                    .autocorrectionDisabled()
                    .keyboardType(.decimalPad)
                    .padding(12)
                    .background(Color(.tertiarySystemBackground), in: RoundedRectangle(cornerRadius: 12, style: .continuous))
            }

            if store.isConfigured {
                VStack(alignment: .leading, spacing: 8) {
                    Text("Upload Folder")
                        .font(.caption.weight(.semibold))
                        .foregroundStyle(.secondary)
                    ScrollView(.horizontal, showsIndicators: false) {
                        HStack(spacing: 8) {
                            folderChip(title: "No Folder", isSelected: store.uploadFolder.isEmpty) {
                                store.uploadFolder = ""
                            }
                            ForEach(store.folders) { folder in
                                folderChip(title: folder.name, isSelected: store.uploadFolder == folder.name) {
                                    store.uploadFolder = folder.name
                                }
                            }
                            Button {
                                newFolderName = ""
                                showNewFolderAlert = true
                            } label: {
                                Label("New Folder", systemImage: "folder.badge.plus")
                                    .font(.caption.weight(.semibold))
                                    .padding(.horizontal, 12)
                                    .padding(.vertical, 7)
                                    .background(Color(.tertiarySystemBackground), in: Capsule())
                            }
                            .buttonStyle(.plain)
                        }
                    }
                }

                Button(action: onOpenBrowse) {
                    Label("Browse & Download from Hub", systemImage: "photo.on.rectangle.angled")
                        .font(.subheadline.weight(.semibold))
                        .frame(maxWidth: .infinity)
                        .padding(.vertical, 8)
                }
                .buttonStyle(.bordered)
                .clipShape(Capsule())
            }
        }
        .padding()
        .background(Color(.secondarySystemBackground), in: RoundedRectangle(cornerRadius: 20, style: .continuous))
    }

    private func folderChip(title: String, isSelected: Bool, action: @escaping () -> Void) -> some View {
        Button(action: action) {
            Text(title)
                .font(.caption.weight(isSelected ? .semibold : .regular))
                .foregroundStyle(isSelected ? Color.white : Color.primary)
                .padding(.horizontal, 12)
                .padding(.vertical, 7)
                .background(isSelected ? Color.blue : Color(.tertiarySystemBackground), in: Capsule())
        }
        .buttonStyle(.plain)
    }

    private var uploadCard: some View {
        VStack(spacing: 14) {
            Button {
                showPicker = true
            } label: {
                Label(
                    store.isUploading ? "Sending Media…" : "Select Photos & Videos to Send",
                    systemImage: "arrow.up.circle.fill"
                )
                .font(.headline)
                .frame(maxWidth: .infinity)
                .padding(.vertical, 14)
            }
            .buttonStyle(.borderedProminent)
            .clipShape(Capsule())
            .disabled(!store.isConfigured || store.isUploading)

            VStack(alignment: .leading, spacing: 10) {
                HStack {
                    Text("Transfer Status")
                        .font(.headline)
                    Spacer()
                    if store.isUploading && !store.uploadCounterText.isEmpty {
                        Text(store.uploadCounterText)
                            .font(.caption.weight(.semibold))
                            .padding(.horizontal, 10)
                            .padding(.vertical, 4)
                            .background(Color.blue.opacity(0.16), in: Capsule())
                    }
                }

                Text(store.uploadStatus)
                    .font(.subheadline)
                    .foregroundStyle(.secondary)

                if store.isUploading || store.uploadProgress > 0 {
                    ProgressView(value: min(max(store.uploadProgress, 0), 1))
                        .tint(.blue)
                    HStack {
                        if !store.uploadSpeedText.isEmpty {
                            Text(store.uploadSpeedText)
                                .font(.caption.weight(.semibold))
                                .padding(.horizontal, 8)
                                .padding(.vertical, 3)
                                .background(Color.blue.opacity(0.14), in: Capsule())
                        }
                        Spacer()
                        Text("\(Int(store.uploadProgress * 100))%")
                            .font(.caption.weight(.semibold))
                            .foregroundStyle(.blue)
                    }
                }
            }
            .padding()
            .frame(maxWidth: .infinity, alignment: .leading)
            .background(Color(.secondarySystemBackground), in: RoundedRectangle(cornerRadius: 20, style: .continuous))
        }
    }
}

/// PHPicker wrapper that passes PHPhotoLibrary.shared() so assetIdentifier is populated for native PhotoKit deletion.
struct MultiPhotoPicker: UIViewControllerRepresentable {
    var onComplete: ([String]) -> Void

    func makeUIViewController(context: Context) -> PHPickerViewController {
        var config = PHPickerConfiguration(photoLibrary: .shared())
        config.selectionLimit = 100
        config.filter = .any(of: [.images, .videos])
        config.preferredAssetRepresentationMode = .current

        let picker = PHPickerViewController(configuration: config)
        picker.delegate = context.coordinator
        return picker
    }

    func updateUIViewController(_ uiViewController: PHPickerViewController, context: Context) {}

    func makeCoordinator() -> Coordinator {
        Coordinator(onComplete: onComplete)
    }

    final class Coordinator: NSObject, PHPickerViewControllerDelegate {
        let onComplete: ([String]) -> Void

        init(onComplete: @escaping ([String]) -> Void) {
            self.onComplete = onComplete
        }

        func picker(_ picker: PHPickerViewController, didFinishPicking results: [PHPickerResult]) {
            picker.dismiss(animated: true)
            let ids = results.compactMap(\.assetIdentifier)
            onComplete(ids)
        }
    }
}
