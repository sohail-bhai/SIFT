# Sift — Project State

Updated: 2026-12-26 (third continuation: offline search + smart collections). Branch: `main`. Previous commit: `3da8e71`. Remote: `origin` → https://github.com/sohail-bhai/SIFT.git. **Nothing was pushed.**

## Release group / phase

- Release group: **A — Trustworthy Foundation** (done) → **B — Signature Product** (done on JVM) → **C — Intelligent Gallery** (search + smart collections done; preference learning, video intelligence, privacy inspector still planned) → **D/E** remain planned.
- Completed in this phase (task 1 of the previous `NEXT_TASK.md`):
  1. **Deterministic offline natural-language search:** pure `SearchQueryParser` + `GallerySearchEngine` in `domain/GallerySearch.kt`; supports relative/absolute dates (including `on this day`, `last N`, `before/after/since`), kind, size, duration, folder, `camera:`, screenshot categories, quality (blurry/dark, exact duplicates, similar, heavy/space hogs), decisions (unsorted/kept/favorites/binned), quoted phrases, sort (newest/oldest/largest first). Index uses MediaItem, MediaInsight, ScreenshotFacts, similar clusters, exact digest groups, decisions and an optional camera map; never raw OCR text.
  2. **Search UI + review:** `SearchSheet` (query field, example chips, parsed filter chips, result count/size, grid of first 60 results, optional collection name, Review in swipe deck, Save collection, smart collections list with counts + delete), Home search icon, MainActivity wiring, Back handling, input gate. `MissionType.SEARCH_RESULTS` opens the full result set in the swipe deck without automatic decisions.
  3. **Saved smart collections:** SQLite schema v6 `smart_collections` (name, query, created time); max 25; duplicate query rejected; auto name when blank; relative dates re-evaluate on open; counts on library refresh/search open/save/delete; delete.
  4. **On-demand EXIF camera search:** `camera:` queries read camera names only for items matching all other filters, cache per library load (including missing names), clear on refresh, show a checking message while running; stale results are discarded if the query changes.
  5. **Tests:** `GallerySearchTest` (8) and 3 new ViewModel tests (search + collections, camera EXIF reads, search deck). Total 15 suites, 102 tests.
  6. **Docs:** updated PROJECT_STATE, NEXT_TASK, TEST_RESULTS, FEATURE_REGISTRY, IMPLEMENTATION_ROADMAP, ARCHITECTURE, KNOWN_ISSUES, DECISION_LOG (D24–D30), PERFORMANCE_BASELINE, README, PRIVACY, CHANGELOG.

## Verified build status (final run — see docs/TEST_RESULTS.md)

| Check | Result |
|---|---|
| `:app:compileDebugKotlin` | Passed |
| `:app:testDebugUnitTest` | Passed — 15 suites, 102 tests, 0 failures, 0 skipped |
| `:app:lintDebug` | Passed — 0 errors, 22 warnings (dependency version notices only), 1 hint |
| `:app:assembleDebug` | Passed (4 ABI splits) |
| `:app:assembleDebugAndroidTest` | Passed (compile only) |
| `:app:assembleRelease` | Passed (unsigned; no `keystore.properties`) |

## Active work

- None mid-edit. Next work is listed in `NEXT_TASK.md`.

## Remaining work (not built yet — see IMPLEMENTATION_ROADMAP.md)

- Release C: preference learning (off by default, viewable/resettable), video intelligence (metadata classifier + keyframes/trim on device), privacy inspector (risk view + optional pixel redaction export), optional backup v3 for smart collections, semantic layer only if a validated offline model exists.
- Release D: Gallery Time Machine, SIFT Radar, Gallery Wrapped, design/motion/reduced-motion pass, accessibility, Baseline Profiles + Macrobenchmark on a device.
- Release E: device validation matrix, synthetic OCR/duplicate evaluation sets, signed release with owner keystore, Play submission.

## Changed / new files (this phase)

New main sources:
- `domain/GallerySearch.kt` (`SearchQuery`, `SearchQueryParser`, `GallerySearchEngine`, `SmartCollection`, `SearchMediaKind`, `SearchSort`)
- `ui/screens/SearchSheet.kt`

New tests:
- `domain/GallerySearchTest.kt` (8)

Modified main sources:
- `data/model/CleanupMission.kt` (`MissionType.SEARCH_RESULTS`)
- `data/analysis/MissionClassifier.kt` (filter branch for `SEARCH_RESULTS`)
- `data/local/TriageRepository.kt` (DB v6, `smart_collections` table + store methods with defaults)
- `ui/viewmodel/SiftViewModel.kt` (search state, `runSearch`, smart collections, camera EXIF cache, search deck, `MissionType.SEARCH_RESULTS` branch)
- `MainActivity.kt` (Search sheet, Back handler, input gate, Home callback)
- `ui/screens/HomeHubScreen.kt` (Search icon + `onOpenSearch`)

Modified tests:
- `ui/viewmodel/SiftViewModelTest.kt` (3 new tests; fake store smart collections; fake gallery camera map + EXIF read counter)

Modified docs: `README.md`, `PRIVACY.md`, `CHANGELOG.md`, `docs/PROJECT_STATE.md`, `docs/NEXT_TASK.md`, `docs/TEST_RESULTS.md`, `docs/FEATURE_REGISTRY.md`, `docs/IMPLEMENTATION_ROADMAP.md`, `docs/ARCHITECTURE.md`, `docs/KNOWN_ISSUES.md`, `docs/DECISION_LOG.md`, `docs/PERFORMANCE_BASELINE.md`.

## Known failures / blockers

- No device or emulator: Search sheet UI/IME/back, camera EXIF scan timing, and all earlier runtime behavior are unverified on hardware. New UI has never been viewed.
- No signing keystore: release APKs unsigned.
- SDK 37 / Kotlin 2.5 unavailable: newest AndroidX versions cannot be adopted.
- No push to GitHub without owner authorization.
- Smart collections are not in backup v2 yet.
- Face ML, semantic embeddings, video frames: intentionally not built (no validated offline model/license; no fake ML).

## Key decisions in this phase

- Search is deterministic and local only; no embeddings, no raw OCR text search (facts only).
- Relative dates use fixed calendar rules (`last month` = previous calendar month; `last week` = previous Monday..Sunday; documented in DECISION_LOG D25).
- `over`/`under` are strict comparisons (D26).
- Camera names are read from EXIF on demand for pre-filtered candidates, cached per library load (D27).
- Smart collections store raw query text in SQLite, max 25, duplicate rejected, counts recomputed (D28); not in backup v2 (D30).
- Search results open in the swipe deck as `MissionType.SEARCH_RESULTS`; existing decisions stay changeable; no automatic binning (D29).
