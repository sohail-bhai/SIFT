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
  │   │   │       ProtectionEngine, ScreenshotTextClassifier, StreakStatsCalculator,
  │   │   │       Formatters, BackupCodec, MetadataStripper, AlbumSanitizer, SwipeGestureMath
  │   │   └── MediaAnalysisCoordinator → ML Kit OCR (bundled), ImageQualityAnalyzer
  │   └── TriageStore (SQLite: decisions, decision_log, media_insights, protected_media)
  │   └── SettingsRepository (DataStore: sift_settings)
  └── GalleryDataSource (MediaStoreRepository), TrashCoordinator (MediaTrashManager),
      PendingTrashStore (SharedPreferences JSON), WidgetSync (Glance)
```

Dependency injection is manual through `SiftApplication.container` and `SiftViewModel.Factory`. Platform boundaries are interfaces (`GalleryDataSource`, `TrashCoordinator`, `MediaAnalyzer`, `TriageStore`, `SettingsRepository`, `WidgetSync`) so the ViewModel is tested on the JVM with fakes.

## Data flow

1. **Discovery** — `MediaStoreRepository.loadGalleryMedia()` queries images and videos (`IS_PENDING = 0`, trashed excluded on API 30+), builds `MediaItem`, maps load errors to a user banner.
2. **State hydration** — `SiftViewModel.refreshLibrary()` loads decisions, protected IDs, cached insights, weekly stats and Sift-only phone-trash items, then computes the derived snapshot on `Dispatchers.Default`.
3. **Derived snapshot** — `PerceptualHash.clusterSimilarItems` (chronological burst pass, same-resolution clone pass via 4×16-bit band index, resized forward pass via aspect+hash band index; no slice caps) → `MissionClassifier` missions/months/folders/breakdown → `CleanupPlanner.build` with the current `CleanupRequest` → stored in `SiftUiState`.
4. **Analysis** — `MediaAnalysisCoordinator.analyzeMissing` operates incrementally: a cached insight is reused when `dateModifiedSec` matches; screenshots without a category are OCRed; results are written in batches of 64 and emitted as `AnalysisProgress`. Analysis results are applied only if `allMedia`/`decisions` object identity still matches; otherwise a recompute is scheduled.
5. **Decisions** — Swipes, batch actions, cluster picks, same-folder bin, restore and undo flow through `TriageSessionEngine` (immutable copies + undo stack). The ViewModel applies optimistic incremental updates to state, persists through `TriageStore`, and refreshes weekly stats/widgets. `undoDecision` rolls back persistence without writing a new activity row.
6. **Trash execution** — `commitStagedItemsToPhoneTrash` saves a `PendingTrashBatch` before launching Android's confirmation IntentSender. `onTrashSystemConfirmed` finishes the batch even after process death, marks `COMMITTED_TRASH`, re-queries the gallery to verify which bytes are really gone, removes rows from state, and refreshes.
7. **Stats/widgets** — `StreakStatsCalculator` reads `decision_log`; `publishWidgetUpdate` pushes counts to the Glance widget (locked flag hides counts).

## Storage schema (`sift_triage.db`, version 4)

| Table | Columns | Notes |
|---|---|---|
| `triage_decisions` | `media_id` PK, `decision`, `size_bytes`, `updated_at_ms` | Current user decision per media ID |
| `decision_log` | `id` autoincrement, `media_id`, `decision`, `size_bytes`, `updated_at_ms` | Activity log for weekly stats; rows deleted on undo/reset |
| `media_insights` | `media_id` PK, `date_modified_sec`, `dhash`, `sharpness_score`, `mean_brightness`, `is_analyzed`, `screenshot_category` | Local analysis cache |
| `protected_media` | `media_id` PK, `protected_at_ms` | Hard user protection (new in v4) |

Migrations: v1→v2 adds `screenshot_category`; v2→v3 creates `decision_log` and backfills from decisions; v3→v4 creates `protected_media`. No destructive migrations. Old category string `RECEIPT_OTP` fails `valueOf` and becomes `UNKNOWN`, so those screenshots are re-OCRed once under the new split categories.

`DataStore` (`sift_settings`) holds `UserSettings`, including new `protected_folders` (newline-separated). `PendingTrashStore` and `WidgetSnapshotStore` hold their own small SharedPreferences files.

## Offline intelligence components added in this phase

- **`ProtectionEngine`** — pure evaluator returning `HARD` (explicit item IDs, protected folders), `SOFT` (payment receipts, notes/documents) or `REVIEW` (unread screenshots, unanalyzed photos). Planning and pre-review revalidation both call it.
- **`CleanupPlanner`** — deterministic planner with `CleanupRequest(targetBytes, mode, excludedCategories)` and `CleanupMode` (CONSERVATIVE / BALANCED / THOROUGH). It assigns each unreviewed item at most once, keeps the highest-ranked member of every similar cluster out of the candidate list, ranks by risk → category → size → age, selects candidates until the target is met, and reports `shortfallBytes` with a warning when the target cannot be reached safely. All output is an estimate; no file is touched.
- **`ScreenshotTextClassifier`** — separates `OTP_CODE` (temporary codes) from `PAYMENT_RECEIPT` (transactions, invoices, tickets), `NOTES_DOC`, `MEME_QUOTE`, `NONE`, `UNKNOWN`.

## UI structure

- `MainActivity` + `SiftAppRoot`: permissions, app lock (device credential, delayed relock), secure flag, snackbar banners, backup SAF launchers, screen routing, modal sheets (detail, share, album, settings, Autopilot).
- Tabs: Home (`HomeHubScreen`), Bin (`BinReviewScreen`), Vault (`VaultAndStatsScreen`). Focused studios: `SwipeDeckScreen`, `SimilarCompareScreen`.
- New: Home "Storage Autopilot" card opens `AutopilotSheet` (target chips, mode segmented control, plan summary, category switches, protected folder chips, review button). Review launches a deck whose items are revalidated against protection and decisions first.
- Theme: four skins, dynamic color restricted to `DARKROOM`, UI colors from `MaterialTheme.colorScheme`.

## Architectural decisions and constraints

- Keep the single ViewModel for now to limit risk, but keep all new logic in pure domain classes (`CleanupPlanner`, `ProtectionEngine`) and a dedicated screen; the plan snapshot rides in `SiftUiState`.
- Model/heuristic honesty: no face analysis, no embeddings, no byte-identical digest yet; the UI says "estimated", "similar copies" and "review" instead of claiming verified duplicates or verified free space.
- Concurrency: heavy derivation on `Dispatchers.Default`; coroutine cancellation on analysis/recompute/launch; stale results rejected by object-identity checks; SQLite/MediaStore work on `Dispatchers.IO`.
- Limitations are tracked in `KNOWN_ISSUES.md` and `IMPLEMENTATION_ROADMAP.md`.
