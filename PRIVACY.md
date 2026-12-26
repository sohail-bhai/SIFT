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
| Analysis cache (perceptual hash, sharpness, brightness, highlight/shadow clipping, screenshot category, analysis version) | SQLite `media_insights` | Avoid re-analyzing unchanged media | Clearing app data; orphan rows are pruned automatically on full access |
| Exact-content digests (size, modified time, SHA-256, head/tail probe) | SQLite `exact_digests` | Prove byte-identical copies without re-reading files; only files sharing a size with another item, max 256 MB | Clearing app data; orphan rows are pruned automatically |
| Screenshot facts (dates, expiry, amounts, merchant, links, reference codes, OTP-present flag) | SQLite `screenshot_facts` | Optional Screenshot inbox | Off by default; Screenshot inbox → Clear screenshot index; clearing app data |
| Saved Autopilot plans (name, request, candidate IDs, bytes, time) | SQLite `saved_cleanup_plans` | Resume a review plan later | Delete each plan; clearing app data |
| Saved smart collections (name, query text, created time) | SQLite `smart_collections` | Re-run saved searches later | Delete each collection in the Search sheet; clearing app data |
| Privacy shield startup flag | SharedPreferences `sift_privacy_shield` | Apply screenshot blocking before the first frame | Updated from settings; clearing app data |
| Protected media IDs and protected folders | SQLite `protected_media`, DataStore `protected_folders` | Keep protected media out of cleanup plans | Unprotect item/folder; clearing app data |
| Settings (theme, swipe feel, lock options, album covers, weekly goal, etc.) | DataStore `sift_settings` | Remember preferences | Clearing app data |
| Pending trash batch | SharedPreferences `sift_pending_trash` | Finish an Android trash confirmation after process death | Cleared automatically after the confirmation completes |
| Widget snapshot (counts, bytes, streak, locked flag) | SharedPreferences widget store | Draw the home-screen widget | Clearing app data; widget hides counts when app lock is on |

OCR runs on-device with bundled ML Kit text recognition. Sift stores the resulting category (for example Temporary OTP or Payment receipt). The optional Screenshot inbox (off by default) additionally stores derived facts only: dates, expiry date, amounts, merchant names, links, reference codes and a boolean "contains OTP code" flag. Sift never stores raw OCR text or OTP digits. The index is independently clearable from the Screenshot inbox or Settings. Analysis runs on-device; nothing leaves the phone.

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

Android cloud backup is disabled (`android:allowBackup="false"`). You can manually export a JSON backup to a file you choose. Format v2 contains decisions, settings, protected folders, protected item IDs and the screenshot-index setting. It does not contain photos, raw OCR text, screenshot facts or digests. Older v1 files still import. Protect the backup file; it contains your decision history and protection choices.

## Children, data sales, changes

Sift does not knowingly collect personal data from anyone and does not sell data. Because Sift has no server, there is no data to change or delete on a server; deleting app data or uninstalling Sift removes local data. This draft must be reviewed before Play Store publication.
