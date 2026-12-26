# PhotoHub iOS Client (SwiftUI)

Native iOS companion client for **PhotoHub** — pairs with your Android **Main Hub** tablet over local Wi-Fi.

## Features
- **Zero-config discovery:** Bonjour (`_photohub._tcp`) + Manual IP fallback.
- **High-speed upload + SHA-256 verification:** Streams files directly from disk via `URLSession.upload(for:fromFile:delegate:)` with pre-flight duplicate skipping (`/api/v1/batch/handshake`).
- **Native "Free Up Space" deletion:** Uses `PHPickerConfiguration(photoLibrary: .shared())` + `PHAssetChangeRequest.deleteAssets` to trigger the official iOS *"Delete X Photos?"* dialog **only** for verified uploads.
- **Browse, Stream & Download:** Adaptive grid, `All / Photos / Videos` filter, search, pull-to-refresh, swipeable viewer with zoom & **Rotate 90°**, `AVPlayer` streaming with HTTP Range seeking, **Save to Photos**, and **Delete from Main Hub**.
- **Settings:** Hub IP/port, Photo Library permission status, and quick link to iOS Settings.

## Option A — Build Without a Mac (GitHub Actions + Sideloadly/AltStore)
1. Push this repo to GitHub.
2. Open the **Actions** tab and run **Build iOS IPA (Unsigned)**.
3. Download the **`PhotoHub-iOS-Unsigned-IPA`** artifact (`PhotoHub-unsigned.ipa`).
4. On Windows, install **Sideloadly** or **AltServer** and sideload `PhotoHub-unsigned.ipa` onto your iPhone using your Apple ID (free Apple IDs re-sign every 7 days).

## Option B — Build on a Mac with Xcode
```bash
brew install xcodegen
cd ios
xcodegen generate
open PhotoHub.xcodeproj
```
1. Select the **PhotoHub** target → **Signing & Capabilities** → pick your Apple Team.
2. Connect your iPhone/iPad (or choose a simulator) and press **Run (⌘R)**.

## iOS Permissions
- **Local Network** (`_photohub._tcp`): required to discover and connect to the Main Hub tablet on Wi-Fi.
- **Photos (Read & Write)**: required to upload media, save downloaded items, and delete verified originals.
