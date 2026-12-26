# Sift — Project State

Updated: 2026-12-26. Branch: `main`. HEAD: `45405b0`. Uncommitted work: this phase's changes (see "Changed files"). Remote: `origin` → https://github.com/sohail-bhai/SIFT.git. **Nothing was pushed.**

## Release group / phase

- Release group: **A — Trustworthy Foundation** (Phase 1 + start of Phase 2/3), moving into Release B.
- Completed phases: 0 (audit + baseline), 1 (critical fixes verified in code + screenshot safety split + same-folder undo), 2 (partial: protection + planner live in derived snapshot; existing incremental cache audited), 3 (v1 Storage Autopilot planner + UI + review deck).

## Completed work this session

1. Phase 0: repository preflight, `AUDIT_REPORT.md` revalidated line-by-line, baseline Gradle checks (compile, unit tests, lint, assemble) run and recorded, 5 audit docs + 8 state docs created.
2. Screenshot classification safety: split `RECEIPT_OTP` into `OTP_CODE` and `PAYMENT_RECEIPT`; classifier rewritten; mission renamed to `OTP_CODES` ("Old OTP Codes"); receipts/documents excluded from disposable mission, Quick Sprint boost removed for payment receipts; labels updated; regression tests added.
3. Protection layer v1: `ProtectionEngine` (HARD/SOFT/REVIEW), `protected_media` SQLite table (schema v4), `UserSettings.protectedFolders` + DataStore key, details-sheet protect toggle, folder chips in Autopilot, plan + review-deck enforcement.
4. Storage Autopilot v1: `CleanupPlanner` (targets, modes, exclusions, risk ordering, retained-copy invariant, no double counting, shortfall warning, revalidation), `CleanupPlan` in `SiftUiState` via derived snapshot, `AutopilotSheet` UI, Home card, ViewModel actions, review deck via `MissionType.AUTOPILOT_PLAN`, input gating.
5. Same-folder Bin now stores undo state for all matching items (including non-deck).
6. CI workflow added (`.github/workflows/android.yml`), README, privacy policy, changelog.

## Verified build status (final run)

| Check | Result |
|---|---|
| `:app:compileDebugKotlin` | Passed |
| `:app:testDebugUnitTest` | Passed — 9 suites, 61 tests, 0 failures, 0 skipped |
| `:app:lintDebug` | Passed — 0 errors, 22 warnings, 1 hint (re-run after the final `HomeHubScreen` parameter-order fix) |
| `:app:assembleDebug` | Passed |
| `:app:assembleDebugAndroidTest` | Passed (compile only) |
| `:app:assembleRelease` | Passed (unsigned; no `keystore.properties`) |

## Active work

- None mid-edit. Next work is listed in `NEXT_TASK.md`.

## Remaining work

See `IMPLEMENTATION_ROADMAP.md`. High-value next: byte-identical digest pipeline + "Verified identical copies" plan category, saved plans, cleanup simulator, screenshot extraction/inbox, backup v2 including protection, `FLAG_SECURE` in `onCreate`, deck lock during album save, weekly-stats undo/reset tests, performance benchmarks, ML fixture evaluation.

## Changed / new files (this session)

New:
- `app/src/main/java/com/sohail/sift/domain/ProtectionEngine.kt`
- `app/src/main/java/com/sohail/sift/domain/CleanupPlanner.kt`
- `app/src/main/java/com/sohail/sift/ui/screens/AutopilotSheet.kt`
- `app/src/test/java/com/sohail/sift/domain/StorageAutopilotTest.kt`
- `docs/*` (13 files), `README.md`, `PRIVACY.md`, `CHANGELOG.md`, `.github/workflows/android.yml`

Modified:
- `data/model/MediaInsight.kt` (enum split), `data/model/CleanupMission.kt` (`OTP_CODES`, `AUTOPILOT_PLAN`), `data/model/UserSettings.kt` (`protectedFolders`)
- `domain/ScreenshotTextClassifier.kt` (rewritten)
- `data/analysis/MissionClassifier.kt` (OTP-only mission, `isDisposableOtp`, AUTOPILOT filter)
- `data/local/TriageRepository.kt` (protected table, schema v4, interface defaults)
- `data/local/SettingsStore.kt` (`protectedFolders` key + setter + backup restore)
- `ui/viewmodel/SiftViewModel.kt` (protected IDs, cleanup plan in snapshot, Autopilot actions, review deck, same-folder undo)
- `MainActivity.kt` (Autopilot sheet, input gate, detail protect toggle)
- `ui/screens/HomeHubScreen.kt` (Autopilot card + callback)
- `ui/components/PhotoDetailSheet.kt` (protect button)
- `ui/components/SwipeablePhotoCard.kt` (category labels)
- `app/src/test/.../NewFeaturesLogicTest.kt`, `app/src/test/.../SiftViewModelTest.kt` (updated expectations, fake protection support, new test)

## Known failures / blockers

- No device or emulator: all runtime behavior unverified.
- No signing keystore: release APKs unsigned.
- SDK 37 / Kotlin 2.5 unavailable: newest AndroidX versions cannot be adopted.
- No push to GitHub without owner authorization.

## Key decisions

- Payment receipts are never disposable; cold DB values re-OCRed once under safe split categories.
- Autopilot is estimate-only and opens a review deck; no automatic trashing.
- Protected items and folders are hard-blocked in both planning and pre-review revalidation.
- Mode "Thorough" only widens manual review categories; it never relaxes protection.
