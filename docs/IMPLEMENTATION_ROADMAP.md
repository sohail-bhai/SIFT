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
7. Home and completion experience refresh: new Autopilot summary card, Screenshot inbox card, real plan numbers.

Still open from Release B:
- Synchronized zoom and "keep multiple" compare conveniences.
- Screenshot index details/throttling for very large libraries (measured on device).
- Device tests for the new sheets and real-file digest/inbox flows.

## Release C — Intelligent Gallery (planned, not built)

- Natural language search: Layer 1 deterministic parser (dates, size, duration, type, bucket, category, quality) + Layer 2 local metadata / `screenshot_facts` search. Layer 3 semantic embeddings only if a small offline model with clear license is validated; otherwise document as unavailable.
- Smart collections with custom rule-based queries.
- Personalized preference learning: smoothed, time-decayed category/folder/bucket preferences with view/reset/disable UI; never bypasses protection.
- Video intelligence: metadata-based flags first (exists partly in missions); keyframe sampling with bounded work, side-by-side compare, trim export with explicit quality warning (needs device + MediaMuxer work).
- Privacy Inspector: detect GPS/EXIF/links/QR/text in share flow; irreversible pixel redaction export; manual boxes; clean share sheet entry.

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
