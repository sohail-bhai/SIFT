# Sift — Test Results

## Final run — 2026-12-26 (second continuation, after all changes in this phase)

Environment: Windows, JDK 25.0.1, Gradle wrapper 9.4.1, no device/emulator.

Command (run in background with log, exit code 0):
```
./gradlew.bat :app:compileDebugKotlin :app:testDebugUnitTest :app:lintDebug :app:assembleDebug :app:assembleDebugAndroidTest :app:assembleRelease --console=plain
```

| Check | Result |
|---|---|
| `compileDebugKotlin` | Passed |
| `testDebugUnitTest` | **Passed — 14 suites, 91 tests, 0 failures, 0 errors, 0 skipped** |
| `lintDebug` | **Passed — 0 errors, 22 warnings (dependency version notices), 1 hint** |
| `assembleDebug` | Passed (4 ABI splits: arm64-v8a, armeabi-v7a, x86, x86_64) |
| `assembleDebugAndroidTest` | Passed (compile/package only; not executed) |
| `assembleRelease` | Passed (unsigned; no `keystore.properties`) |

APK sizes were not re-measured this phase beyond the build succeeding; the previous phase recorded debug arm64-v8a 39 MB and unsigned release arm64-v8a 15 MB.

### Unit test breakdown

| Suite | Tests | Failures |
|---|---|---|
| `MissionClassifierTest` | 7 | 0 |
| `PerceptualHashAndQualityTest` | 5 | 0 |
| `AlbumSanitizerTest` | 3 | 0 |
| `BestShotEngineTest` (new) | 4 | 0 |
| `CleanupSimulatorTest` (new) | 3 | 0 |
| `ExactDuplicateFinderTest` (new) | 8 | 0 |
| `FollowUpsLogicTest` (+1: backup v1 compatibility) | 9 | 0 |
| `FormattersTest` | 3 | 0 |
| `NewFeaturesLogicTest` | 8 | 0 |
| `PerformanceFixtureTest` (new) | 1 | 0 |
| `ScreenshotExtractorTest` (new) | 7 | 0 |
| `StorageAutopilotTest` | 6 | 0 |
| `TriageSessionEngineTest` | 6 | 0 |
| `SiftViewModelTest` (+6 new) | 21 | 0 |
| **Total** | **91** | **0** |

### New test coverage in this phase

- **ExactDuplicateFinderTest (8):** identical files grouped with oldest first; same-size different content not grouped; prefix/suffix probe collision separated by full SHA-256; cached digests reused with zero byte reads; size cap skips large files; `groupsFromDigests` ignores stale rows and needs two members; planner proposes verified copies with keeper retained, protection respected, KEPT copy becomes keeper, category exclusion; `filterStillSafe` drops verified candidates on digest change or missing keeper; receipt copies never enter plans.
- **ScreenshotExtractorTest (7):** Indian payment text (date, ₹ amount, merchant, UTR); locale-dependent numeric dates and month-name formats; expiry detection + expired/upcoming sections (boarding pass PNR); OTP digits never stored (only boolean flag) and codec round trip; URL trimming; facts codec round trip; inbox sections, video and non-screenshot exclusion.
- **BestShotEngineTest (4):** sharp, well-exposed, unclipped photo wins with explanations; original beats chat copy; multiple distinct suggestions and zero score for unanalyzed; clipping ratio measurement and two-arg compatibility.
- **CleanupSimulatorTest (3):** 5 options with no per-option double counting, Camera-protected option excludes Camera, all-safe option reports full potential; protection enforced in every option; saved plan revalidation drops protected/decided/vanished items and reports honest shortfall.
- **PerformanceFixtureTest (1):** 4,000 synthetic items through clustering, missions, exact grouping, planner and simulator on the JVM; checks no duplicate selection and protection. **Correctness/fixture sanity only — not a device timing benchmark.**
- **SiftViewModelTest (6 new):** weekly stats across swipe → undo → restore → reset → commit trash → reset (fake store now mirrors SQLite log rules); deck swipe ignored while an album save is gated; verified identical copies enter plan, deck opens, changed SHA-256 drops the candidate; backup v2 contains protected IDs/folders and import adds protection; screenshot facts build inbox and clear; saved plan save/load/revalidate/delete.
- **FollowUpsLogicTest:** backup v2 round trip with protected folders, screenshot-index flag and protected IDs; version 1 JSON still decodes with defaults.

### Merged manifest

No manifest change this phase. `INTERNET` and `ACCESS_NETWORK_STATE` remain removed (`tools:node="remove"`), verified by the CI step and previous merged-manifest inspection.

## Previous run — 2026-12-26 (first continuation)

9 suites, 61 tests, 0 failures; lint 0 errors, 22 warnings, 1 hint; all build tasks passed.

## Baseline run — 2026-12-26 (before changes)

8 suites, 55 tests, 0 failures; lint 0 errors, 22 warnings, 1 hint.

## Not run (blocked)

- `connectedDebugAndroidTest` / instrumented Compose tests: no emulator or device.
- Manual device tests (new sheets were never viewed; lock first frame, TalkBack, trash/restore, partial access, share/remux, OCR fixtures, real-file digest reads, voice, sensors, widget, album copy).
- Macrobenchmarks / Baseline Profiles: no device.
- ML quality evaluation dataset (OCR confusion matrix, duplicate precision/recall on image fixtures): not built.
