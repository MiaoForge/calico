# Calico Ledger v0.1.0-rc4

Release candidate fixing the in-app OTA updater download progress crash and
introducing one-tap silent in-memory screenshot enrichment, a draggable edge
mini-cat capture bubble, and a Quick Settings screenshot-capture tile for
effortless payment receipt enrichment (`personalFull` only).

## Highlights

- **In-App OTA Updater Fix & Hardening**:
  - Fixed `UnknownFormatConversionException` in `AppUpdateBottomSheet` caused
    by an unescaped `%` before `（` inside `String.format` when rendering APK
    download progress (`formatUpdateDownloadProgress` extracted with unit
    tests).
  - Widened APK download `readTimeout` to `60 s`, guarded against duplicate
    concurrent downloads, and added privacy-safe download/verification
    diagnostics.
  - Verified end-to-end on Android 16 emulator: real GitHub Releases APK
    download (`44.9 MB`) -> `SHA256SUMS.txt` verification -> Android
    `PackageInstaller` update prompt.
- **One-Tap Silent In-Memory Screenshot Enrichment (`personalFull`)**:
  - Added flavor-isolated `ScreenSnapshotCapturer` backed by Android 11+
    `AccessibilityService.takeScreenshot` (`personalFull`) and a NoOp
    implementation (`storeCompliant`). Captures a frame purely in memory
    without writing gallery files, requesting `READ_MEDIA_IMAGES`, or showing
    screen-recording dialogs, then feeds the bitmap directly into offline
    ML Kit Chinese OCR.
  - When a bank SMS/notification arrives with a generic channel merchant (such
    as `WeChat Pay`), the bottom floating confirm card extends its timeout to
    `25 s` and offers **截屏补全** (briefly hides the overlay, captures the
    receipt screen in memory, and refreshes the card in-place with the real
    merchant name and category).
- **Draggable Mini-Cat Edge Bubble ("去凭证页再拍")**:
  - Added a one-tap **去凭证页再拍** action on generic-merchant floating cards
    that collapses the card into a draggable calico cat edge bubble (`拍凭证`,
    3-minute timer, falls back to notification on expiry).
  - Switch to WeChat Pay / Alipay receipt details and tap the cat bubble to
    silently capture and enrich the pending transaction in-place with clear
    status feedback when a screen does not yet contain a valid receipt.
- **Quick Settings Tile ("三花截屏记账", `personalFull`)**:
  - Added `CalicoCaptureTileService` so payments without bank SMS (e.g. WeChat
    balance) can be captured from any receipt screen via the Android Quick
    Settings shade (auto-collapses shade on Android 12+, silently captures and
    pops the confirm card).
  - Enforced `CalicoCaptureTileService` and `BIND_QUICK_SETTINGS_TILE`
    exclusion in `VerifyStoreCompliantManifestTask`.

## Upgrade Note

- Installs on `v0.1.0-rc1` through `v0.1.0-rc3` contain the download progress
  format crash and need a one-time manual/ADB upgrade to `v0.1.0-rc4`. From
  `v0.1.0-rc4` onward, in-app OTA downloads and installs work seamlessly.

## Verification

- All **107+** JVM unit tests across **7** modules and both flavors pass
  (`0` failures).
- End-to-end verified on Android 16 emulator:
  1. OTA update download (`44.9 MB`), SHA-256 verification, and system
     `PackageInstaller` launch.
  2. BOCHK Traditional Chinese SMS (`HK$ 6.63` -> `WeChat Pay`) -> floating
     card -> mini-cat edge bubble -> tap over `WeChat Pay HK Receipt` ->
     in-memory silent screenshot OCR -> in-place enrichment to
     `拼多多平台商户` (`购物`).
- Dual-flavor `Release` builds (`personalFull` & `storeCompliant`), R8
  minification, Android Lint, and `storeCompliant` debug/release manifest
  isolation gates pass.
- Verified with `SHA256SUMS.txt` attached to this release.
