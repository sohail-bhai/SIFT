# Sift — Your gallery, understood. Completely offline.

Sift is a private, offline Android gallery manager. It finds clutter, groups similar photos, helps you recover storage safely and keeps important memories out of cleanup.

- **No internet permission.** The manifest removes `INTERNET` and `ACCESS_NETWORK_STATE`; the merged manifest was verified to contain neither.
- **No accounts, no clouds, no trackers, no uploads.**
- **No automatic deletion.** Every removal goes through your review and Android's own trash or delete confirmation.
- **Honest numbers.** Plan sizes are estimates until Android finishes the trash/delete request; Sift then re-checks which files really left the gallery.

## Current features

- Swipe deck (keep / bin / star / later), grid multi-select, quick-flick album corners, pinch and double-tap zoom, undo.
- Missions: Quick 25 Sprint, old OTP codes (receipts stay safe), screenshots, sent & forwards, chats & downloads, similar & clones, blurry & pocket, space hogs, on this day, photo roulette, decide later, all unsorted, by month, by folder.
- **Storage Autopilot:** choose a target (1 GB, 5 GB, 10 GB or as much as is safe), a caution mode (Cautious / Balanced / Thorough), include or exclude categories, protect folders. Sift shows an explained estimate, how many items are protected or kept safe, and an honest shortfall if your target cannot be reached without extra review. Review opens a swipe deck — nothing is trashed automatically.
- **Verified identical copies:** a byte-identical copy is proven by full SHA-256 (size filter → head/tail probe → full hash, cached, 256 MB cap). One copy always stays; the digest is checked again before review.
- **Cleanup simulator & saved plans:** compare five hypothetical plans (Lowest risk, Balanced 1 GB, Keep Camera, Thorough 1 GB, All safe items), save a plan, and load it later with full revalidation.
- **Protection:** pin any item from its details sheet or protect whole folders; payment receipts, notes/documents and not-yet-analyzed media are kept out of automatic plans. Plans are re-checked against protection and decisions before review.
- **Offline search & smart collections:** search with plain words like `blurry photos over 5 mb last month`, `videos longer than 1 min before dec 2024`, `screenshots payment receipt in 2025`, `folder:Camera`, `camera:pixel`, `duplicates`, `on this day`. Search covers file names, folders, sizes, dates, quality checks, screenshot categories, stored screenshot facts (merchant, amounts, reference codes, links) — never raw OCR text. Save any search as a smart collection; relative dates update when you open it, and results can open in the swipe deck.
- **Personalized ordering (optional, off by default):** learns time-decayed folder and type preferences from your local swipes and uses them only to order Quick Sprint suggestions. View a plain summary and reset it in Settings; it never changes protection, decisions or plans. Swipe history stays on the phone.
- **Privacy check & video signals:** the details sheet shows an explainable privacy risk level (GPS in EXIF, verification-code flag, stored links/payments, chat copies, identical copies) and simple video flags (screen recording, chat video, 4K, large, long, old, short clip). Videos state that their metadata is not checked. Share shows the same risk line.
- **Gallery Time Machine:** monthly growth from real photo dates with cumulative totals, growth, busiest month and average (last 24 months), plus local monthly snapshots recorded from install onward.
- **SIFT Radar (optional, off by default):** reports new unsorted items and likely clutter since your last check (new screenshots, chat/download copies, blurry shots, large videos). Reports only — never bins. Mark it seen from the Home card.
- **Gallery Wrapped:** a local recap of the current year from your real items, decisions and weekly stats. Protected and trashed items are left out. No image export yet.
- **Screenshot inbox (optional, off by default):** local facts from screenshots — dates, expiry/upcoming dates, amounts, merchant, links, PNR/UTR/order/tracking codes — grouped into sections. Raw OCR text and OTP digits are never stored. Clear the index at any time.
- Local analysis: 64-bit difference hash, sharpness, brightness, highlight/shadow clipping, best-shot ranking with reasons, bundled offline ML Kit OCR on screenshots (Temporary OTP, Payment receipt, Meme/quote, Notes/document). Old cache rows are re-analyzed when the analysis version changes.
- Backup format v3 includes decisions, settings, protected folders, protected item IDs, the screenshot-index flag, smart collections and the new preference/radar settings; v1 and v2 files still import.
- Clean share: lossless metadata stripping for JPEG, PNG, GIF and WebP; HEIC/unsupported cases re-encode safely. If a clean copy cannot be made, Sift shares nothing.
- Album copies with undo, persisted album covers, phone trash / restore, permanent delete with confirmation, batch undo, backup export/import JSON.
- App lock with device PIN/pattern/biometric and delay options, screenshot blocking option, widget, weekly goal and streak, voice swipe (Android 12+ on-device speech, English commands), shake to shuffle, themes and skins.

Detailed status and limitations: see `docs/FEATURE_REGISTRY.md` and `docs/KNOWN_ISSUES.md`.

## Build

Requirements: JDK 17+ (tested with Temurin 25), Android SDK platform 36, Gradle wrapper included.

```bash
# Windows
gradlew.bat :app:assembleDebug
# macOS / Linux
./gradlew :app:assembleDebug
```

Debug APKs are split per CPU type in `app/build/outputs/apk/debug/` (arm64-v8a, armeabi-v7a, x86, x86_64).

Release build (minified, per-ABI):

```bash
gradlew.bat :app:assembleRelease
```

Release signing is enabled only when `keystore.properties` exists next to `settings.gradle.kts`. Copy `keystore.properties.example`, fill in your own keystore values and keep `keystore.properties` and the `.jks` file private (both are gitignored). Without it, release APKs are unsigned.

## Checks

```bash
./gradlew :app:compileDebugKotlin :app:testDebugUnitTest :app:lintDebug :app:assembleDebug --console=plain
```

CI: `.github/workflows/android.yml` runs unit tests, lint, debug build and an offline-permission check on the merged manifest.

## Documentation

- `docs/BASELINE_AUDIT.md` — repository audit, `AUDIT_REPORT.md` revalidation
- `docs/FEATURE_REGISTRY.md` — every feature, files, tests, verification status
- `docs/ARCHITECTURE.md` — data flow, schema, modules
- `docs/IMPLEMENTATION_ROADMAP.md` — release groups and remaining work
- `docs/TESTING_STRATEGY.md`, `docs/TEST_RESULTS.md`, `docs/PERFORMANCE_BASELINE.md`
- `docs/KNOWN_ISSUES.md`, `docs/DECISION_LOG.md`, `docs/PROJECT_STATE.md`, `docs/NEXT_TASK.md`
- `docs/PLAY_LISTING_DRAFT.md`, `docs/DATA_SAFETY_DRAFT.md`, `docs/RELEASE_CHECKLIST.md`, `docs/ATTRIBUTION.md`
- `PRIVACY.md`, `CHANGELOG.md`

## Known limitations (short list)

- No device/emulator tests have been run yet; all MediaStore, lock screen, share, OCR, voice, widget, sensor and new sheet behavior needs hardware verification.
- Similar copies are based on perceptual hashes; byte-identical copies are proven separately by full SHA-256 (files over 256 MB are skipped by the digest policy).
- Search is deterministic (rules over metadata and screenshot facts); there is no semantic (embedding) search. Camera search (`camera:pixel`) reads EXIF on demand and can take time on large libraries.
- Video intelligence is metadata only (no keyframes or trim). The privacy check is a risk view (no pixel redaction yet). Radar notifications, Wrapped image export, storage forecasting, face-based best-shot and semantic embeddings are not built.
- Best Shot uses measured quality signals only; it does not detect faces or judge people.
- Target SDK 36; newest AndroidX versions need SDK 37 / Kotlin 2.5 and are not adopted.

## License / attribution

Third-party libraries: AndroidX (Apache 2.0), Kotlin & coroutines (Apache 2.0), Coil (Apache 2.0), Google ML Kit Text Recognition (bundled, Google APIs Terms), Android Media3 (Apache 2.0), Glance (Apache 2.0). Sift itself has no separate license file yet; the owner decides its license before publishing.
