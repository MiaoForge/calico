# Calico Ledger v0.1.1-rc1

Release candidate **v0.1.1-rc1** of **Calico Ledger (三花账本)** focusing on
capture reliability on aggressive OEM ROMs, broader Alipay & WeChat Pay HK
receipt OCR and notification parsing, bill import robustness, and ledger entry
UX improvements.

## Highlights

- **Notification Listener Self-Healing & Live Service Status**:
  - Tracks live `NotificationListenerService` connection state
    (`onListenerConnected` / `onListenerDisconnected`) and calls
    `NotificationListenerService.requestRebind(...)` on app startup and resume
    when permission is granted but an OEM task cleaner or low-memory kill left
    the service unbound.
  - Surfaces a clickable **已断开 · 去重连** badge in Settings whenever
    Notification Listener or Accessibility permission is granted in system
    settings while the underlying service is disconnected.
- **WeChat Pay HK English Receipt OCR & Accessibility Fixes**:
  - Supports WeChat Pay HK English payment-completion pages
    (`Payment successful`, `Local Price`, `Exchange Rate`, `WePoints`,
    `Back to vendor`) across both offline ML Kit OCR (`ScreenshotBillParser`)
    and Accessibility extraction (`WeChatPaymentNodeExtractor`, now
    case-insensitive on completion markers).
  - Recognizes `WePoints` as WeChat Pay, excludes `Local Price` from primary
    amount selection, filters stacked status-bar network speed units (`KB/s`)
    and completion-page chrome noise, and adds structural cross-border fallback
    detection.
- **Alipay Transit & English Notification Capture**:
  - Expands `PaymentNotificationFilter` and `RegexExpenseParser` to capture
    Alipay transit auto-deduction and fare notifications (`代扣`, `扣账`,
    `车费`, `乘车`, `深圳通`/`羊城通`/`岭南通` -> `TRANSPORT`) as well as
    English WeChat Pay / Alipay payment notifications (`WeChat Pay`,
    `Payment successful`, `deducted`, `autopay`).
- **Alipay Bill Detail OCR, Bill Import & Ledger UX (Included since v0.1.0)**:
  - Full Alipay bill-detail screenshot OCR with specific, actionable failure
    feedback when a screenshot lacks text, amount, or merchant.
  - Broadened CSV/XLSX bill import header detection with localized Chinese
    error messages.
  - Separate income and expense category pickers when switching transaction
    direction, and a dropdown account selector on manual entries.

## Artifacts

- `calico-ledger-v0.1.1-rc1-personalFull.apk` (full personal build with
  privileged capture channels and in-app OTA updater)
- `calico-ledger-v0.1.1-rc1-storeCompliant.apk` (store-compliant build with
  strict compile-time isolation)
- `SHA256SUMS.txt` (SHA-256 verification checksums)
