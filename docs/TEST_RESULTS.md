# Sift — Test Results

## Release B.1 Safety Recovery run — 2026-12-27

Environment: Windows, JDK 25.0.1, Gradle wrapper 9.4.1. Base `585cc6b`.

Command:
```
./gradlew.bat :app:compileDebugKotlin :app:testDebugUnitTest :app:lintDebug :app:assembleDebug :app:assembleDebugAndroidTest :app:assembleRelease --console=plain
```

| Check | Result |
|---|---|
| `compileDebugKotlin` | Passed |
| `testDebugUnitTest` | **Passed — 18 suites, 140 tests, 0 failures, 0 errors, 0 skipped** |
| `lintDebug` | **Passed — 0 errors, 22 warnings, 1 hint** |
| `assembleDebug` | Passed (4 ABI splits) |
| `assembleDebugAndroidTest` | Passed (compiled/packaged) |
| `connectedDebugAndroidTest` | **Passed — 8 tests, 0 failed, 0 skipped on Android 15 (API 35) emulator** |
| `assembleRelease` | Passed (unsigned; no `keystore.properties`) |

Suite deltas: `ReleaseB1SafetyTest` new (13); `SiftViewModelTest` 28 → 36 (8 new); existing suites unchanged. All 119 pre-B.1 tests remain and pass. New instrumentation suite `SafetyInstrumentedTest` has 4 tests (migrations v1→v8 and v7→v8, pending-batch round-trip, share-cache cleanup); all 8 instrumentation tests (4 existing + 4 new) passed on the dedicated Android 35 emulator. Manual checklist rows remain pending in `docs/DEVICE_TEST_PLAN.md`.

Safety coverage details are in `docs/RELEASE_B1_SAFETY_RECOVERY.md` and `docs/REGRESSION_MATRIX.md`.

## Previous run — 2026-12-27 (fourth continuation: Release C completion, Release D on JVM, Release E fixtures)

Environment: Windows, JDK 25.0.1, Gradle wrapper 9.4.1, no device/emulator.

Command (run in background with log, exit code 0, 2 m 51 s):
```
./gradlew.bat :app:compileDebugKotlin :app:testDebugUnitTest :app:lintDebug :app:assembleDebug :app:assembleDebugAndroidTest :app:assembleRelease --console=plain
```

| Check | Result |
|---|---|
| `compileDebugKotlin` | Passed |
| `testDebugUnitTest` | **Passed — 17 suites, 119 tests, 0 failures, 0 errors, 0 skipped** |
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
| `GallerySearchTest` | 8 | 0 |
| `NewFeaturesLogicTest` | 8 | 0 |
| `PerformanceFixtureTest` | 1 | 0 |
| `ReleaseCDLogicTest` (new) | 10 | 0 |
| `ReleaseEEvaluationTest` (new) | 3 | 0 |
| `ScreenshotExtractorTest` | 7 | 0 |
| `StorageAutopilotTest` | 6 | 0 |
| `TriageSessionEngineTest` | 6 | 0 |
| `SiftViewModelTest` (+4 new) | 28 | 0 |
| **Total** | **119** | **0** |

### New test coverage in this phase

- **ReleaseCDLogicTest (10):**
  - Preference model: fewer than 5 signals yields an empty profile; kept-only folders get no positive weight; normalization to 1.0; summary text; old signals decay (60-day-old folder weight below 0.1); categories (video, OTP screenshot, chat, camera); 10-point bonus cap; Quick Sprint order unchanged without a profile, reordered with one.
  - Video intelligence: screen recording, 4K, heavy, long, old, chat and short-clip flags; photos yield empty facts.
  - Privacy Inspector: HIGH for GPS or OTP flag; MEDIUM for links/payments/chat copy with finding titles and summary; LOW for camera-model-only and empty signals; video note present.
  - Gallery Time Machine: monthly added counts/bytes, growth (including negative month), cumulative totals, current-month flag, busiest month, average, total bytes; snapshot merge/replace, `hasSameSnapshot`, snapshot count/first month, malformed month key, empty input; note wording.
  - Clutter Radar: disabled, unset baseline, new-only unsorted filtering (old, future and decided items excluded), new/clutter byte totals, bucket order, newest timestamp.
  - Gallery Wrapped: year filter, protected and committed-trash exclusion, kept/favorite/binned counts, sorted bytes, top folder, busiest month, weekly stats, highlights, empty recap.
- **ReleaseEEvaluationTest (3):**
  - Six hand-written screenshot texts across OTP / receipt / notes / meme: per-class precision and recall = 1.0 and full accuracy.
  - Payment fixture extraction: merchant `Amazon`, amount `₹1299`, reference code, ISO date, encoded facts without OTP flag.
  - Seven synthetic items with known digests: two groups, pairwise duplicate precision and recall = 1.0. Fixture-only proof of logic, not real-world accuracy.
- **SiftViewModelTest (4 new, 28 total):**
  - Learned ordering: empty while disabled; after 5 bin swipes in folder “Chats” enabling the setting produces weights with “Chats” and a summary; reset clears the profile and summary while keeping the log.
  - Radar: disabled by default; enabling sets a baseline with no news; a new screenshot after the baseline yields 1 new/clutter item with a “New screenshots” bucket; “Mark seen” clears the report.
  - Privacy in details: GPS EXIF photo reports HIGH risk with a GPS finding; screenshot with stored link + merchant facts reports MEDIUM with link and payment findings; closing clears the report.
  - Backup v3: saved smart collection appears in the exported JSON (version 3), deleting it empties the list, importing the JSON restores name and query.
- **FollowUpsLogicTest (updated):** backup round-trip now checks version 3, new settings (preference learning/reset, radar enabled/baseline) and smart collections; v1 import still checked.
- Earlier suites unchanged: search/smart collections, exact duplicates, screenshot inbox/extractor, best shot, simulator/saved plans, backup v1/v2, weekly stats, album-save deck lock, verified-copy revalidation, 4,000-item synthetic fixture.

### Merged manifest

No manifest change in this phase. `INTERNET` and `ACCESS_NETWORK_STATE` remain removed (`tools:node="remove"`).

## Previous run — 2026-12-26 (third continuation)

15 suites, 102 tests, 0 failures; lint 0 errors, 22 warnings, 1 hint; all build tasks passed.

## Previous run — 2026-12-26 (second continuation)

14 suites, 91 tests, 0 failures; lint 0 errors, 22 warnings, 1 hint; all build tasks passed.

## Previous run — 2026-12-26 (first continuation)

9 suites, 61 tests, 0 failures; lint 0 errors, 22 warnings, 1 hint; all build tasks passed.

## Baseline run — 2026-12-26 (before changes)

8 suites, 55 tests, 0 failures; lint 0 errors, 22 warnings, 1 hint.

## Not run (blocked)

- `connectedDebugAndroidTest` / instrumented Compose tests: no emulator or device.
- Manual device tests: Time Machine/Wrapped sheets, Home cards (Radar/Time Machine/Wrapped), Settings personalization + radar section, details Privacy check, Video signals row, share privacy line, all earlier sheets, lock first frame, TalkBack, trash/restore, partial access, share/remux, OCR fixtures, real-file digest reads, voice, sensors, widget, album copy.
- Macrobenchmarks / Baseline Profiles: no device.
- Real-world ML evaluation (synthetic fixtures exist; real evaluation set not built).
