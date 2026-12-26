import AVKit
import SwiftUI

struct RemoteGalleryView: View {
    @EnvironmentObject private var store: HubStore
    var onOpenSend: () -> Void

    @State private var filter: MediaFilter = .all
    @State private var searchText: String = ""
    @State private var isSelecting: Bool = false
    @State private var selectedIDs: Set<String> = []
    @State private var viewerItem: RemoteMediaItem?
    @State private var showDeleteConfirm: Bool = false
    @State private var showNewFolderAlert: Bool = false
    @State private var showRenameFolderAlert: Bool = false
    @State private var showDeleteFolderConfirm: Bool = false
    @State private var folderDraft: String = ""
    @State private var toastMessage: String?

    private var filteredItems: [RemoteMediaItem] {
        store.remoteItems.filter { item in
            let matchesFilter: Bool = switch filter {
            case .all: true
            case .photos: !item.isVideo
            case .videos: item.isVideo
            }
            let matchesSearch = searchText.isEmpty || item.name.localizedCaseInsensitiveContains(searchText)
            return matchesFilter && matchesSearch
        }
    }

    private let columns = [
        GridItem(.adaptive(minimum: 112, maximum: 180), spacing: 4)
    ]

    var body: some View {
        NavigationStack {
            Group {
                if !store.isConfigured {
                    VStack(spacing: 14) {
                        Image(systemName: "wifi.slash")
                            .font(.system(size: 46))
                            .foregroundStyle(.secondary)
                        Text("No Main Hub Connected")
                            .font(.title3.bold())
                        Text("Select your Main Hub tablet on the Send tab to browse, organize folders, stream, and download your media.")
                            .font(.subheadline)
                            .foregroundStyle(.secondary)
                            .multilineTextAlignment(.center)
                            .padding(.horizontal, 32)
                        Button("Choose Main Hub", action: onOpenSend)
                            .buttonStyle(.borderedProminent)
                            .clipShape(Capsule())
                    }
                } else {
                    ScrollView {
                        VStack(alignment: .leading, spacing: 10) {
                            // Folder strip
                            ScrollView(.horizontal, showsIndicators: false) {
                                HStack(spacing: 8) {
                                    folderChip(title: "All Folders", isSelected: store.selectedFolder.isEmpty) {
                                        store.selectedFolder = ""
                                        Task { await store.refreshRemoteGallery() }
                                    }
                                    ForEach(store.folders) { folder in
                                        folderChip(
                                            title: "\(folder.name) (\(folder.itemCount))",
                                            isSelected: store.selectedFolder == folder.name
                                        ) {
                                            store.selectedFolder = folder.name
                                            Task { await store.refreshRemoteGallery() }
                                        }
                                    }
                                    Button {
                                        folderDraft = ""
                                        showNewFolderAlert = true
                                    } label: {
                                        Label("New", systemImage: "folder.badge.plus")
                                            .font(.caption.weight(.semibold))
                                            .padding(.horizontal, 12)
                                            .padding(.vertical, 7)
                                            .background(Color(.secondarySystemBackground), in: Capsule())
                                    }
                                    .buttonStyle(.plain)

                                    if !store.selectedFolder.isEmpty {
                                        Button {
                                            folderDraft = store.selectedFolder
                                            showRenameFolderAlert = true
                                        } label: {
                                            Image(systemName: "pencil")
                                                .font(.caption.weight(.semibold))
                                                .padding(8)
                                                .background(Color(.secondarySystemBackground), in: Circle())
                                        }
                                        Button(role: .destructive) {
                                            showDeleteFolderConfirm = true
                                        } label: {
                                            Image(systemName: "trash")
                                                .font(.caption.weight(.semibold))
                                                .foregroundStyle(.red)
                                                .padding(8)
                                                .background(Color(.secondarySystemBackground), in: Circle())
                                        }
                                    }
                                }
                                .padding(.horizontal)
                            }

                            HStack {
                                Picker("Filter", selection: $filter) {
                                    ForEach(MediaFilter.allCases) { f in
                                        Text(f.rawValue).tag(f)
                                    }
                                }
                                .pickerStyle(.segmented)

                                Spacer()

                                if store.isIsolatedByIp && !store.clientIp.isEmpty {
                                    Label(store.clientIp, systemImage: "lock.shield.fill")
                                        .font(.caption2.weight(.semibold))
                                        .foregroundStyle(.blue)
                                        .padding(.horizontal, 8)
                                        .padding(.vertical, 4)
                                        .background(Color.blue.opacity(0.12), in: Capsule())
                                }
                            }
                            .padding(.horizontal)

                            if let error = store.remoteError {
                                Text("Error: \(error)")
                                    .font(.caption)
                                    .foregroundStyle(.red)
                                    .padding(.horizontal)
                            }

                            if filteredItems.isEmpty && !store.isLoadingRemote {
                                Text(store.selectedFolder.isEmpty ? "No media found for your device." : "No media in \"\(store.selectedFolder)\".")
                                    .font(.subheadline)
                                    .foregroundStyle(.secondary)
                                    .frame(maxWidth: .infinity)
                                    .padding(.top, 60)
                            } else {
                                LazyVGrid(columns: columns, spacing: 4) {
                                    ForEach(filteredItems) { item in
                                        let isSelected = selectedIDs.contains(item.id)
                                        RemoteThumbCell(
                                            item: item,
                                            serverHost: store.serverHost,
                                            serverPort: store.serverPort,
                                            showFolderBadge: store.selectedFolder.isEmpty,
                                            isSelecting: isSelecting,
                                            isSelected: isSelected
                                        )
                                        .onTapGesture {
                                            if isSelecting {
                                                if isSelected { selectedIDs.remove(item.id) }
                                                else { selectedIDs.insert(item.id) }
                                            } else {
                                                viewerItem = item
                                            }
                                        }
                                    }
                                }
                                .padding(.horizontal, 8)
                            }
                        }
                        .padding(.bottom, 24)
                    }
                    .refreshable {
                        await store.refreshRemoteGallery()
                    }
                }
            }
            .navigationTitle(store.serverName.isEmpty ? "Browse Hub" : store.serverName)
            .searchable(text: $searchText, prompt: "Search files")
            .toolbar {
                if store.isConfigured {
                    ToolbarItem(placement: .topBarTrailing) {
                        Button(isSelecting ? "Done" : "Select") {
                            isSelecting.toggle()
                            if !isSelecting { selectedIDs.removeAll() }
                        }
                    }
                }
            }
            .safeAreaInset(edge: .bottom) {
                if isSelecting && !selectedIDs.isEmpty {
                    HStack(spacing: 12) {
                        Text("\(selectedIDs.count) selected")
                            .font(.subheadline.weight(.semibold))
                        Spacer()
                        Button("Download") {
                            let items = filteredItems.filter { selectedIDs.contains($0.id) }
                            Task {
                                var saved = 0
                                for item in items {
                                    if case .success = await store.downloadItem(item) { saved += 1 }
                                }
                                showToast("Saved \(saved) to Photos")
                                selectedIDs.removeAll()
                                isSelecting = false
                            }
                        }
                        .buttonStyle(.borderedProminent)
                        .clipShape(Capsule())

                        Button("Delete", role: .destructive) {
                            showDeleteConfirm = true
                        }
                        .buttonStyle(.bordered)
                        .clipShape(Capsule())
                    }
                    .padding()
                    .background(.ultraThinMaterial)
                }
            }
            .alert("New Folder", isPresented: $showNewFolderAlert) {
                TextField("Folder name", text: $folderDraft)
                Button("Create") {
                    let name = folderDraft.trimmingCharacters(in: .whitespacesAndNewlines)
                    guard !name.isEmpty else { return }
                    Task {
                        switch await store.createFolder(name: name) {
                        case .success(let info): showToast("Created \"\(info.name)\"")
                        case .failure(let err): showToast(err.localizedDescription)
                        }
                    }
                }
                Button("Cancel", role: .cancel) {}
            }
            .alert("Rename Folder", isPresented: $showRenameFolderAlert) {
                TextField("New name", text: $folderDraft)
                Button("Rename") {
                    let newName = folderDraft.trimmingCharacters(in: .whitespacesAndNewlines)
                    let oldName = store.selectedFolder
                    guard !newName.isEmpty, !oldName.isEmpty else { return }
                    Task {
                        switch await store.renameFolder(oldName: oldName, newName: newName) {
                        case .success(let info): showToast("Renamed to \"\(info.name)\"")
                        case .failure(let err): showToast(err.localizedDescription)
                        }
                    }
                }
                Button("Cancel", role: .cancel) {}
            }
            .confirmationDialog("Delete folder \"\(store.selectedFolder)\"?", isPresented: $showDeleteFolderConfirm, titleVisibility: .visible) {
                Button("Delete Folder & Contents", role: .destructive) {
                    let name = store.selectedFolder
                    Task {
                        switch await store.deleteFolder(name: name) {
                        case .success: showToast("Deleted \"\(name)\"")
                        case .failure(let err): showToast(err.localizedDescription)
                        }
                    }
                }
                Button("Cancel", role: .cancel) {}
            }
            .confirmationDialog(
                "Delete \(selectedIDs.count) item(s) from Main Hub?",
                isPresented: $showDeleteConfirm,
                titleVisibility: .visible
            ) {
                Button("Delete from Hub", role: .destructive) {
                    let items = filteredItems.filter { selectedIDs.contains($0.id) }
                    Task {
                        let (deleted, failed) = await store.deleteRemoteItems(items)
                        showToast(failed == 0 ? "Deleted \(deleted) from Hub" : "Deleted \(deleted), \(failed) failed")
                        selectedIDs.removeAll()
                        isSelecting = false
                    }
                }
                Button("Cancel", role: .cancel) {}
            }
            .fullScreenCover(item: $viewerItem) { item in
                RemoteViewerSheet(
                    items: filteredItems,
                    initialItem: item,
                    onToast: { showToast($0) }
                )
            }
            .task(id: store.serverHost) {
                if store.isConfigured {
                    await store.refreshRemoteGallery()
                }
            }
            .overlay(alignment: .bottom) {
                if let toast = toastMessage {
                    Text(toast)
                        .font(.subheadline.weight(.medium))
                        .foregroundStyle(.white)
                        .padding(.horizontal, 16)
                        .padding(.vertical, 10)
                        .background(Color.black.opacity(0.85), in: Capsule())
                        .padding(.bottom, 16)
                        .transition(.opacity)
                }
            }
        }
    }

    private func folderChip(title: String, isSelected: Bool, action: @escaping () -> Void) -> some View {
        Button(action: action) {
            Text(title)
                .font(.caption.weight(isSelected ? .semibold : .regular))
                .foregroundStyle(isSelected ? Color.white : Color.primary)
                .padding(.horizontal, 12)
                .padding(.vertical, 7)
                .background(isSelected ? Color.blue : Color(.secondarySystemBackground), in: Capsule())
        }
        .buttonStyle(.plain)
    }

    private func showToast(_ text: String) {
        withAnimation { toastMessage = text }
        DispatchQueue.main.asyncAfter(deadline: .now() + 2.5) {
            withAnimation {
                if toastMessage == text { toastMessage = nil }
            }
        }
    }
}

private struct RemoteThumbCell: View {
    let item: RemoteMediaItem
    let serverHost: String
    let serverPort: Int
    let showFolderBadge: Bool
    let isSelecting: Bool
    let isSelected: Bool

    var body: some View {
        ZStack(alignment: .bottomTrailing) {
            Color(.secondarySystemBackground)
                .aspectRatio(1, contentMode: .fit)
                .overlay {
                    if let url = URL(string: "http://\(serverHost):\(serverPort)\(item.thumbUrl)") {
                        AsyncImage(url: url) { phase in
                            switch phase {
                            case .success(let image):
                                image.resizable().scaledToFill()
                            case .failure:
                                Image(systemName: "photo")
                                    .foregroundStyle(.secondary)
                            default:
                                ProgressView()
                            }
                        }
                    }
                }
                .clipped()

            if showFolderBadge, let folder = item.folder, !folder.isEmpty, !isSelecting {
                VStack {
                    HStack {
                        Text(folder)
                            .font(.system(size: 10, weight: .semibold))
                            .foregroundStyle(.white)
                            .lineLimit(1)
                            .padding(.horizontal, 6)
                            .padding(.vertical, 2)
                            .background(.black.opacity(0.6), in: Capsule())
                            .padding(5)
                        Spacer()
                    }
                    Spacer()
                }
            }

            if item.isVideo {
                HStack(spacing: 3) {
                    Image(systemName: "play.fill").font(.system(size: 9))
                    Text(item.formattedSize).font(.system(size: 10, weight: .semibold))
                }
                .foregroundStyle(.white)
                .padding(.horizontal, 6)
                .padding(.vertical, 2)
                .background(.black.opacity(0.65), in: Capsule())
                .padding(5)
            }

            if isSelecting {
                VStack {
                    HStack {
                        Image(systemName: isSelected ? "checkmark.circle.fill" : "circle")
                            .font(.title3)
                            .foregroundStyle(isSelected ? .blue : .white)
                            .shadow(radius: 2)
                            .padding(6)
                        Spacer()
                    }
                    Spacer()
                }
            }
        }
        .clipShape(RoundedRectangle(cornerRadius: 8, style: .continuous))
    }
}

private struct RemoteViewerSheet: View {
    @EnvironmentObject private var store: HubStore
    @Environment(\.dismiss) private var dismiss

    let items: [RemoteMediaItem]
    let initialItem: RemoteMediaItem
    var onToast: (String) -> Void

    @State private var currentID: String = ""
    @State private var rotationDegrees: Double = 0
    @State private var isZoomed: Bool = false
    @State private var showChrome: Bool = true
    @State private var isSaving: Bool = false
    @State private var confirmDelete: Bool = false

    private var currentItem: RemoteMediaItem? {
        items.first(where: { $0.id == currentID }) ?? items.first
    }

    var body: some View {
        ZStack {
            Color.black.ignoresSafeArea()

            TabView(selection: $currentID) {
                ForEach(items) { item in
                    let streamURL = URL(string: "http://\(store.serverHost):\(store.serverPort)\(item.streamUrl)")
                    Group {
                        if item.isVideo, let streamURL {
                            StreamingVideoView(url: streamURL)
                                .rotationEffect(.degrees(item.id == currentID ? rotationDegrees : 0))
                        } else if let streamURL {
                            AsyncImage(url: streamURL) { phase in
                                if case .success(let image) = phase {
                                    image
                                        .resizable()
                                        .scaledToFit()
                                        .scaleEffect(item.id == currentID && isZoomed ? 2.4 : 1.0)
                                        .rotationEffect(.degrees(item.id == currentID ? rotationDegrees : 0))
                                        .animation(.spring(response: 0.3), value: rotationDegrees)
                                        .animation(.spring(response: 0.25), value: isZoomed)
                                        .onTapGesture(count: 2) { isZoomed.toggle() }
                                        .onTapGesture { withAnimation { showChrome.toggle() } }
                                } else {
                                    ProgressView().tint(.white)
                                }
                            }
                        }
                    }
                    .tag(item.id)
                }
            }
            .tabViewStyle(.page(indexDisplayMode: .never))
            .ignoresSafeArea()

            if showChrome, let item = currentItem {
                VStack {
                    HStack {
                        Button { dismiss() } label: {
                            Image(systemName: "chevron.left")
                                .font(.title3.weight(.semibold))
                                .foregroundStyle(.white)
                                .padding(10)
                        }
                        VStack(alignment: .leading, spacing: 2) {
                            Text(item.name)
                                .font(.subheadline.weight(.semibold))
                                .foregroundStyle(.white)
                                .lineLimit(1)
                            Text((item.folder?.isEmpty == false ? "\(item.folder!) • " : "") + item.formattedSize)
                                .font(.caption)
                                .foregroundStyle(.white.opacity(0.75))
                        }
                        Spacer()
                    }
                    .padding(.horizontal, 8)
                    .background(LinearGradient(colors: [.black.opacity(0.75), .clear], startPoint: .top, endPoint: .bottom))

                    Spacer()

                    HStack(spacing: 18) {
                        Button { rotationDegrees += 90 } label: {
                            Image(systemName: "rotate.right")
                        }

                        if !item.isVideo {
                            Button { isZoomed.toggle() } label: {
                                Image(systemName: isZoomed ? "minus.magnifyingglass" : "plus.magnifyingglass")
                            }
                        }

                        Button {
                            Task {
                                isSaving = true
                                let result = await store.downloadItem(item)
                                isSaving = false
                                switch result {
                                case .success: onToast("Saved \(item.name) to Photos")
                                case .failure(let err): onToast("Failed: \(err.localizedDescription)")
                                }
                            }
                        } label: {
                            if isSaving {
                                ProgressView().tint(.white)
                            } else {
                                Image(systemName: "arrow.down.circle.fill")
                                    .foregroundStyle(.blue)
                            }
                        }
                        .disabled(isSaving)

                        Button(role: .destructive) {
                            confirmDelete = true
                        } label: {
                            Image(systemName: "trash")
                                .foregroundStyle(.red)
                        }
                    }
                    .font(.title3)
                    .foregroundStyle(.white)
                    .padding(.horizontal, 22)
                    .padding(.vertical, 12)
                    .background(Color.black.opacity(0.78), in: Capsule())
                    .padding(.bottom, 22)
                }
            }
        }
        .onAppear { currentID = initialItem.id }
        .onChange(of: currentID) { _ in
            rotationDegrees = 0
            isZoomed = false
        }
        .confirmationDialog("Delete from Main Hub?", isPresented: $confirmDelete, titleVisibility: .visible) {
            Button("Delete", role: .destructive) {
                guard let current = currentItem else { return }
                Task {
                    let (deleted, _) = await store.deleteRemoteItems([current])
                    onToast(deleted > 0 ? "Deleted from Hub" : "Delete failed")
                    dismiss()
                }
            }
            Button("Cancel", role: .cancel) {}
        }
    }
}

private struct StreamingVideoView: View {
    let url: URL
    @State private var player: AVPlayer?

    var body: some View {
        VideoPlayer(player: player)
            .onAppear {
                if player == nil {
                    let av = AVPlayer(url: url)
                    av.play()
                    player = av
                }
            }
            .onDisappear {
                player?.pause()
                player = nil
            }
    }
}
