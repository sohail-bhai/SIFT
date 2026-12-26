# Sift — Implementation Roadmap

Release groups follow the master brief. Status is honest: JVM tests prove logic only; device behavior needs hardware.

## Release A — Trustworthy Foundation (in progress)

Done in this phase:
- Phase 0 baseline audit, audit revalidation, feature registry, architecture and test docs.
- Screenshot safety split: `OTP_CODE` vs `PAYMENT_RECEIPT` (+ regression tests); OTP mission no longer includes receipts/tickets/payment screens.
- Protection layer v1 (`ProtectionEngine`, `protected_media` table, protected folders, details-sheet protect toggle, folder chips in Autopilot) enforced in planner and review deck.
- Storage Autopilot planner (targets, modes, exclusions, shortfall, retained-copy invariant, revalidation) with tests; Home entry + sheet + review deck integration.
- Same-folder Bin undo for non-deck items.
- Baseline docs, CI workflow, README/privacy docs.

Remaining for Release A:
- Move `FLAG_SECURE` into `onCreate` before content (first-frame privacy).
- Add tests for weekly-stats log compensation on undo/reset and for stale pending-swipe.
- Freeze deck input while an album save is running, or resolve conflicts on completion.
- Prune orphan insight rows when access is FULL; add analysis version field to cache.
- Legacy API 26–28 delete/write-permission handling verification.
- Protection in backup JSON (schema v2) and Android `IS_FAVORITE` import.

## Release B — Signature Product (partially done)

Done:
- Storage Autopilot v1 (estimate-only plan, review deck, honest shortfall).
- Basic cleanup simulator can be derived from the same planner (mode/target/exclusions already act as "what if").

Next:
1. Byte-identical digest pipeline (size → head/tail → full SHA-256, cached) with "Verified identical copies" category and revalidation before trash; separate from perceptual similarity.
2. Cleanup Simulator screen using planner with multiple hypothetical requests side by side (lowest risk / fewest decisions / balanced).
3. Save/resume plans (DataStore or table with candidate IDs + request; revalidate on load).
4. Best Shot Intelligence: exposure clipping, shadow clipping, face visibility (bundled ML Kit face detection if size/licensing accepted), explanations, multiple suggestions, manual override. Never attractiveness/identity judgments.
5. Enhanced similarity compare: synchronized zoom, keep-multiple, preferred original, reason chips.
6. Screenshot Intelligence inbox: structured extraction (dates, amounts, merchants, PNR/UTR patterns), sections (possibly expired, upcoming, financial records, study material), actions (copy text, search, protect, calendar intent), privacy-safe extraction (do not store raw OTP; allow index clear).
7. Home and completion experience refresh using real numbers.

## Release C — Intelligent Gallery

- Natural language search: Layer 1 deterministic parser (dates, size, duration, type, bucket, category, quality) + Layer 2 local metadata/OCR index. Layer 3 semantic embeddings only if a small offline model with clear license is validated; otherwise document as unavailable.
- Smart collections with custom rule-based queries.
- Personalized preference learning: smoothed, time-decayed category/folder/bucket preferences with view/reset/disable UI; never bypasses protection.
- Video intelligence: metadata-based flags first (size, duration, screen recordings, chat videos); keyframe sampling with bounded work; side-by-side compare; trim export with explicit quality warning.
- Privacy Inspector: detect GPS/EXIF/faces/QR/text in share flow; irreversible pixel redaction export; manual boxes; clean share sheet entry.

## Release D — Premium Experience

- Gallery Time Machine: monthly growth from MediaStore dates; local snapshots from install onward for storage history (never fabricated).
- SIFT Radar: incremental new-clutter detection, optional opt-in notifications, storage forecasting only with enough history.
- Gallery Wrapped with locally generated recap images, sensitive/protected media excluded by default.
- Design system pass (tokens, typography scale, shapes, motion, haptic patterns, reduce-motion support).
- Accessibility: TalkBack semantics, weekly ring size/contrast, large fonts, landscape/tablet layouts, non-gesture alternatives.
- Performance: Baseline Profiles, Macrobenchmark, synthetic fixture galleries (100 → 100k), paging if needed, lazy thumbnails, database indexes, batched writes, profile before/after.

## Release E — Production

- Unit + invariant tests for every new engine; Compose/instrumentation tests on a test device with fixture media (never the owner's photos).
- ML evaluation dataset (synthetic fixtures), confusion matrix for screenshot categories, duplicate precision/recall, latency/memory/APK size measurements.
- Documentation set: README, PRIVACY, CHANGELOG, Play listing draft, Data Safety draft (based on real behavior; no compliance claim), release checklist.
- Signed release via owner keystore (`keystore.properties`); device validation matrix.
- Optional: install Android SDK 37 + Kotlin 2.5 to adopt newer AndroidX versions.
