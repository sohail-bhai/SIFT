# Sift — Test Results

## Final run — 2026-12-26 (after all changes in this phase)

Environment: Windows, JDK 25.0.1, Gradle wrapper 9.4.1, no device/emulator.

Commands:
```
./gradlew.bat :app:compileDebugKotlin :app:testDebugUnitTest --console=plain
./gradlew.bat :app:lintDebug :app:assembleDebug :app:assembleDebugAndroidTest :app:assembleRelease --console=plain
```

| Check | Result |
|---|---|
| `compileDebugKotlin` | Passed |
| `testDebugUnitTest` | **Passed — 9 suites, 61 tests, 0 failures, 0 errors, 0 skipped** |
| `lintDebug` | **Passed — 0 errors, 22 warnings, 1 hint** (after fixing the new `ModifierParameter` warning) |
| `assembleDebug` | Passed — APKs: arm64-v8a 39 MB, armeabi-v7a 35 MB, x86 39 MB, x86_64 39 MB (sizes measured in the first full run; final run rebuilt the same outputs) |
| `assembleDebugAndroidTest` | Passed (compile/package only; not executed) |
| `assembleRelease` | Passed — unsigned APKs: arm64-v8a 15 MB, armeabi-v7a 11 MB, x86 16 MB, x86_64 16 MB |

### Unit test breakdown

| Suite | Tests | Failures |
|---|---|---|
| `MissionClassifierTest` | 7 | 0 |
| `PerceptualHashAndQualityTest` | 5 | 0 |
| `AlbumSanitizerTest` | 3 | 0 |
| `FollowUpsLogicTest` | 8 | 0 |
| `FormattersTest` | 3 | 0 |
| `NewFeaturesLogicTest` | 8 | 0 |
| `StorageAutopilotTest` (new) | 6 | 0 |
| `TriageSessionEngineTest` | 6 | 0 |
| `SiftViewModelTest` (one new test) | 15 | 0 |
| **Total** | **61** | **0** |

### New test coverage in this phase

`StorageAutopilotTest`:
1. Payment receipts and notes are never classified as disposable OTPs (classifier + missions + `isDisposableOtp`).
2. Hard protected items and protected folders never enter a cleanup plan.
3. Receipts, documents, unknown screenshots and already-decided items stay out of plans.
4. Similar clusters keep one retained copy; each item counted once.
5. Target selection is honest about shortfall; mode gates and category exclusion work.
6. Saved plan revalidation drops newly protected or already-decided items.

`SiftViewModelTest` new test: full Autopilot flow with real ViewModel + fakes — plan excludes receipt, includes OTP and blurry photo, honest shortfall, folder protection removes Camera photo, individual protection removes OTP item, unprotecting opens review deck containing only plan items, no decisions written and no files removed.

### Merged manifest verification (debug, arm64-v8a)

Permissions present in the merged debug manifest: `READ_MEDIA_IMAGES`, `READ_MEDIA_VIDEO`, `READ_MEDIA_VISUAL_USER_SELECTED`, `VIBRATE`, `RECORD_AUDIO`, `READ_EXTERNAL_STORAGE`, `WRITE_EXTERNAL_STORAGE`, plus transitive `FOREGROUND_SERVICE`, `RECEIVE_BOOT_COMPLETED`, `WAKE_LOCK` from the widget library.
Forbidden `INTERNET` / `ACCESS_NETWORK_STATE` occurrences: **0**.

## Baseline run — 2026-12-26 (before changes)

`:app:compileDebugKotlin :app:testDebugUnitTest :app:lintDebug :app:assembleDebug` → BUILD SUCCESSFUL in 1m 56s (tasks mostly up-to-date).
Unit tests: 8 suites, 55 tests, 0 failures. Lint: 0 errors, 22 warnings, 1 hint.

Note: after adding the new Home parameter, lint briefly reported 23 warnings (`ModifierParameter` in `HomeHubScreen`). The parameter order was fixed (modifier before the optional callback). The full task set was then re-run once: BUILD SUCCESSFUL in 1m 21s, 61 tests / 0 failures, lint 0 errors / 22 warnings / 1 hint.

## Not run (blocked)

- `connectedDebugAndroidTest` / instrumented Compose tests: no emulator or device.
- Manual device tests (lock screen, TalkBack, trash/restore, partial access, share/remux, OCR fixtures, voice, sensors, widget, album copy).
- Macrobenchmarks / Baseline Profiles: no device.
- ML quality evaluation dataset: not yet built.
