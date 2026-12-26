# Sift — Baseline Audit (Phase 0)

Date: 2026-12-26. Branch: `main`. Baseline HEAD: `45405b0` ("Initial commit: Sift offline photo cleaner for Android"). Working tree at audit start: clean.
Environment: Windows 11, Git Bash, JDK 25.0.1 (Temurin), Gradle wrapper 9.4.1, AGP 9.2.1, built-in Kotlin 2.2.10, compileSdk/targetSdk 36, minSdk 26, Android SDK at `E:\Android\Sdk` (platforms 33, 34, 35, 36, 36.1 installed; no emulator or device available). No CI workflow existed. No `docs/` folder existed. No git remote push was done.

## 1. Baseline checks (before any change)

Command: `./gradlew.bat :app:compileDebugKotlin :app:testDebugUnitTest :app:lintDebug :app:assembleDebug --console=plain`

| Task | Result |
|---|---|
| `:app:compileDebugKotlin` | Passed |
| `:app:testDebugUnitTest` | Passed — 8 test suites, 55 tests, 0 failures |
| `:app:lintDebug` | Passed — 0 errors, 22 warnings |
| `:app:assembleDebug` | Passed (per-ABI APKs, ABI splits enabled) |

Baseline unit tests: MissionClassifierTest 7, PerceptualHashAndQualityTest 5, AlbumSanitizerTest 3, FollowUpsLogicTest 8, FormattersTest 3, NewFeaturesLogicTest 8, TriageSessionEngineTest 6, SiftViewModelTest 14.

Lint warnings are informational: dependency / targetSdk 37 / Kotlin 2.5 availability notices, obsolete SDK checks and small cleanup hints. None block the build.

## 2. Repository facts

- 64 Kotlin files under `app/src` (55 main, 8 unit-test, 1 instrumented).
- Offline guarantee: `AndroidManifest.xml` removes `INTERNET` and `ACCESS_NETWORK_STATE` with `tools:node="remove"`, sets `allowBackup="false"`, and has backup/data-extraction rule files. OCR uses bundled ML Kit Latin text recognition (on-device). Voice uses `SpeechRecognizer.createOnDeviceSpeechRecognizer` (Android 12+ with an on-device speech pack) and shows an honest message when unavailable.
- Persistence: `DataStore` preferences (`SiftSettingsRepository`), SQLite `sift_triage.db` (`sift_triage.db`, now schema version 4), SharedPreferences `sift_pending_trash`.
- Dependencies: Compose BOM 2026.02.01, Media3 1.11.1, ExifInterface 1.4.2, DataStore 1.3.0, Glance 1.1.1, Coil 3.3.0, ML Kit text-recognition 16.0.1. Newer AndroidX versions require compileSdk 37 and Kotlin 2.5.0, which are not installed; they were reverted in the previous session.
- Signing: release uses `keystore.properties` when present; otherwise release APKs are unsigned. Release minify + resource shrink enabled. No universal APK; four ABI splits.
- No device or emulator is available, so all runtime behavior is unverified on hardware.

## 3. AUDIT_REPORT.md revalidation (16 Dec 2026)

Each finding was checked against the current source. "Code-resolved" means the source has a concrete fix and passes build/tests, not that it ran on a phone.

### Critical (P0)

| ID | Finding | Status now | Evidence / notes |
|---|---|---|---|
| P0-1 | Lock overlay lets touches and accessibility reach content | **Resolved in code** | `SiftAppRoot` returns early into `PrivacyLockScreen` when locked; `BackHandler(enabled = isLocked) {}`; live UI is not composed. Device TalkBack test pending. |
| P0-2 | App lock can lock the user out | **Resolved in code** | Enabling checks `KeyguardManager.isDeviceSecure`; lock screen scrolls; "Turn off App lock" + security-settings buttons shown when device insecure. |
| P0-3 | Voice and shake active under modals/lock | **Resolved in code** | Single `inputEnabled` gate in `MainActivity` covers lock, detail sheet, share sheet, album picker, settings, saving, similar compare and the new Autopilot sheet; passed to `SwipeDeckScreen`. Device test pending. |
| P0-4 | "Offline voice" not enforced | **Resolved in code** | Uses `SpeechRecognizer.isOnDeviceRecognitionAvailable` and `createOnDeviceSpeechRecognizer` only; refuses to start otherwise and tells the user. Device speech-pack test pending. |
| P0-5 | Voice parser ignores negation / phrase order / locale | **Resolved, tested** | Parser has negation handling, ambiguity rejection and English-only recognizer intent. Unit tests cover "don't delete", "keep or bin", "No keep, bin it". |
| P0-6 | Voice loop, silent death, setting ignored | **Resolved in code** | Backoff (0.7 s × 2^n capped at 5 s), stop on permission/language errors, status callback, input gate includes `voiceSwipeEnabled`. Device test pending. |

### Privacy / share (P1)

| ID | Finding | Status now | Notes |
|---|---|---|---|
| P1-1 | Lint error: MediaCodec flag constants | **Resolved** | Lint baseline: 0 errors. |
| P1-2 | 1 MB video remux buffer | **Resolved in code** | Previous session moved video copy to growable buffer; 4K high-bitrate device check still needed. |
| P1-3 | EXIF scrub misses XMP/PNG/GIF/WebP | **Resolved, tested** | `MetadataStripper` lossless JPEG/PNG/GIF/WebP scrubbing + unit tests; HEIC falls back to re-encode; JPEG keeps Exif block after tag clearing and drops trailing motion-photo data. |
| P1-4 | Share chooser shows original name | **Resolved in code** | Chooser title `Share via`, ClipData label `Shared media`; clean copy uses `Sift_Share_<ts>` name. |
| P1-5 | `allowBackup=true` | **Resolved** | `android:allowBackup="false"` plus extraction rules. |
| P1-6 | Widget shows counts when locked | **Resolved in code** | Widget reads `isLocked` and hides counts/quick sprint. |
| P1-7 | Share-EXIF-off skips chooser | **Resolved in code** | `openShareOptions` always opens `ShareOptionsSheet`. |
| P1-8 | Screenshot blocking default / first-frame gap | **Partially resolved** | Default is now `false`; `FLAG_SECURE` is set in a `SideEffect`, so the very first frame may render before the flag. Move into `onCreate` as a follow-up. |

### State / undo (P1)

| ID | Finding | Status now | Notes |
|---|---|---|---|
| P1-9 | Weekly stats count undo / reset / repeats | **Partially resolved** | `upsertDecisions` logs only on real change; `undoDecision` removes latest log row; `clearNonCommittedDecisions` deletes non-committed log rows. No dedicated unit tests yet for log compensation. |
| P1-10 | Same-folder Bin undo skipped non-deck items | **Resolved this phase** | `binRemainingFromSameFolder` now stores a `BatchUndoState` for every matching item; existing ViewModel test covers mixed deck/non-deck undo. |
| P1-11 | Batch bin leaves stats/widget stale | **Resolved in code** | `refreshWeeklyStatsAndWidget()` called after batch bin. |
| P1-12 | Stale album undo + deck Undo deletes album copies | **Resolved in code** | `clearPendingUndo()` on banner dismiss/shuffle/jump/detail/settings/launch; dedicated `undoDeckAction()` never consumes album undo. |
| P1-13 | Album undo reports success on failed delete | **Resolved in code** | Checks deleted count; refreshes gallery and shows honest failure banner when copies remain. |
| P1-14 | Stale engine decisions overwrite newer ones | **Resolved in code** | `executeSaveToAlbum` starts from latest decisions; `removeFromFavorites` syncs engine; reset clears engine undo stack. |
| P1-15 | Stale programmatic swipe auto-swipes later | **Requires verification** | Not re-proven this phase; pending-request clearing exists in the screen but needs a test + device check. |
| P1-16 / P1-17 | Flick-to-album stuck card / concurrent save overwrite | **Partially resolved** | Early-return paths increment `deckCardResetNonce`; saving indicator added; `isSavingToAlbum` blocks save calls. Deck remains swipeable while a save runs — still possible to race the handled decision. |
| P1-18 | Background recompute uses stale snapshot | **Resolved in code** | Identity checks on `allMedia`/`decisions`/`insights`; stale results discarded and recomputed; analysis compares object identity before applying. |
| P1-19 | Pending trash lost on process death; legacy delete | **Partially resolved** | `PendingTrashStore` persists the batch; `WRITE_EXTERNAL_STORAGE` capped at API 28. Legacy partial-delete handling and API 26–28 runtime write permission need device tests. |
| P1-20 | Restore from phone trash uses old IDs / ignores timestamp result | **Resolved in code** | Fresh gallery reload maps restored items by URI or name+size+bucket; timestamp `RequiresConfirmation` is handled and persisted. Device verification pending. |

### Functional / UX (P2, selected)

| ID | Finding | Status now |
|---|---|---|
| P2-1 | Quick 25 scoring differs between tile and deck | **Resolved** — both use `sprintScore`; unit test matches preview and deck. |
| P2-2 | Empty filter shows "Queue complete" | **Partially resolved** — empty filtered deck keeps engine empty and grid mode shows a reset state; needs UX check. |
| P2-3 | Album cover not "last saved" after restart | **Resolved** — `albumLastSavedUris` persisted in DataStore. |
| P2-4 | Saved album copies called "clean"; weak signature | **Partially resolved** — wording now honest ("copies keep original details"); duplicate guard uses name+size+dateTaken. |
| P2-5 | Resume does not refresh gallery | **Resolved in code** — refresh when access changes or >1.5 s since last request. |
| P2-6 | Phone Trash includes items trashed by other apps | **Resolved in code** — filtered to Sift `COMMITTED_TRASH` IDs. |
| P2-9 | Theme skins overridden by dynamic color / hardcoded colors | **Mostly resolved** — dynamic color only for Darkroom skin; UI uses `MaterialTheme.colorScheme`. |
| P2-10 | Weekly ring tiny / no semantics | **Not resolved** — pending UI pass. |
| P2-12 | Partial album save failures hidden | **Resolved** — banner reports failed count. |
| P2-14 | Album copies increase gallery size and appear as unsorted | **Documented design** — copies are marked KEPT; counts grow. |
| Section 5 UX items | Reduce motion, text scaling, landscape, localization, sound/haptic polish, release hygiene | **Open** — tracked in `IMPLEMENTATION_ROADMAP.md` (Release D/E). |

## 4. New defects found in this phase and fixed

1. **Financial receipts were treated as disposable.** `ScreenshotTextClassifier` merged OTP codes and payment receipts into one `RECEIPT_OTP` category, and the "OTPs & Receipts" cleanup mission plus Quick Sprint scored receipts as clutter. Fix: split into `OTP_CODE` and `PAYMENT_RECEIPT` (plus `NOTES_DOC`/`MEME_QUOTE`); mission is now `OTP_CODES` ("Old OTP Codes") and only targets `OTP_CODE`; receipts are soft-protected in the planner.
2. **No protection layer above cleanup.** Added `ProtectionEngine` (hard/soft/review levels) and persisted user protection (`protected_media` table, schema v4; `protectedFolders` in settings). Planner and review deck both enforce it.
3. **No storage-target cleanup planner.** Added `CleanupPlanner` + Storage Autopilot sheet and Home entry.
4. **Same-folder Bin offered no Undo for non-deck items.** Fixed as P1-10 above.

## 5. Data-flow trace (current)

`MediaStore` → `MediaStoreRepository.loadGalleryMedia()` (images + videos, pending rows skipped, trashed excluded via Bundle query) → `SiftViewModel.refreshLibrary()` loads decisions, insights, protected IDs, phone trash (Sift-only), weekly stats → `computeDerivedSnapshot()` on `Dispatchers.Default`: similar clusters (`PerceptualHash`) → missions (`MissionClassifier`) → month/folder summaries → storage breakdown → cleanup plan (`CleanupPlanner`) → `SiftUiState` → Compose screens → user swipes/batch actions → `TriageSessionEngine` (immutable) → optimistic state + SQLite (`TriageStore`) → `MediaTrashManager` (Android Trash / delete request) → `PendingTrashStore` survives process death → `onTrashSystemConfirmed` verifies freed bytes by re-querying gallery → stats/widgets refresh. Analysis: `MediaAnalysisCoordinator` reuses cached insights keyed by `(mediaId, dateModifiedSec)`, runs OCR only on missing screenshots, writes SQLite every 64 items, yields 8 ms between batches.

## 6. Risks and blockers

- No device or emulator: lock screen, TalkBack, MediaStore trash/restore, SD card volumes, partial access, share/remux, sensors and speech are code-level only.
- SDK 37 and Kotlin 2.5 are not installed; newest AndroidX versions cannot be used yet.
- Release builds are unsigned until the owner supplies `keystore.properties` + `.jks`.
- Perceptual similarity is not proof of byte-identical content; Sift currently does not compute file digests. All plan numbers are labeled estimates.
