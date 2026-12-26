# Sift — Code Audit, Adversarial Review, and Bug Report

Date: 16 Dec 2026
Scope: all 52 Kotlin files in `app/src/main/java` (~12,900 lines), manifest, Gradle setup, resources, and all 8 test files.
Method: full manual code review, targeted attack-path tracing, and `:app:lintDebug`.
Not done: no device/emulator run. Sensor, MediaStore, speech, video remux, and lock-screen behavior are from code and lint evidence, not runtime tests.

## Verdict

The app has a strong feature set, but it is **not release-ready**. The most serious problems are in the new security and voice features, the undo/state layer, and the clean-share video path. Some of these can bypass the app lock, send voice audio outside the offline promise, apply a stale swipe later, or corrupt the shared video copy. Lint also fails the build with one real error.

## Checks Run

- `./gradlew :app:compileDebugKotlin :app:testDebugUnitTest` — passed before this audit (same source tree).
- `./gradlew :app:assembleDebug` — passed (debug APK ~70 MB).
- `./gradlew :app:lintDebug` — **FAILED**: 1 error, 31 warnings.
  - Error: `PrivacyShareHelper.kt:229` WrongConstant: `info.flags = extractor.sampleFlags`.
  - Warnings include: `WRITE_EXTERNAL_STORAGE` scoped-storage warning, `targetSdk 35 < 36`, ~24 outdated dependencies, 2 Compose `ModifierParameter` warnings, obsolete `mipmap-anydpi-v26`, widget API-31 attributes, unused KTX cleanup.
- Tests: 7 JVM test files; 1 small instrumented test file (only SQLite store and onboarding screen).

---

# 1. Critical Security and Privacy Bugs (P0)

## P0-1 — App lock is visual only; touches and accessibility can pass through
**Files:** `MainActivity.kt` (`PrivacyLockScreen` overlay, around lines 505–590), `MainActivity.kt:197–224`
**Why it matters:** `PrivacyLockScreen` is a sibling `Box` drawn over the real UI. The root overlay has a background and text, but no pointer-input blocker and no modal semantics. In Compose, a sibling with no pointer input does not consume touches, so taps outside the "Unlock Sift" button can reach buttons underneath. TalkBack can also focus and activate the underlying screen because the real content is still in the semantics tree.
**Attack / repro:** Enable App lock. On the lock screen, tap where a Settings switch or card button sits underneath. The underlying control can receive the tap. Pressing Back also runs the deck `BackHandler` while locked.
**Fix:** Block pointers on the overlay (`pointerInput` consuming all events), clear or hide the underlying content while locked (`if (!isLocked) { ... }`), add `BackHandler(enabled = isLocked) {}` (or exit app), and add `semantics { isTraversalGroup / hideFromAccessibility }` protection. Verify with TalkBack and Switch Access.

## P0-2 — Enabling App lock can lock the user out permanently
**Files:** `MainActivity.kt:197–207`, `SettingsSheet.kt:224–236`
**Why it matters:**
- If the phone has no PIN/pattern/biometric, enabling App lock immediately covers the app with a lock screen. The Unlock button only says "Set a device PIN..." and there is **no way to turn App lock off** from that screen. User must clear app data or uninstall.
- If the device lock is later removed, the same trap happens.
- Turning App lock on while the Settings sheet is open immediately locks the app over the open sheet, instead of waiting for the next app open.
- `PrivacyLockScreen` has no scroll. With large font or small screen, the Unlock button can go off-screen.

**Fix:** Do not allow enabling App lock unless `KeyguardManager.isDeviceSecure` is true (show a dialog that opens security settings instead). Add a "Turn off App lock" path after a failed/no-lock state, let the user cancel enabling, and lock only on next background/launch. Make the lock screen scrollable and test large fonts.

## P0-3 — Voice and Shake stay active under modals and the lock screen
**Files:** `SwipeDeckScreen.kt:182–191`
**Why it matters:** `VoiceSwipeEffect` and `ShakeToShuffleEffect` are active whenever the deck is open and not in grid/complete state. That is also true while `PrivacyLockScreen`, `PhotoDetailSheet`, `ShareOptionsSheet`, `SaveToAlbumSheet`, or Settings overlays are on top. Saying "bin" while locked or while viewing a share dialog can swipe the card underneath.
**Repro:** Open deck with voice swipe on. Open Info sheet or lock app. Say "bin". The photo under the sheet/lock moves to Bin.
**Fix:** Pass a single `deckInputEnabled` flag from the root: deck open, no modal/sheet open, not locked, session active. Also cancel pending programmatic requests when input disables.

## P0-4 — "Offline voice swipe" is not enforced
**Files:** `VoiceSwipeController.kt:52–123`, `SwipeDeckScreen.kt:182`, `SettingsSheet.kt:116–121`, `PermissionOnboardingScreen.kt`
**Why it matters:** `EXTRA_PREFER_OFFLINE=true` is only a hint. Android's speech recognizer is often a Google app service with network access. Sift itself has no INTERNET permission, but the external recognizer process can send audio to the cloud. The UI and onboarding promise "offline speech" and "100% offline". This claim may be false on real devices.
**Additional privacy issue:** `SpeechRecognizer.isRecognitionAvailable` is true for cloud-only recognizers, so this path can be enabled silently.
**Fix:** Check `RecognitionService` packages for offline capability, or use a bundled offline speech engine; if not available, disable/hide the feature and say why. Do not claim "offline" for a cloud recognizer.

## P0-5 — Voice parser ignores negation and phrase order; wrong destructive command can fire
**Files:** `VoiceSwipeController.kt:23–41`
**Why it matters:** The parser scans words and returns the first keyword found. It has no negation handling.
**Examples:**
- "don't delete" -> contains "delete" -> **STAGED_BIN**
- "not bin" -> **STAGED_BIN**
- "bin it, wait later" -> **STAGED_BIN** instead of MAYBE
- "keep or bin" -> KEPT (order-dependent)
- Non-English device locale: the recognizer listens in `Locale.getDefault()`, but parser only accepts English ASCII words. Voice swipe silently fails on most non-English locales.

**Fix:** Match full command phrases, reject negated forms ("don't", "do not", "not", "never"), prefer explicit last intent only if unambiguous, and either fix language to English in the recognizer intent or support the device language. Add unit tests for these phrases.

## P0-6 — Voice recognition can die silently or spin forever; setting does not fully disable it
**Files:** `VoiceSwipeController.kt:92–100, 118–121`, `SwipeDeckScreen.kt:149–168, 236–255`
**Issues:**
- On `ERROR_INSUFFICIENT_PERMISSIONS` or `ERROR_CLIENT`, `onError` returns without rescheduling and without telling the UI. The mic icon stays green ("listening") while nothing is listening.
- Other repeated errors (no offline model, language unavailable, network unavailable) reschedule every 550 ms forever. That is a tight loop of mic/CPU wakeups and battery drain.
- The HUD mic button launches mic listening and requests permission even when `voiceSwipeEnabled` is false. The local toggle ignores the setting.
- `hasMicPermission` is remembered once and not re-checked on resume. Revoking mic permission in Android Settings leaves stale "listening" state.

**Fix:** Propagate recognizer state and errors back to UI; backoff retries (e.g., 1s, 2s, 4s, max); stop on permission/service errors; hide/disable mic when setting is off; re-check permission on `ON_RESUME`.

---

# 2. Clean Share / Privacy Bugs (P1)

## P1-1 — Lint build error: wrong flag constants in video remux
**File:** `PrivacyShareHelper.kt:229`
**Evidence:** `./gradlew :app:lintDebug` fails with `WrongConstant`: `extractor.sampleFlags` uses `MediaExtractor.SAMPLE_FLAG_*` values, but `MediaCodec.BufferInfo.flags` expects `MediaCodec.BUFFER_FLAG_*` values. `SAMPLE_FLAG_ENCRYPTED` (2) collides with `BUFFER_FLAG_CODEC_CONFIG` (2), and `SAMPLE_FLAG_PARTIAL_FRAME` (4) is not the same as `BUFFER_FLAG_PARTIAL_FRAME` (8).
**Impact:** Encrypted or partial video samples can produce a corrupt or undecodable clean copy. Build gates reject the project.
**Fix:** Map flags explicitly: `SAMPLE_FLAG_SYNC -> BUFFER_FLAG_KEY_FRAME`; reject encrypted samples; map partial frame correctly or skip unsupported tracks.

## P1-2 — Video remux uses a 1 MB buffer for every sample
**File:** `PrivacyShareHelper.kt:219–238`
**Impact:** `MediaExtractor.readSampleData(buffer, 0)` can return `-1` or fail when a sample (often a 4K keyframe) is bigger than the 1 MB buffer. The loop then skips that sample and keeps advancing, producing a corrupt video that still reports success. Verify with a high-bitrate 4K video.
**Fix:** Query sample size via `readSampleData` with a growable buffer, or use `MediaExtractor.getSampleSize()`? On modern API, allocate per sample or use a larger/reusable buffer (e.g. 8–16 MB or grow on demand). Treat `-1` as an error, not a skip.

## P1-3 — EXIF scrub does not cover all metadata containers
**File:** `PrivacyShareHelper.kt:17–90, 124–141`
**Impact:** Clearing EXIF tags via `ExifInterface` only handles Exif. JPEG XMP/APP1 XMP blocks (GPS, creator, tags), MPF, embedded thumbnails, and some vendor metadata can survive. For PNG/GIF/HEIC, either the save may fail and re-encode to JPEG (losing animation/quality) or metadata handling is inconsistent. `reencodeCleanPngOrJpeg` also does not preserve animations and decodes full-resolution bitmaps (OOM risk on huge images).
**Fix:** For JPEG, strip APP segments (XMP/MPF/IPTC) and re-encode without metadata; for PNG/GIF, re-encode or explicitly document loss; test with real Pixel/Samsung motion photos and XMP-tagged files.

## P1-4 — Share chooser still shows the original filename
**File:** `MainActivity.kt` `launchSystemShare(...)`, `PrivacyShareHelper.kt`
**Impact:** The clean file is named `Sift_Share_<ts>.jpg`, but the chooser title and ClipData label still use `item.displayName` (which can contain dates, names, chat IDs). That breaks the "generic filename" privacy intent visually and in labels seen by receivers.
**Fix:** Use a generic title (`"Share photo"` / `"Share video"`) everywhere, including ClipData label and chooser title.

## P1-5 — `allowBackup=true` backs up private triage data to cloud
**File:** `AndroidManifest.xml:35`
**Impact:** Sift advertises privacy and offline use, but the default Android backup can upload `sift_triage.db` (decisions, cached insights, screenshot categories, media IDs), settings (including App lock preference), and widget snapshots to Google cloud/device transfer. There are no backup rules.
**Fix:** Set `android:allowBackup="false"` or provide strict `fullBackupContent`/`dataExtractionRules` excluding the database and settings, and mention backup behavior in privacy copy.

## P1-6 — Widget exposes gallery counts even when App lock is on
**Files:** `SiftWidget.kt`, `MainActivity.kt`
**Impact:** App lock hides the app, but the home-screen widget still shows unsorted count, reclaimed bytes, and streak. The widget "Clear 25 now" also opens a deck intent while locked (deck can be manipulated underneath by voice/shake as in P0-3).
**Fix:** Hide counts when App lock is enabled (show "Sift — locked"), and require unlock before honoring quick-sprint intent.

## P1-7 — "Strip EXIF when sharing" off bypasses the share sheet silently
**File:** `SiftViewModel.kt:1086–1093`
**Impact:** With that setting off, tapping Share immediately shares the raw original via `LaunchVideoShare` (misnamed effect) without showing the choice sheet. Users lose the "Share clean copy" option and get no confirmation. If no share target exists, `launchSystemShare` swallows the error silently.
**Fix:** Keep the share sheet always; change its copy when setting is off instead of skipping it. Show an error snackbar when sharing fails.

## P1-8 — Default screenshot blocking is always on, and can be set after first frame
**Files:** `UserSettings.kt` (`blockScreenshots=true`), `SettingsStore.kt`, `MainActivity.kt:210–219`
**Impact:** New users have screenshots blocked by default without consent. `FLAG_SECURE` is added in a `LaunchedEffect` after first composition, leaving a small initial frame unprotected. Not a crash, but a privacy/security expectation mismatch.
**Fix:** Decide product default explicitly (likely off unless App lock is on), set the flag in `onCreate` before `setContent` if enabled, and explain in onboarding.

---

# 3. Undo, State, and Data Integrity Bugs (P1)

## P1-9 — Weekly stats count undone actions, resets, and repeated album saves
**Files:** `TriageRepository.kt:186–196`, `SiftViewModel.kt:607–651, 1150–1265, 1270–1289`, `StreakStatsCalculator.kt:44–77`
**Why:**
- `upsertDecision` inserts a `decision_log` row every time, including undo restoration, album save handled items (even already KEPT), and repeated re-triage.
- `removeDecision` and `clearNonCommittedDecisions` never delete or mark `decision_log` rows.
- Result: swipe a photo to Bin then Undo -> weekly ring and streak still count it, and "cleared bytes" still include it. Reset sorting history clears decisions but not activity stats. Saving an already-kept photo to an album logs another activity.
**Fix:** Treat `decision_log` as an event log: insert only when decision actually changes, insert a compensator event or remove latest event on undo/reset, or compute stats from a deduplicated per-media daily table. Add tests.

## P1-10 — `binRemainingFromSameFolder` Undo only restores deck items
**File:** `SiftViewModel.kt:558–605`, `TriageSessionEngine.kt:164–207`
**Why:** The method updates decisions for every unsorted item in the folder, but `engine.batchSetDecision` only creates deltas for items present in `engine.deck`. Undo reverts only those deck deltas. Non-deck items stay STAGED_BIN. If some matching items are in the deck, the snackbar still shows one Undo, giving a false "Undone". If none are in the deck, no Undo is offered even though many items were changed.
**Also:** It never calls `refreshWeeklyStatsAndWidget` or `scheduleBackgroundRecompute`, so weekly/widget data stays stale.
**Fix:** Add a true undo action for all matching IDs (extend engine or keep general undo state), refresh stats/widget, and add tests with mixed deck/non-deck items.

## P1-11 — `batchBinFromDeck` does not refresh weekly stats or widget
**File:** `SiftViewModel.kt:516–556`
**Impact:** After multi-select bin, the weekly ring and widget snapshot stay stale until some later action refreshes them. Same for `removeFromFavorites`? that one schedules recompute, but widget only via recompute.
**Fix:** Call `refreshWeeklyStatsAndWidget()` after persisting decisions in batch bin (and after any decision change).

## P1-12 — Stale `lastAlbumUndo` survives banner timeout and shuffle; deck Undo deletes wrong thing
**Files:** `SiftViewModel.kt:607–615, 707–716, 1240–1250, 1292–1295`
**Why:**
- `dismissBanner()` does not clear `lastAlbumUndo`.
- `shuffleToRandomCard()` does not clear it or dismiss the album-save snackbar.
- The deck Undo button calls `undoLastAction()`, which checks `lastAlbumUndo` before the deck undo stack.
**Repro:** Save to album, let snackbar expire (or shake phone so snackbar changes to "Shuffled"), then press deck Undo. The app silently deletes the saved album copies and restores the old decision, even though the Undo icon showed deck undo count.
**Fix:** Clear `lastAlbumUndo` when banner is dismissed, on shuffle/jump/filter/settings/detail, and never let the deck Undo button trigger album undo after the snackbar is gone. Separate album undo from deck undo APIs.

## P1-13 — Album undo reports success even if deletion fails
**File:** `SiftViewModel.kt:653–705`
**Why:** `undoAlbumSave` launches `deleteOwnedMedia`, ignores its result, optimistically removes copies from state, and shows "Undone". If MediaStore deletion fails (permission, OEM quirk) the files remain in the gallery and reappear after refresh, while the UI/DB say they are gone. It never refreshes after delete.
**Fix:** Check returned count; if not all deleted, refresh library and show an error; only show "Undone" after confirmed deletion or keep optimistic state with rollback.

## P1-14 — Stale `sessionEngine.decisions` overwrites newer decisions
**Files:** `SiftViewModel.kt:822–840, 1180–1186, 1270–1289`
**Why:**
- `removeFromFavorites` updates `state.decisions` and `favoriteItems` but not `sessionEngine.decisions`.
- `resetSortingHistory` clears decisions in state/DB but leaves old `sessionEngine` (with old decisions and undo stack) alive.
- `executeSaveToAlbum` does `putAll(transition.nextState.decisions)`, copying the old engine decision map over current decisions.
**Repro:**
1. Swipe a photo to Star, close deck, go to Vault, unstar it.
2. Save a different photo to an album from Vault.
3. `executeSaveToAlbum` merges stale engine decisions; the unstarred photo jumps back to FAVORITE in state and Favorite list until a refresh.
Or: Reset sorting history, then save from Vault without opening a mission; old decisions reappear in Staged Bin/Favorites in UI.
**Fix:** Never merge the entire engine decision map; start from `latest.decisions` and apply only deltas for handled IDs. Always keep `sessionEngine.decisions` in sync, clear `sessionEngine` and undo stack on reset, and update engine on `removeFromFavorites`.

## P1-15 — Stale programmatic swipe can auto-swipe a photo later
**Files:** `SwipeDeckScreen.kt:143, 172–180, 200–205; SwipeablePhotoCard.kt:200–204`
**Why:** `pendingRequest` is cleared only in `onSwiped`. If the top card is disposed before its 210 ms animation finishes — because the user taps Undo, shakes to shuffle, changes a filter, jumps via filmstrip, or closes the deck — `pendingRequest` stays non-null. Later when the same item becomes top card again (filmstrip, undo, shuffle), `LaunchedEffect(programmaticRequest?.nonce, isTopCard, item.id)` matches and auto-swipes it without a new input.
**Fix:** Clear pending request whenever the deck/index/filter/input mode changes, or bind requests to a single top-card session token and clear on disposal. Add a test around shuffle/jump mid-animation.

## P1-16 — Flick-to-album can leave a card invisible and stuck
**Files:** `SiftViewModel.kt:1111–1114`, `SwipeablePhotoCard.kt:164–199`, `SwipeDeckScreen.kt:404–407`
**Why:** The card animates off-screen, then calls `onFlickToCornerAlbum`. If `saveSingleItemDirectToAlbum` returns early because `isSavingToAlbum` is true (another save is in progress) or the album name is invalid, no save starts and `deckCardResetNonce` is not incremented. The card stays animated off-screen while the deck index is unchanged. User sees the previous card still? Actually top card is now off-screen, appearing blank/stuck until next action.
**Fix:** Return a Boolean from the handler or always increment reset nonce when no save starts; guard UI while saving (disable drag/flick) and show "Saving..." state.

## P1-17 — Album save can overwrite a concurrent swipe; second save blocked silently
**Files:** `SiftViewModel.kt:1150–1268`, `SwipeDeckScreen.kt`, `SaveToAlbumSheet.kt`
**Why:** Saving copies runs asynchronously (slow for large videos) with no visible progress. While it runs, the deck becomes interactive and `isSavingToAlbum` only blocks new save calls. If user swipes the source item or another handled item during the save, the save completion applies `batchSetDecision(handledIds, sourceDecision)` using stale handled intent and can overwrite the newer decision. Second flick is silently ignored (see P1-16).
**Fix:** Add visible saving state, disable deck/album controls while saving, use latest decision state / conflict check before applying, or block gestures until completion.

## P1-18 — Background recompute/analysis uses stale snapshot and can overwrite newer state
**Files:** `SiftViewModel.kt:265–322, 1297–1325`
**Why:**
- `scheduleBackgroundRecompute` captures decisions at job start, computes on dispatcher, then applies derived snapshot if only `allMedia.size` matches. Any decision changed while computing (e.g., Undo tapped right after closing deck, restore, unstar) is overwritten in derived state: staged bin items, favorites, counts, missions disagree with `state.decisions`.
- `startBackgroundAnalysis` computes derived from `stateSnapshot` captured before `withContext` and later applies it over newer state. The same stale overwrite can happen on the final batch or anytime analysis is running on Home.
- The size-only guard also fails when allMedia is replaced with a different list of same size.
**Fix:** Capture a decision version/counter, and only apply a derived snapshot if the source decisions/allMedia version still matches; or recompute inside the StateFlow update atomically. Cancel/requeue recompute on any decision change.

## P1-19 — Pending trash batch is lost on process death; legacy delete partial state
**Files:** `SiftViewModel.kt:842–990`, `MediaTrashManager.kt:97–116`
**Issues:**
- `pendingTrashBatch` exists only in memory. If Android kills the process while the system Trash confirmation dialog is open, the result returns to a fresh ViewModel with `pendingTrashBatch == null`; `onTrashSystemConfirmed` returns immediately. The file was trashed by Android, but Sift still shows it as staged and its DB decision is still STAGED_BIN until refresh.
- API 26–28 permanent delete: manifest declares `WRITE_EXTERNAL_STORAGE` up to SDK 29, but runtime permission request only asks `READ_EXTERNAL_STORAGE` for API <=32. `deleteLegacy` needs write permission to delete, so permanent delete fails on Android 8–9.
- On API 29, `deleteLegacy` can delete some URIs, then hit `RecoverableSecurityException` for the next and return `RequiresConfirmation`. If the user cancels, earlier items are already deleted but the app reports "Cancelled — items stay safely in your Bin" and keeps them in state/DB.
**Fix:** Persist pending trash operation IDs/mode in saved state/SQLite before launching the intent; request WRITE_EXTERNAL_STORAGE on API <=28 with maxSdk 28; handle partial delete results per URI.

## P1-20 — Restore from phone trash uses old IDs and ignores timestamp confirmation result
**File:** `SiftViewModel.kt:896–990`
**Issues:**
- `RESTORE_FROM_PHONE_TRASH` marks decisions KEPT using the old `item.id`, then calls `refreshLibrary`; if MediaStore assigns a new ID on untrash, the restored photo loads as unsorted (old decision orphaned). This needs device verification on API 30+.
- `RESTORE_TIMESTAMPS` calls `applyRestoredTimestamps` and ignores a second `RequiresConfirmation` result; also the initial restore shows "Restored N items" and refreshes before timestamp write confirmation completes.
**Fix:** After restore refresh library, then map restored items by URI/path and mark KEPT with the fresh ID; handle returned `TrashCommitResult` for timestamps and verify.

---

# 4. Functional / Logic Bugs (P2)

## P2-1 — Quick 25 Sprint count/preview can differ from the deck
**Files:** `MissionClassifier.kt` (`buildMissions` scoring vs `selectQuickSprint`)
**Why:** `buildMissions` scores blurry 50, receipt 45, screenshot 40, sent 35, chat 30, heavy 20. `selectQuickSprint` uses blurry 50, screenshot 40, chat 30, heavy 20 — receipt and sent points are missing. The tile's count/preview/bytes come from one ranking, the opened deck from another. With 25+ items the selected photos can differ.
**Fix:** Share one scoring function for both paths and add a test that compares tile preview IDs with `filterItemsForMission` output.

## P2-2 — Empty filter shows a celebratory "Queue complete" screen
**File:** `SwipeDeckScreen.kt:360–380`, `SiftViewModel.kt:384–449`
**Why:** When a filter matches zero items, `launchSwipeDeckForMission(..., notifyEmptyWithoutClosing = true)` sets an empty engine; UI then shows `SessionCompletedCard` ("Queue complete · Kept 0 photos"). A "No matching items in this filter" state exists only in grid mode. Also `pendingRequest` can remain stale through this path.
**Fix:** Keep a flag for empty filtered deck and show a filter-empty card with a reset-filter action; clear pending request on filter change.

## P2-3 — Album cover is not reliably "the last saved photo"
**Files:** `AlbumCoverMap.kt`, `SiftViewModel.kt:1190–1200`
**Why:** `buildAlbumCoverMap` picks the first item in `allMedia` per bucket. During the current process, fresh copies are prepended to `allMedia`, so it works immediately. After restart, `loadGalleryMedia` sorts by `dateTakenMs`; a copy keeps the source photo's old date, so the cover becomes the latest-dated photo in the album, not the last saved one. Saved album copies also count as new gallery items and can flood the "All Unsorted" list.
**Fix:** Persist last-saved URI per album (or use `DATE_ADDED` for saved copies), or track album cover explicitly in settings/DB. Decide whether saved copies should be marked KEPT for default decisions (they are marked KEPT only in state/DB now).

## P2-4 — Saved album copies are not "clean" and duplicate detection can false-skip
**Files:** `MediaStoreRepository.kt:128–252`, `SaveToAlbumSheet.kt:180–200`
**Issues:**
- The sheet says "Saves clean gallery copies", but it is a byte-for-byte copy including EXIF/GPS. That is misleading in a privacy-focused app.
- `fileSignature(name.lowercase() + "|" + size)` can treat two different photos with the same name and size as the same file, skipping a real save. Conversely, case-sensitive `RELATIVE_PATH = ?` can miss an existing album folder on OEMs that normalize path casing, creating duplicates.
- Saving from a video to album copies all tracks/metadata; if intended clean, it should scrub/remux or the copy should not be labeled clean.
**Fix:** Change the label to "Saves a copy..."; use stronger identity (name+size+dateTaken or query by relative path/name); keep consistency with clean-share expectations.

## P2-5 — `onAccessLevelUpdated` does not refresh on resume; external gallery changes go stale
**File:** `SiftViewModel.kt:183–190`
**Why:** The comment says re-check on resume, but refresh runs only when access level changed or `allMedia` is empty. Photos added/deleted in other apps are not seen until the user taps Refresh or reopens the app from cold. Combined with `restoredOutsideIds`, a photo restored outside Sift while app is backgrounded stays hidden as COMMITTED_TRASH until a manual refresh.
**Fix:** Track a refresh generation/last refresh timestamp and reload on every `ON_RESUME`, or at least when the app returns after a meaningful background interval.

## P2-6 — Phone Trash can include files trashed by other apps; Restore All is broad
**File:** `MediaStoreRepository.kt:61–79`, `BinReviewScreen.kt`
**Why:** `loadPhoneTrashMedia` queries all trashed images/videos in MediaStore, not only Sift-committed items. On OEMs where query returns other apps' trashed media, "Restore All" can restore files the user trashed elsewhere, and Sift marks them KEPT. Needs device verification; at minimum, scope to known committed IDs if the platform allows it.
**Fix:** Filter phone trash to IDs with Sift COMMITTED_TRASH decisions, or clearly label as Android system trash and preserve non-Sift items. Add confirm for Restore All.

## P2-7 — Album flick corner targets may be hard to hit and vanish early
**Files:** `SwipeablePhotoCard.kt:741–824`, `SwipeGestureMath.kt:47–64`
**Why:** Targets show only while `abs(dx) > 20 || abs(dy) > 20`, and commit requires dy < -69 dp and |dx| > 66 dp. The target labels mention ↖/↗ but the visual target is drawn near top center. A fast upward flick with small dx goes to Star instead of album; ambiguous between corner and top edge. Also no haptic when target lights (only threshold haptic).
**Fix:** Show a lit-target tick haptic, enlarge corner hit zones, and test with small screens and swapped left/right.

## P2-8 — Stack depth is mostly hidden by the top card
**File:** `SwipeablePhotoCard.kt:231–285`, `SwipeDeckScreen.kt:381–408`
**Math:** For a card area of height H, scale 0.945 leaves ~2.75% H hidden at bottom; translation 16 dp moves it down. For H ~ 500 dp, bottom edge extends only ~2 dp past top card. Cards 2/3 peek ~6–11 dp. Rotation gives small corner slivers. The effect exists but is likely barely visible, not a clear 3–4 card stack. Also bottom cards still set `contentDescription = item.displayName` and load full images, wasting memory/a11y noise.
**Fix:** Increase translate/scale difference (e.g., 0.9 / 0.8 / 0.7 with 24–64 dp offsets), add top vertical offset too so cards visibly fan below top, and test visually on device. Mark hidden cards as decorative for TalkBack.

## P2-9 — Theme skins are inconsistent and partly overridden
**Files:** `Theme.kt:169–197`, `SettingsSheet.kt:170–220`, many components hardcoding `KeepEmerald`, `AuroraTeal`, `Color(0xFF041A10)`, etc.
**Issues:**
- On Android 12+, turning on "Material You accents" makes `colorScheme` dynamic and completely ignores the selected skin. User picks Neon Arcade and sees wallpaper colors.
- "Darkroom light mode" remains visible and enabled for Film Lab / Neon Arcade / Paper Studio, even though it does nothing for them.
- Many screens/buttons/progress bars/FilterChips still hardcode emerald/teal/amber/black. Paper Studio and Neon Arcade look only partially themed (e.g., green progress ring, emerald filter selected states, green success accents in amber Film Lab).
**Fix:** Disable or override dynamic color when a non-Darkroom skin is active (or show a warning), hide the Darkroom light mode control for other skins, and move semantic colors into the MaterialTheme scheme / custom Sift color extension.

## P2-10 — Weekly progress ring is tiny, low-contrast, and semantically empty
**File:** `PhotoStackTile.kt:459–515`, `HomeHubScreen.kt:227–232`
**Issues:**
- "this week" is `8.sp`, below typical accessibility minimum; with large font settings the text may clip in the fixed 66 dp ring.
- White text/track over the hero has only a 10% top scrim; on bright images the ring text can disappear.
- No semantics/progressbar role; TalkBack only hears "N this week" as separate text, not "N of 50 cleaned this week".
- Goal 50 is hardcoded; no way to change; count is not unique cleaned photos (see P1-9).
**Fix:** Use at least 11–12 sp, add a solid dark pill/scrim behind ring, add `Modifier.semantics { progressBarRangeInfo = ...; contentDescription = ... }`, and allow goal selection / label "this week".

## P2-11 — Voice parser and UI language mismatch; no language choice
**Files:** `VoiceSwipeController.kt:70, 23`, `SettingsSheet.kt:116`
**Why:** Recognizer uses device locale, parser only English. Non-English users see a working-looking mic that never acts. Also only Keep/Bin/Star mentioned in UI copy, not Later; parser supports later/maybe/skip/wait. Could be seen as hidden feature or unexpected BIN from "delete" accidentally understood.
**Fix:** Use fixed English recognizer locale and state "English commands only", or use localized command sets; document all four commands and add a "Say: keep, bin, star, later" hint in UI.

## P2-12 — Album save snackbar hides failures when every item failed
**File:** `SiftViewModel.kt:1252–1264`
**Why:** If `saveItemsToAlbum` has `savedItems.isEmpty()`, `skippedCount == 0`, and all items failed, the message branch falls to "Couldn't save to X" only when savedItems empty (yes that branch exists) — but `canUndo` is `handledIds.isNotEmpty() || savedItems.isNotEmpty()`; failed items are not in handledIds so no Undo. Fine. But partial failures (some saved, some failed) show "Saved N to X" and drop failures; user is not told M items failed. `failedCount` is not mentioned in the message. Fix message include `failedCount` and keep failed cards visible (reset nonce already resets).
Also `ExecuteSaveToAlbum` calls `settingsRepository.setSavedAlbums(updatedPresets)` before save; even if all saves fail, the album preset stays promoted. That is probably okay, but mention.

## P2-13 — `openAlbumPicker` / `openShareOptions` while saving or deleted items
**File:** `SiftViewModel.kt:1037–1038`
**Why:** If album picker is requested while another save is in progress, it silently no-ops. Same for direct save. User taps "Save to album" and nothing happens, no explanation. Show "Saving... please wait" or queue the action.

## P2-14 — Album save makes copies appear as unsorted / changes totals unpredictably
**File:** `SiftViewModel.kt:1190–1205`
**Why:** Created copies get decision KEPT, so state excludes them from unsorted and keeps them in `allMedia`. On next cold refresh, saved copies are in MediaStore and DB decision KEPT is loaded (persisted), so they stay sorted; good. But `totalPhotosCount` increases, `storageBreakdown` includes copies, and allMedia list doubles album copies. Users may not expect "Save Copy" to grow their gallery, and "Save Copy" button can silently create many duplicates across albums; duplicate guard only checks target album name+size. Mention as product complaint; consider "move" option default and duplicate detection by content hash.

## P2-15 — Move & Bin Source label misleading
**Files:** `SaveToAlbumSheet.kt:170–180`, `SiftViewModel.kt:1177`
**Why:** "Move & Bin Source" copies file to new album and only stages original in Sift's Staging Bin (does not delete or move it). The original remains in gallery until user commits Trash; that's a safe design, but label "Move" can confuse. Also copying retains original metadata (P2-4).

---

# 5. UX / Product Criticisms (P3 and P2)

1. **No confirmation/progress on long saves or trash.** Save to album can take a long time for videos with no spinner, no disable of controls, and dismisses sheet immediately. Users can tap again or swipe.
2. **Settings order is long and mixed.** New security settings are far down; toggle rows themselves are not clickable (only the small Switch is); no search. Enabling App lock should validate device security first.
3. **Voice/swipe/haptic/sound feature defaults are aggressive.** `shakeToShuffleEnabled=true`, `swipeSoundsEnabled=true`, `blockScreenshots=true`, haptics true by default. Shake can trigger while phone is handled; sounds play on every swipe at 30% tone volume with no preview; screenshots blocked by default. Consider defaults off for shake, sounds, and block screenshots; let user preview sounds/haptics.
4. **Sound uses raw ToneGenerator beeps**, not soft shuffle sounds. ToneGenerator tones are beeps/acks and can sound cheap or jarring; no volume slider or preview. `ToneGenerator` is lazy and never released (`SiftSensory.kt:69`). It also ignores system sound-effects setting; may play in silent? STREAM_MUSIC respects volume but not mute/ringer mode.
5. **Haptic language may not be felt as distinct** on devices without amplitude control, and uses direct vibrator ignoring system haptic setting; two pulses etc. Need device matrix test.
6. **Empty state art is always animated infinitely**, plus AmbientBackdrop 16–21 s animations and hero sheen/drift. This can drain battery and distract on low-end devices or for motion-sensitive users. No "reduce motion" setting, no pause when screen off/background. Accessibility: no reduce-motion support.
7. **Album chips show covers but not current target state**; no preview of what will happen with "Move" mode; custom album name accepts names that collide case-insensitively with existing device albums and saved albums; no warning that MediaStore may create duplicate folders on OEMs.
8. **"Phone Trash needs Android 11 or newer" error on Android 10** forces permanent delete option, which is dangerous; on API 26–28 permanent delete is broken (P1-19).
9. **Toast/snackbar copy issues:** "Moved to Bin" for staging bin vs Android Trash might confuse; "Gallery clear" hero says every photo sorted but there may be staged bin/phone trash; "Reset sorting history" does not reset weekly stats; "Saved" message doesn't report failures; "Shuffled to a random photo" still appears when only one card exists or target equals current index (`SiftViewModel.kt:707–715`).
10. **Accessibility:** Hero ring 8sp; no content descriptions/test tags for several decorative icons (fine), but lock screen not scrollable, touch target for info/star overlays is 48dp (good), `EmptyBinPlaceholder` subtitle not centered, long text can clip; `SimilarCompareScreen` tile width 142dp and text may overflow on large fonts; no landscape-specific layouts; text scaling in fixed-height tiles (PhotoStackTile 100dp header, card dock buttons) can clip.
11. **Localization:** Almost all UI text is hardcoded English in Compose files; only app name/widget description in strings.xml. Voice parser English-only. Formatters likely Locale defaults but UI not localizable.
12. **Widget is stale and inaccurate:** Only refreshed on publish calls; batch bin/remove favorite can leave widget counts stale (P1-11). Button says "Clear 25 now" even when fewer than 25 remain. Widget shows counts when locked (P1-6). `WidgetSnapshotStore` stores counts in unencrypted preferences.
13. **No user-facing storage/access diagnostics:** If MediaStore query partially fails, banner says "Couldn't read part..." but no path to fix; if partial access on Android 14 picks only some photos, misses trash/albums etc. Onboarding says "Select full library or individual albums" on all APIs even though individual album selection is only a 14+ feature.
14. **Dangerous defaults / no undo for some destructive flows:** Phone Trash commit has system prompt, good; Restore All from phone trash has no confirmation; permanent delete confirm exists. No undo for "Restore All" or "remove from favorites" (minor).
15. **App size 70 MB debug** due to bundled ML Kit and multiple libraries; no ABI/resource shrinkage check for release; release signing config missing (build may produce unsigned). Need a release build check and size test.
16. **Release hygiene:** `targetSdk 35` while compileSdk 36 and date Dec 2026; Play likely requires API 36; lint warns. Dependencies ~1 year behind latest (compose BOM, AGP, media3, ExifInterface, Glance, lifecycle, core). `WRITE_EXTERNAL_STORAGE` still declared up to API 29 but not requested at runtime; scoped storage warning.
17. **No baseline profiles / perf tests** for 20k-image libraries; analysis scans entire library and writes SQLite every 64 items; Home recomputes derived snapshots and cover map O(N); clustering uses up to 160/240 slices (which can miss duplicates beyond slice caps) — quality/perf tradeoff. Mention algorithmic correctness criticism: capping buckets at 160/240 means duplicate detection is incomplete on large libraries; full daily recompute `buildMissions` with PriorityQueue and hourly etc fine.
18. **`AmbientBackdrop` and cards use hardcoded dark colors** across light Paper Studio; visual identity inconsistent.
19. **No explicit confirmation on enabling voice/listening**; mic button always present; system privacy indicator is only cue. Users may be recorded unintentionally by accidental taps or by voice setting staying on across deck opens.
20. **Lock screen message uses "Unlock Sift" but cannot be dismissed or disabled** as above.

---

# 6. Build, Lint, and Test Gaps

- **Lint fails** (`:app:lintDebug`): 1 error (P1-1), 31 warnings. List of warnings:
  - `ScopedStorage` on WRITE_EXTERNAL_STORAGE (manifest:30).
  - `OldTargetApi` targetSdk 35 vs 36.
  - Unused API-31 widget attrs on minSdk 26.
  - ~24 dependency version warnings (AGP, Gradle wrapper, Compose BOM, Coil, Media3, Glance, lifecycle, core, coroutines, ExifInterface, activity, junit-ext, espresso, Kotlin).
  - Compose `ModifierParameter` in `PhotoStackTile.kt:77` and `SwipeablePhotoCard.kt:123`.
  - `UseKtx` in MediaTrashManager (`Uri.parse`).
  - `ObsoleteSdkInt` `mipmap-anydpi-v26` (minSdk 26).
- **Missing tests for new code:** No tests for `PrivacyShareHelper`, `MediaStoreRepository`, `MediaTrashManager`, `PermissionManager`, `SiftHaptics`, `SiftSounds`, `VoiceSwipeController` (only parser test), `ShakeToShuffleEffect`, `AlbumCoverMap`, app lock/FLAG_SECURE, or any Compose screen. Only one instrumented test exists (onboarding render + SQLite).
- **Current unit tests pass** but they encode some of the buggy behavior (e.g., album save test only checks happy path; no failure/undo failure/concurrent swipe tests; no `binRemainingFromSameFolder` undo tests; no weekly stats undo/reset tests).
- **Test coverage report excludes** all UI components/screens/theme, MainActivity, widget (`build.gradle.kts` fileFilter), so jacoco numbers hide most of the risk.
- **No device/emulator verification** was possible in this environment; all MediaStore/sensor/speech/remux/lock findings need real-device tests before release.

---

# 7. Suggested Fix Order

1. **Security blockers:** P0-1 lock overlay input/accessibility/hiding, P0-2 lockout trap, P0-3 input gating under modals/lock, P0-4 offline voice guarantee, P0-5 voice negation/locale, allowBackup/widget privacy.
2. **Build and clean share:** P1-1 lint error + flag mapping, P1-2 large sample buffer, P1-3 metadata stripping/XMP, P1-4 generic share title.
3. **Undo/state correctness:** P1-9 decision log/stats, P1-10 same-folder undo, P1-12 stale album undo, P1-13 delete verification, P1-14 stale engine decisions, P1-15 pending request, P1-16/P1-17 album save concurrency/stuck card, P1-18 stale recompute snapshot, P1-19 pending trash persistence/API 26-28.
4. **Logic/UX:** P2-1 Quick Sprint scoring, P2-2 empty filter card, P2-3 album cover tracking, P2-9 theme skin consistency, P2-10 ring accessibility, P2-11 language, plus defaults/animations/perf.
5. **Hygiene:** targetSdk 36, dependency updates, lint warning cleanup, release build/signing/size check, add regression tests for every P0/P1 above.

---

## Quick "Try to Break It" Checklist for a Real Device

1. Turn on App lock with no device lock. Try turning it off. Rotate phone, press Back, use TalkBack, tap through the overlay.
2. Enable App lock, open deck with voice on, lock app, say "bin". Also say "don't delete".
3. Share a 4K high-bitrate video that contains GPS/creation metadata; verify the clean copy plays and has no location/XMP.
4. Swipe to Bin, tap Undo; go to Vault and check 7-day stats/ring.
5. Open Info on an unsorted photo, tap "Bin remaining unsorted in folder"; tap Undo; check all photos and bin count.
6. Save to album, let snackbar expire, press deck Undo.
7. Flick card to album, then immediately flick another while saving; check for stuck/invisible card.
8. Swipe a photo to Star, unstar in Vault, then save another photo from Vault; check favorites.
9. Reset sorting history, then save from Vault; check Staged Bin/Favorites.
10. Tap Keep, then shake/undo/filter before animation ends; jump back to that photo; check for auto-swipe.
11. Apply deck filter with zero matches.
12. Use Photo Roulette on an all-new gallery; check date cutoff and shuffle.
13. Restore from Phone Trash; check dates and sorted status.
14. Create album with same name as existing bucket differing by case; check duplicates.
15. Switch to Paper Studio/Neon Arcade with Material You enabled.
16. Open app with device locale set to non-English and try voice.
