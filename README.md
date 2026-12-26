# PhotoHub - Local Tablet Media Vault & Sync

A private, high-speed local media storage and viewing hub designed for Android tablets and phones. Turn your Android tablet into a local "Google Photos" display with direct Wi-Fi transfers and automatic local space-saving.

---

## Complete Feature Breakdown (Phases 1 – 4)

### 1. Tablet Hub & Gallery ("Google Photos" Experience)
- **Automatic Vault Scanning (`VaultMediaScanner.kt`)**: Automatically indexes photos and videos stored in `PhotoHubVault` on launch.
- **Adaptive Timeline Grid (`TabletGalleryView.kt`)**:
  - Dynamically adapts column layout based on tablet screen orientation and width.
  - Groups items by date headers (*"Today"*, *"Yesterday"*, *"October 2026"*).
  - Video badges indicating video items with playback indicators.
- **Seamless Media Streaming Viewer (`MediaDetailViewer.kt`)**:
  - **Photos**: Interactive zoom-and-pan viewer with double-tap zoom via Coil.
  - **Videos**: Built-in full-screen hardware-accelerated playback with Jetpack Media3 (ExoPlayer).
  - Swipe left/right between previous and next items.
  - Detailed metadata sheet showing dimensions, path, file size, and verified cryptographic SHA-256 hash.

### 2. High-Speed Transfer Engine
- **Streaming Socket-to-Disk (`HubMediaServer.kt`)**:
  - Embedded Ktor Netty server running on port `8989`.
  - Zero-OOM streaming: pipes incoming bytes directly from the network socket into a `DigestOutputStream` using 64 KB buffers.
  - On-the-fly SHA-256 calculation verifies file integrity without loading multi-gigabyte 4K video files into RAM.
  - Pre-flight handshake automatically skips re-uploading identical duplicate files.
- **Phone Uploader (`HubMediaClient.kt`)**:
  - Ktor CIO client reading directly from Android `ContentResolver` streams.
  - Live throughput reporting (MB/s) and fractional progress updates.

### 3. Background Survival Engine (`MediaTransferService.kt`)
- Runs as an Android Foreground Service with live notification progress.
- Acquires `PowerManager.PARTIAL_WAKE_LOCK` and `WifiManager.WIFI_MODE_FULL_HIGH_PERF` lock.
- Supports **Android 8.0 (API 26)** through **Android 15+ (API 35)** with explicit foreground service types (`dataSync|mediaProcessing`).

### 4. Zero-Config Discovery & Pairing
- **Tablet mDNS Broadcaster (`NsdHubBroadcaster.kt`)**: Advertises `_photohub._tcp.` on the local network.
- **Resilient Phone mDNS Browser (`NsdPhoneBrowser.kt`)**:
  - Acquires `WifiManager.MulticastLock` for compatibility with Samsung, OnePlus, and Xiaomi Wi-Fi chipsets.
  - Solves Android's concurrent service resolution bug (`FAILURE_ALREADY_ACTIVE`) with a sequential coroutine worker.
  - Emits live `StateFlow<List<DiscoveredHub>>` for instant discovery.
- **QR Code Pairing Fallback (`QrCodeUtils.kt`)**: Generates an on-screen pairing QR code for environments where router AP Isolation is enabled.

### 5. Safe Deletion Pipeline (`MediaDeletionManager.kt`)
- Triggers official Android system prompt via `MediaStore.createDeleteRequest(contentResolver, uris)` on Android 11+ (API 30+).
- Provides fallback handling for Android 10 (`RecoverableSecurityException`) and Android 8–9 (`contentResolver.delete`).
- Strict verification safeguard: only deletes items whose exact cryptographic SHA-256 checksums were confirmed written by the tablet.

---

## File Structure

```
PhotoHub/
├── app/
│   ├── src/main/
│   │   ├── AndroidManifest.xml
│   │   ├── java/com/photohub/
│   │   │   ├── PhotoHubApp.kt
│   │   │   ├── MainActivity.kt
│   │   │   ├── core/
│   │   │   │   ├── deletion/
│   │   │   │   │   ├── MediaDeletionManager.kt
│   │   │   │   │   └── VerifiedMediaBatch.kt
│   │   │   │   ├── discovery/
│   │   │   │   │   ├── DiscoveredHub.kt
│   │   │   │   │   ├── NsdHubBroadcaster.kt
│   │   │   │   │   ├── NsdPhoneBrowser.kt
│   │   │   │   │   └── QrCodeUtils.kt
│   │   │   │   ├── gallery/
│   │   │   │   │   ├── VaultMediaItem.kt
│   │   │   │   │   └── VaultMediaScanner.kt
│   │   │   │   ├── model/
│   │   │   │   │   └── TransferModels.kt
│   │   │   │   ├── network/
│   │   │   │   │   └── NetworkUtils.kt
│   │   │   │   └── service/
│   │   │   │       └── MediaTransferService.kt
│   │   │   ├── hub/
│   │   │   │   ├── gallery/
│   │   │   │   │   ├── MediaDetailViewer.kt
│   │   │   │   │   └── TabletGalleryView.kt
│   │   │   │   └── server/
│   │   │   │       └── HubMediaServer.kt
│   │   │   └── sender/
│   │   │       └── client/
│   │   │           └── HubMediaClient.kt
│   │   └── res/values/
│   │       ├── strings.xml
│   │       └── themes.xml
│   └── build.gradle.kts
├── gradle/wrapper/gradle-wrapper.properties
├── build.gradle.kts
└── settings.gradle.kts
```

---

## How to Open and Run

1. Open **Android Studio** (Flamingo, Hedgehog, Iguana, Jellyfish, or newer).
2. Select **File > Open...** and choose `C:\Users\ADMIN\PhotoHub`.
3. Let Gradle sync project dependencies.
4. Run the app on your Android tablet or emulator:
   - Starts in **Tablet Gallery** mode with the receiver server listening.
5. Run the app on your Android phone:
   - Switch to the **Send Media** tab.
   - The tablet appears automatically in the **Auto-Discovered Tablets** list.
   - Select photos/videos to send at full local Wi-Fi speeds.
   - Once completed, confirm the prompt to delete them from the phone and reclaim storage!
