# Sift — Known Issues

Classified by impact. "Device" = cannot be verified without hardware.

## Release B.1 status update

- Fixed on JVM with regression tests: final deletion protection (stale identity/decision/protection/retention/incomplete verification), global duplicate keeper retention, honest storage accounting (Phone Trash never shown as freed; failed verification records nothing), privacy coverage (uninspected video/unsupported/failed EXIF stay unknown), universal protection policy (Wrapped/Radar/plans/backup/sharing/execution), partial-load pruning/snapshot gate, app-lock session flags, recompute self-cancel, backup additive protection.
- Still open: Android runtime verification of the above on device/emulator (see `docs/DEVICE_TEST_PLAN.md`), MediaStore trash/permanent-delete coordinator behavior on API levels, migration instrumentation execution, real-file rehash timing, UI viewing/TalkBack/layout, signing keystore, push/CI for current HEAD. Storage accounting limitations: observed filesystem delta is an observation, not exact per-file proof; Android Trash stays recoverable and is never counted as freed. Privacy limits: no pixel-redaction export; metadata inspection is not a content scan.

## Open — high/medium

1. **No device verification.** Every runtime path is untested on hardware: new Autopilot sections (simulator, saved plans), Screenshot inbox sheet, Best Shot explanation in compare, Settings screenshot-index toggle, lock first frame, MediaStore trash/restore, album copy, clean share/remux, OCR on real screenshots, real-file SHA-256 reads and revalidation, voice, sensors, widget, partial access. New UI has never been viewed.
2. **Exact digest policy limits.** Files larger than 256 MB are never hashed (skipped from "Verified identical copies"). Hashing reads full file bytes on IO; throughput on huge libraries is unmeasured. Cache validity depends on MediaStore `dateModifiedSec` and size; a content change without size or modified-time change would keep an old digest until re-checked at review (review re-reads fresh SHA-256 for verified candidates only).
3. **Screenshot inbox index coverage.** Facts are extracted only when the opt-in index is on and OCR succeeds. If OCR fails, the category/facts stay pending and retry next session. Extractor heuristics (merchant, expiry keywords, numeric date order) are locale-aware but text-pattern based and can miss unusual layouts. Raw OCR text is intentionally never stored, so search can only use structured facts.
4. **Pending trash on API 26–28.** Manifest caps `WRITE_EXTERNAL_STORAGE` at API 28, but runtime request path and legacy partial-delete handling are not device-tested. Android 10 (API 29) partial delete + recoverable security flow needs device tests.
5. **Stale programmatic swipe race (P1-15).** Audit fix exists in `SwipeDeckScreen`/`SwipeablePhotoCard` but has no test; verify shuffle/jump/undo mid-animation on device. Deck decision actions are now locked during album save (VM test), but gesture-level behavior needs a device.
6. **Protection gaps.** No Android `IS_FAVORITE` import, no protected date-ranges or events, no cluster/album-level protect UI. Protected folders are matched by bucket name, path segment, or filename prefix — not by volume identity.
7. **Simulator cost.** Each derived snapshot runs the planner five extra times for the simulator. The 4,000-item JVM fixture passes, but large-library timing on a phone is unmeasured.
8. **Saved plans are plain SQLite rows.** No encryption; same as other triage data. Loading a saved plan after deleting/changing files or protecting items revalidates and can report a large honest shortfall; it does not silently re-target.
9. **Accessibility follow-through.** Weekly ring now has progressbar semantics + a content description and the hero/backdrop/empty-state/screen transition respect the system animation-off setting. A full TalkBack pass, large-font clipping (fixed tiles) and landscape/tablet layouts still need a device.
10. **Localization.** UI text is hardcoded English; voice parser English-only; numeric date interpretation uses locale country (US/CA month-first, else day-first) which can still misread ambiguous dates.

## Open — search and smart collections (new)

10a. **Search covers metadata and stored facts only.** Text terms match file names, folders, paths, MIME type, screenshot category names and stored screenshot facts (merchant, links, reference codes, amounts, dates). Raw OCR text is never stored or searched. With the screenshot index off, unindexed screenshots cannot be found by merchant, amount, reference code or link.
10b. **Camera search timing is unmeasured on device.** The first `camera:` query reads EXIF for every non-video item that matches the other filters (one cache entry per item per library load, including items without a camera name). On a large library this can take time; results show when the scan finishes ("Reading camera names from photo details…"). The cache is in memory only and clears on refresh.
10c. **Smart collections are in backup v3.** Backup v3 adds smart collections and the new preference/radar settings; v1 and v2 files still import. Collections imported from a backup are deduped by query and capped at 25.
10d. **Camera collection counts can read 0 until opened.** Counts recompute on library refresh, search open, save and delete. A camera-based collection opened for the first time triggers the EXIF scan, then counts become accurate. Counts also become stale after swipes until the sheet is reopened.
10e. **Search parser limits.** Supported: relative periods and last N units, today/yesterday, on this day, years, months, ISO dates, before/after/since; photo/video/screenshot; over/under size and duration (kb/mb/gb; s/sec/min/hr); folder:/album:/bucket:, camera:, otp/receipt/meme/notes; blurry/dark, duplicates, similar, heavy/space hogs, unsorted/kept/favorites/binned; quoted phrases; newest/oldest/largest first. Not supported: "between X and Y", `sort:` tokens, multiple camera or kind values, more than one time unit in a phrase. Bare "may" is treated as text; use "may 2025" or "in may" for the month.
10f. **Search result grid shows at most 60 items.** The sheet says so and "Review in swipe deck" opens all results. The sheet UI, keyboard, and back handling were never viewed on a device.

## Open — low / UX

11. Empty filtered deck state needs UX verification.
12. Saved album copies keep metadata and increase gallery counts; wording is honest, but there is no true "move".
13. `AUDIT_REPORT.md` at repo root is the historical December 16 report; `docs/BASELINE_AUDIT.md` contains the revalidated status.
14. Best Shot does not detect faces or eyes; it uses measured signal only (sharpness, exposure, clipping, resolution, original bonus).
15. Screenshot inbox actions: calendar intent and link confirm flow are untested on device; calendar insert availability depends on an installed calendar app.
16. Simulator comparison is read-only (shows trade-offs); it does not offer one-tap "apply option" beyond the existing target/mode/protection controls.

## Open — Release C/D/E JVM items (new)

17. **New sheets and cards never viewed on a device.** Time Machine, Wrapped, Home Radar card, Settings personalization/radar section, details Privacy check, Video signals row, share privacy line: UI, scrolling, Back and input gate are untested.
18. **Learned ordering limits.** Only Quick Sprint ordering is affected (0..10 bonus). Needs at least 5 swipe signals after reset within the last 120 days; decisions before the reset timestamp are ignored. Her mapping uses folder name and item type only.
19. **Video intelligence is metadata only.** It never opens a video; keyframes and trim export are not built. 4K means width ≥ 3840 or height ≥ 2160; “heavy” means ≥ 100 MB; “long” means ≥ 1 minute.
20. **Privacy Inspector limits.** Risk view only — no pixel redaction export. It relies on EXIF presence flags, stored screenshot facts (only when the screenshot index is on) and folder classification; video metadata is not checked and the report says so.
21. **Time Machine limits.** History comes from item dates; months before install have no snapshots and are not fabricated. Snapshots are per-month totals (max 24) overwritten on refresh only when count/bytes/unsorted change. No storage forecasting yet.
22. **SIFT Radar limits.** No notifications (device). Baseline is a timestamp: re-dated older files or clock changes can move items in or out of “new”. Items with any decision are ignored.
23. **Wrapped limits.** Current-year only; protected and committed-trash items excluded; no image export.
24. **Synthetic evaluation is fixture-only.** Precision/recall of 1.0 comes from hand-written texts and digests, not real screenshots or real duplicate files.

## Planned (not built) — see IMPLEMENTATION_ROADMAP.md

- Device verification of all new surfaces; video keyframes/trim; pixel-redaction export; Radar notifications; Wrapped image export; Baseline Profiles/Macrobenchmark; device validation matrix; signed release/Play submission; semantic embeddings (only with a validated offline model).

## Fixed in this phase

- Byte-identical proof now exists (full SHA-256, cached, verified category, fresh revalidation before review).
- App lock first-frame `FLAG_SECURE` gap: flag now set in `onCreate` before content using a synchronous startup mirror.
- Album-save race: deck swipe/batch/undo/jump/shuffle/filter ignored while a save is running.
- Weekly stats undo/reset/restore/commit now have regression tests.
- Analysis cache orphan rows are pruned on full access; cache has an analysis version.
- Protection is included in backup JSON v2 (protected IDs + folders + screenshot-index flag).
- Saved plans are stored and revalidated; simulator comparison exists.
- Similar-cluster keeper bug avoided: keeper is never a `SIMILAR_COPY` candidate (it can still be evaluated by independent single-item rules).

## Environment

- Android SDK 37 / Kotlin 2.5 not installed → dependency upgrades blocked (AGP 9.2.1, Kotlin 2.2.10, compileSdk 36 kept).
- Release signed only when `keystore.properties` exists (owner must supply).
- No device or emulator available.
