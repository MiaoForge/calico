# Calico Ledger v0.1.0-rc3

Release candidate adding a unified bottom-right floating toast notification
system, idempotent bill import deduplication, monthly navigation and search
for large annual ledgers, full transaction editing with historical date
back-filling, local merchant-to-category learning rules, and a double-confirmed
clear-ledger option.

## Highlights

- **Global Bottom-Right Floating Toast Overlay (`CalicoToastHost`)**:
  - Replaced inline status banners across Capture Center, Settings, and
    Onboarding with non-intrusive bottom-right floating toast cards supporting
    Success, Info, Warning, and Error semantic tones with animated countdown
    bars and smooth auto-fade.
  - Renders inside a lightweight, non-focusable, pass-through `WRAP_CONTENT`
    `Dialog` window (zero extra Android permissions) so notices remain visible
    above `ModalBottomSheet` and `AlertDialog` overlays without shifting layout
    or blocking background touches.
  - Added floating toast feedback for AI Notes refresh and offline/timeout
    fallback states.
- **Idempotent Bill Import Deduplication (`BillImportDeduplicator`)**:
  - Re-importing WeChat Pay `.xlsx`, Alipay `GB18030` `.csv`, or Calico
    dual-currency `.csv` exports now skips existing transaction IDs without
    overwriting user-edited categories or notes.
  - Cross-channel fuzzy matching (`±120 s` window with exact original amount or
    `≤ 0.01` primary tolerance) merges `CSV_IMPORT` into prior `BANK_SMS` /
    `NOTIFICATION` / `SCREENSHOT_OCR` captures and upgrades generic channel
    merchant names instead of inserting duplicates.
- **Month Switcher & Keyword Search Across Annual Ledgers**:
  - Added a compact `< YYYY年M月 >` switcher to both **Ledger** and **AI Notes**
    headers while keeping all main tabs strictly fixed-viewport, with accurate
    full-month daily averages for past months and dynamic 6-month trend curves.
  - Added inline keyword search (merchant, note, account, and category) inside
    the bounded ledger list with a one-tap **All Months** toggle for searching
    across imported annual statements.
- **Full Transaction Editing & Historical Date Back-Filling**:
  - Upgraded `TransactionDetailSheet` to edit expense/income direction, original
    currency, amount, and date/time while preserving immutable booking-time FX
    rate snapshots whenever original amount and currency are unchanged.
  - Added date/time selection to `ManualEntrySheet` for back-filling missed
    historical transactions.
- **Local Merchant-to-Category Learning & Clear Ledger**:
  - Automatically remembers local `merchant -> category` mappings whenever you
    confirm, edit, or manually record a non-generic merchant, applying learned
    rules to both real-time auto-capture and external bill imports (manageable
    under `Settings -> 分类记忆规则`).
  - Added a double-confirmed `Settings -> 清空本地账单` action that atomically
    clears local transactions, capture logs, and AI insights while preserving
    exchange rates and user preferences.

## Verification

- All **104** JVM unit tests across **29** test suites and **7** modules pass
  (`0` failures), including new unit tests for `CalicoToastManager`,
  `BillImportDeduplicator`, `MerchantCategoryRuleMatcher`, month switching,
  search, FX snapshot immutability on edit, and atomic ledger clearing.
- Emulator UI verification confirmed Light/Dark floating toasts, above-sheet
  overlay visibility with touch pass-through, month switcher, ledger search,
  full-edit bottom sheet, and Settings controls.
- Dual-flavor `Release` builds (`personalFull` & `storeCompliant`), R8
  minification, Android Lint, and `storeCompliant` debug/release manifest
  isolation gates pass.
- Verified with `SHA256SUMS.txt` attached to this release.
