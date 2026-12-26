# Sift — Next Task (continuation prompt)

You are continuing development of Sift (offline Android gallery manager, package `com.sohail.sift`, repo `F:\sohail\IMAGE SORTER`, GitHub `sohail-bhai/SIFT`, branch `main`). Read this file, then `docs/PROJECT_STATE.md`, `docs/KNOWN_ISSUES.md`, `docs/IMPLEMENTATION_ROADMAP.md`, `docs/ARCHITECTURE.md`, and `docs/DECISION_LOG.md` before changing code. Do not push to GitHub without owner approval. Keep the app 100% offline (no INTERNET/ACCESS_NETWORK_STATE). No device/emulator is available; never claim runtime behavior without measurement.

## Current state

- Last verified: `./gradlew.bat :app:compileDebugKotlin :app:testDebugUnitTest :app:lintDebug :app:assembleDebug :app:assembleDebugAndroidTest :app:assembleRelease --console=plain` → BUILD SUCCESSFUL; 14 suites, 91 tests, 0 failures; lint 0 errors, 22 warnings, 1 hint.
- Schema v5. All 10 tasks from the previous NEXT_TASK list are done except device-only benchmark measurement (fixture test exists).
- New engines: `ExactDuplicateFinder`, `BestShotEngine`, `ScreenshotExtractor` + `ScreenshotInboxClassifier` + `ScreenshotFactsCodec`, `CleanupSimulator` + `SavedCleanupPlans`, backup v2, schema v5 tables (`exact_digests`, `screenshot_facts`, `saved_cleanup_plans`).

## Exact next tasks (in order, pick highest value)

1. **Deterministic search (Release C).** Pure parser for natural queries: date ranges ("last month", "2025", "before dec 2024", "on this day"), type (photo/video/screenshot), size ("over 5 mb"), duration, folder/bucket, screenshot category, quality (blurry/duplicate/verified copy), EXIF camera. Index layer uses MediaItem fields + MediaInsight + ScreenshotFacts (no raw OCR text). Add search sheet + results grid, saved smart collections from queries (DataStore or table), tests.
2. **Preference learning (Release C, optional, must be viewable/resettable/disable-able).** Pure time-decayed folder/category/bucket preference model used only to order review suggestions (Quick Sprint / mission ordering); never bypasses protection or decisions; off by default; tests.
3. **Video intelligence (Release C).** Metadata-based classifier (size, duration, screen recording, chat video, 4K/heavy flags) with tests. Keyframe sampling/trim export need MediaMetadataRetriever/MediaMuxer and a device — keep as documented device-pending or skip honestly.
4. **Privacy Inspector (Release C).** Combine EXIF GPS, screenshot facts (links, OTP flag), chat copies into a per-item risk view in share/details. Pixel redaction export needs bitmap drawing + MediaStore write and a device; implement only if it can be honest and tested, else document.
5. **Release D items:** Gallery Time Machine monthly growth (pure, from MediaStore dates) + local snapshots; SIFT Radar opt-in new-clutter detection (pure + DataStore; notifications need device); Gallery Wrapped recap (pure stats + Compose; image export needs device); design tokens/reduced motion; accessibility pass (weekly ring semantics, TalkBack labels, large fonts, landscape/tablet); Baseline Profiles/Macrobenchmark when a device exists.
6. **Release E:** build synthetic OCR + duplicate evaluation fixtures (image files), record confusion matrix and precision/recall; device validation matrix; signed release with owner keystore; Play submission using `docs/PLAY_LISTING_DRAFT.md`, `docs/DATA_SAFETY_DRAFT.md`, `docs/RELEASE_CHECKLIST.md`.
7. **Device verification (blocked):** all UI sheets (Autopilot, Screenshot inbox, Settings), lock first frame, MediaStore trash/restore, real-file digest read/revalidation, OCR + facts indexing, album-save lock, 4K share remux, voice, sensors, widget.

## Commands

```
./gradlew.bat :app:compileDebugKotlin :app:testDebugUnitTest :app:lintDebug :app:assembleDebug :app:assembleDebugAndroidTest :app:assembleRelease --console=plain
```
Test report XML: `app/build/test-results/testDebugUnitTest/*.xml`; lint text: `app/build/intermediates/lint_intermediate_text_report/debug/lintReportDebug/lint-results-debug.txt`.

Note: full check set can take >2 minutes; run in background to a log file when needed.

## Rules to keep

- Update `docs/PROJECT_STATE.md`, `TEST_RESULTS.md`, `KNOWN_ISSUES.md`, `DECISION_LOG.md`, `NEXT_TASK.md` after meaningful milestones.
- Never fake ML, never report estimates as verified reclaimed storage, never trash automatically, keep protection enforced in both planning and execution/review.
- No destructive DB migrations; add tables/columns with defaults and tests.
- Do not commit/keep secrets; `keystore.properties`, `.jks`, `local.properties`, build outputs are gitignored.
