# Sift — Test Results

## Final run — 2026-12-26 (third continuation: offline search + smart collections)

Environment: Windows, JDK 25.0.1, Gradle wrapper 9.4.1, no device/emulator.

Command (run in background with log, exit code 0):
```
./gradlew.bat :app:compileDebugKotlin :app:testDebugUnitTest :app:lintDebug :app:assembleDebug :app:assembleDebugAndroidTest :app:assembleRelease --console=plain
```

| Check | Result |
|---|---|
| `compileDebugKotlin` | Passed |
| `testDebugUnitTest` | **Passed — 15 suites, 102 tests, 0 failures, 0 errors, 0 skipped** |
| `lintDebug` | **Passed — 0 errors, 22 warnings (dependency version notices only), 1 hint** |
| `assembleDebug` | Passed (4 ABI splits) |
| `assembleDebugAndroidTest` | Passed (compile/package only; not executed) |
| `assembleRelease` | Passed (unsigned; no `keystore.properties`) |

APK sizes were not re-measured this run.

### Unit test breakdown

| Suite | Tests | Failures |
|---|---|---|
| `MissionClassifierTest` | 7 | 0 |
| `PerceptualHashAndQualityTest` | 5 | 0 |
| `AlbumSanitizerTest` | 3 | 0 |
| `BestShotEngineTest` | 4 | 0 |
| `CleanupSimulatorTest` | 3 | 0 |
| `ExactDuplicateFinderTest` | 8 | 0 |
| `FollowUpsLogicTest` | 9 | 0 |
| `FormattersTest` | 3 | 0 |
| `GallerySearchTest` (new) | 8 | 0 |
| `NewFeaturesLogicTest` | 8 | 0 |
| `PerformanceFixtureTest` | 1 | 0 |
| `ScreenshotExtractorTest` | 7 | 0 |
| `StorageAutopilotTest` | 6 | 0 |
| `TriageSessionEngineTest` | 6 | 0 |
| `SiftViewModelTest` (+3 new) | 24 | 0 |
| **Total** | **102** | **0** |

### New test coverage in this phase

- **GallerySearchTest (8):**
  - Parser relative dates: `last month` / `this month` (calendar), `last week` / `this week` (Monday-based), `last 7 days`, `today`, `yesterday`, `last year`; size (`over 5 mb`, `under 1 mb`, `above 1.5 gb`), duration (`longer than 1 min`, `under 30 seconds`), kind (photo/video/screenshot), descriptions/chips.
  - Parser absolute dates: `before dec 2024`, `in 2025`, `after 2024`, `since dec 2024`, ISO date `on 2025-03-01`, day-month-year `before 5 dec 2024`, combined `photos in 2025 before dec 2025`; categories and quality/decision keywords.
  - Parser key/value and text: `folder:"WhatsApp Images"`, `in folder Camera`, `camera:"Google Pixel"`, quoted phrase, `largest/oldest/newest first`, bare `may` stays text, empty query detection.
  - Engine text: facts (merchant `swiggy`, URL path, reference code `utr123456`), file name `beach`, screenshots kind, folder filter, no-match returns empty, empty query returns nothing.
  - Engine filters: kind, strict size and duration limits, before/after/in year, on-this-day (same month/day, earlier year only), heavy files, under-size in month.
  - Engine filters: screenshot categories (receipt/OTP/notes), blurry, duplicates (exact groups), similar (cluster members), kept/favorites/binned/unsorted counts, camera map (and empty map yields none).
  - Engine combos: AND across filters, newest default order, largest-first order with ties, oldest-first, committed-trash exclusion.
  - Empty query safety and chip output.
- **SiftViewModelTest (3 new):**
  - Search flow: open search → `blurry photos over 5 mb` returns the blurry 8 MB photo with chips → save collection with name → count is 1 → duplicate save rejected → empty query rejected → `last month` returns November photo → reopen saved collection restores query and result → delete removes collection and counts.
  - Camera search: `camera:pixel` returns the Pixel item, `camera:samsung` the Samsung item, `camera:iphone` nothing; EXIF read exactly once per candidate (3 reads total, no re-reads), `searchIsCheckingCamera` false at the end.
  - Search deck: `photos` excludes the video; `openSearchResultsInDeck` closes the sheet, opens the deck with `MissionType.SEARCH_RESULTS` and the exact result IDs; no decisions made automatically; swipe works; video not in deck; `closeFocusedStudio` closes.
- Earlier phases (unchanged): exact duplicates, screenshot inbox/extractor, best shot, simulator/saved plans, backup v1/v2, weekly stats, album-save deck lock, verified-copy revalidation, 4,000-item synthetic fixture.

### Merged manifest

No manifest change in this phase. `INTERNET` and `ACCESS_NETWORK_STATE` remain removed (`tools:node="remove"`), verified by the CI step and previous merged-manifest inspection.

## Previous run — 2026-12-26 (second continuation)

14 suites, 91 tests, 0 failures; lint 0 errors, 22 warnings, 1 hint; all build tasks passed.

## Previous run — 2026-12-26 (first continuation)

9 suites, 61 tests, 0 failures; lint 0 errors, 22 warnings, 1 hint; all build tasks passed.

## Baseline run — 2026-12-26 (before changes)

8 suites, 55 tests, 0 failures; lint 0 errors, 22 warnings, 1 hint.

## Not run (blocked)

- `connectedDebugAndroidTest` / instrumented Compose tests: no emulator or device.
- Manual device tests: Search sheet UI/IME/back, camera EXIF scan timing on large libraries, all earlier sheets, lock first frame, TalkBack, trash/restore, partial access, share/remux, OCR fixtures, real-file digest reads, voice, sensors, widget, album copy.
- Macrobenchmarks / Baseline Profiles: no device.
- ML quality evaluation dataset (OCR confusion matrix, duplicate precision/recall): not built.
