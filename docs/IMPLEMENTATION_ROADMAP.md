# Sift — Implementation Roadmap

Release groups follow the master brief. Status is honest: JVM tests prove logic only; device behavior needs hardware.

## Release A — Trustworthy Foundation (done, code + JVM; device verification pending)

Done:
- Phase 0 baseline audit, audit revalidation, feature registry, architecture and test docs.
- Screenshot safety split: `OTP_CODE` vs `PAYMENT_RECEIPT` (+ regression tests); OTP mission no longer includes receipts/tickets/payment screens.
- Protection layer (`ProtectionEngine`, `protected_media` table, protected folders, details-sheet protect toggle, folder chips in Autopilot) enforced in planner and review deck.
- Storage Autopilot planner (targets, modes, exclusions, shortfall, retained-copy invariant, revalidation) with tests; Home entry + sheet + review deck integration.
- Same-folder Bin undo for non-deck items.
- Baseline docs, CI workflow, README/privacy docs.
- `FLAG_SECURE` moved to `MainActivity.onCreate` before the first frame (startup mirror) + deck actions locked while an album save runs, with VM test.
- Weekly stats compensation tests (swipe, undo, restore, reset, committed trash).
- Analysis cache hygiene: orphan insight/digest/facts pruning on FULL access; `analysisVersion` re-analysis; clipping ratios.
- Backup v2 includes protected IDs, protected folders and screenshot-index setting; v1 still decodes. Android `IS_FAVORITE` import still open (device/library work).

Device-pending for Release A:
- Legacy API 26–28 delete/write-permission handling verification.
- Stale pending-swipe race on device; empty filter UX; accessibility polish (weekly ring semantics).

## Release B — Signature Product (done on JVM; device verification pending)

Done:
1. Byte-identical digest pipeline (size → head/tail probe → full SHA-256, cached, 256 MB cap) with "Verified identical copies" plan category (risk 0), keeper retention, protection enforcement, fresh revalidation before review; separate from perceptual similarity. Incremental in analysis; cached digests also feed the planner with no I/O.
2. Cleanup Simulator: five hypothetical plans via the real planner (Lowest risk, Balanced 1 GB, Keep Camera, Thorough 1 GB, All safe items), overlap-free per option.
3. Saved plans: store request + candidate IDs in SQLite; load rebuilds the plan and revalidates protection/decisions/digests; delete supported.
4. Best Shot Intelligence: sharpness, exposure, highlight/shadow clipping ratio, resolution, original-vs-chat-copy bonus, explanations, multiple suggestions, manual keep override in Similar compare. No face detection (no validated offline model/license; no fake ML).
5. Similar compare: explanation line, Best shot badge, alternative suggestion, manual keep toggles (synchronized zoom and preferred-original controls still open).
6. Screenshot Intelligence inbox: locale-aware dates, expiry/upcoming dates, amounts/currency, merchant, URLs, PNR/UTR/order/tracking refs; sections (likely expired, upcoming, financial records, study material, needs review); copy facts, protect, calendar intent, open link only after confirm; opt-in index, clearable; raw OTP digits never stored; tests.
7. Home and completion experience refresh: Autopilot summary card, Screenshot inbox card, real plan numbers.

Still open from Release B:
- Synchronized zoom and "keep multiple" compare conveniences.
- Screenshot index details/throttling for very large libraries (measured on device).
- Device tests for the new sheets and real-file digest/inbox flows.

## Release C — Intelligent Gallery (in progress: search + smart collections done on JVM)

Done:
- **Deterministic offline natural-language search:** `SearchQueryParser` + `GallerySearchEngine`. Parses dates (last/this week/month/year, last N days/weeks/months/years, today, yesterday, on this day, years, months, ISO dates, before/after/since), type (photo/video/screenshot), size (over/under), duration (longer/shorter), `folder:`/`album:`/`bucket:`, `camera:` (EXIF read on demand), screenshot categories (OTP, payment receipt, meme, notes), quality (blurry/dark, duplicates, similar, heavy/space hogs), decisions (unsorted, kept, favorites, binned), quoted phrases, and sort (newest/oldest/largest first). Results use file names, folders, MIME type, screenshot category and stored facts (merchant, links, reference codes, amounts, dates) — never raw OCR text. Chips show how the query was parsed. Search sheet with example queries, results grid (first 60, tap for details), and "Review in swipe deck" via `MissionType.SEARCH_RESULTS`.
- **Saved smart collections:** SQLite `smart_collections` (DB v6), max 25, duplicate query rejected, optional name (auto name if blank), live match count, open to rerun with relative dates re-evaluated, delete. Camera-based collection counts use cached camera names until the collection is opened. Not yet in backup v2.
- Tests: GallerySearchTest (8), SiftViewModelTest search/camera/deck tests (3). Total 15 suites, 102 tests.

Still planned from Release C:
- Personalized preference learning: smoothed, time-decayed category/folder/bucket preferences with view/reset/disable UI; never bypasses protection; off by default.
- Video intelligence: metadata-based flags with tests; keyframe sampling/trim export need device + MediaMuxer work.
- Privacy Inspector: EXIF GPS / links / OTP-flag / chat-copy risk view in share/details; irreversible pixel redaction export (device work; only if honest and tested).
- Layer 3 semantic embeddings: only if a small offline model with clear license is validated; otherwise document as unavailable.
- Optional: backup v3 including smart collections (needs owner decision).

## Release D — Premium Experience (planned, not built)

- Gallery Time Machine: monthly growth from MediaStore dates; local snapshots from install onward (never fabricated).
- SIFT Radar: incremental new-clutter detection, opt-in notifications (device), storage forecasting only with enough history.
- Gallery Wrapped with locally generated recap images, sensitive/protected media excluded by default.
- Design system pass (tokens, typography scale, shapes, motion, haptic patterns, reduce-motion support).
- Accessibility: TalkBack semantics, weekly ring size/contrast, large fonts, landscape/tablet layouts, non-gesture alternatives.
- Performance: Baseline Profiles, Macrobenchmark, synthetic fixture galleries (JVM 4,000-item fixture exists; device 100 → 100k still needed), paging if needed, batched writes, profile before/after.

## Release E — Production (planned)

- Device validation matrix using synthetic fixture media (never the owner's photos).
- ML evaluation dataset (synthetic fixtures): confusion matrix for screenshot categories, duplicate precision/recall, latency/memory/APK size measurements.
- Documentation drafts exist: `PLAY_LISTING_DRAFT.md`, `DATA_SAFETY_DRAFT.md`, `RELEASE_CHECKLIST.md`, `ATTRIBUTION.md`; owner must review and complete.
- Signed release via owner keystore (`keystore.properties`); Play closed test.
- Optional: install Android SDK 37 + Kotlin 2.5 to adopt newer AndroidX versions.
