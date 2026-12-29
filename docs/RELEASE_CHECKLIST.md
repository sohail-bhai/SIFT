# Sift — Release Checklist

## Release B.1 safety recovery (2026-12-27)

- [x] Final deletion guard on every destructive path and restored pending operation (JVM tests).
- [x] Global duplicate retention + survivor validation at planning and execution (JVM tests).
- [x] Honest storage accounting + SQLite v8 ledger backfill (JVM tests; migration instrumentation compiled).
- [x] Privacy coverage states and honest details/share wording (JVM tests).
- [x] Universal protection policy across Wrapped/Radar/plans/backup/sharing/execution (JVM tests).
- [x] Full local build: compile, unit tests (140), lint 0 errors, debug, androidTest assembly, unsigned release.
- [x] Root-cause CI workflow executable-bit fix committed in working tree.
- [x] `connectedDebugAndroidTest` passed on dedicated Android 35 emulator: 8 tests, 0 failures (synthetic data only).
- [device] Complete manual checklist rows D1–D18 in `docs/DEVICE_TEST_PLAN.md`.
- [ ] Owner authorizes push; verify CI run for current HEAD.
- [ ] Owner provides `keystore.properties` for signed release.

Status legend: `[x]` done and checked, `[ ]` not done, `[device]` needs a real phone or emulator.

## Code and build (done in this phase)

- [x] Offline manifest check: merged debug manifest has zero `INTERNET` / `ACCESS_NETWORK_STATE`.
- [x] JVM unit tests pass (see `docs/TEST_RESULTS.md`).
- [x] `lintDebug` has 0 errors.
- [x] Debug APKs build for all four ABIs.
- [x] Release APKs build (unsigned until the owner provides a keystore).
- [x] No destructive DB migration: schema v1→v5 uses `CREATE TABLE IF NOT EXISTS` and additive `ALTER TABLE`.
- [x] Backup v1 files still decode; v2 adds protection fields.
- [x] Secrets stay out of git: `keystore.properties`, `*.jks`, `*.keystore`, `local.properties` are ignored.

## Device validation (blocked without hardware)

- [device] Fresh install → permission onboarding on Android 10, 12, 13, 14 (partial access), 15/16.
- [device] Gallery load on internal storage, SD card, removed volume.
- [device] Swipe deck gestures, grid multi-select, zoom, undo, flick to album corners.
- [device] Autopilot sheet, review deck, album-save lock behavior.
- [device] Android trash, restore, permanent delete, API 26–28 legacy delete flow.
- [device] Album copy and undo; cover restore.
- [device] Clean share: JPEG, PNG, GIF, WebP, HEIC, motion photo, 4K video remux.
- [device] OCR on real screenshots; Screenshot inbox enable → index → clear.
- [device] Exact duplicate digest pipeline on real files (rename copy, verify category and revalidation).
- [device] App lock first frame (no preview flash), delayed relock, FLAG_SECURE.
- [device] Voice swipe with on-device speech pack; shake to shuffle; haptics and sounds.
- [device] Widget counts, locked state.
- [device] TalkBack pass; large font; landscape/tablet layouts; weekly ring size/contrast.

## Signing and publishing (owner only)

- [ ] Create an upload keystore; copy `keystore.properties.example` to `keystore.properties`; fill values. Keep both private.
- [ ] Build `bundleRelease` / `assembleRelease` with the owner keystore and verify signing.
- [ ] Choose the app license and add a LICENSE file.
- [ ] Fill Play Console data safety from `docs/DATA_SAFETY_DRAFT.md` after re-checking behavior.
- [ ] Replace the draft privacy policy with the owner-reviewed version.
- [ ] Prepare screenshots from synthetic fixture media only (see `docs/PLAY_LISTING_DRAFT.md`).
- [ ] Run a closed test track before production.

## Benchmark and evaluation before release

- [ ] Run synthetic fixture galleries (100 / 1,000 / 10,000 / 50,000 items) on a mid-range device and record real numbers in `docs/PERFORMANCE_BASELINE.md`.
- [ ] Build a synthetic screenshot OCR fixture set and record classifier confusion matrix.
- [ ] Measure duplicate precision/recall on synthetic copies (identical, resized, recompressed).
- [ ] Add Baseline Profiles after the first device measurement.

## Known gaps accepted for this release (documented)

- No semantic embeddings, face ML, video frame analysis, preference learning, time machine, radar, wrapped or pixel-redaction inspector yet. See `docs/IMPLEMENTATION_ROADMAP.md`.
- Localization is English only.
- Largest APK size comes from bundled ML Kit OCR.
