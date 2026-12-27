## Summary

<!-- Describe what this PR changes and why. Keep it concise and focused on one logical milestone. -->

Related issue(s): <!-- e.g. Closes #123 / Fixes #456 / N/A -->

## Scope

**Type of change**
- [ ] `feat` — New feature
- [ ] `fix` — Bug fix
- [ ] `refactor` — Refactoring without behavior change
- [ ] `perf` — Performance improvement
- [ ] `test` — Tests only
- [ ] `docs` / `design` — Documentation or design tokens
- [ ] `build` / `ci` / `chore` — Build, CI, or maintenance

**Affected modules**
- [ ] `:app`
- [ ] `:core:model`
- [ ] `:core:database`
- [ ] `:core:pipeline`
- [ ] `:core:ai`
- [ ] `:capture:base`
- [ ] `:capture:privileged`
- [ ] Docs / Design / CI

**Affected flavors**
- [ ] `personalFull`
- [ ] `storeCompliant`

## Architecture & Privacy Checklist

<!-- Check all that apply; leave unchecked or explain N/A if not touched. -->

- [ ] **Dual-flavor isolation**: `storeCompliant` has no dependency on `:capture:privileged` and declares zero privileged permissions/services (`AccessibilityService`, `RECEIVE_SMS`, `READ_SMS`, `SYSTEM_ALERT_WINDOW`, `REQUEST_INSTALL_PACKAGES`, etc.).
- [ ] **Privacy & PII**: Untrusted capture text passes through `PiiSanitizer` before any AI prompt or outbound request; no API keys, signing keystores, `local.properties`, or un-sanitized payment logs are included.
- [ ] **Dual-currency & Room integrity**: Monetary math uses exact arithmetic (`Long` / `BigDecimal`); historical `fxRateSnapshot` / `primaryAmount` remain immutable; Room schema changes include exported schema JSON and tested `Migration`s (no `fallbackToDestructiveMigration()` in release).
- [ ] **UI & Design Tokens** *(if UI changed)*: Matches `design/design-tokens.json` (Light & Dark themes, tabular numerals `tnum`, fixed-viewport main tabs).
- [ ] **Conventional Commits**: PR title / commits follow `<type>(<scope>): <imperative summary>`.

## Verification

<!-- Run the applicable commands and summarize results. Do not check unrun items. -->

- [ ] Unit tests across affected modules & both flavors:
  ```bash
  ./gradlew :core:model:test :core:pipeline:test :core:ai:test \
    :core:database:testDebugUnitTest :capture:base:testDebugUnitTest :capture:privileged:testDebugUnitTest \
    :app:testPersonalFullDebugUnitTest :app:testStoreCompliantDebugUnitTest
  ```
- [ ] Dual-flavor APK build & `storeCompliant` manifest isolation check:
  ```bash
  ./gradlew :app:assemblePersonalFullDebug :app:assembleStoreCompliantDebug :app:verifyStoreCompliantManifest
  ```
- [ ] Android Lint:
  ```bash
  ./gradlew :app:lintPersonalFullDebug :app:lintStoreCompliantDebug
  ```
- [ ] Manual / Emulator verification *(describe device, Android version, flavor, and scenarios tested)*:

## Screenshots / Recordings *(optional, for UI changes)*

<!-- Ensure all screenshots redact personal financial information before uploading. -->
