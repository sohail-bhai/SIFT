# Sift — Google Play Data Safety Draft

Status: **draft based on real app behavior.** The owner must review and submit the form. This is not legal advice and not a compliance claim.

## Does your app collect or share any of the required user data types?

**No.**

Evidence from the code and merged manifest:
- The manifest removes `INTERNET` and `ACCESS_NETWORK_STATE` with `tools:node="remove"`. CI checks the merged manifest for these permissions.
- There is no HTTP client, no analytics SDK, no crash reporter, no advertising SDK, no account system.
- All processing (perceptual hash, quality, SHA-256 digests, bundled ML Kit text recognition) runs on the device.
- No data is transmitted off the device, so no data is collected or shared.

## Data types handled only on-device (not collected)

| Data | Why Sift touches it | Stored? | User control |
|---|---|---|---|
| Photos and videos (MediaStore) | Show the gallery, sort, analyze, copy to albums, move to trash on request | No copy is kept except user-requested album copies | Manage via Android; clearing app data removes Sift's records |
| Screenshot text (OCR) | Classify screenshots; optional Screenshot inbox facts | Only the category and optional derived facts (dates, amounts, merchant, links, reference codes, OTP-present flag). Raw OCR text and OTP digits are never stored | Screenshot index is off by default; "Clear screenshot index" |
| Perceptual hash, sharpness, brightness, clipping ratios | Local analysis cache | SQLite on device | Clearing app data |
| Exact SHA-256 digests | Prove byte-identical copies for Autopilot | SQLite on device, only for files sharing a size with another item, size cap 256 MB | Clearing app data |
| Swipe decisions and activity log | Remember sorting; weekly stats | SQLite on device | Reset sorting history; clearing app data |
| Protected item IDs and protected folders | Keep protected media out of plans | SQLite + DataStore on device | Unprotect; clearing app data |
| Settings, saved plans, album covers | Preferences and saved cleanup plans | DataStore/SQLite on device | Clearing app data |
| Voice commands (optional) | Swipe by voice on Android 12+ with an on-device speech pack | Not stored; Sift does not record audio | Feature off by default; `RECORD_AUDIO` permission |
| EXIF/location in photos | Warn in details; strip from clean share copies | Not stored by Sift | Clean share; see `PRIVACY.md` |

## Data deletion

Sift has no server and no account. All data is local. Users delete everything by clearing app storage or uninstalling the app. In-app controls: Reset sorting history, Clear screenshot index, unprotect items/folders, delete saved plans, undo.

## Backup

Android cloud backup is disabled (`android:allowBackup="false"`). Manual JSON backup export is user-initiated through the system file picker. Backup format v2 includes decisions, settings, protected folders, protected item IDs and the screenshot-index setting. It does not include photos, OCR text or digests. Protect the backup file.

## Security practices

- Data is encrypted in transit: **not applicable** (no transmission).
- Users can request data deletion: **not applicable** (no server data); local deletion is described above.
- Independent security review: **not performed**.

## Permissions mapping

| Permission | Purpose | Required? |
|---|---|---|
| `READ_MEDIA_IMAGES`, `READ_MEDIA_VIDEO`, `READ_MEDIA_VISUAL_USER_SELECTED` | Read gallery | Core feature |
| `READ_EXTERNAL_STORAGE` (≤ Android 12) | Read gallery | Core feature on older Android |
| `WRITE_EXTERNAL_STORAGE` (≤ Android 9) | Legacy delete support | Legacy support |
| `RECORD_AUDIO` | Optional on-device voice swipe | Optional, off by default |
| `VIBRATE` | Optional haptics | Optional |
| Transitive: `FOREGROUND_SERVICE`, `RECEIVE_BOOT_COMPLETED`, `WAKE_LOCK` | Added by widget library; Sift runs no network or continuous service | Transitive |

`INTERNET` and `ACCESS_NETWORK_STATE`: **not present.**
