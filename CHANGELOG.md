# Changelog

## Unreleased — Foundation + Storage Autopilot v1 (2026-12-26)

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

### Known gaps
- No device/emulator tests; see `docs/KNOWN_ISSUES.md`.
- Perceptual similarity only (no byte-identical digest engine yet).
- Release builds unsigned until owner keystore is provided.

## 1.0.0 — Initial commit (2026-12-25)

First repository snapshot: offline swipe-sorting gallery app with missions, analyses, app lock, clean share, album copies, backup/restore, widget, themes and tests.
