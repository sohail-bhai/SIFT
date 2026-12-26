# Sift — Next Task (continuation prompt)

You are continuing development of Sift (offline Android gallery manager, package `com.sohail.sift`, repo `F:\sohail\IMAGE SORTER`, GitHub `sohail-bhai/SIFT`, branch `main`). Read this file, then `docs/PROJECT_STATE.md`, `docs/KNOWN_ISSUES.md`, `docs/IMPLEMENTATION_ROADMAP.md`, `docs/ARCHITECTURE.md`, and `docs/DECISION_LOG.md` before changing code. Do not push to GitHub without owner approval. Keep the app 100% offline (no INTERNET/ACCESS_NETWORK_STATE). No device/emulator is available; never claim runtime behavior without measurement.

## Current state

- Last verified: `./gradlew.bat :app:compileDebugKotlin :app:testDebugUnitTest :app:lintDebug :app:assembleDebug :app:assembleDebugAndroidTest :app:assembleRelease --console=plain` → see `docs/TEST_RESULTS.md` (15 suites, 102 tests, 0 failures; lint 0 errors, 22 warnings, 1 hint).
- Schema v6. Offline deterministic search + saved smart collections are done (JVM-tested, device UI never viewed):
  - `domain/GallerySearch.kt`: `SearchQueryParser` (dates: relative periods/last N/today/yesterday/on this day/years/months/ISO/before/after/since; type; size; duration; folder; screenshot category; quality blurry/duplicate/similar/heavy; decisions unsorted/kept/favorite/binned; camera; sort; quoted phrases), `GallerySearchEngine.search` (uses MediaItem + MediaInsight + ScreenshotFacts + clusters + exact groups + optional camera map; no raw OCR text), `SmartCollection`.
  - `SiftViewModel`: search state/actions (`setSearchOpen`, `updateSearchQuery`, `openSmartCollection`, `saveCurrentSearchAsCollection`, `deleteSmartCollection`, `openSearchResultsInDeck` with `MissionType.SEARCH_RESULTS`), smart collection counts, on-demand EXIF camera reads (cached per library load).
  - `ui/screens/SearchSheet.kt`, Home search icon, `MainActivity` wiring and back handling; SQLite `smart_collections` table (v6).
- Earlier milestones: exact SHA-256 duplicates, Screenshot inbox (opt-in facts), Cleanup Simulator + saved plans, Best Shot ranking, backup v2, analysis versioning/cache pruning, `FLAG_SECURE` in `onCreate`, deck lock during album save.

## Exact next tasks (in order, pick highest value)

1. **Preference learning (Release C, optional; must be viewable, resettable and disable-able).** Pure time-decayed folder/category/bucket preference model used only to order review suggestions (Quick Sprint / mission ordering); never bypasses protection or decisions; off by default; DataStore flag; settings UI + reset; JVM tests.
2. **Video intelligence (Release C).** Metadata-based classifier (size, duration, screen recording, chat video, 4K/heavy flags) with tests. Keyframe sampling/trim export need MediaMetadataRetriever/MediaMuxer and a device — keep as documented device-pending or skip honestly.
3. **Privacy Inspector (Release C).** Combine EXIF GPS, screenshot facts (links, OTP flag), chat copies into a per-item risk view in share/details. Pixel redaction export needs bitmap drawing + MediaStore write and a device; implement only if it can be honest and tested, else document.
4. **Release D items:** Gallery Time Machine monthly growth (pure, from MediaStore dates) + local snapshots; SIFT Radar opt-in new-clutter detection (pure + DataStore; notifications need device); Gallery Wrapped recap (pure stats + Compose; image export needs device); design tokens/reduced motion; accessibility pass (weekly ring semantics, TalkBack labels, large fonts, landscape/tablet); Baseline Profiles/Macrobenchmark when a device exists.
5. **Release E:** synthetic OCR + duplicate evaluation fixtures (image files), confusion matrix and precision/recall; device validation matrix; signed release with owner keystore; Play submission using `docs/PLAY_LISTING_DRAFT.md`, `docs/DATA_SAFETY_DRAFT.md`, `docs/RELEASE_CHECKLIST.md`.
6. **Device verification (blocked):** all UI sheets (Search, Autopilot, Screenshot inbox, Settings), lock first frame, MediaStore trash/restore, real-file digest read/revalidation, OCR + facts indexing, on-demand EXIF camera search timing, album-save lock, 4K share remux, voice, sensors, widget.
7. **Possible follow-ups for search (only if the owner asks):** include smart collections in backup/restore (would be backup v3), search raw text of indexed facts improvements, or preferences ordering.

## Commands

```
./gradlew.bat :app:compileDebugKotlin :app:testDebugUnitTest :app:lintDebug :app:assembleDebug :app:assembleDebugAndroidTest :app:assembleRelease --console=plain
```
Test report XML: `app/build/test-results/testDebugUnitTest/*.xml`; lint text: `app/build/intermediates/lint_intermediate_text_report/debug/lintReportDebug/lint-results-debug.txt`.

Note: the full check set can take >2 minutes; run it in the background to a log file and poll it.

## Rules to keep

- Update `docs/PROJECT_STATE.md`, `TEST_RESULTS.md`, `KNOWN_ISSUES.md`, `DECISION_LOG.md`, `NEXT_TASK.md` after meaningful milestones.
- Never fake ML, never report estimates as verified reclaimed storage, never trash automatically, keep protection enforced in both planning and execution/review.
- No destructive DB migrations; add tables/columns with defaults and tests.
- Search/index data stays on the device; never store raw OCR text or OTP digits; smart collections stay local.
- Do not commit/keep secrets; `keystore.properties`, `.jks`, `local.properties`, build outputs are gitignored.
