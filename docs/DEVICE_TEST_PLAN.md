# Sift — Device and Emulator Test Plan (Release B.1)

Date: 2026-12-27. Rule: use **synthetic media fixtures only** (generated test files in a
dedicated test profile/device). Never run destructive tests on personal gallery media.
No fabricated verification: mark a row PASS only after it was observed on Android runtime.

## 1. Environment inspection (this machine)

| Item | Finding |
|---|---|
| Android SDK | `E:\Android\Sdk` exists; platforms `android-33/34/35/36/36.1`; build-tools `34.0.0/35.0.0/36.0.0/36.1.0/37.0.0` |
| Emulator binary | `E:\Android\Sdk\emulator\emulator.exe` present; `-accel-check` earlier reported WHPX usable |
| ADB | `E:\Android\Sdk\platform-tools\adb.exe` present |
| AVD Manager / cmdline-tools | Not installed initially (no `cmdline-tools`) |
| System images / AVDs | Not installed initially (`system-images` absent, no `~/.android/avd`) |
| Disk / network | ~120 GB free; `dl.google.com` reachable (HTTP 200) |
| Signing | No `keystore.properties`; release build unsigned |

B.1 attempted to install command-line tools and an Android 35 x86_64 Google APIs system
image into the existing SDK within user permissions (no admin required). The final
outcome of that install and whether instrumentation could run are recorded in section 5
below.

## 2. Instrumentation tests ready to run

File: `app/src/androidTest/java/com/sohail/sift/SafetyInstrumentedTest.kt` (compiled into
`app-debug-androidTest.apk` by `assembleDebugAndroidTest`):

1. `migrationV7ToV8_backfillsOldCommittedTrashAsTrashedAndKeepsDecisions` — creates a
   synthetic v7 SQLite DB, reopens through `SiftDatabaseHelper`, checks decisions survive,
   legacy total preserved, ledger row is `TRASHED`, timestamp preserved.
2. `migrationV1ToV8_keepsExistingDecisionsAndInsights` — creates a synthetic v1 DB with a
   decision and insight, migrates to v8, checks decision, insight fields, default unknown
   screenshot category, empty new tables.
3. `pendingTrashStore_roundTripsRetentionRulesAndFreeSpaceBaseline` — saved pending batch
   preserves items, mode, retention requirements and free-space baseline; clear works.
4. `shareCacheCleanup_removesTemporaryCleanCopies` — `PrivacyShareHelper.clearShareCache`
   deletes synthetic files in `cache/shared`.

Existing `SiftInstrumentedTest` (4 tests) also runs under the same command.

Command:
```
./gradlew.bat :app:connectedDebugAndroidTest --console=plain
```

## 3. Emulator setup (reproducible)

```
# One-time, outside the repo (if not already installed)
sdkmanager --sdk_root=E:/Android/Sdk --licenses
sdkmanager --sdk_root=E:/Android/Sdk "platform-tools" "emulator" "system-images;android-35;google_apis;x86_64"
avdmanager create avd -n sift_b1_test -k "system-images;android-35;google_apis;x86_64" -d pixel_6 --force
E:/Android/Sdk/emulator/emulator.exe -avd sift_b1_test -no-snapshot -no-boot-anim -no-audio -gpu swiftshader_indirect
adb wait-for-device
adb shell 'while [ "$(getprop sys.boot_completed)" != "1" ]; do sleep 1; done'
```

Test profile rules:
- Fresh AVD/profile with no personal accounts or media.
- Push only generated synthetic images/screenshots/videos (for example tiny generated
  PNG/JPEG/MP4 files) into `Pictures/SiftTest` and `DCIM/SiftTest`.
- Never test delete/trash on real user photos. Grant partial-access tests only against the
  synthetic folder.

## 4. Manual device test checklist (synthetic fixture gallery)

| ID | Area | Steps (synthetic media only) | Expected | Status |
|---|---|---|---|---|
| D1 | Partial access | Grant access to one synthetic folder only; refresh | Only that folder is shown; partial warning; no cache pruning | Pending |
| D2 | Protected item at final deletion | Stage synthetic item, protect it in details, commit Bin | Rejected before system dialog; item stays; banner says protected | Pending |
| D3 | Protected folder at final deletion | Stage item, protect its folder, commit/permanent delete | Rejected; no system delete; staged decision kept | Pending |
| D4 | Stale/changed item | Stage item, change bytes/size externally (or remove), commit | Rejected with changed/missing message; nothing recorded | Pending |
| D5 | Phone Trash accounting | Move synthetic item to Phone Trash, return to app | Ledger `TRASHED`; banner/Vault say recoverable/not freed; no "Space freed" | Pending |
| D6 | Permanent delete confirmation | Confirm permanent delete for synthetic item | Only then `REMOVED_CONFIRMED`; observed free-space delta labeled observed, not exact | Pending |
| D7 | Failed verification | Make gallery refresh incomplete during confirmation (or revoke permission) | No ledger/decision commit; "Could not verify…" banner; staged decision kept | Pending |
| D8 | Process death pending op | Start move-to-trash, kill app process during system dialog, reopen | Pending batch reloads; guard revalidates; recover/cancel honestly | Pending |
| D9 | Retained copy | Verified-duplicate pair and similar cluster; stage copy | Keeper never offered; commit re-hashes fresh bytes; deleting/mutating keeper blocks copy | Pending |
| D10 | Overlapping groups | Synthetic screenshot that is keeper in a cluster and OTP candidate | Keeper not selected by any category; protection counters honest | Pending |
| D11 | Privacy inspector | Video with metadata; photo with failed/missing EXIF; GPS photo | Video/unsupported shows Unknown + coverage/limitations, never "Low risk" / "safe" | Pending |
| D12 | Clean share | Share video/photo with protected item | Share sheet shows coverage/limitations and protected warning; temp copy cleaned after restart | Pending |
| D13 | Universal protection | Protect folder; open Wrapped, Radar, cleanup, search, Time Machine, widget | Cleanup/Wrapped/Radar exclude; search/browsing/Time Machine still include protected items honestly | Pending |
| D14 | Backup additive | Export backup, add protected folder/id on device, import | Protection merges additively; decisions/search collections preserved | Pending |
| D15 | DB migrations on device | Install build with synthetic DB via instrumentation; run upgrade tests | Existing decisions/insights survive; legacy committed trash appears as trashed | Pending |
| D16 | App lock / process death | Enable lock, background/kill, relaunch | Lock gate on first frame; no saveable unlocked flag bypass | Pending |
| D17 | Interrupted refresh / recompute | Trigger refresh and settings changes quickly | Stale results discarded; partial load does not prune/write snapshot | Pending |
| D18 | Undo/restore | Stage, undo, restore from Phone Trash, unique fallback | Decisions/log/ledger honest; duplicate-name fallback only when unique | Pending |

## 5. B.1 emulator attempt result and limitations

**Result: instrumentation PASS on an Android 35 emulator.**

- Installed `platform-tools`, `emulator` and `system-images;android-35;google_apis;x86_64`
  with command-line tools (`sdkmanager`) into `E:\Android\Sdk` (no admin rights needed).
- Created a dedicated AVD `sift_b1_test` in the temporary AVD home `F:\tmp\sift_avd`
  (separate from the existing unrelated `StudentkareFix35` AVD, which was not touched).
- Started with WHPX acceleration, `-no-window -no-audio -no-boot-anim -no-snapshot
  -gpu swiftshader_indirect -wipe-data`; boot completed in about 52 seconds.
- Command: `./gradlew.bat :app:connectedDebugAndroidTest --console=plain`
- Output: `Starting 8 tests on sift_b1_test(AVD) - 15` … `Finished 8 tests … (0 skipped)
  (0 failed)`; `BUILD SUCCESSFUL in 55s`.
- The 8 tests are the 4 existing `SiftInstrumentedTest` tests and the 4 new
  `SafetyInstrumentedTest` tests (v1→v8 and v7→v8 migrations, pending-batch round-trip,
  share-cache cleanup). All passed on Android 15 (API 35).
- Emulator was stopped after the run. The dedicated temporary AVD was removed.
- Synthetic data only: the instrumentation tests create temporary databases/prefs in the
  test app context. No personal media was used.

Still device-pending: manual checklist rows D1–D18 above, real MediaStore
move-to-trash/permanent-delete/restore dialogs, partial-access permission flow, UI visual
review, TalkBack/layout, widget/Glance, OCR/EXIF on real synthetic files, 4K share remux,
large-library timing, process-death recovery on a real app process. Do not mark those PASS
without a recorded run.
