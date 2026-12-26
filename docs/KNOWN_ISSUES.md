# Sift — Known Issues

Classified by impact. "Device" = cannot be verified without hardware.

## Open — high/medium

1. **No device verification.** Every runtime path is untested on hardware: new Autopilot sections (simulator, saved plans), Screenshot inbox sheet, Best Shot explanation in compare, Settings screenshot-index toggle, lock first frame, MediaStore trash/restore, album copy, clean share/remux, OCR on real screenshots, real-file SHA-256 reads and revalidation, voice, sensors, widget, partial access. New UI has never been viewed.
2. **Exact digest policy limits.** Files larger than 256 MB are never hashed (skipped from "Verified identical copies"). Hashing reads full file bytes on IO; throughput on huge libraries is unmeasured. Cache validity depends on MediaStore `dateModifiedSec` and size; a content change without size or modified-time change would keep an old digest until re-checked at review (review re-reads fresh SHA-256 for verified candidates only).
3. **Screenshot inbox index coverage.** Facts are extracted only when the opt-in index is on and OCR succeeds. If OCR fails, the category/facts stay pending and retry next session. Extractor heuristics (merchant, expiry keywords, numeric date order) are locale-aware but text-pattern based and can miss unusual layouts. Raw OCR text is intentionally never stored, so search can only use structured facts.
4. **Pending trash on API 26–28.** Manifest caps `WRITE_EXTERNAL_STORAGE` at API 28, but runtime request path and legacy partial-delete handling are not device-tested. Android 10 (API 29) partial delete + recoverable security flow needs device tests.
5. **Stale programmatic swipe race (P1-15).** Audit fix exists in `SwipeDeckScreen`/`SwipeablePhotoCard` but has no test; verify shuffle/jump/undo mid-animation on device. Deck decision actions are now locked during album save (VM test), but gesture-level behavior needs a device.
6. **Protection gaps.** No Android `IS_FAVORITE` import, no protected date-ranges or events, no cluster/album-level protect UI. Protected folders are matched by bucket name, path segment, or filename prefix — not by volume identity.
7. **Simulator cost.** Each derived snapshot runs the planner five extra times for the simulator. The 4,000-item JVM fixture passes, but large-library timing on a phone is unmeasured.
8. **Saved plans are plain SQLite rows.** No encryption; same as other triage data. Loading a saved plan after deleting/changing files or protecting items revalidates and can report a large honest shortfall; it does not silently re-target.
9. **Weekly ring accessibility** (8 sp text, no progressbar semantics) unchanged. No reduced-motion support; fixed-tile large-font clipping unaddressed; landscape/tablet layouts unverified.
10. **Localization.** UI text is hardcoded English; voice parser English-only; numeric date interpretation uses locale country (US/CA month-first, else day-first) which can still misread ambiguous dates.

## Open — low / UX

11. Empty filtered deck state needs UX verification.
12. Saved album copies keep metadata and increase gallery counts; wording is honest, but there is no true "move".
13. `AUDIT_REPORT.md` at repo root is the historical December 16 report; `docs/BASELINE_AUDIT.md` contains the revalidated status.
14. Best Shot does not detect faces or eyes; it uses measured signal only (sharpness, exposure, clipping, resolution, original bonus).
15. Screenshot inbox actions: calendar intent and link confirm flow are untested on device; calendar insert availability depends on an installed calendar app.
16. Simulator comparison is read-only (shows trade-offs); it does not offer one-tap "apply option" beyond the existing target/mode/protection controls.

## Planned (not built) — see IMPLEMENTATION_ROADMAP.md

- Deterministic natural-language search + metadata/facts search, smart rule-based collections, preference learning, video keyframes/trim, pixel-redaction privacy inspector, time machine, radar, wrapped recap, Baseline Profiles/Macrobenchmark, ML fixture evaluation.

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
