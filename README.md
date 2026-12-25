# Calico Ledger (三花账本)

[简体中文](README-zh.md) | [PRD (中文)](docs/PRD-zh.md) | [Contributor Guidelines](AGENTS.md)

**Calico Ledger** (`com.calicoledger.app`) is a local-first, multi-channel,
dual-currency Android personal finance app with BYOK AI financial insights and a
warm calico-cat companion UI.

> **Status:** Design & PRD v1.1 frozen. Interactive prototype and design tokens
> are ready; Android multi-module implementation (Phase 1) is next.

## Highlights

- **Multi-Channel Auto-Capture**: Captures expenses from WeChat Pay, Alipay,
  bank notifications, SMS, email statements, and CSV imports, with cross-channel
  deduplication within a ±120 s window.
- **Dual-Currency Display with Immutable FX Snapshots**: Configure primary and
  secondary display currencies (default `CNY` + `HKD`). Every transaction locks
  its original amount/currency alongside the booking-time FX snapshot so
  historical totals never drift.
- **Local-First Privacy + BYOK AI**: Ledger data stays local in Room. Before any
  text reaches a user-configured OpenAI-compatible AI endpoint (Gemini, OpenAI,
  DeepSeek, Qwen, etc.), `PiiSanitizer` strips balances, phone numbers, IDs,
  names, and masks card numbers to the last 4 digits. Offline regex fallback is
  always available.
- **Dual-Flavor Compliance Architecture**: Single core codebase with Gradle
  Build Flavors separating `personalFull` (sideloaded full automation) from
  `storeCompliant` (Google Play / app-store compliant build with privileged
  capture stripped at compile time).

## Build Flavors

| Dimension | `personalFull` (Personal Sideload) | `storeCompliant` (App Store) |
| :--- | :--- | :--- |
| Notification Listener | Enabled | Enabled (explicit disclosure & toggle) |
| Accessibility Service | Enabled (WeChat Pay completion nodes only) | **Removed at compile time** |
| Real-time Bank SMS (`RECEIVE_SMS`) | Enabled (never `READ_SMS`) | **Removed at compile time** |
| Email / CSV Import & Manual Entry | Enabled | Enabled |

## Planned Architecture & Tech Stack

- **Language & Build**: Kotlin, Gradle (Kotlin DSL) + Version Catalog
  (`gradle/libs.versions.toml`)
- **UI**: Jetpack Compose + Material 3, Navigation Compose, Compose `Canvas` +
  Vico, Coil
- **Data & Async**: Room (SQLite), Jetpack DataStore + Android Keystore,
  Coroutines + `StateFlow`/`Flow`, Hilt, WorkManager
- **Networking & AI**: Retrofit 2 + OkHttp 3 + `kotlinx.serialization`
  (OpenAI-compatible BYOK REST API)
- **Testing**: JUnit, MockK, Turbine

Planned Gradle modules:

- `:app` — Jetpack Compose UI, Navigation, Hilt graph, WorkManager setup
- `:core:model` — Pure Kotlin domain models (`Transaction`, `CurrencyRate`,
  `RawCaptureEvent`, `AiInsight`)
- `:core:database` — Room schema/DAOs/migrations and dual-currency CSV I/O
- `:core:pipeline` — `PiiSanitizer`, `DeduplicationEngine`, local regex parser
- `:core:ai` — BYOK AI client abstraction, strict JSON Schema parser, fallback
- `:capture:base` — Shared notification listener, email parser, CSV importer
- `:capture:privileged` — `personalFull`-only accessibility & SMS capture

## Repository Layout

```text
calico/
├── AGENTS.md                  # Engineering & contributor guidelines
├── README.md                  # Project overview (English)
├── README-zh.md               # Project overview (Simplified Chinese)
├── docs/
│   └── PRD-zh.md              # Frozen Product Requirements Document (v1.1)
└── design/
    ├── design-tokens.json     # Light/Dark palettes, typography & layout rules
    ├── assets/                # Source calico mascot artwork (1024x1024)
    └── prototype/             # Interactive HTML UI prototype & preview guide
```

## Preview the Interactive UI Prototype

Run a local static server from the repository root:

```bash
python3 -m http.server 8080
```

Then open `http://localhost:8080/design/prototype/` in your browser. The demo
console on the right lets you simulate WeChat Pay, Alipay, HKD/USD expenses,
cross-channel deduplication, Light/Dark mode, and `personalFull` vs.
`storeCompliant` flavors.

## Roadmap

- **Phase 1**: 6-module Gradle + `:app` scaffold, dual-flavor isolation, Hilt
  DI, Room dual-currency schema & DAO unit tests
- **Phase 2**: On-device capture probe (`NotificationListenerService`,
  `AccessibilityService`, `SmsBroadcastReceiver`) to collect anonymized real
  payment fixtures
- **Phase 3**: `PiiSanitizer`, `DeduplicationEngine`, and BYOK `LedgerAiParser`
  validated end-to-end against real anonymized fixtures
- **Phase 4**: Jetpack Compose UI faithful to `design/design-tokens.json` and
  `design/prototype/`, capture confirmation overlay sheet, and monthly AI report
