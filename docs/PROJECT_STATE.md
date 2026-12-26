# Sift — Project State

Updated: 2026-12-26 (second continuation). Branch: `main`. Previous commit: `33e9679`. Remote: `origin` → https://github.com/sohail-bhai/SIFT.git. **Nothing was pushed.**

## Release group / phase

- Release group: **A — Trustworthy Foundation** (done) → **B — Signature Product** (most items done in this phase) → **C/D/E** remain planned.
- Completed in this phase (all 10 tasks from the previous `NEXT_TASK.md`, except device-only benchmark measurement):
  1. Byte-identical duplicate engine (size → head/tail probe → full SHA-256), digest cache, "Verified identical copies" plan category, planner keeper + protection, fresh-digest revalidation before review, incremental analysis wiring.
  2. Backup format v2 with protected IDs + protected folders + screenshot-index flag; v1 files still decode.
  3. `FLAG_SECURE` applied in `MainActivity.onCreate` before the first frame (startup mirror) + deck actions frozen while an album save is running.
  4. Weekly stats compensation tests (swipe, undo, restore, reset, committed trash; fake store mirrors SQLite log rules).
  5. Analysis cache hygiene: prune orphan insight/digest/facts rows when access is FULL; `analysisVersion` on insights + DB column (old rows re-analyzed once); clipping ratios added (analysis version 2).
  6. Screenshot Intelligence inbox: pure extractor (dates with locale formats, expiry/upcoming dates, amounts/currency, merchant, URLs, PNR/UTR/order/tracking refs; OTP digits never stored — boolean flag only), compact facts codec, sections (likely expired, upcoming, financial records, study material, needs review), opt-in local index setting, clearable index, inbox sheet with copy facts / protect / calendar intent / link-open confirm.
  7. Cleanup Simulator (5 hypothetical plans via the real planner, per-option comparisons) + saved plans (SQLite, revalidated on load, load/delete in Autopilot sheet).
  8. Best Shot engine: sharpness, exposure, highlight/shadow clipping, resolution, original-vs-chat-copy score with reasons, multiple suggestions, manual override via existing compare keep toggles; shown in Similar compare.
  9. Synthetic 4,000-item fixture test (JVM correctness/anti-quadratic sanity; NOT a device benchmark — real benchmark still blocked).
  10. Docs/CI polish: Play listing draft, Data Safety draft, release checklist, attribution, README/PRIVACY/CHANGELOG and all state docs updated.

## Verified build status (final run — see docs/TEST_RESULTS.md)

| Check | Result |
|---|---|
| `:app:compileDebugKotlin` | Passed |
| `:app:testDebugUnitTest` | Passed — 14 suites, 91 tests, 0 failures, 0 skipped |
| `:app:lintDebug` | Passed — 0 errors, 22 warnings (dependency version notices only), 1 hint |
| `:app:assembleDebug` | Passed (4 ABI splits) |
| `:app:assembleDebugAndroidTest` | Passed (compile only) |
| `:app:assembleRelease` | Passed (unsigned; no `keystore.properties`) |

## Active work

- None mid-edit. Next work is listed in `NEXT_TASK.md` (Release C/D items).

## Remaining work (not built yet — see IMPLEMENTATION_ROADMAP.md)

- Release C: deterministic natural-language search + metadata/OCR-fact search, smart rule-based collections, optional preference learning, video keyframe/trim intelligence, pixel-redaction privacy inspector, share-flow text/QR detection.
- Release D: Gallery Time Machine snapshots, SIFT Radar notifications/forecast, Gallery Wrapped image export, design/motion/reduced-motion pass, accessibility (TalkBack labels, ring semantics, large fonts, landscape), Baseline Profiles + Macrobenchmark on a device.
- Release E: device validation matrix, synthetic OCR/duplicate evaluation sets, signed release with owner keystore, Play submission.

## Changed / new files (this phase)

New main sources:
- `domain/ExactDuplicateFinder.kt`, `domain/BestShotEngine.kt`, `domain/ScreenshotExtractor.kt`, `domain/CleanupSimulator.kt`
- `data/local/PrivacyShieldStore.kt`, `ui/screens/ScreenshotInboxSheet.kt`

New tests:
- `domain/ExactDuplicateFinderTest.kt` (8), `domain/ScreenshotExtractorTest.kt` (7), `domain/BestShotEngineTest.kt` (4), `domain/CleanupSimulatorTest.kt` (3), `domain/PerformanceFixtureTest.kt` (1)

Modified main sources:
- `data/model/MediaInsight.kt` (clipping ratios, analysis version), `data/model/UserSettings.kt` (`screenshotIndexEnabled`)
- `data/analysis/ImageQualityAnalyzer.kt` (clipping ratios), `data/analysis/MediaAnalysisCoordinator.kt` (digests, facts, version, batching)
- `data/local/TriageRepository.kt` (schema v5: digest/facts/saved-plan tables, new insight columns, pruning, saved plans)
- `data/local/SettingsStore.kt` (screenshot-index setting), `data/media/MediaContracts.kt` (digest read, analyzer params), `data/media/MediaStoreRepository.kt` (`readExactDigest`)
- `domain/CleanupPlanner.kt` (`VERIFIED_IDENTICAL`, keeper selection, digest revalidation), `domain/BackupCodec.kt` (v2)
- `SiftApplication.kt` (privacy-shield mirror, analyzer settings), `MainActivity.kt` (onCreate `FLAG_SECURE`, new sheets/callbacks)
- `ui/viewmodel/SiftViewModel.kt` (digests/facts/inbox/simulator/saved plans, backup v2, deck lock, pruning)
- `ui/screens/AutopilotSheet.kt`, `ui/screens/HomeHubScreen.kt`, `ui/screens/SettingsSheet.kt`, `ui/screens/SimilarCompareScreen.kt`
- `ui/components` unchanged

Modified tests: `FollowUpsLogicTest.kt` (backup v2 + v1), `SiftViewModelTest.kt` (accurate log-mirroring fake store + 6 new tests: weekly stats, album-save lock, verified-identical revalidation, backup v2, inbox, saved plans).

New docs: `docs/PLAY_LISTING_DRAFT.md`, `docs/DATA_SAFETY_DRAFT.md`, `docs/RELEASE_CHECKLIST.md`, `docs/ATTRIBUTION.md`.

## Known failures / blockers

- No device or emulator: all runtime behavior (UI sheets, inbox, OCR, MediaStore trash, share, lock first frame, voice, sensors, widget, album save, digest reads on real files) unverified at runtime. All new UI has never been viewed.
- No signing keystore: release APKs unsigned.
- SDK 37 / Kotlin 2.5 unavailable: newest AndroidX versions cannot be adopted.
- No push to GitHub without owner authorization.
- Face ML, semantic embeddings, video frames: intentionally not built (no validated offline model/license; no fake ML).

## Key decisions in this phase

- Verified identical copies require full SHA-256; probe only filters candidates. Size cap 256 MB per item.
- Exact duplicate keeper: decided KEPT/FAVORITE copy first, else oldest copy; keeper is never a candidate.
- Similar-cluster keeper is never a SIMILAR_COPY candidate, but independent single-item rules may still evaluate it.
- Digest is re-read at review start; changed bytes drop the candidate from the deck.
- Screenshot index is opt-in, stores derived facts only (never raw OCR text or OTP digits), clearable.
- Saved plans store request + candidate IDs and are rebuilt/revalidated on load.
- Deck decision actions are ignored while an album save is in progress.
