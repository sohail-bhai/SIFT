# Sift — Testing Strategy

## Release B.1 invariants (implemented)

- Protected media/folders never reach destructive execution: `DeletionGuard` pre-request and post-confirmation tests plus ViewModel regression tests.
- Required retained copies survive: global-keeper planner tests, `filterStillSafe` fact/deletion-set tests, guard retention/fresh-digest tests, missing-copy ViewModel test.
- Failed verification is never reported as success: accounting rules and Phone Trash/incomplete-verification ViewModel tests.
- Unknown privacy inspection stays unknown: coverage/null-risk tests for video, unsupported formats and failed EXIF.
- Protected folders cannot leak into Wrapped/Radar/plans while browsing stays visible.
- Interrupted operations recover safely: persisted retention/free-space round-trip and post-confirmation guard tests.
- Existing data survives migrations: instrumentation v1→v8 and v7→v8 tests (compiled; runtime in `docs/DEVICE_TEST_PLAN.md`).
- Synthetic fixtures only for destructive tests; no personal gallery testing.

## Current state

- **JVM unit tests (9 suites, 61 tests, all passing):** pure logic only.
  - `MissionClassifierTest` — missions, filters, storage breakdown, summaries.
  - `PerceptualHashAndQualityTest` — dHash, band-indexed duplicate detection (same-resolution, resized, large libraries), quality flags.
  - `AlbumSanitizerTest` — album name rules and presets.
  - `FollowUpsLogicTest` — metadata strippers, backup codec, large duplicate matches.
  - `FormatterTest` — byte/date/duration formatting.
  - `NewFeaturesLogicTest` — voice parser (negation, ambiguity), batch undo outside deck, quick-sprint score/deck parity, classifier, swipe math, streak stats, forwarded-copy detection.
  - `StorageAutopilotTest` (new) — receipt/OTP separation and mission safety; hard protection and protected folders; receipts/documents/unknown/decided exclusions; retained copy + no double counting; target selection, honest shortfall, mode gates, category exclusion; plan revalidation.
  - `TriageSessionEngineTest` — immutable session transitions, undo, cluster picks, restore.
  - `SiftViewModelTest` — workflows with fakes: load, swipe, undo, batch bin, same-folder undo, album save/undo, trash commit, restore, backup, settings, plus new Autopilot/protection review flow.
- **Instrumented tests (compiled only):** `SiftInstrumentedTest` with Compose tests for onboarding, settings search/backup, bin confirm; no emulator available.
- **Lint:** 0 errors, 22 warnings (dependency/targetSdk notices + minor hints).
- **Not run:** connected tests, device tests, macrobenchmarks, ML quality evaluation.

## Test fixtures and safety rules

- Never use the owner's personal photos for destructive tests. Use synthetic fixtures on a dedicated emulator/device profile with a fresh gallery.
- Fakes for `GalleryDataSource`, `TriageCoordinator`, `MediaAnalyzer`, `TriageStore`, `SettingsRepository`, `WidgetSync` live in `SiftViewModelTest.kt`.
- New `TriageStore` and `SettingsRepository` methods have default implementations so older test doubles stay compatible.

## Unit test targets per phase

| Area | Required coverage |
|---|---|
| Cleanup planner | No protected item selected; protected folder excluded; receipts/documents/unknown unanalyzed excluded; each item once; retained copy always kept; target selection + shortfall; mode gates; category exclusion; revalidation after protection/decision; empty inputs; huge lists (10k synthetic) performance sanity |
| Storage estimation | Potential vs selected vs verified bytes never conflated; verified freed bytes only after re-query |
| Duplicate classification | Byte-identical groups (planned digest engine); perceptual thresholds; black/blank images; document text differences; payment amounts; burst windows; aspect buckets |
| Screenshot classification | OTP vs receipt vs bank debit vs notes vs memes vs empty; Indian formats (₹, INR, UPI, UTR, GPay/PhonePe/Paytm, IRCTC PNR); expiry/date extraction (planned) |
| OCR parsing | Amounts, dates, merchants, URLs, PNR; do not store OTP values in index (planned) |
| Protection | Hard always wins; removing protection requires explicit action; delivery contracts for Android favorite/date-range rules (planned) |
| Undo | Swipe/batch/cluster/same-folder/restore-all/album; undo cannot touch newer unrelated decisions; stats/log compensation on undo and reset |
| State/analysis | Stale analysis cannot overwrite decisions; cache reuse when `dateModifiedSec` matches; cache invalidation on change; migration v1→v4 leaves user decisions intact |
| Operation recovery | Pending trash batch survives process death; cancelled prompt never reported as success; partial legacy delete refreshes truth |
| Backup/serialization | Round-trip settings + decisions; v2 with protected IDs/folders (planned); invalid JSON rejected without touching data |
| Forecast/time machine | Requires recorded snapshots; no fabricated history (planned) |
| Preference learning | Insufficient examples → no effect; undo decays signal; reset clears; never bypasses protection (planned) |

## Property / invariant tests

- Protected (hard) media never appears in `CleanupPlan.selectedItems` and is filtered out again by `filterStillSafe` before review.
- No media ID appears twice in a plan.
- Each similar cluster keeps at least one retained copy outside candidates.
- `selectedBytes <= potentialBytes`; `shortfallBytes == max(0, requested - selectedBytes)`.
- Estimated bytes are never reported as confirmed reclaimed space.
- Cancelled trash confirmation never writes `COMMITTED_TRASH`.
- Unknown classification stays distinct from low quality/protection level.
- Partial media access is never presented as full coverage ("Limited photo selection active" banner).

## Instrumented/device test plan

Use a dedicated test device/emulator with fixture media pushed via adb:

1. Permission onboarding: deny, partial selection (Android 14+), full access, revoke in Settings and return.
2. App lock: enable without device lock (must refuse), enable with PIN/biometric, rotation, background/foreground with 0/1/5 min grace, TalkBack cannot focus unlocked content, Recents/screenshot blocked when enabled.
3. Swipe deck: gesture thresholds, corner flicks, undo race mid-animation, filter with zero matches, voice and shake ignored under sheets/lock/Autopilot.
4. Trash lifecycle: stage → Bin → Android Trash prompt → cancel (nothing changes) → confirm → process kill during prompt → relaunch → confirm; restore; permanent delete confirm.
5. MediaStore: delete from another app, move/rename, multiple volumes, remove SD card, API 29 legacy delete, API 26–28 write permission.
6. Share: JPEG with GPS/XMP/thumbnail/motion photo, PNG, GIF, WebP, HEIC, 4K high-bitrate video with location; verify clean copy plays and has no metadata; clean-copy failure shares nothing.
7. Album save: successful copy, already-in-album skip, undo deletes copies, partial failure banner, cover persistence after restart, save during swipe race.
8. Screenshot OCR fixtures: OTP, UPI receipt, bank SMS, invoice, IRCTC ticket, timetable, meme, document; verify category, OTP mission only contains OTP, Autopilot never offers receipts.
9. Storage Autopilot: target chips, modes, excluded categories, protected folders/items, shortfall warning, review deck contents, nothing trashed automatically.
10. Widget: counts, quick sprint deep link, locked state hides counts.
11. Offline check: verify merged manifest has no `INTERNET`/`ACCESS_NETWORK_STATE`; use airplane mode for full flows; verify on-device speech unavailable path shows honest error.
12. Accessibility: TalkBack, large font, reduced motion (planned), landscape/tablet.

## CI plan (`.github/workflows/android.yml`)

On push/PR: set up JDK 17, validate Gradle wrapper, run `:app:testDebugUnitTest`, `:app:lintDebug`, `:app:assembleDebug`, upload test/lint reports, and check merged debug manifest for forbidden network permissions. Connected tests stay opt-in on a dedicated runner.

## ML quality evaluation (planned)

Create synthetic/owned fixture sets; report duplicate precision/recall, similarity false-positive rate, screenshot confusion matrix, best-shot ranking sanity, OCR extraction accuracy, protected-category false negatives, model latency/memory/APK contribution. No accuracy claims until reproducible numbers exist.
