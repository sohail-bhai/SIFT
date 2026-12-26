# Sift — Third-Party Attribution

Sift itself has no separate license file yet. The owner decides its license before publishing. The libraries below keep their own licenses.

| Component | Use in Sift | License / terms |
|---|---|---|
| AndroidX Core, Activity, Lifecycle, Compose (UI, Foundation, Material 3), DataStore | App UI and state | Apache License 2.0 |
| Kotlin standard library, kotlinx.coroutines | Language runtime, async | Apache License 2.0 |
| Coil 3 | Image loading in Compose | Apache License 2.0 |
| Google ML Kit Text Recognition (bundled Latin model) | On-device OCR on screenshots | Google APIs Terms of Service / ML Kit terms; bundled model runs on device |
| AndroidX Media3 (ExifInterface, MediaExtractor/MediaMuxer via platform APIs and library) | EXIF reading, video handling | Apache License 2.0 |
| Glance (App Widget) | Home-screen widget | Apache License 2.0 |
| JUnit 4 | JVM unit tests | Eclipse Public License 1.0 |

Notes:
- No cloud inference, remote model download or network SDK is included.
- If a face-detection dependency is added later, it must pass a size and license review first and be recorded here.
- The ML Kit text recognizer is used only on screenshots, offline, and Sift stores only a category and optional derived facts, never raw OCR text or OTP digits.
