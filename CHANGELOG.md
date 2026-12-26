# Changelog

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
