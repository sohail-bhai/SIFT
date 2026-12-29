# Sift — Architecture

## Overview

Sift is a single-module, offline-only Android app (`com.sohail.sift`) built with Kotlin, Jetpack Compose (Material 3), a single `SiftViewModel` (StateFlow UI state + SharedFlow effects), SQLite (`SQLiteOpenHelper`), DataStore preferences and small SharedPreferences stores. There is no network dependency and the manifest removes `INTERNET` and `ACCESS_NETWORK_STATE`.

```
UI (Compose screens / sheets / widget)
        │ intents (callbacks)              ▲ SiftUiState + SiftUiEffect
        ▼                                 │
SiftViewModel  ── TriageSessionEngine (pure, immutable session/undo state machine)
  │   │   │   │
  │   │   │   └── domain pure logic: MissionClassifier, PerceptualHash, CleanupPlanner,
  │   │   │       ExactDuplicateFinder, ProtectionEngine, CleanupSimulator, SavedCleanupPlans,
  │   │   │       BestShotEngine, ScreenshotTextClassifier, ScreenshotExtractor,
  │   │   │       ScreenshotInboxClassifier, ScreenshotFactsCodec, SearchQueryParser,
  │   │   │       GallerySearchEngine, PreferenceModel, VideoIntelligence, PrivacyInspector,
  │   │   │       GalleryTimeMachine, ClutterRadar, GalleryWrapped, StreakStatsCalculator,
  │   │   │       Formatters, BackupCodec, MetadataStripper, AlbumSanitizer, SwipeGestureMath
  │   │   └── MediaAnalysisCoordinator → ML Kit OCR (bundled on-device), ImageQualityAnalyzer
  │   └── TriageStore (SQLite: decisions, decision_log, media_insights, protected_media,
  │                    exact_digests, screenshot_facts, saved_cleanup_plans, smart_collections,
  │                    gallery_snapshots)
  │   └── SettingsRepository (DataStore: sift_settings)
  └── GalleryDataSource (MediaStoreRepository), TrashCoordinator (MediaTrashManager),
      PendingTrashStore (SharedPreferences JSON), PrivacyShieldStore, WidgetSync (Glance)
```

Dependency injection is manual through `SiftApplication.container` and `SiftViewModel.Factory`. Platform boundaries are interfaces (`GalleryDataSource`, `TrashCoordinator`, `MediaAnalyzer`, `TriageStore`, `SettingsRepository`, `WidgetSync`) so the ViewModel is tested on the JVM with fakes.

## Data flow

1. **Discovery** — `MediaStoreRepository.loadGalleryMedia()` queries images and videos (`IS_PENDING = 0`, trashed excluded on API 30+), builds `MediaItem`, maps load errors to a user banner.
2. **State hydration** — `SiftViewModel.refreshLibrary()` loads decisions, protected IDs, cached insights, cached digests, screenshot facts, saved plans, smart collections, weekly stats and Sift-only phone-trash items, then computes the derived snapshot on `Dispatchers.Default`.
3. **Derived snapshot** — `PerceptualHash.clusterSimilarItems` (burst pass, same-resolution clone pass via 4×16-bit band index, resized forward pass via aspect+hash band index) → `ExactDuplicateFinder.groupsFromDigests` (cached full SHA-256 only, no I/O) → `MissionClassifier` missions/months/folders/breakdown (optional learned ordering profile in Quick Sprint) → `CleanupPlanner.build` with the current `CleanupRequest` → `CleanupSimulator.compare` (5 options) → `GalleryTimeMachine.build` → `ClutterRadar.scan` → `GalleryWrapped.build` → stored in `SiftUiState`. Refresh also upserts the current month snapshot when totals changed and reloads the learned profile when enabled. Smart collection counts are recomputed after the snapshot is applied.
4. **Analysis** — `MediaAnalysisCoordinator.analyzeMissing` operates incrementally: a cached insight is reused when `dateModifiedSec` matches and `analysisVersion == CURRENT_ANALYSIS_VERSION` (2, adds clipping ratios); screenshots without a category are OCRed; optional screenshot facts are extracted for indexed screenshots without facts; exact digest pass runs first: size-collision groups (two or more items with equal size, ≤ 256 MB) → cached digest reuse → head/tail probe → full SHA-256 only on probe match; results write in batches (insights every 64, digests every 32) and emit `AnalysisProgress`. Results apply only if `allMedia`/`decisions` identity still matches; otherwise a recompute is scheduled. When gallery access is FULL, orphan rows in `media_insights`, `exact_digests`, `screenshot_facts` are pruned in chunks of 500; partial access never prunes.
5. **Decisions** — Swipes, batch actions, cluster picks, same-folder bin, restore and undo flow through `TriageSessionEngine` (immutable copies + undo stack). Deck actions (`swipeCurrent`, batch bin, undo, jump, shuffle, filter) are ignored while `isSavingToAlbum` is true. `undoDecision` rolls back persistence without writing a new activity row.
6. **Autopilot review** — opening review revalidates candidates: protection, decisions, source cluster presence, and for `VERIFIED_IDENTICAL` a fresh `readExactDigest` (changed bytes, missing keeper, or unreadable file drop the candidate). Saved plans rebuild through the planner, intersect with saved candidate IDs, and report the recomputed shortfall.
7. **Offline search** — `SearchQueryParser.parse(raw, today)` builds an immutable `SearchQuery`; `GallerySearchEngine.search(...)` filters the active in-memory metadata index (MediaItem, MediaInsight, ScreenshotFacts, similar clusters, exact digest groups, decisions, optional camera map) and sorts the results. Relative dates are resolved against the day the query runs, so saved collections re-evaluate on open. `camera:` queries first match all other filters, then read EXIF camera names on demand (cached per library load, including negative results) and apply the camera filter. Search results can be opened in the swipe deck as `MissionType.SEARCH_RESULTS` using a fixed ID set; no decision is made automatically.
8. **Trash execution** — `commitStagedItemsToPhoneTrash` saves a `PendingTrashBatch` before launching Android's confirmation IntentSender. `onTrashSystemConfirmed` finishes the batch even after process death, marks `COMMITTED_TRASH`, re-queries the gallery to verify which bytes are really gone, removes rows from state, and refreshes.
9. **Stats/widgets** — `StreakStatsCalculator` reads `decision_log`; `publishWidgetUpdate` pushes counts to the Glance widget (locked flag hides counts).
10. **Privacy shield** — a synchronous SharedPreferences mirror (`PrivacyShieldStore`) is updated by `SiftApplication` settings collection and Compose `SideEffect`. `MainActivity.onCreate` reads the mirror and sets `FLAG_SECURE` before `setContent`.

## Storage schema (`sift_triage.db`, version 7)

| Table | Columns | Notes |
|---|---|---|
| `triage_decisions` | `media_id` PK, `decision`, `size_bytes`, `updated_at_ms` | Current user decision per media ID |
| `decision_log` | `id` autoincrement, `media_id`, `decision`, `size_bytes`, `updated_at_ms` | Activity log for weekly stats; rows deleted on undo (latest) and reset (non-committed) |
| `media_insights` | `media_id` PK, `date_modified_sec`, `dhash`, `sharpness_score`, `mean_brightness`, `is_analyzed`, `screenshot_category`, `highlight_clipping`, `shadow_clipping`, `analysis_version` | Local analysis cache; version 2 adds clipping ratios |
| `protected_media` | `media_id` PK, `protected_at_ms` | Hard user protection |
| `exact_digests` | `media_id` PK, `size_bytes`, `date_modified_sec`, `sha256`, `probe` | Cached full digest and head/tail probe; valid only while size and modified time match |
| `screenshot_facts` | `media_id` PK, `facts`, `indexed_at_ms` | Optional derived facts only (no raw OCR text, no OTP digits); cleared by user |
| `saved_cleanup_plans` | `id` autoincrement, `name`, `target_bytes`, `mode`, `excluded_categories`, `candidate_ids`, `saved_bytes`, `created_at_ms` | Saved plans; rebuilt and revalidated on load |
| `smart_collections` | `id` autoincrement, `name`, `query`, `created_at_ms` | Saved search queries (raw text); max 25 in the ViewModel; included in backup v3 |
| `gallery_snapshots` | `month_key` PK, `total_count`, `total_bytes`, `unsorted_count`, `recorded_at_ms` | Local monthly totals recorded from install onward (Time Machine); max 24 months |

Migrations: v1→v2 adds `screenshot_category`; v2→v3 creates `decision_log` and backfills from decisions; v3→v4 creates `protected_media`; v4→v5 adds clipping/version columns (old rows default 0/0/1 → re-analyzed once) and creates `exact_digests`, `screenshot_facts`, `saved_cleanup_plans` with `IF NOT EXISTS`; v5→v6 creates `smart_collections` with `IF NOT EXISTS`; v6→v7 creates `gallery_snapshots` with `IF NOT EXISTS`. No destructive migrations. Old category string `RECEIPT_OTP` fails `valueOf` and becomes `UNKNOWN`, so those screenshots are re-OCRed once under the split categories.

`DataStore` (`sift_settings`) holds `UserSettings` (including `protected_folders`, `screenshot_index_enabled`, `preference_learning_enabled`, `preference_reset_at_ms`, `radar_enabled`, `radar_baseline_at_ms`). `PendingTrashStore`, `WidgetSnapshotStore` and `PrivacyShieldStore` (`sift_privacy_shield`) hold their own small SharedPreferences files.

## Offline intelligence components

- **`ExactDuplicateFinder`** — `ExactDigest`, `DigestSource` (production `StreamDigestSource` uses `ContentResolver`), `MAX_DIGEST_BYTES = 256 MB`. `findGroups` hashes candidates; `groupsFromDigests` groups by SHA-256 validating size/modified time; `candidateSizeGroups` finds size collisions; `missingDigestCount` counts candidates lacking valid cache. Head/tail probes are compared before a full hash; cached probes skip reads.
- **`ProtectionEngine`** — pure evaluator returning `HARD` (explicit item IDs, protected folders), `SOFT` (payment receipts, notes/documents) or `REVIEW` (unread screenshots, unanalyzed photos). Planning and pre-review revalidation both call it.
- **`CleanupPlanner`** — deterministic planner with `CleanupRequest(targetBytes, mode, excludedCategories)` and `CleanupMode` (CONSERVATIVE / BALANCED / THOROUGH). Exact digest groups are processed first with a keeper (KEPT/FAVORITE member first, else oldest); the keeper is never a candidate in later steps. Similar clusters keep their best-ranked member out of `SIMILAR_COPY` but may still be evaluated by independent single-item rules. Every other unreviewed item is assigned at most once, ranked by risk → category → size → age, selected until the target is met, with `shortfallBytes` and warnings. All output is an estimate; no file is touched.
- **`CleanupSimulator` / `SavedCleanupPlans`** — five simulated options (Lowest risk, Balanced 1 GB, Keep Camera, Thorough 1 GB, All safe items) computed by the real planner with the same protection; saved plans rebuild + intersect + revalidate.
- **`BestShotEngine`** — pure ranking from measured signals (sharpness, exposure, highlight/shadow clipping, resolution, original-vs-chat-copy bonus) with reasons and alternatives; manual keep stays in compare.
- **`ScreenshotTextClassifier` / `ScreenshotExtractor`** — category split `OTP_CODE` / `PAYMENT_RECEIPT` / `NOTES_DOC` / `MEME_QUOTE` / `NONE` / `UNKNOWN`; pure extractor for dates (ISO, locale numeric, month names), expiry/upcoming dates, amounts/currency, merchant, URLs and reference codes (PNR/UTR/order/tracking); OTP digits only set a boolean flag. `ScreenshotFactsCodec` encodes compact key-value facts; `ScreenshotInboxClassifier` builds sections (LIKELY_EXPIRED, UPCOMING, FINANCIAL_RECORDS, STUDY_MATERIAL, NEEDS_REVIEW).
- **`SearchQueryParser` / `GallerySearchEngine`** — pure deterministic search. Parser outputs `SearchQuery` (text terms, inclusive date range, on-this-day, kind, strict size/duration limits, folders, screenshot categories, quality flags, decision flags, camera, sort) and short chip labels via `describe`. Engine applies all filters with AND, checks text terms against file name, bucket, path, MIME type, screenshot category name and stored facts (merchant, URLs, reference codes, amounts, dates) — never raw OCR text. Sorting is newest (default), oldest, or largest. Camera names come from an injected map (ViewModel reads EXIF on demand).
- **`PreferenceModel`** — opt-in time-decayed folder/type weights from the local decision log (latest decision per item, half-life 14 days, lookback 120 days, min 5 signals); normalized 0..1; adds only a 0..10 point bonus to Quick Sprint scoring. Reset uses `preferenceResetAtMs`. Never touches protection or decisions.
- **`VideoIntelligence`** — metadata-only video flags (screen recording, chat/download video, 4K+, 100 MB+, 1 min+, short clip, older than a year) and summary strings; no file reads.
- **`PrivacyInspector`** — deterministic risk view (LOW/MEDIUM/HIGH) from `PrivacySignals` (GPS flag, camera model, OTP flag, stored facts, chat copy, identical copy count, protection, video note).
- **`GalleryTimeMachine`** — monthly growth from item dates (last 24 months), cumulative totals, month growth, busiest month, average; snapshot merge/compare helpers.
- **`ClutterRadar`** — opt-in scan: unsorted items dated strictly after the baseline, buckets for new screenshots, chat/download copies, blurry/dark, large videos; reports only.
- **`GalleryWrapped`** — current-year recap from real items, decisions and weekly stats; excludes protected IDs and committed-trash items.

## Release B.1 safety layer

- **`DeletionGuard`** — pure fail-closed pre-request and post-confirmation validation shared by every destructive path (bin, permanent delete, batch, restored pending batch). Checks current identity, decisions, protected IDs/folders, access, concurrency and retention requirements (fresh SHA-256 for verified copies).
- **`StorageAccountingRules`** — pure mapping of removals to `TRASHED` / `REMOVED_CONFIRMED` / `UNKNOWN` / `STILL_PRESENT`, ledger merge and observed free-space delta. SQLite v8 adds `removal_ledger`; old `COMMITTED_TRASH` rows backfill as `TRASHED`.
- **`ProtectionPolicy`** — one documented split between deletion protection (cleanup/Wrapped/Radar/execution exclude hard-protected) and visibility privacy (browsing/search/smart collections/Time Machine aggregates keep protected items visible).
- **`PrivacyInspector` coverage** — `InspectionCoverage` + nullable risk + limitations; no findings on incomplete coverage means unknown.
- **`CleanupPlanner` global retention** — exact/similar keepers are reserved across all rules; `filterStillSafe` rechecks candidate/keeper identity facts, decisions, protection, deletion-set membership and digests.

## UI structure

- `MainActivity` + `SiftAppRoot`: permissions, app lock (device credential, delayed relock), secure flag from `onCreate`, snackbar banners, backup SAF launchers, screen routing, modal sheets (detail, share, album, settings, Autopilot, Screenshot inbox, Search).
- Tabs: Home (`HomeHubScreen`), Bin (`BinReviewScreen`), Vault (`VaultAndStatsScreen`). Focused studios: `SwipeDeckScreen`, `SimilarCompareScreen`.
- Home: header has Search, Refresh and Settings icons. Cards: Storage Autopilot card → `AutopilotSheet` (target chips, mode segmented control, plan summary, category switches, protected folder chips, simulator comparison, saved plans, review button). Screenshot inbox card → `ScreenshotInboxSheet` (sections, per-item actions, clear index). SIFT Radar card (only when enabled) shows new items/clutter and “Mark seen”. Time Machine and Wrapped cards open `TimeMachineSheet` and `WrappedSheet`. Autopilot/inbox revalidate before opening review.
- `SearchSheet`: query field, example chips, parsed filter chips, result count + byte total, optional collection name, "Review in swipe deck" and "Save collection", results grid (first 60, tap for details), smart collection list with live counts and delete. Back closes the sheet.
- Settings sheet: searchable sections, presets, Screenshot index toggle + clear, privacy/security, Personalized ordering toggle + summary + Reset, SIFT Radar toggle.
- Details sheet shows a Privacy check card (`PrivacyReport`) and a Video signals row (`VideoIntelligence`); Share sheet shows the privacy risk line and top findings.
- Theme: four skins, dynamic color restricted to `DARKROOM`, UI colors from `MaterialTheme.colorScheme`.

## Architectural decisions and constraints

- Keep the single ViewModel for now to limit risk; all new logic lives in pure domain classes and dedicated sheets; plan/simulator/inbox/search snapshots ride in `SiftUiState`.
- Honesty: estimates are labeled; verified identical means full SHA-256 matched (≤ 256 MB); no face analysis, no embeddings, no cloud.
- Concurrency: heavy derivation on `Dispatchers.Default`; coroutine cancellation on analysis/recompute/launch/search; stale results rejected by object-identity and query-text checks; SQLite/MediaStore work on `Dispatchers.IO`; deck actions blocked during album save.
- Privacy: raw OCR text and OTP digits never leave memory/storage; facts index opt-in and clearable; `FLAG_SECURE` set before content; search and smart collections stay local.
- Limitations are tracked in `KNOWN_ISSUES.md` and `IMPLEMENTATION_ROADMAP.md`.
