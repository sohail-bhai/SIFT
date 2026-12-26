# Sift — Performance Baseline

**Status: no runtime performance measurements exist.** No device or emulator is available in this environment, and no synthetic fixture galleries were run. The numbers below are build artifacts and static complexity analysis only. Do not treat them as phone performance results.

## Measured (build-time only, 2026-12-26)

| Metric | Value | Context |
|---|---|---|
| Debug APK size (arm64-v8a) | 39 MB | `app-arm64-v8a-debug.apk` |
| Debug APK size (armeabi-v7a) | 35 MB | ABI split |
| Release APK size (unsigned, arm64-v8a) | 15 MB | R8 minify + resource shrink |
| Release APK size (unsigned, armeabi-v7a) | 11 MB | ABI split |
| Release APK size (unsigned, x86 / x86_64) | 16 MB / 16 MB | ABI split |
| Incremental build (compile + unit tests, warm) | ~46 s | Gradle 9.4.1, JDK 25 |
| Lint + APK tasks (warm) | 2 min 25 s | Includes debug, androidTest compile, release |
| Unit tests | 61 tests, 0 failures | 9 suites, JVM |

APK size is dominated by bundled ML Kit text recognition and Media3/Compose libraries. No Baseline Profile is configured.

## Static characteristics of the current code (not measurements)

- **Gallery load:** single MediaStore query per collection (images, videos), one pass over cursor; `O(N log N)` sort.
- **Derived snapshot:** similar clustering is band-indexed (`HashBandKey` / `AspectBandKey`, 4 × 16-bit bands) instead of full pairwise comparison for same-resolution and resized-forward passes; chronological burst pass still compares within a 15-minute window per candidate. Missions/months/folders/breakdown/plan are linear passes. Recomputed on `Dispatchers.Default`; stale results discarded by identity checks; recompute coalesced through a cancellable job.
- **Autopilot planner:** one pass over N items plus cluster membership; sorting `O(C log C)` over candidates; runs inside the derived snapshot.
- **Analysis:** incremental cache keyed by `(mediaId, dateModifiedSec)`; thumbnails downsampled to 96 px; OCR image downsampled to max side 1024 px; SQLite writes batched every 64 items; 8 ms yield between batches. No WorkManager deferral for battery/thermal yet. Cache rows for deleted media are not pruned yet.
- **UI:** `LazyColumn`/`LazyRow` lists, Coil for thumbnails, Compose derived snapshots precomputed off the main thread. No paging. No Compose recomposition tracing yet.
- **Known unbounded/bounded concerns:** analysis runs for every missing item in one flow (cancellable); no explicit concurrency limit because analysis is sequential; OCR model loaded lazily once.

## Targets for the first real benchmark pass (aspirational, not achieved)

Documented mid-range reference device, fixture galleries 100 / 1,000 / 10,000 / 50,000 items:
- First usable screen < 2 s; cached interaction < 100 ms; cached search < 300 ms; smooth 60 FPS scrolling/deck.
- No full-gallery rescan for unchanged media; no full-resolution bitmap loads; no quadratic similarity scan; no ANR during analysis.
- Measure cold/warm start, MediaStore query time, incremental update time, analysis throughput (items/s), peak memory, cache DB size, swipe latency, battery impact. Use Macrobenchmark + Baseline Profiles after the device is available.

## Next measurement task

When a device/emulator is available: create synthetic fixture galleries with generated images/videos, install the release build, and record `docs/PERFORMANCE_BASELINE.md` "After" section for startup, analysis throughput, clustering time, search (when built), peak memory and frame timings. Record before/after for any optimization.
