# Sift — Release B.1 Safety Recovery

Date: 2026-12-27. Base: `585cc6b`. Audit range: `45405b0..585cc6b`. Branch: `main`.
Scope: safety recovery only. No new product features. Offline architecture unchanged
(no `INTERNET` or `ACCESS_NETWORK_STATE`, no cloud, no fake ML).

> Runtime device verification is tracked separately in `docs/DEVICE_TEST_PLAN.md`.
> This report separates JVM/build evidence from unverified device behavior.

## Finding summary

| # | Finding | Severity | Root cause | Status |
|---|---|---|---|---|
| 1 | Final deletion did not enforce current protection/state | Critical | Commit path trusted staged state and sent URIs to the system coordinator | Corrected; unit tested |
| 2 | Global duplicate retention could be bypassed | Critical | Planners kept a keeper inside one group but single-item rules could still pick it | Corrected; unit tested |
| 3 | Failed freed-space verification reported full success | Critical | Verification fallback counted selected bytes on a null/failed query | Corrected; unit tested |
| 4 | Uninspected video could show Low Risk ("safe") | High | No coverage state; empty findings became LOW | Corrected; unit tested + UI text |
| 5 | Protected folders/IDs leaked across surfaces | High | Each surface used different protection inputs; Wrapped had IDs only | Corrected; unit tested |
| 6 | Audit defects (partial load, stale cache, process death, etc.) | High/Medium | See audit section | Corrected where in scope; others documented |

## 1. Final deletion protection

- **Severity:** Critical (data loss).
- **Evidence:** `SiftViewModel.commitStagedItemsToPhoneTrash` collected staged items from
  UI state and called `trashCoordinator.requestMoveToTrash/requestPermanentDelete` without
  re-reading protection, decisions, source identity or retained copies. Restored pending
  batches were finalized without revalidation.
- **Root cause:** Validation was split across UI planning and stale in-memory state; no
  single fail-closed gate existed at the destructive boundary.
- **Affected paths:** Bin commit, permanent delete, batch commit (`selectedIds`), restored
  pending batch after process death, restore/timestamp finalization, album/other paths that
  use staged decisions.
- **Before:** A media item protected after staging, a protected folder, a changed file
  with a reused media id, a stale decision, a missing retained copy, or an incomplete
  query could still be submitted or recorded as removed.
- **Corrected:** `domain/DeletionGuard.kt` provides pure fail-closed
  `validateBeforeRequest` and `validateAfterConfirmation`, used by the ViewModel:
  fresh gallery load (rejected when incomplete), fresh decisions, fresh protected IDs and
  folders, access level check, exact identity match (id, URI, display name, size, modified
  time, bucket, path, video flag), current decision must be `STAGED_BIN`, protected item
  or folder rejects all, concurrent operation flag, retention requirements checked
  (keeper exists, changed facts rejected, keeper not in delete set, fresh SHA-256 for
  verified-identical candidates), and whole-batch rejection on any error.
- **Files:** `domain/DeletionGuard.kt` (new), `ui/viewmodel/SiftViewModel.kt`,
  `data/local/PendingTrashStore.kt` (retentions + free-space baseline persisted).
- **Tests:** `ReleaseB1SafetyTest` (guard allow/fail-closed/changed identity/retention/
  post-confirmation) and `SiftViewModelTest` (protected item+folder final rejection,
  stale decision/changed identity, missing retained copy, incomplete verification,
  interrupted pending restore).
- **Verification:** JVM tests pass. Real MediaStore coordinator flow is device-pending.
- **Limitations:** A system trash confirmation can remove an item after a valid request;
  if post-confirmation verification cannot read the gallery, Sift records nothing and keeps
  the staged decision, then reports that verification failed. It does not claim success.

## 2. Global duplicate retention

- **Severity:** Critical (data loss).
- **Evidence:** `CleanupPlanner.build` skipped the retained copy inside the similar-cluster
  loop, but did not reserve keepers globally. The keeper could later pass through the
  single-item classifier (for example an OTP screenshot or blurry photo that happened to be
  the cluster's sharpest member) and be selected for deletion, or a keeper could be
  independently proposed by another overlapping rule. Saved plans and simulator proposals
  had the same gap.
- **Root cause:** Retention was local to one recommendation loop; there was no global
  keeper set and no shared survivor check at execution.
- **Affected paths:** Exact duplicates, similar clusters, overlapping groups, screenshot
  rules, old media, forwarded/chat media, large media, saved plans, simulator options,
  staged/trashed keepers, missing or modified keepers.
- **Before:** Retained keepers could become candidates through single-item rules; a
  keeper that was already staged did not hold back the rest of its group; `filterStillSafe`
  checked candidate identity but weaker keeper checks.
- **Corrected:** `CleanupPlanner` computes all exact and similarity keepers globally first;
  a staged/committed keeper holds back its whole group; keepers and held-back groups never
  enter any category (protection counters still evaluated honestly); single-item
  classification refuses global keepers. `filterStillSafe` checks candidate identity,
  decision, protection, keeper existence, keeper identity facts (size/modified), keeper
  decision, keeper not in the delete batch, and digests when available. Execution collects
  `RetentionRequirement`s from plan candidates, active clusters and pending batches;
  verified-identical retentions require fresh full SHA-256 of both files before the system
  request.
- **Files:** `domain/CleanupPlanner.kt`,
  `ui/viewmodel/SiftViewModel.kt`,
  `domain/DeletionGuard.kt`.
- **Tests:** `ReleaseB1SafetyTest` (keeper never enters any category, staged keeper holds
  back group, `filterStillSafe` changed candidate/keeper facts and deletion-set keeper,
  guard retention identity/fresh digests), `SiftViewModelTest` (missing retained copy
  blocks commit; verified-copy fresh SHA-256 test retained).
- **Verification:** JVM tests pass. Real-file re-hash timing is device-pending.
- **Limitations:** Fresh SHA-256 is bounded to the existing 256 MB digest cap; larger
  files never enter the verified-identical category. Existing cached fingerprints are
  never the only proof at the destructive boundary.

## 3. Storage accounting

- **Severity:** Critical (misleading safety/storage claims).
- **Evidence:** `SiftViewModel.verifyFreedBytes` treated a failed verification query as
  success and reported the entire selected size as recovered. Historical committed bytes,
  Vault stats, widgets and banners mixed staged, trashed and physically removed bytes.
- **Root cause:** One number ("reclaimed") represented several different states, and a
  null query fell through to the success branch.
- **Affected paths:** Bin commit banner, Vault/statistics storage card, widget snapshot,
  weekly stats, removal history totals, Phone Trash display.
- **Before:** Moving to Android Trash could show bytes as freed; failed verification could
  show full recovery; legacy widget snapshots with "reclaimed" were displayed as freed.
- **Corrected:** `domain/StorageAccounting.kt` defines explicit `RemovalOutcome`
  (`TRASHED`, `REMOVED_CONFIRMED`, `UNKNOWN`, `STILL_PRESENT`) and a
  `StorageAccountingSummary` separating potential, selected, staged, trashed, confirmed
  removed, unknown, still present and observed device free-space delta. SQLite v8 adds
  `removal_ledger`; old `COMMITTED_TRASH` rows backfill as `TRASHED` (never confirmed
  removed). Phone Trash shows "recoverable, not freed". Widget legacy reclaimed values are
  forced to 0 and show trashed/confirmed fields honestly. Vault shows the full breakdown
  and observed delta only when a before/after filesystem reading is available. Failure to
  verify records `UNKNOWN`/nothing and never reports success.
- **Files:** `domain/StorageAccounting.kt` (new),
  `data/local/TriageRepository.kt` (DB v8 migration/backfill + ledger API),
  `data/local/PendingTrashStore.kt` (`freeSpaceBeforeBytes`),
  `data/local/WidgetSnapshotStore.kt`, `widget/SiftWidget.kt`,
  `ui/viewmodel/SiftViewModel.kt`, `ui/screens/VaultAndStatsScreen.kt`,
  `ui/screens/HomeHubScreen.kt`, `ui/screens/AutopilotSheet.kt`,
  `ui/screens/WrappedSheet.kt`, `data/media/MediaContracts.kt`,
  `data/media/MediaStoreRepository.kt`.
- **Tests:** `ReleaseB1SafetyTest` (failed verification never confirmed,
  ledger merge/observed delta), `SiftViewModelTest` (Phone Trash recorded `TRASHED`, never
  shown as freed; incomplete verification records nothing; legacy stats test updated
  without weakening).
- **Verification:** JVM tests pass. v7→v8 and v1→v8 migration, pending-batch round-trip and
  share-cache cleanup instrumentation tests pass on an Android 15 (API 35) emulator
  (`connectedDebugAndroidTest`: 8 tests, 0 failures).
- **Limitations:** Observed filesystem free-space delta is a device observation, not exact
  per-file proof; Android Trash remains recoverable and is never counted as freed.

## 4. Privacy Inspector confidence

- **Severity:** High (false "safe" claim).
- **Evidence:** `PrivacyInspector` returned `RiskLevel.LOW` for media with no findings,
  including uninspected videos and failed/missing EXIF reads. The video note existed but
  did not prevent LOW risk. Share sheet could imply a clean result.
- **Root cause:** Risk severity and inspection completeness were one field.
- **Affected paths:** Photo details privacy card, Share options sheet, clean-share claims,
  fallback behavior.
- **Before:** Uninspected video / unsupported format / unreadable metadata could display
  Low Risk; absence of findings was described as safe.
- **Corrected:** `InspectionCoverage { COMPLETE, PARTIAL, UNAVAILABLE, FAILED, PENDING }`,
  nullable `risk`, `limitations`, `isProtected`. No findings + incomplete coverage yields
  `risk = null` (unknown), never LOW. UI displays coverage and limitations; explicitly
  says video metadata was not checked and "Treat it as unknown." Share sheet shows
  coverage/limitations and a protected-item warning. Clean-share does not claim media is
  safe when inspection is incomplete; clean video copy wording says remux may not remove
  all metadata. Share cache temporary copies are cleared on app start and capped during
  byte-strip operations (64 MB cap for byte stripping).
- **Files:** `domain/PrivacyInspector.kt`, `ui/viewmodel/SiftViewModel.kt`,
  `ui/components/PhotoDetailSheet.kt`, `ui/components/ShareOptionsSheet.kt`,
  `data/media/PrivacyShareHelper.kt`, `SiftApplication.kt`.
- **Tests:** `ReleaseB1SafetyTest` (coverage keeps uninspected media unknown),
  `ReleaseCDLogicTest` (updated privacy expectations without weakening existing risk
  checks), `SiftViewModelTest` (video unknown + failed EXIF unchecked + protected share
  warning).
- **Verification:** JVM tests pass; share cache cleanup instrumentation test passes on an
  Android 15 (API 35) emulator.
- **Limitations:** No pixel-redaction export; EXIF/metadata checks are not a full content
  scan.

## 5. Universal protection consistency

- **Severity:** High (privacy/integrity leak).
- **Evidence:** `GalleryWrapped.build` accepted protected IDs but not protected folders;
  Radar, cleanup missions, Quick Sprint, simulator, saved plans and final execution had
  different protection inputs. Sharing had no explicit protected warning.
- **Root cause:** No shared policy separated deletion protection from visibility privacy.
- **Affected paths:** Wrapped, Radar, Time Machine, Search, Smart Collections, widgets,
  home previews, cleanup recommendations, saved plans, backup/restore, sharing, final
  execution.
- **Before:** Protected folders could leak into Wrapped/Radar/plans; backup import replaced
  or dropped protection; browsing could have hidden protected items inconsistently;
  sharing did not warn for protected items.
- **Corrected:** `ProtectionPolicy` in `domain/ProtectionEngine.kt` documents and enforces
  the split: hard-protected items stay visible in legitimate browsing/search/smart
  collections/Time Machine aggregates; cleanup missions, Quick Sprint, planner, simulator,
  saved plans, Wrapped and Radar exclude/reject them; final execution rejects them; sharing
  is explicit single-item with a protected warning; backup import merges protected IDs and
  folders additively. ViewModel passes both protected IDs and settings protected folders to
  Wrapped/Radar/MissionClassifier/planners. Time Machine stays aggregate-only and keeps
  protected items in totals. Widget/home previews use honest counts.
- **Files:** `domain/ProtectionEngine.kt`, `domain/GalleryWrapped.kt`,
  `domain/ClutterRadar.kt`, `data/analysis/MissionClassifier.kt`,
  `domain/CleanupPlanner.kt`, `ui/viewmodel/SiftViewModel.kt`,
  `ui/screens/WrappedSheet.kt`, `ui/screens/AutopilotSheet.kt`,
  `ui/components/ShareOptionsSheet.kt`.
- **Tests:** `ReleaseB1SafetyTest` (Wrapped excludes protected folders/ids while browsing
  keeps them visible; Radar skips protected items/folders; cluster keeper protection),
  `SiftViewModelTest` (autopilot protection flow, backup additive folders/ids, protected
  final execution, protected share warning).
- **Verification:** JVM tests pass; UI views are device-pending.
- **Limitations:** Folder matching uses bucket name, path segment, or filename prefix, not
  volume ID. No Android favorite import.

## 6. Independent audit of `45405b0..585cc6b`

Confirmed defects resolved in B.1:

1. **Partial gallery load could prune cache and write snapshots from an incomplete list.**
   `MediaStoreRepository` now exposes `lastLoadWasIncomplete`; refresh skips insight/digest/
   facts pruning, orphan decision removal, restored-outside clearing and snapshot writes on
   a partial load. Test: `partial gallery load skips cache pruning and snapshot writes`.
2. **Stale cached rows could attach to a reused media id.** Stored insights/digests/facts
   are filtered by current size/modified-time identity (or kept when load is partial);
   stale insight/digest/screenshot facts are removed from state used by plans/search.
3. **App-lock flags were `rememberSaveable`.** Process death could restore an unlocked
   session or skip the lock gate. Session flags were moved off saveable state and the app
   waits for settings load before showing content (`hasLoadedSettings`).
4. **Background recomputation could cancel itself.** `scheduleBackgroundRecompute` now
   runs a token-controlled loop with no self-cancel; stale results are discarded.
5. **Backup import replaced protection.** Import now merges protected IDs and protected
   folders additively (test included).
6. **Widget legacy "reclaimed" totals could look like freed bytes.** Legacy snapshots are
   normalized to 0 trashed/confirmed; UI shows honest wording.
7. **Clean-share temporary cache and video claims.** Share cache is cleared on app start;
   byte-strip input is capped; video wording no longer claims full metadata removal.
8. **Phone Trash query failures could be treated as empty success.** Trash/read results now
   distinguish unreadable/partial results; verification fails closed.
9. **Restore fallback by name could pick the wrong duplicate.** Restore matches URI first,
   then only a unique name+size+bucket fallback; existing pending-batch fields are
   persisted with retentions and free-space baseline.
10. **Pending operations after process death now revalidate.** `onTrashSystemConfirmed`
    loads persisted batch and runs the same post-confirmation guard; interrupted ops
    recover safely and never record unverified success.

Reviewed and recorded as remaining limitations (not defects introduced by B.1):
MediaStore trash/delete coordinator behavior on real Android versions, EXIF/OCR on device,
4K video remux, camera search timing, large-library perf, widget/Glance rendering,
TalkBack/layout, and no signing keystore. No offline-architecture violations were found:
manifest still removes `INTERNET`/`ACCESS_NETWORK_STATE`; no cloud/network calls or fake ML
were added.

## CI audit

- GitHub workflow file `.github/workflows/android.yml` runs on push/PR and executes unit
  tests. GitHub run history for the current HEAD showed failures at "Unit tests": the
  committed `gradlew` file had mode `100644`, so `./gradlew` was not executable on Linux.
- Fix: workflow adds `chmod +x gradlew` before Gradle; repo index mode is updated to
  `100755` (`git update-index --chmod=+x gradlew`). Workflow also assembles debug,
  androidTest and unsigned release artifacts. Local push is intentionally not performed;
  CI will only run after the owner pushes.

## Build and test evidence (local)

Command:
```
./gradlew.bat :app:compileDebugKotlin :app:testDebugUnitTest :app:lintDebug :app:assembleDebug :app:assembleDebugAndroidTest :app:assembleRelease --console=plain
```
Result: BUILD SUCCESSFUL. 18 suites, **140 tests, 0 failures, 0 errors, 0 skipped**.
Lint: 0 errors, 22 warnings (dependency version notices only), 1 hint. Debug split APKs,
androidTest APK and unsigned release split APKs were produced.

Instrumentation run (dedicated Android 15 / API 35 emulator, synthetic data only):
```
./gradlew.bat :app:connectedDebugAndroidTest --console=plain
```
Result: BUILD SUCCESSFUL, **8 tests, 0 failed, 0 skipped** (4 existing `SiftInstrumentedTest`
+ 4 new `SafetyInstrumentedTest`). Details and remaining device checks are in
`docs/DEVICE_TEST_PLAN.md`.

## Release readiness

Functional safety logic, build checks and the emulator instrumentation suite are green.
Remaining runtime checks that need a manual/synthetic device pass (real MediaStore
trash/delete/restore dialogs, partial access, UI viewing, TalkBack/layout, widget, OCR/EXIF,
process-death recovery) are tracked in `docs/DEVICE_TEST_PLAN.md`; do not claim those as
verified until that plan is executed. Release signing is owner-blocked
(`keystore.properties` absent). Changes are committed locally only; push awaits explicit
owner authorization.
