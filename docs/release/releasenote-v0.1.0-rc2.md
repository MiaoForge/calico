# Calico Ledger v0.1.0-rc2

Release candidate adding privacy-safe release diagnostic logging and fixing
real-world WeChat Pay `.xlsx`, Alipay `GB18030` `.csv`, and dual-currency CSV
export/re-import compatibility.

## Highlights

- **Privacy-Safe Release Diagnostic Logs (`Settings -> 诊断日志`)**:
  - Records strictly metadata-only diagnostics across both Debug and Release
    builds (service bindings, channel hit/filter reasons, pipeline latency &
    AI/regex fallback counts, background alert routing, bill import summary,
    update check status, and sanitized exception class/stack frames).
  - Never stores raw SMS/notification/OCR text, monetary amounts, merchant
    names, card digits, account balances, or API keys.
  - Bounded rolling file up to 2,000 lines with O(1) append, automatic
    compaction, duplicate `a11y` event throttling, and one-tap preview/export/
    clear from Settings.
- **Official WeChat Pay `.xlsx` & Alipay `GB18030` `.csv` Bill Import**:
  - Added a zero-dependency, XXE-hardened OpenXML `.xlsx` worksheet reader
    supporting official WeChat Pay `.xlsx` exports and Excel serial date
    numbers.
  - Added automatic `UTF-8` / `GB18030` charset detection for official Alipay
    `.csv` exports, moved file I/O to `Dispatchers.IO`, and expanded file
    picker filters to support `.xlsx` and `.csv`.
  - Improved category mapping for real Alipay/WeChat bill categories and
    cleaned up import notes and capture log labels.
- **Lossless Dual-Currency CSV Export & Re-Import Round-Trip**:
  - Fixed UTF-8 BOM (`\uFEFF`) stripping in `Rfc4180Csv` and
    `DualCurrencyCsvCodec` so exported dual-currency CSVs re-import cleanly.
  - Moved CSV/log export stream writes to `Dispatchers.IO` with explicit
    truncate mode and error reporting.

## Verification

- All **104/104** JVM unit tests across 7 modules pass.
- Verified directly against official Alipay `GB18030` CSV (`0` errors),
  official WeChat Pay `.xlsx` (`1,500+` rows, `0` errors), and full BOM
  export-to-reimport round-trip (`0` errors).
- Dual-flavor `Release` builds (`personalFull` & `storeCompliant`), Android
  Lint, and `storeCompliant` release manifest/classpath isolation gates pass.
- Verified with `SHA256SUMS.txt` attached to this release.
