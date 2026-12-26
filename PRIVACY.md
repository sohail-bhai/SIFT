# Sift Privacy Policy (draft)

Sift is designed to work without internet access.

## What Sift does not do

- Sift does not request the `INTERNET` or `ACCESS_NETWORK_STATE` permissions. The merged Android manifest is checked in CI to confirm this.
- Sift has no accounts, no cloud sync, no analytics, no advertising, no tracking SDKs.
- Sift does not upload, transmit or sell your photos, videos, metadata or usage data.
- Sift does not download models or content at runtime.

## Data Sift stores on your device

| Data | Where | Purpose | How to remove |
|---|---|---|---|
| Swipe decisions (keep, bin, star, later, trashed) | SQLite `sift_triage.db`, table `triage_decisions` | Remember what you sorted | Settings → Reset sorting history; clearing app data |
| Activity log (decision, size, time) | SQLite `decision_log` | Weekly goal and streak statistics | Reset sorting history removes non-committed rows; clearing app data removes all |
| Analysis cache (perceptual hash, sharpness, brightness, screenshot category) | SQLite `media_insights` | Avoid re-analyzing unchanged media | Clearing app data; a clear-insights control exists in the data layer |
| Protected media IDs and protected folders | SQLite `protected_media`, DataStore `protected_folders` | Keep protected media out of cleanup plans | Unprotect item/folder; clearing app data |
| Settings (theme, swipe feel, lock options, album covers, weekly goal, etc.) | DataStore `sift_settings` | Remember preferences | Clearing app data |
| Pending trash batch | SharedPreferences `sift_pending_trash` | Finish an Android trash confirmation after process death | Cleared automatically after the confirmation completes |
| Widget snapshot (counts, bytes, streak, locked flag) | SharedPreferences widget store | Draw the home-screen widget | Clearing app data; widget hides counts when app lock is on |

OCR runs on-device with bundled ML Kit text recognition. Sift currently stores only the resulting category (for example Temporary OTP or Payment receipt), not the recognized text. Features that will add a local extracted-text index must make it opt-in and independently clearable.

## Permissions and what they are used for

- `READ_MEDIA_IMAGES`, `READ_MEDIA_VIDEO`, `READ_MEDIA_VISUAL_USER_SELECTED` (Android 13+): read your photos and videos. You can grant only selected items on Android 14+; Sift shows a "Limited photo selection active" banner and never claims full coverage.
- `READ_EXTERNAL_STORAGE` (Android 12 and older): read media.
- `WRITE_EXTERNAL_STORAGE` (Android 9 and older only): legacy delete support.
- `RECORD_AUDIO`: optional voice swipe. Audio is handled by Android's on-device speech recognizer (Android 12+ with an on-device speech pack); Sift does not record or store audio and the feature is off by default.
- `VIBRATE`: optional haptic feedback.

Transitive libraries (Glance/WorkManager) add `FOREGROUND_SERVICE`, `RECEIVE_BOOT_COMPLETED` and `WAKE_LOCK`; Sift does not use the network or run continuous background services.

## Sharing

"Share clean copy" removes supported metadata (EXIF/XMP blocks, location, camera data, thumbnails, motion-photo trailing data) from a temporary copy inside Sift's cache and shares that copy through Android's share sheet. If Sift cannot create a clean copy, nothing is shared. Sharing the original is a separate, explicit choice. Saved album copies keep their original metadata; Sift says so in the sheet.

## Backups

Android cloud backup is disabled (`android:allowBackup="false"`). You can manually export a JSON backup of settings and decisions to a file you choose. Protect that file; it contains your decision history, not your photos. Current backup format v1 does not include protected IDs/folders (planned for v2).

## Children, data sales, changes

Sift does not knowingly collect personal data from anyone and does not sell data. Because Sift has no server, there is no data to change or delete on a server; deleting app data or uninstalling Sift removes local data. This draft must be reviewed before Play Store publication.
