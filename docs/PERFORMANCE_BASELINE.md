# Sift — Performance Baseline

**Status: no runtime (phone) performance measurements exist.** No device or emulator is available in this environment. The numbers below are build artifacts, JVM tests and static complexity analysis only. Do not treat them as phone performance results.

## Measured in this phase (build-time / JVM only, 2026-12-27)

| Metric | Value | Context |
|---|---|---|
| Unit tests | 17 suites, 119 tests, 0 failures | JVM, includes a 4,000-item synthetic fixture |
| Synthetic fixture run | Passed inside `PerformanceFixtureTest` | Correctness/anti-quadratic sanity, not a timing target |
| Lint | 0 errors, 22 warnings, 1 hint | Dependency version notices only |
| Full check command (warm, background) | ~1 m 32 s wall time for lint + assemble tasks in one run | Gradle 9.4.1, JDK 25 |

APK sizes (from the previous phase, not re-measured): debug arm64-v8a 39 MB; unsigned release arm64-v8a 15 MB. Not re-verified this phase.

## Static characteristics of the current code (not measurements)

- **Gallery load:** single MediaStore query per collection (images, videos), one pass over cursor; `O(N log N)` sort.
- **Derived snapshot:** similar clustering is band-indexed (4 × 16-bit bands) for same-resolution and resized-forward passes; chronological burst pass breaks when time gap > 15 min. Missions/months/folders/breakdown are linear. Exact duplicates come from cached digests only (`groupsFromDigests`, hash map grouping, no I/O). Planner and simulator run inside the derived snapshot on `Dispatchers.Default`; Time Machine (one pass + sort of ≤ 24 months), Radar (one pass), Wrapped (one pass) and learned ordering (only when enabled, O(1) map lookups per item) add a small constant cost. Stale results discarded by identity checks.
- **Autopilot simulator:** runs the real planner 5 times per derived snapshot (bounded, linear in items + candidates). Watch this if snapshots grow expensive on huge libraries.
- **Analysis:** incremental cache keyed by `(mediaId, dateModifiedSec, analysisVersion)`; thumbnails downsampled to 96 px; OCR image max side 1024 px; SQLite writes batched every 64 items; 8 ms yield between batches.
- **Exact digest pass:** only items whose size matches another gallery item and are ≤ 256 MB are considered. Per candidate: head/tail probe (8 KB read) then full SHA-256 only when the probe matches another candidate. Digests and probes are cached by `(size, dateModifiedSec)`; cached rows skip all reads. Batched writes every 32 digests. Large videos above the cap are skipped.
- **Screenshot facts pass (opt-in):** runs OCR again only for screenshots without stored facts when the index is enabled; facts are tiny text rows; stored in batches with insights.
- **Cache hygiene:** when access is FULL, orphan rows in `media_insights`, `exact_digests`, `screenshot_facts` are deleted in chunks of 500 from the read IDs (avoids SQLite bind limits). Partial access never prunes.
- **Offline search:** each query is one linear pass over the active in-memory items (hash-set lookups for similar/duplicate membership, date/size/kind checks, text haystack built only when text terms exist), then a sort. Smart collection counts repeat that per collection on library refresh, search open, save and delete (max 25 collections). Camera queries run one extra pre-filter pass, then read EXIF once per matching non-video item (cached per library load). Camera EXIF scan timing on a large library is unmeasured.
- **Time Machine snapshots:** one upsert per refresh only when the month's count/bytes/unsorted differ; reads are a single small table query. **Radar:** one linear pass over unsorted items when enabled (skipped when off). **Learned ordering:** decision log read limited to the last 120 days, computed once per refresh or settings change, O(signals). **Privacy check:** O(1) signals plus an O(N) scan for identical digest copies only when the details/share sheet opens.
- **UI:** `LazyColumn`/`LazyRow`, Coil thumbnails; Autopilot simulator/saved-plan sections, Screenshot inbox and Search sheet are simple scroll columns; search grid shows at most 60 tiles; no paging.
- **Known bounded concerns:** derived snapshot now also runs the simulator (5 plans); 4,000-item JVM fixture passes, but large-library timing on a phone is unmeasured. No Baseline Profile. No WorkManager deferral for analysis.

## Targets for the first real benchmark pass (aspirational, not achieved)

Documented mid-range reference device, fixture galleries 100 / 1,000 / 10,000 / 50,000 items:
- First usable screen < 2 s; cached interaction < 100 ms; smooth 60 FPS scrolling/deck.
- No full-gallery rescan for unchanged media; no full-resolution bitmap loads; no quadratic similarity scan; no ANR during analysis or digest pass.
- Measure cold/warm start, MediaStore query time, incremental update time, analysis throughput (items/s), digest pass throughput (MB/s), peak memory, cache DB size, swipe latency, battery impact. Use Macrobenchmark + Baseline Profiles after the device is available.

## Next measurement task

When a device/emulator is available: generate synthetic fixture galleries (no personal photos), install the release build, and fill a real "After" section for startup, analysis throughput, digest throughput, clustering time, planner/simulator time, peak memory and frame timings.
