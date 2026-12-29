# Changelog

## Unreleased — Release B.1 Safety Recovery (2026-12-27)

### Fixed (safety, no feature expansion)
- **Final deletion protection:** new pure fail-closed `DeletionGuard` validates fresh gallery identity, decisions, current protected IDs/folders, access, concurrent operations and retained copies immediately before every system trash/permanent-delete request and again before recording a confirmed batch (including restored pending batches after process death).
- **Global duplicate retention:** all exact/similar keepers are reserved globally; keepers and held-back groups never enter any cleanup category, saved plans or simulator options; `filterStillSafe` verifies keeper existence, identity, decision, size/modified facts, deletion-set exclusion and digests; verified copies get fresh SHA-256 checks before execution.
- **Honest storage accounting:** `StorageAccountingRules` separates potential, selected, staged, trashed, confirmed removed, unknown, still-present and observed filesystem delta. SQLite v8 `removal_ledger` backfills old `COMMITTED_TRASH` rows as `TRASHED`; Phone Trash is never shown as freed space; failed verification records nothing and never reports success. Vault, widgets, Wrapped and banners updated.
- **Privacy confidence:** `InspectionCoverage` (COMPLETE/PARTIAL/UNAVAILABLE/FAILED/PENDING) plus nullable risk; uninspected video/unsupported formats/failed EXIF stay unknown with explicit limitations, never Low Risk or “safe”. Share sheet shows coverage and protected-item warning; clean-share cache is cleared on start.
- **Universal protection policy:** one `ProtectionPolicy` separates deletion protection from visibility privacy across Wrapped, Radar, Time Machine, Search, Smart Collections, widgets, home previews, cleanup, saved plans, backup/restore, sharing and final execution. Backup import merges protected IDs/folders additively.
- **Audit fixes:** partial gallery loads skip pruning/snapshot writes; stale cached insights/digests/facts require identity match; app-lock session flags are no longer saveable; background recompute cannot self-cancel; widget legacy reclaimed values normalized to 0; restore duplicate fallback only when unique.
- **CI:** workflow runs `chmod +x gradlew`; repository index fixes executable bit (mode 100755).

### Tests
- New `ReleaseB1SafetyTest` (13), 8 new ViewModel regression tests, updated privacy expectations; new `SafetyInstrumentedTest` (4: v1→v8 and v7→v8 migrations, pending-batch round-trip, share-cache cleanup). Total 18 suites, 140 JVM tests, 0 failures; debug/androidTest/unsigned release builds and lint pass. All 8 instrumentation tests pass on a dedicated Android 15 (API 35) emulator (`connectedDebugAndroidTest`, synthetic data only).
- Docs: `docs/RELEASE_B1_SAFETY_RECOVERY.md`, `docs/REGRESSION_MATRIX.md`, `docs/DEVICE_TEST_PLAN.md`.

## Unreleased — Release C/D completion on JVM and evaluation fixtures (2026-12-27, fourth continuation)

### Added
- **Personalized ordering (opt-in, off by default):** learns time-decayed folder and type weights from your local swipes and uses them only to order Quick Sprint suggestions (0–10 point bonus). Settings shows a plain summary and a Reset button; reset keeps swipe history. Never changes protection, decisions or plans. New `domain/PreferenceModel.kt`; DataStore keys `preference_learning_enabled`, `preference_reset_at_ms`.
- **Video intelligence (metadata only):** flags for screen recordings, chat/download videos, 4K+, 100 MB+, 1 minute+, short clips and videos older than a year. Shown as “Video signals” in the details sheet. New `domain/VideoIntelligence.kt`; no file reads, no keyframes.
- **Privacy Inspector (risk view):** plain LOW/MEDIUM/HIGH risk check in the details sheet and a risk line in the share sheet, built from EXIF GPS/camera flags, stored screenshot facts, chat copies, identical copy count and protection. Videos state that metadata is not checked. New `domain/PrivacyInspector.kt`; no pixel redaction export yet.
- **Gallery Time Machine:** monthly growth from real photo dates (last 24 months: added count/bytes, cumulative totals, growth, busiest month, average) plus local monthly snapshots in new SQLite `gallery_snapshots` table (schema v7). Home card → `TimeMachineSheet`.
- **SIFT Radar (opt-in, off by default):** reports new unsorted items and likely clutter since the last check (new screenshots, chat/download, blurry, large videos). Home card with “Mark seen”. Reports only, never bins. DataStore keys `radar_enabled`, `radar_baseline_at_ms`.
- **Gallery Wrapped:** current-year recap from real items, decisions and weekly stats; protected and committed-trash items left out. Home “Wrapped” card → `WrappedSheet`; no image export yet.
- **Backup v3:** adds smart collections (deduped, max 25) and the new preference/radar settings; v1 and v2 files still import.
- **Reduced motion:** the screen transition uses a short fade only when system animations are off.
- **Synthetic evaluation fixtures:** `ReleaseEEvaluationTest` covers screenshot category precision/recall, payment fact extraction and duplicate pair precision/recall on hand-written fixtures.
- Tests: `ReleaseCDLogicTest` (10), `ReleaseEEvaluationTest` (3), 4 new ViewModel tests. Total 17 suites, 119 tests, 0 failures.

### Changed
- SQLite schema v7 adds `gallery_snapshots` (additive, non-destructive migration).
- Quick Sprint accepts an optional learned ordering profile; mission building and deck filtering pass it only when the setting is on.
- Docs corrected: weekly ring already had progressbar semantics, and reduced motion was already respected by hero/backdrop/empty-state art.

### Known gaps
- No device/emulator tests; new sheets, cards, settings section and privacy lines have never been viewed.
- No video keyframes/trim, pixel-redaction export, radar notifications, Wrapped image export, storage forecasting, Baseline Profiles or signed release yet.

## Unreleased — Offline search and smart collections (2026-12-26, third continuation)

### Added
- **Offline natural-language search:** deterministic parser and engine for queries such as `blurry photos over 5 mb last month`, `videos longer than 1 min before dec 2024`, `screenshots payment receipt in 2025`, `folder:Camera`, `camera:pixel`, `duplicates unsorted`, `on this day`, `largest first`, and quoted phrases. Filter chips show how the query was read. Search covers file names, folders, MIME type, quality checks, screenshot categories, stored screenshot facts (merchant, links, reference codes, amounts, dates), similar clusters, verified duplicate groups and decisions. Raw OCR text is never searched.
- **Search sheet:** Home search icon opens a sheet with a query field, example queries, result count and size, results grid (first 60; tap for details), "Review in swipe deck" (all results, no automatic decisions) and "Save collection".
- **Saved smart collections:** save the current search with an optional name (auto name if blank), see live match counts, open a collection to re-run it (relative dates re-evaluate on open), delete it. Stored locally in SQLite `smart_collections` (schema v6); max 25; duplicate queries rejected; not in backup v2 yet.
- **EXIF camera search on demand:** `camera:` queries read EXIF camera names only for items that already match the other filters; names are cached in memory per library load.
- Tests: `GallerySearchTest` (8), 3 new ViewModel tests (search + collections, camera EXIF reads, search results deck). Total 15 suites, 102 tests, 0 failures. JVM synthetic fixture updated? No — fixture unchanged (4,000 items).

### Changed
- SQLite schema v6 adds `smart_collections` (additive, non-destructive migration).
- New `MissionType.SEARCH_RESULTS` lets the swipe deck open a fixed search result set; deck undo/back behavior unchanged.
- Home header has a Search icon; Search sheet joins the input gate and Back handling.

### Known gaps
- No device/emulator tests; the Search sheet has never been viewed; camera search timing on large libraries is unmeasured.
- Smart collections are not in backups yet.
- Preference learning, video keyframes/trim, pixel-redaction inspector, time machine, radar, wrapped and accessibility pass are still planned.

## Unreleased — Verified duplicates, Screenshot inbox, Best Shot, Simulator (2026-12-26, second continuation)

### Added
- **Verified identical copies:** exact duplicate engine (size → head/tail probe → full SHA-256, 256 MB cap, cached by size + modified time). New Autopilot category "Verified identical copies" (risk 0) keeps one copy per digest group (user-kept copy first, else oldest). Fresh SHA-256 is re-checked before a verified candidate enters the review deck.
- **Screenshot inbox (opt-in):** local extractor for dates (ISO, DD/MM/YYYY locale-aware, month names), expiry/upcoming dates, amounts (₹, INR, Rs, $, €, £), merchant, URLs and PNR/UTR/order/tracking reference codes. Sections: likely expired, upcoming dates, financial records, study material, needs review. Actions: copy facts, protect, add to calendar, open link only after confirm, clear index. Raw OCR text and OTP digits are never stored — only a boolean flag.
- **Cleanup Simulator:** compares five hypothetical plans (Lowest risk, Balanced 1 GB, Keep Camera, Thorough 1 GB, All safe items) using the real planner. No double counting; protection enforced in every option.
- **Saved plans:** save the current plan (request + candidate IDs), load it later with full revalidation, or delete it.
- **Best Shot engine:** ranks similar photos by sharpness, exposure, highlight/shadow clipping, resolution and original-vs-chat-copy bonus, with plain-language reasons and an alternative suggestion. Manual keep choice stays available in Similar compare.
- **Backup format v2:** includes protected item IDs, protected folders and the screenshot-index setting. Version 1 files still decode.
- **Analysis cache hygiene:** orphan insights, digests and screenshot facts are pruned when full gallery access is available; insights carry an `analysisVersion` so older rows are re-analyzed once.
- **SQLite schema v5:** `exact_digests`, `screenshot_facts`, `saved_cleanup_plans` tables; clipping-ratio and analysis-version columns on `media_insights`.
- New tests (30 added, 91 total, 14 suites): exact duplicates, screenshot extraction/inbox, best shot, simulator/saved plans, large synthetic fixture, weekly-stats compensation, album-save deck lock, backup v2, verified-copy revalidation, inbox, saved plans.
- Docs: Play listing draft, Data Safety draft, release checklist, attribution.

### Changed
- `FLAG_SECURE` is now applied in `MainActivity.onCreate` before the first frame, using a small synchronous startup mirror of the privacy choice.
- Deck swipe, batch bin, undo, jump, shuffle and filter actions are ignored while an album save is running.
- Similar compare shows the Best Shot explanation and "Best shot" badge.

### Fixed
- Weekly stats have regression coverage for swipe, undo, restore, reset and committed trash.
- Lint: 3 `UseKtx` warnings from new code fixed.
- Analysis cache no longer keeps rows for deleted media (full access only).

### Known gaps
- No device/emulator tests; new UI sheets have never been viewed; see `docs/KNOWN_ISSUES.md`.
- Release builds unsigned until owner keystore is provided.
- Semantic search, preference learning, video frame analysis, pixel redaction, time machine, radar, wrapped and accessibility pass are not built yet.

## Unreleased — Foundation + Storage Autopilot v1 (2026-12-26, first continuation)

### Added
- **Storage Autopilot:** target-based cleanup planner with Cautious / Balanced / Thorough modes, per-category switches, honest shortfall warnings, protected media count, and a Review deck. Accessible from a new Home card. Nothing is moved or deleted automatically.
- **Protection layer:** pin items from the details sheet, protect whole folders from the Autopilot sheet. Payment receipts, notes/documents and not-yet-analyzed media are kept out of automatic plans. Enforced during planning and re-checked before review.
- SQLite schema v4: `protected_media` table. Settings: `protected_folders`.
- New unit test suite `StorageAutopilotTest` (6 tests) and a ViewModel Autopilot/protection test.
- Documentation: `docs/` audit, feature registry, architecture, roadmap, testing, test results, performance baseline, decision log, known issues, project state, next task; README, PRIVACY, CHANGELOG.
- GitHub Actions CI workflow with tests, lint, debug build and offline-permission verification.

### Changed
- Screenshot categories: `RECEIPT_OTP` split into `OTP_CODE` and `PAYMENT_RECEIPT`. Old stored values reload as `UNKNOWN` and are re-OCRed once.
- "OTPs & Receipts" mission is now "Old OTP Codes" and includes only temporary verification-code screenshots. Payment receipts, invoices, tickets and documents are no longer suggested as clutter or boosted in Quick Sprint.
- Same-folder Bin now offers Undo for every affected item, including items outside the current deck.

### Fixed
- Payment receipts could be classified as disposable and boosted for cleanup (safety bug).
- Audit P1-10: same-folder Bin undo skipped non-deck items.

## 1.0.0 — Initial commit (2026-12-25)

First repository snapshot: offline swipe-sorting gallery app with missions, analyses, app lock, clean share, album copies, backup/restore, widget, themes and tests.
