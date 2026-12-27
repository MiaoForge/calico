# Calico Ledger (`com.calicoledger.app`) Agent & Contributor Guidelines

Working guidelines for developing and maintaining **Calico Ledger** (三花账本),
a local-first, multi-channel, dual-currency Android personal finance app built
with Kotlin and Jetpack Compose. Read [docs/PRD-zh.md](docs/PRD-zh.md) and
[design/design-tokens.json](design/design-tokens.json) (and reference
[design/prototype/index.html](design/prototype/index.html) for UI work) before
making structural, schema, flavor, or product-level changes. If a requirement
conflicts with existing code or docs, surface the conflict and ask rather than
guessing.

## 1. Investigation & Change Scope

- Read the affected Gradle modules (`gradle/libs.versions.toml`, module
  `build.gradle.kts`), merged/source `AndroidManifest.xml` files, Room
  entities/DAOs, Hilt bindings, and nearby tests before editing. Separate
  verified facts from assumptions.
- Reproduce issues through real entry paths (`RawCaptureEvent` pipeline input,
  anonymized payment fixtures, Room DAO transactions, ViewModel `StateFlow`
  transitions, or flavor-specific builds) instead of forcing impossible internal
  states. Only report or fix bugs reachable through actual usage or supported
  interfaces.
- Reuse shared domain models, currency/FX helpers, `PiiSanitizer`,
  `DeduplicationEngine`, and theme tokens in `:core:*` and
  `design/design-tokens.json` before introducing new helpers.
- Fix root causes rather than masking symptoms. Assess impact across both build
  flavors (`personalFull` and `storeCompliant`), Room schema migrations,
  dual-currency rounding and FX snapshots, PII privacy boundaries, background
  `WorkManager` jobs, and Compose fixed-viewport rules.
- Keep edits minimal and cohesive. Split independent changes, avoid unrelated
  cleanup or speculative abstractions, and never weaken `PiiSanitizer`
  redaction, cross-channel deduplication guards, flavor isolation, or Room
  schema checks without a concrete justification.

## Code Review Rules

- Compare the same scenario on the PR base and head. Report only defects the
  change introduces or makes worse. If a defect already existed, explain what
  the change adds to its impact or which new inputs can trigger it.
- Establish reachability with an anonymized reproducer or a trace through real
  callers. Rare or deliberately crafted inputs count when they can enter through
  supported paths, such as a malformed CSV import or duplicate payment events
  arriving out of order. A test that bypasses production guards to force an
  impossible state does not justify a finding or a request for more coverage.
- Anchor each finding to the changed line responsible. Describe the trigger,
  affected flavor or upgrade path when relevant, and observable consequence.
  Check the applicable safeguards before reporting. For example, verify that
  a privileged component actually enters `storeCompliant`, or that an FX update
  overwrites a booked amount. A display-only conversion is expected.

### Review conversations and follow-up

- Before posting findings, check existing review threads against the latest
  PR revision. An outdated diff alone does not prove that a defect is fixed.
- Resolve or reopen only threads started by Codex, and only when the available
  tools and permissions allow it. Leave the status of threads started by human
  reviewers or other bots unchanged.
- Resolve a Codex thread once you verify that the fix addresses the original
  trigger. If the same defect returns, reopen the original thread when possible.
- If the issue persists, reply in the existing thread with any new evidence.
  Avoid duplicate comments. If you cannot update a thread, do not claim that
  you resolved or reopened it.

## 2. Architecture & Core Invariants

Maintain explicit multi-module boundaries and one-way dependencies:

- **Pure Kotlin/JVM domain & pipeline modules**:
  - `:core:model` owns domain models (`Transaction`, `CurrencyRate`,
    `RawCaptureEvent`, `AiInsight`) and shared enums. It must have zero Android
    framework, Compose, Room, or networking dependencies.
  - `:core:pipeline` owns `PiiSanitizer`, `DeduplicationEngine` (±120 s window,
    currency/amount tolerance `< 0.01`, preserving `mergedSources`), and offline
    regex fallback parsers. Keep it pure Kotlin/JVM so tests run in milliseconds
    without an Android runtime.
- **Data, AI, and capture boundaries**:
  - `:core:database` owns Room entities, DAOs, migrations, and CSV
    import/export. It must never depend on `:core:ai`, `:capture:*`, or UI
    layers.
  - `:core:ai` owns the OpenAI-compatible BYOK REST client (`Retrofit` +
    `OkHttp` + `kotlinx.serialization`), strict JSON Schema decoding, and
    offline/timeout fallback routing. It must only accept sanitized text from
    `:core:pipeline`.
  - `:capture:base` owns standard capture channels
    (`NotificationListenerService`, email bill parsing, CSV import) shared by
    both flavors.
  - `:capture:privileged` owns high-privilege capture channels
    (`AccessibilityService` scoped strictly to whitelisted payment-completion
    nodes—never chat content—and real-time `RECEIVE_SMS` via
    `SmsBroadcastReceiver`, never historical `READ_SMS`).
  - `:app` wires Jetpack Compose UI, Navigation Compose, Hilt DI, and
    `WorkManager` scheduling.
- **Strict dual-flavor compile-time isolation**:
  - `storeCompliant` must NEVER depend on `:capture:privileged` and must NEVER
    declare `BIND_ACCESSIBILITY_SERVICE`, `RECEIVE_SMS`, `READ_SMS`, or
    privileged services/receivers in its merged `AndroidManifest.xml`.
  - Decouple flavor-specific capabilities behind interfaces in `:capture:base`
    or `:core:*` and bind implementations per flavor with Hilt—never rely on
    runtime flags that leave privileged permissions in `storeCompliant`.
- **Dual-currency precision & immutable FX snapshots**:
  - Represent monetary amounts with exact arithmetic (`Long` minor units / cents
    or `BigDecimal`), never `Float` or `Double`, to avoid rounding drift.
  - Every persisted `TransactionEntity` must store both the original transaction
    fact (`originalAmount`, `originalCurrency`) and the booking-time FX snapshot
    (`fxRateSnapshot`, `primaryAmount`, `primaryCurrency`). Updating exchange
    rates or switching display currencies later must never mutate historical
    `primaryAmount` totals.
  - CSV exports must preserve all five currency columns (`original_amount`,
    `original_currency`, `fx_rate`, `primary_amount`, `primary_currency`).
- **Local-first privacy & mandatory PII sanitization**:
  - Ledger data stays local by default. API keys and credentials must be stored
    only via Android Keystore–backed encryption—never in plaintext DataStore,
    logs, Crashlytics/analytics, or source control.
  - Every raw notification, SMS, accessibility node text, or email snippet must
    pass through `PiiSanitizer` before entering any AI prompt or outbound
    request: mask card/account numbers to at most the last 4 digits (`****`),
    and irreversibly strip phone numbers, IDs, personal names, order serials,
    and account balances.
  - When offline, unconfigured, or timed out on BYOK AI, auto-capture must
    degrade cleanly to the local regex parser rather than dropping transactions.
- **Room database & migration integrity**:
  - Enable Room schema export (`exportSchema = true`) for every version and
    write explicit, tested `Migration` classes for persisted schema changes.
    Never ship `fallbackToDestructiveMigration()` in release builds.
  - Execute multi-step mutations (deduplication merge, batch CSV import,
    confirmation updates) atomically inside `@Transaction` / `withTransaction`.
- **Compose UI & frozen design invariants**:
  - Treat [design/design-tokens.json](design/design-tokens.json) as the single
    source of truth for Light/Dark palettes, typography (`tabular-nums` /
    `tnum` font feature settings for amounts), and layout rules mapped to
    Compose `Color.kt` and `Theme.kt`.
  - Keep the 4 main tabs (Ledger / AI Notes / Capture / Settings) strictly
    fixed-viewport with no outer full-page scroll; scroll long lists inside
    bounded inner containers, and place long-form reading views (such as the
    monthly AI report) on dedicated scrollable subpages.
  - Use the 5-slot bottom navigation bar with a centered `+` quick-entry action
    rather than a floating FAB that overlaps right-aligned amounts.

## 3. Code Style, Dependencies & Documentation

- Write idiomatic, null-safe Kotlin using Coroutines + `StateFlow`/`Flow`,
  immutable UI state models, and explicit sealed result/error types. Avoid `!!`,
  `GlobalScope`, main-thread I/O, and unchecked casts.
- Centralize all Gradle dependency versions in `gradle/libs.versions.toml`
  (Gradle Kotlin DSL). Stick to the official Jetpack stack defined in
  [docs/PRD-zh.md](docs/PRD-zh.md) (Compose + Material 3, Navigation Compose,
  Room, Hilt, DataStore, WorkManager, Coil, Vico, Retrofit/OkHttp,
  `kotlinx.serialization`). Do not add rejected stacks (Flutter, React Native,
  KMP, RxJava, Koin, alternative ORMs, or NDK LLM runtimes) without explicit
  user approval.
- Keep code and documentation clean and readable. Wrap Markdown prose
  comfortably (~80–100 columns) without breaking URLs, tables, or indivisible
  literals. Do not reformat unrelated files.
- Comments explain non-obvious invariants, Android OEM/OS quirks (e.g., Android
  13+ restricted settings, notification listener lifecycle), or tradeoffs rather
  than restating code.
- Documentation layout and language:
  - Write user-facing root documentation (`README.md`, release notes at
    `docs/release/releasenote-<tag>.md`) in English by default.
  - Use a `-zh` filename suffix for Simplified Chinese documents (for example,
    `README-zh.md`, `docs/PRD-zh.md`, `docs/ARCHITECTURE-zh.md`).
  - Keep active specs in `docs/`, frozen visual tokens/artwork/prototype in
    `design/`, and superseded drafts in `docs/archive/`.

## 4. Testing & Pre-Commit Verification

- New features and bug fixes require focused regression tests. For bugs, verify
  the test fails before the fix and passes afterward when practical (otherwise
  note the limitation).
- Assert meaningful observable behavior: `PiiSanitizer` redaction guarantees,
  ±120 s cross-channel `DeduplicationEngine` merging and `mergedSources`, exact
  dual-currency rounding and FX snapshot immutability, strict AI JSON parsing
  and offline fallback, Room migrations/DAO queries, and `storeCompliant`
  manifest isolation. Avoid brittle implementation-mirroring tests or sleeps.
- Keep unit tests 100% deterministic and offline:
  - Inject `Clock` / `CoroutineDispatcher` so time-window and Flow tests never
    depend on wall-clock time or `Thread.sleep`.
  - Use anonymized capture fixture files (never commit real un-sanitized
    bank/payment logs) and mocked HTTP/AI responses.
  - Use in-memory Room databases for DAO and migration verification.
- Verification workflow (once the Gradle project scaffold is present):
  1. Run targeted JVM tests first:
     `./gradlew :<module>:testDebugUnitTest --tests "<TestClass>"`
  2. Run full JVM unit tests across both flavors:
     `./gradlew testPersonalFullDebugUnitTest testStoreCompliantDebugUnitTest`
  3. Build both flavor APKs and verify the `storeCompliant` merged manifest
     whenever Gradle dependencies, manifests, or `:capture:*` code change:
     `./gradlew assemblePersonalFullDebug assembleStoreCompliantDebug`
     Confirm `storeCompliant`'s merged `AndroidManifest.xml` contains zero
     `AccessibilityService`, `RECEIVE_SMS`, or `READ_SMS` declarations.
  4. Run Android Lint (`./gradlew lintPersonalFullDebug lintStoreCompliantDebug`)
     and any configured Kotlin/Compose static checks; run instrumented or
     Compose UI tests when changing UI flows or Android-runtime storage.
- Fix failures and rerun checks. Never silence errors, skip valid tests, or
  report an unrun check as passing.

## 5. Git Workflow, Commits & Boundaries

- **Strict autonomy boundaries**:
  - Never commit, push, amend, rebase, force-push, or create PRs/Issues
    (including drafts) unless explicitly requested by the user.
  - Never overwrite or discard uncommitted user changes.
- **Commit conventions (Conventional Commits, English)**:
  - Format: `<type>(<scope>): <imperative summary>` (scope optional).
  - Standard types: `feat`, `fix`, `refactor`, `docs`, `test`, `build`, `ci`,
    `chore`, `perf`, `style`.
  - Scopes follow repository modules and areas: `app`, `model`, `db`,
    `pipeline`, `ai`, `capture-base`, `capture-priv`, `ui`, `fx`, `flavor`,
    `design`, `docs`.
  - Keep each commit focused on one logical, verified milestone. Mark breaking
    schema, config, or flavor changes with `!` and explain migration steps in a
    `BREAKING CHANGE:` footer.
  - When a body is needed, write 1–2 short factual paragraphs explaining prior
    behavior, motivation, and new behavior. Avoid stock filler, diff
    restatements, and Gradle/test output logs inside commit messages.
  - Inspect the staged diff before committing; never stage `local.properties`,
    signing keystores (`*.jks`, `*.keystore`), API keys, raw un-sanitized
    payment logs, or build outputs.
- **Handoff summary** (always in conversation, separate from commit messages):
  concisely report the root cause or change, affected modules/flavors, test
  coverage rationale, exact verification commands and results, and any
  remaining gaps.
