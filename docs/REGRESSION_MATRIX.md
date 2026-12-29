# Sift — Regression Matrix (Release B.1)

Date: 2026-12-27. Base commit: `585cc6b`. Status is evidence-based:
**Pass (JVM)** = executed unit test, **Pass (build)** = compiled/linted only,
**Pending (device)** = test written/plan exists but not executed on Android runtime.

## Invariants

| Invariant | Regression tests | Type | Status |
|---|---|---|---|
| Protected items never reach destructive execution | `ReleaseB1SafetyTest.deletion guard fails closed...`; `SiftViewModelTest.protected media and protected folders are rejected at final execution`; `ReleaseB1SafetyTest.deletion guard post confirmation rejects still present protected...` | JVM | Pass (JVM) |
| Protected folders cannot leak into Wrapped / Radar / plans | `ReleaseB1SafetyTest.wrapped excludes protected folders and ids while browsing keeps them visible`; `ReleaseB1SafetyTest.radar skips protected items and protected folders`; `SiftViewModelTest.autopilot plan respects protection...` | JVM | Pass (JVM) |
| Required retained copies survive | `ReleaseB1SafetyTest.similar cluster keeper never enters any cleanup category`; `keeper already staged holds back its whole duplicate group`; `filterStillSafe validates changed candidate and retained copy facts`; `deletion guard enforces retained copy existence identity and fresh digests`; `SiftViewModelTest.missing retained copy blocks commit of a verified duplicate` | JVM | Pass (JVM) |
| Failed verification never becomes reported success | `ReleaseB1SafetyTest.storage accounting never treats failed verification as confirmed removal`; `SiftViewModelTest.phone trash is recorded as trashed and never shown as freed space`; `incomplete deletion verification records nothing and keeps the staged decision` | JVM | Pass (JVM) |
| Unknown privacy inspection remains unknown | `ReleaseB1SafetyTest.privacy coverage keeps uninspected media unknown`; `ReleaseCDLogicTest.privacy risk combines GPS code links payments and chat copies`; `SiftViewModelTest.privacy report keeps video unknown and failed exif unchecked` | JVM | Pass (JVM) |
| Stale selection / changed media identity rejected | `ReleaseB1SafetyTest.deletion guard rejects changed identity and missing gallery item`; `SiftViewModelTest.stale decision or changed file identity rejects the staged batch` | JVM | Pass (JVM) |
| Partial gallery load cannot prune or write snapshots | `SiftViewModelTest.partial gallery load skips cache pruning and snapshot writes` | JVM | Pass (JVM) |
| Interrupted pending operations recover safely | `SiftViewModelTest` pending-batch restore/fail-closed paths; `SafetyInstrumentedTest.pendingTrashStore_roundTripsRetentionRulesAndFreeSpaceBaseline` | JVM + instrumentation | Pass (JVM); Pass (Android 35 emulator) |
| Existing user data survives migrations | `ReleaseB1SafetyTest` ledger merge/backfill logic; `SafetyInstrumentedTest.migrationV7ToV8_backfillsOldCommittedTrashAsTrashedAndKeepsDecisions`; `migrationV1ToV8_keepsExistingDecisionsAndInsights`; existing `SiftInstrumentedTest` DB v7 test | Instrumentation + JVM | Pass (JVM); Pass (Android 35 emulator) |
| Protection import is additive | `SiftViewModelTest.backup import merges protected folders and ids additively`; existing `backup v2 carries protected ids...` | JVM | Pass (JVM) |
| Share/privacy temporary files cleaned | `SafetyInstrumentedTest.shareCacheCleanup_removesTemporaryCleanCopies` | Instrumentation | Pass (Android 35 emulator) |

## Finding-to-test map

| Finding | Code fix | Primary tests | Status |
|---|---|---|---|
| 1 Final deletion protection | `DeletionGuard`, VM pre/post guards, pending batch persistence | `ReleaseB1SafetyTest` guard tests; VM protected/stale/missing-copy/incomplete tests | Pass (JVM) |
| 2 Global duplicate retention | `CleanupPlanner` keeper exclusion + `filterStillSafe`; VM retention collection + fresh hash | `ReleaseB1SafetyTest` planner/filter/guard tests; VM missing copy + verified copy tests | Pass (JVM) |
| 3 Storage accounting | `StorageAccounting`, DB v8 ledger, UI/widget updates | `ReleaseB1SafetyTest` accounting tests; VM phone trash/incomplete tests | Pass (JVM); migration Pending (device) |
| 4 Privacy confidence | `InspectionCoverage`, nullable risk, limitations, UI wording | `ReleaseB1SafetyTest` privacy coverage; `ReleaseCDLogicTest`; VM video/EXIF test | Pass (JVM) |
| 5 Universal protection | `ProtectionPolicy`, Wrapped/Radar/Mission/VM/Share updates | `ReleaseB1SafetyTest` Wrapped/Radar tests; VM autopilot/backup/share tests | Pass (JVM) |
| 6 Audit defects | Partial-load flags, identity filtering, app lock, recompute loop, backup merge, widget legacy, share cache, restore fallback | VM partial load, backup, app tests; instrumentation share cache | Pass (JVM); share cache Pending (device) |
| 7 CI | Workflow `chmod +x gradlew`, git index mode | Workflow inspection; local full build | Pass (local); CI pending push |

## Existing suite protection

All pre-B.1 tests remain and pass (119 → 140 tests). Two autopilot tests had their
synthetic dHash fixtures made non-similar (far-apart hashes) so they continue to test
protection/classification without depending on the old bug where a similarity keeper was
re-proposed by a single-item rule. No assertions were removed or weakened. Existing DB v7
`COMMITTED_TRASH` total test still passes through legacy compatibility while new ledger
tests assert honest `TRASHED` accounting.

## Commands

```
./gradlew.bat :app:testDebugUnitTest --console=plain
./gradlew.bat :app:connectedDebugAndroidTest --console=plain   # requires emulator/device
```
