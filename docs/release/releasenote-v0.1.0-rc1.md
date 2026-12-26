# Calico Ledger v0.1.0-rc1

First public release candidate of **Calico Ledger** (`com.calicoledger.app`), a
local-first, dual-currency Android personal finance companion built with Kotlin
and Jetpack Compose.

## Highlights

- **Dual-Currency Ledger with Immutable FX Snapshots**: Track primary and
  secondary currencies (default `CNY` + `HKD`) with exact `Long` minor-unit /
  `BigDecimal` arithmetic. Booking-time FX rates are locked per transaction so
  historical totals never drift.
- **Local-First Privacy & Mandatory PII Sanitization**: All ledger data stays
  locally in Room SQLite. Before any text enters an optional BYOK
  OpenAI-compatible endpoint (including local models), `PiiSanitizer` masks card
  and account numbers to the last 4 digits and strips balances, phone numbers,
  IDs, names, and order serials.
- **Multi-Channel Auto-Capture & Cross-Channel Deduplication**:
  - Real-time Bank SMS (`RECEIVE_SMS`, Simplified & Traditional Chinese HK bank
    support including BOCHK, HSBC, CMB, CCB, BOC, etc.) and Notification
    Listener (`WeChat`, `Alipay`, `UnionPay`, Mainland & HK banks).
  - Offline on-device ML Kit Chinese/English screenshot receipt OCR (system
    share target + Photo Picker in both flavors, plus opt-in auto-screenshot
    watching in `personalFull`) with a 10-minute merchant-enrichment merge
    window.
  - Email statement snippet parsing and 5-column dual-currency CSV import/export
    (including WeChat and Alipay bill CSVs).
- **Instant Background Confirmation Alerts**:
  - Bottom-anchored floating quick-confirm overlay card (`personalFull`) and
    high-priority heads-up notification with inline confirm/dismiss actions
    (both flavors).
  - Editable merchant names and categories right from confirmation and detail
    sheets.
- **Strict Dual-Flavor Build Isolation**:
  - `calico-ledger-v0.1.0-rc1-personalFull.apk`: Full personal sideload build
    with SMS, Accessibility, Floating Overlay, Auto-Screenshot Watcher, and
    in-app GitHub Releases updater.
  - `calico-ledger-v0.1.0-rc1-storeCompliant.apk`: App-store compliant build
    with all privileged permissions and modules stripped at compile time.

## Verification

- All JVM unit tests across 7 modules (`:core:*`, `:capture:*`, `:app`) pass.
- Dual-flavor `Release` builds, Android Lint, and `storeCompliant` merged
  manifest & classpath isolation gates pass.
- Verified with `SHA256SUMS.txt` attached to this release.
