# Calico Ledger v0.1.0

First stable release of **Calico Ledger (三花账本)** — a local-first,
privacy-preserving, dual-currency Android personal finance app built with
Kotlin and Jetpack Compose, shipping with strict compile-time dual-flavor
isolation (`personalFull` and `storeCompliant`).

## Highlights

- **Dual-Currency Accounting with Immutable FX Snapshots**:
  - Exact minor-unit (`Long` / `BigDecimal`) arithmetic for `CNY`, `HKD`,
    `USD`, `JPY`, and `EUR` with automatic booking-time FX snapshot locking so
    later rate updates or display currency switches never alter historical
    totals.
  - Full transaction editing (expense/income direction, original currency,
    amount, date/time, merchant, category, and note) and historical date
    back-filling on manual entries.
  - Month switcher (`< YYYY年M月 >`) on both **Ledger** and **AI Notes** tabs
    plus inline keyword search with a one-tap **All Months** toggle across
    annual ledgers.
- **Multi-Channel Auto-Capture & Smart Anti-Duplicate Engine**:
  - Supports payment notifications (`NotificationListenerService`), email bill
    parsing, offline ML Kit Chinese screenshot OCR, and (`personalFull` only)
    real-time bank SMS (including Traditional Chinese Hong Kong banks such as
    BOCHK / HSBC / Hang Seng) and scoped payment-completion Accessibility
    extraction.
  - Serialized `Mutex` capture pipeline, cross-channel `±120 s` deduplication
    with `10 min` screenshot merchant enrichment, source-level notification /
    SMS / Accessibility deduplication, `CaptureAlertPolicy` (suppressing
    re-popups on already-confirmed or non-upgrading merges), and a 5-minute
    `RecentDismissedGuard`.
  - One-tap silent in-memory screenshot enrichment (`personalFull`, Android
    11+, zero gallery writes), draggable 3-minute mini-cat edge bubble
    (**拍凭证**), and a Quick Settings tile (**三花截屏记账**).
- **Local-First Privacy, BYOK AI Notes & Learned Category Rules**:
  - Mandatory local `PiiSanitizer` redaction before any optional BYOK
    OpenAI-compatible AI request, with Android Keystore–backed API key storage
    and automatic offline regex/local-analytics fallback.
  - Local `merchant -> category` learning rules applied to both auto-capture
    and bill imports, plus privacy-safe rolling release diagnostic logs
    (`Settings -> 诊断日志`).
- **Real-World Bill Import/Export & UI Polish**:
  - Native import for official WeChat Pay `.xlsx` (XXE-hardened zero-dependency
    OpenXML reader), official Alipay `GB18030` `.csv`, and Calico UTF-8 BOM
    dual-currency `.csv` with idempotent exact-ID and cross-channel
    deduplication, plus double-confirmed **Clear Local Ledger**.
  - Unified bottom-right floating toast overlay (`CalicoToastHost`) visible
    above sheets and dialogs without shifting page layout, Light & Dark warm
    calico themes, and strictly fixed-viewport main tabs.
- **Signed Dual-Flavor Builds & In-App OTA Updater**:
  - `personalFull` includes GitHub Releases update checking (stable + optional
    RC toggle), `SHA256SUMS.txt` fail-closed verification, and in-app APK
    installation (with download progress formatting crash fixed).
  - `storeCompliant` excludes `:capture:privileged`, `AccessibilityService`,
    `RECEIVE_SMS`, `READ_SMS`, `SYSTEM_ALERT_WINDOW`, `READ_MEDIA_IMAGES`,
    `REQUEST_INSTALL_PACKAGES`, and `CalicoCaptureTileService` at compile time.

## Artifacts & Verification

- **Artifacts**:
  - `calico-ledger-v0.1.0-personalFull.apk` (full personal build with
    privileged channels, silent screenshot enrich, and in-app updater)
  - `calico-ledger-v0.1.0-storeCompliant.apk` (store-compliant build)
  - `SHA256SUMS.txt` (SHA-256 verification checksums)
- **Verification**:
  - All **113** JVM unit tests across **30** test suites and **7** modules
    pass (`0` failures).
  - Dual-flavor `Release` builds with R8 minification, Android Lint, and
    `storeCompliant` debug/release manifest isolation gates pass.
  - End-to-end verified on Android 16 emulator (OTA download & SHA-256 install,
    BOCHK SMS -> mini-cat bubble -> silent screenshot OCR enrichment, floating
    toasts, month switching, and search).
- **License**: PolyForm Noncommercial License 1.0.0 (non-commercial use only).
