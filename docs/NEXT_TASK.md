# Sift — Next Task (continuation prompt)

You are continuing development of Sift (offline Android gallery manager, package `com.sohail.sift`, repo `F:\sohail\IMAGE SORTER`, GitHub `sohail-bhai/SIFT`, branch `main`). Read this file, then `docs/PROJECT_STATE.md`, `docs/KNOWN_ISSUES.md`, `docs/IMPLEMENTATION_ROADMAP.md`, `docs/ARCHITECTURE.md`, and `docs/DECISION_LOG.md` before changing code. Do not push to GitHub without owner approval. Keep the app 100% offline (no INTERNET/ACCESS_NETWORK_STATE). No device/emulator is available; never claim runtime behavior without measurement.

## Current state

- Last verified: `./gradlew.bat :app:compileDebugKotlin :app:testDebugUnitTest :app:lintDebug :app:assembleDebug :app:assembleDebugAndroidTest :app:assembleRelease --console=plain` → BUILD SUCCESSFUL; 9 suites, 61 tests, 0 failures; lint 0 errors, 22 warnings.
- Storage Autopilot v1 exists: `domain/CleanupPlanner.kt` (targets/modes/exclusions/retained copy/shortfall/revalidation), `domain/ProtectionEngine.kt` (HARD/SOFT/REVIEW), SQLite `protected_media` (schema v4), `protectedFolders` in DataStore, `ui/screens/AutopilotSheet.kt`, Home card, ViewModel actions, review deck via `MissionType.AUTOPILOT_PLAN`.
- ScreenshotCategory is `UNKNOWN, NONE, OTP_CODE, PAYMENT_RECEIPT, MEME_QUOTE, NOTES_DOC`. Payment receipts and notes are soft-protected and never in the OTP mission.
- Same-folder Bin undo now covers non-deck items.

## Exact next tasks (in order, pick highest value)

1. **Byte-identical duplicate engine (Release B, item 1).** Add a pure Kotlin `ExactDuplicateFinder` (group by size → cheap prefix/suffix probe via injectable stream/digest → full SHA-256), persist digest cache (new table or columns, schema v5 migration, add default methods to `TriageStore`), add `CleanupCategory.VERIFIED_IDENTICAL` (risk 0/1, label "Verified identical copies", never claim until digest confirmed), exclude protected and keep one copy per digest group, add unit tests with temp files/fixture bytes, wire digest computation incrementally in analysis with size cap policy documented. Revalidate digest before execution.
2. **Backup v2 including protection.** Encode `protectedFolders` and protected IDs (format version 2, decode v1 still works). Update `BackupCodec` + tests.
3. **App lock first-frame fix + album-save deck lock.** Move `FLAG_SECURE` into `MainActivity.onCreate` before `setContent` (needs initial settings read or WindowManager in callback); disable deck swipe/flick while `isSavingToAlbum` or resolve conflicts using latest decisions; add tests.
4. **Weekly stats compensation tests.** Undo swipe, reset history, restore from bin, album save: assert `decision_log` rows and `StreakStatsCalculator` values; fix any gaps found.
5. **Analysis cache hygiene.** Prune insight rows whose media IDs are gone when access is FULL (`TriageStore.pruneInsights(validIds)` default no-op + SQLite delete in chunks), add `analysisVersion` to `MediaInsight` (DB migration) and re-analyze when version differs.
6. **Screenshot Intelligence inbox (Release B).** Pure extractor (`ScreenshotExtractor`): dates/expiry via `java.time` with locale-aware formats (Indian DD/MM/YYYY etc.), amounts/currency, merchant, URLs, PNR/UTR patterns; do not persist raw OTP values; sections (likely expired, upcoming, financial records, study material, needs review); actions (copy text, protect, calendar intent, open link only after confirm); unit tests. Keep OCR index opt-in/clearable.
7. **Cleanup Simulator + saved plans.** Use `CleanupPlanner` with hypothetical requests (exclude camera, protect documents, only chat, top-N largest, etc.), dedupe overlaps, show current/potential/remaining/workload/protected; allow saving a plan (DataStore/table) and revalidating on load.
8. **Best Shot engine.** Pure scoring using existing sharpness/brightness + highlight/shadow clipping ratio (extend quality analyzer grid, keep cache compatible), explanations, multiple suggestions, manual override. Face detection only if a bundled offline dependency passes size/license review; otherwise document limitation.
9. **Performance fixtures + benchmarks** when a device is available; record real numbers in `docs/PERFORMANCE_BASELINE.md`.
10. **Docs/CI polish:** README screenshots plan, Play listing draft, Data Safety draft (based on real behavior), release checklist, model/dependency attribution.

## Commands

```
./gradlew.bat :app:compileDebugKotlin :app:testDebugUnitTest :app:lintDebug :app:assembleDebug :app:assembleDebugAndroidTest :app:assembleRelease --console=plain
```
Test report XML: `app/build/test-results/testDebugUnitTest/*.xml`; lint text: `app/build/intermediates/lint_intermediate_text_report/debug/lintReportDebug/lint-results-debug.txt`.

## Rules to keep

- Update `docs/PROJECT_STATE.md`, `TEST_RESULTS.md`, `KNOWN_ISSUES.md`, `DECISION_LOG.md`, `NEXT_TASK.md` after meaningful milestones.
- Never fake ML, never report estimates as verified reclaimed storage, never trash automatically, keep protection enforced in both planning and execution/review.
- No destructive DB migrations; add tables/columns with defaults and tests.
- Do not commit/keep secrets; `keystore.properties`, `.jks`, `local.properties`, build outputs are gitignored.
