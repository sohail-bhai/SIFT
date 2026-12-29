# Sift — Project State

Updated: 2026-12-27 (Release B.1 Safety Recovery on top of `585cc6b`).

## Release B.1 Safety Recovery (current)

- **Status:** safety recovery implemented and locally verified on JVM/builds; local commit only (no push).
- **Completed:** centralized fail-closed `DeletionGuard` at every destructive path and restored pending operation; global keeper retention in `CleanupPlanner` + stronger `filterStillSafe` + fresh verified-copy hashing; honest `StorageAccountingRules` + SQLite v8 `removal_ledger` backfill + UI/widget/Vault updates; `PrivacyInspector` coverage states/nullable risk/limitations and honest share wording/cache cleanup; `ProtectionPolicy` across Wrapped/Radar/Missions/plans/backup/sharing/execution; audit fixes (partial-load prune/snapshot gate, cache identity filtering, app-lock flags, recompute loop, backup additive merge, unique restore fallback, widget legacy values); CI `gradlew` executable fix.
- **Tests:** 18 suites, 140 JVM tests, 0 failures. Full build command passed (compile, unit tests, lint, debug, androidTest assembly, unsigned release). Instrumentation passed on a dedicated Android 15 (API 35) emulator: 8 tests, 0 failures (4 existing + 4 new `SafetyInstrumentedTest`: v1→v8 and v7→v8 migrations, pending-batch round-trip, share-cache cleanup).
- **Docs:** `docs/RELEASE_B1_SAFETY_RECOVERY.md`, `docs/REGRESSION_MATRIX.md`, `docs/DEVICE_TEST_PLAN.md` added; state docs updated.
- **Remaining:** Android runtime/device checks in `docs/DEVICE_TEST_PLAN.md`; owner `keystore.properties`; push authorization. Emulator availability/install result is recorded in `docs/DEVICE_TEST_PLAN.md`.

## Prior state (before B.1)

Updated: 2026-12-27 (fourth continuation: Release C completion, Release D on JVM, Release E fixtures). Branch: `main`. Previous commit: `6e1539a`. Remote: `origin` → https://github.com/sohail-bhai/SIFT.git. Last push: `6e1539a` (owner asked to push). New work is committed locally; push only with owner authorization.

## Release group / phase

- Release group: **A — Trustworthy Foundation** (done) → **B — Signature Product** (done on JVM) → **C — Intelligent Gallery** (search, smart collections, preference learning, video metadata, privacy inspector done on JVM; semantic embeddings intentionally not built) → **D — Premium Experience** (Time Machine, SIFT Radar, Gallery Wrapped, reduced motion on system setting, weekly-ring semantics done on JVM; Baseline Profiles/Macrobenchmark and device timing still open) → **E — Production** (synthetic evaluation fixtures added; device matrix, signed release, Play submission open).

## Completed in this phase

1. **Personalized ordering (opt-in, off by default):** `domain/PreferenceModel.kt` — smoothed, time-decayed folder and type weights from the local decision log (latest decision per item, half-life 14 days, lookback 120 days, min 5 signals, bin +1 / keep −0.5, normalized 0..1). Used only as a 0..10 point bonus in Quick Sprint ordering (`MissionClassifier` optional `preferenceProfile`). Never changes protection, decisions or plans. Setting in DataStore (`preference_learning_enabled`, `preference_reset_at_ms`); Settings shows a plain summary and a Reset button; reset only affects learned ordering (swipe history stays).
2. **Video intelligence (metadata only):** `domain/VideoIntelligence.kt` — `VideoFlag` (screen recording, chat/download video, 4K+, 100 MB+, 1 min+, short clip, older than one year) from MediaStore fields only; no file reads, no keyframes. Shown as a "Video signals" row in the details sheet. Keyframe sampling/trim export stay device-pending.
3. **Privacy Inspector (risk view):** `domain/PrivacyInspector.kt` — explainable per-item risk (LOW/MEDIUM/HIGH) combining EXIF GPS, camera model, OTP-code flag, stored link/payment/reference/expiry facts, chat/download copy, identical copy count, protection, and an explicit "video metadata not checked" note. Shown in the details sheet ("Privacy check") and in the share sheet. Pixel redaction export is still not built (device/bitmap work).
4. **Gallery Time Machine:** `domain/GalleryTimeMachine.kt` + SQLite v7 `gallery_snapshots`. Monthly added count/bytes from real item dates (date taken, else modified time), cumulative totals, month-over-month growth, busiest month, average per month (last 24 months). A real local snapshot for the current month is upserted on each library refresh from install onward; nothing is fabricated for earlier months. `TimeMachineSheet` opened from a Home card.
5. **SIFT Radar (opt-in, off by default):** `domain/ClutterRadar.kt` + DataStore (`radar_enabled`, `radar_baseline_at_ms`). New = unsorted item dated strictly after the baseline (set when enabled, or by "Mark seen"); clutter buckets = new screenshots, chat/download copies, blurry/dark, large videos. Reports only — never bins. Shown as a Home card when enabled with a "Mark seen" action and an honest "reports only" line. Notifications need a device and are not built.
6. **Gallery Wrapped:** `domain/GalleryWrapped.kt` — local recap from real items of the current year, decisions and weekly stats; protected items and committed-trash items excluded. `WrappedSheet` with stat tiles and highlights; no image export yet.
7. **Backup v3:** `BackupCodec.VERSION = 3`; adds smart collections (name, query, created time; deduped, max 25 on import) and the new settings (`preferenceLearningEnabled`, `preferenceResetAtMs`, `radarEnabled`, `radarBaselineAtMs`). v1 and v2 files still decode; `buildBackupJson` includes collections; `importBackup` restores them without duplicates.
8. **Reduced motion and accessibility follow-through:** the screen transition in `MainActivity` now uses a short fade only when the system animation scale is 0 (`isReducedMotionEnabled()`); the hero, ambient backdrop and empty-state art already respected this. Weekly ring already had `progressBarRangeInfo` + content description (docs corrected). Larger text and tablet/landscape layouts remain unverified on device.
9. **Synthetic evaluation fixtures (Release E, JVM):** `domain/ReleaseEEvaluationTest.kt` — hand-written screenshot-text fixtures scored with precision/recall (OTP, receipt, notes, meme), a payment-fact extraction fixture, and synthetic digest groups scored for duplicate precision/recall. All are 1.0 on the fixtures; this proves logic only, not real-world accuracy.
10. **Tests:** new `ReleaseCDLogicTest` (10), `ReleaseEEvaluationTest` (3), 4 new ViewModel tests (learned ordering + reset, radar + mark seen, privacy in details, backup v3 collections) and updated backup assertions. Total 17 suites, 119 tests, 0 failures.
11. **Docs:** updated PROJECT_STATE, NEXT_TASK, TEST_RESULTS, FEATURE_REGISTRY, IMPLEMENTATION_ROADMAP, ARCHITECTURE, KNOWN_ISSUES, DECISION_LOG (D31–D38), PERFORMANCE_BASELINE, README, PRIVACY, CHANGELOG.

## Verified build status (see docs/TEST_RESULTS.md)

| Check | Result |
|---|---|
| `:app:compileDebugKotlin` | Passed |
| `:app:testDebugUnitTest` | Passed — 17 suites, 119 tests, 0 failures, 0 skipped |
| `:app:lintDebug` | Passed — 0 errors, 22 warnings (dependency version notices only), 1 hint |
| `:app:assembleDebug` | Passed (4 ABI splits) |
| `:app:assembleDebugAndroidTest` | Passed (compile only) |
| `:app:assembleRelease` | Passed (unsigned; no `keystore.properties`) |

## Changed / new files (this phase)

New main sources:
- `domain/PreferenceModel.kt`, `domain/VideoIntelligence.kt`, `domain/PrivacyInspector.kt`, `domain/GalleryTimeMachine.kt`, `domain/ClutterRadar.kt`, `domain/GalleryWrapped.kt`
- `ui/screens/TimeMachineSheet.kt`, `ui/screens/WrappedSheet.kt`

Modified main sources:
- `data/model/UserSettings.kt` (preference and radar settings)
- `data/local/SettingsStore.kt` (new keys + setters)
- `data/local/TriageRepository.kt` (DB v7, `gallery_snapshots` + store methods with defaults)
- `data/analysis/MissionClassifier.kt` (optional `preferenceProfile` in missions and Quick Sprint filtering)
- `domain/BackupCodec.kt` (v3 with smart collections and new settings)
- `ui/viewmodel/SiftViewModel.kt` (preference load/reset, radar actions, Time Machine/Wrapped state, privacy reports for details/share, backup v3)
- `ui/screens/HomeHubScreen.kt` (Radar card, Time Machine + Wrapped cards)
- `ui/screens/SettingsSheet.kt` (Personalized ordering section, Reset, SIFT Radar toggle)
- `ui/components/PhotoDetailSheet.kt` (Privacy check card, Video signals row)
- `ui/components/ShareOptionsSheet.kt` (privacy risk line + top findings)
- `MainActivity.kt` (sheet wiring, Back handlers, input gate, reduced-motion transition)

New tests:
- `domain/ReleaseCDLogicTest.kt` (10), `domain/ReleaseEEvaluationTest.kt` (3)

Modified tests:
- `ui/viewmodel/SiftViewModelTest.kt` (4 new tests; fakes for snapshots, new settings, EXIF payloads; backup version 3 assertions)
- `domain/FollowUpsLogicTest.kt` (backup round-trip now checks v3, new settings and smart collections)

## Remaining work (not built yet — see IMPLEMENTATION_ROADMAP.md and NEXT_TASK.md)

- Device-blocked: all UI verification (new Time Machine/Wrapped sheets, Home cards, Settings section, details/share privacy lines), MediaStore trash/restore, real-file digest read/revalidation, OCR + facts on real screenshots, camera EXIF scan timing, album-save lock, 4K share remux, voice, sensors, widget, Baseline Profiles/Macrobenchmark, device validation matrix.
- Owner-blocked: signed release (`keystore.properties`), Play submission using the existing drafts.
- Not built: semantic embeddings (no validated offline model), video keyframes/trim export, pixel-redaction export, Radar notifications, Wrapped image export, 100 → 100k device performance run.
- SDK 37 / Kotlin 2.5 unavailable; kept AGP 9.2.1, Kotlin 2.2.10, compileSdk 36.

## Known failures / blockers

- No device or emulator: runtime behavior is unverified; every new UI surface has never been viewed.
- No signing keystore: release APKs unsigned.
- Semantic/face ML, video frames, pixel redaction: intentionally not built (no validated offline model; device work) — never faked.

## Key decisions in this phase

- Learned ordering is off by default, explainable, local, bounded (+0..10 points), viewable and resettable; reset uses a timestamp so swipe history is kept (D31).
- Video intelligence uses MediaStore fields only; no file reads, no frame extraction (D32).
- Privacy check is a risk view over stored local signals; no pixel redaction export yet (D33).
- Time Machine growth uses item dates; snapshots start at install; months capped at 24; snapshots upserted only when counts/bytes change (D34).
- Radar baseline is a timestamp; new = unsorted and dated strictly after baseline; reports only, no auto-bins, no notifications yet (D35).
- Wrapped excludes protected IDs and committed-trash items; no image export (D36).
- Backup v3 adds smart collections and the new settings; older versions still import; collections dedupe by query and cap at 25 (D37).
- Lifecycle/layer conventions kept: new logic in pure domain objects, single ViewModel, one sheet per feature (D38).
