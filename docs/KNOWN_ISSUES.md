# Sift — Known Issues

Classified by impact. "Device" = cannot be verified without hardware.

## Open — high/medium

1. **No byte-identical duplicate proof yet.** Autopilot's "Similar copies" uses perceptual clusters (dHash). It is labeled similar, not verified identical. Exact digest grouping (size → head/tail → SHA-256) is not implemented. (Planned Release B)
2. **Partial album-save concurrency.** The deck stays interactive while an album copy is being written. A swipe on a saving source item can race the save completion decision. (Code analysis; needs lock or conflict resolution)
3. **Weekly stats after undo/reset.** SQLite logs only real decision changes and deletes latest log rows on undo, but there is no dedicated regression test, and interactions between restore-from-bin, album save and reset deserve verification.
4. **App lock first frame (privacy shield).** `FLAG_SECURE` is applied in a Compose `SideEffect`. A brief first frame can appear without the flag when starting with screen blocking enabled. Move to `onCreate` before `setContent`.
5. **Pending trash on API 26–28.** Manifest caps `WRITE_EXTERNAL_STORAGE` at API 28, but the runtime request path and legacy partial-delete handling are not device-tested. Android 10 (API 29) partial delete + recoverable security flow needs device tests.
6. **Stale programmatic swipe race (P1-15).** Audit fix exists in `SwipeDeckScreen`/`SwipeablePhotoCard` but has no test; verify shuffle/jump/undo mid-animation on device.
7. **Analysis cache hygiene.** Insights for deleted media are never pruned; cache has no analysis version field. OCR-failed screenshots retry every session (intended, but could be throttled).
8. **Autopilot plan persistence.** Plans are recomputed, not saved/resumed. No multi-plan Pareto comparison UI and no dedicated simulator screen yet.
9. **Protection gaps.** No Android `IS_FAVORITE` import, no protected date-ranges or events, no cluster-level/album-level protect UI. Protected IDs and protected folders are not included in backup JSON (backup schema v1).
10. **Device verification unavailable.** MediaStore trash/restore, album copy, clean share/remux, OCR on real screenshots, voice, shake, widget, lock flow, partial access — all untested at runtime.

## Open — low / UX

11. Weekly ring size/semantics (8 sp text, no progressbar semantics) unchanged.
12. Empty filtered deck state needs UX verification.
13. Localization: UI text hardcoded English; voice parser English-only (documented in settings).
14. Reduce-motion support, landscape/tablet layouts, large-font clipping in fixed tiles not addressed.
15. Saved album copies keep metadata and increase gallery counts; wording is honest, but there is no true "move".
16. Screenshot extraction (dates, expiry, amounts, PNR), indexed search and inbox are not implemented.
17. No semantic search, face-based best-shot, video frame analysis, preference learning, time machine, radar, wrapped or privacy inspector yet.
18. `AUDIT_REPORT.md` at repo root is the historical December 16 report; `docs/BASELINE_AUDIT.md` contains the revalidated status.

## Fixed in this phase

- Payment receipts classified as disposable clutter (now `PAYMENT_RECEIPT`, soft-protected, excluded from OTP mission and Quick Sprint boost).
- No protection layer; planner could propose protected/important items.
- Same-folder Bin offered no Undo for items outside the deck.
- Old DB category values now safely reload as `UNKNOWN` and get re-analyzed.

## Environment

- Android SDK 37 / Kotlin 2.5 not installed → dependency upgrades blocked (AGP 9.2.1, Kotlin 2.2.10, compileSdk 36 kept).
- Release signed only when `keystore.properties` exists (owner must supply).
