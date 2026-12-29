# Sift — Next Task

## Immediate — Release B.1 follow-through

1. `:app:connectedDebugAndroidTest` passed on the dedicated Android 35 emulator (8 tests). Complete the manual checklist rows D1–D18 in `docs/DEVICE_TEST_PLAN.md` on the emulator/device with synthetic fixtures only.
2. Push the local B.1 commit only after owner authorization; then check the GitHub Actions run (workflow now does `chmod +x gradlew`; index mode is 100755).
3. Provide `keystore.properties` for a signed release. Do not add features until device safety checks pass. (continuation prompt)

You are continuing development of Sift (offline Android gallery manager, package `com.sohail.sift`, repo `F:\sohail\IMAGE SORTER`, GitHub `sohail-bhai/SIFT`, branch `main`). Read this file, then `docs/PROJECT_STATE.md`, `docs/KNOWN_ISSUES.md`, `docs/IMPLEMENTATION_ROADMAP.md`, `docs/ARCHITECTURE.md`, and `docs/DECISION_LOG.md` before changing code. Do not push to GitHub without owner approval. Keep the app 100% offline (no INTERNET/ACCESS_NETWORK_STATE). No device/emulator is available; never claim runtime behavior without measurement.

## Current state

- Last verified: `./gradlew.bat :app:compileDebugKotlin :app:testDebugUnitTest :app:lintDebug :app:assembleDebug :app:assembleDebugAndroidTest :app:assembleRelease --console=plain` → see `docs/TEST_RESULTS.md` (17 suites, 119 tests, 0 failures; lint 0 errors, 22 warnings, 1 hint).
- Schema v7 (`gallery_snapshots`). Backup v3 (smart collections + new settings). All JVM-buildable roadmap items below are done; the rest needs a device or owner action.
- Release C on JVM: deterministic search + smart collections (v6), optional learned ordering (`PreferenceModel`), video metadata flags (`VideoIntelligence`), privacy risk view (`PrivacyInspector`).
- Release D on JVM: Gallery Time Machine (`GalleryTimeMachine` + snapshots + `TimeMachineSheet`), SIFT Radar (`ClutterRadar` + opt-in settings + Home card), Gallery Wrapped (`GalleryWrapped` + `WrappedSheet`), reduced-motion-aware screen transition; weekly ring semantics verified in code.
- Release E on JVM: synthetic evaluation fixtures (`ReleaseEEvaluationTest`: screenshot category precision/recall, fact extraction, duplicate precision/recall).

## Exact next tasks (in order, pick highest value)

1. **Device verification (blocked, highest value once hardware exists).** Install the debug build on a synthetic fixture gallery (never personal photos) and check:
   - Home cards and sheets: Time Machine, Wrapped, Radar card ("Mark seen"), Settings → Personalized ordering + Reset + SIFT Radar, details "Privacy check" + "Video signals", share privacy line, Search sheet, Autopilot, Screenshot inbox.
   - First frame `FLAG_SECURE`, app lock delays, Back handling and input gate for new sheets.
   - MediaStore trash/restore/delete, real-file digest reads + revalidation, OCR + facts indexing, camera EXIF scan timing, album-save lock, 4K share remux, voice, sensors, widget.
   - TalkBack pass (weekly ring, new cards), large fonts, landscape/tablet layouts, reduced-motion (system animation scale 0).
2. **Performance measurement (blocked on device).** Baseline Profiles + Macrobenchmark; synthetic fixture galleries 100 / 1,000 / 10,000 / 50,000; record derived-snapshot time (now also builds Time Machine, Radar, Wrapped, preference ordering), search/collection counts, EXIF camera scan.
3. **Owner actions (blocked).**
   - Provide `keystore.properties` for a signed release; run `docs/RELEASE_CHECKLIST.md`.
   - Review and complete `docs/PLAY_LISTING_DRAFT.md`, `docs/DATA_SAFETY_DRAFT.md`, `PRIVACY.md`; submit to Play closed test.
   - Decide whether to install SDK 37 / Kotlin 2.5 to adopt newer AndroidX versions.
4. **Optional future code work (only if the owner asks).**
   - Video keyframes + trim export (MediaMetadataRetriever/MediaMuxer, device tests required).
   - Pixel-redaction privacy export (bitmap draw + MediaStore write, device tests required; must stay honest).
   - Radar notifications (opt-in channel; device).
   - Wrapped image export (bitmap/Compose capture; device).
   - Semantic embeddings only with a small, clearly licensed, validated offline model; otherwise keep it documented as unavailable.
   - Real-world ML evaluation set (synthetic fixtures are in place); Android `IS_FAVORITE` import; Compare synchronized zoom.

## Commands

```
./gradlew.bat :app:compileDebugKotlin :app:testDebugUnitTest :app:lintDebug :app:assembleDebug :app:assembleDebugAndroidTest :app:assembleRelease --console=plain
```
Test report XML: `app/build/test-results/testDebugUnitTest/*.xml`; lint text: `app/build/intermediates/lint_intermediate_text_report/debug/lintReportDebug/lint-results-debug.txt`.

Note: the full check set can take >2 minutes; run it in the background to a log file and poll it.

## Rules to keep

- Update `docs/PROJECT_STATE.md`, `TEST_RESULTS.md`, `KNOWN_ISSUES.md`, `DECISION_LOG.md`, `NEXT_TASK.md` after meaningful milestones.
- Never fake ML, never report estimates as verified reclaimed storage, never trash automatically, keep protection enforced in both planning and execution/review.
- Learned ordering must stay off by default, viewable, resettable and ordering-only (never bypass protection or decisions).
- No destructive DB migrations; add tables/columns with defaults and tests.
- Search/index data stays on the device; never store raw OCR text or OTP digits; smart collections stay local; radar and preference data stay local.
- Do not commit/keep secrets; `keystore.properties`, `.jks`, `local.properties`, build outputs are gitignored.
