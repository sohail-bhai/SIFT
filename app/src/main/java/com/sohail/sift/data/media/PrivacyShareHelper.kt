package com.sohail.sift.data.media

import android.content.Context
import android.graphics.Bitmap
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMuxer
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.net.Uri
import android.os.Build
import androidx.core.content.FileProvider
import androidx.core.net.toUri
import androidx.exifinterface.media.ExifInterface
import com.sohail.sift.data.model.MediaItem
import com.sohail.sift.domain.MetadataStripper
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.nio.ByteBuffer
import java.util.Locale

/**
 * Strips identifying EXIF/GPS/camera/timestamp tags into an isolated FileProvider cache copy
 * so shared photos protect privacy without mutating original device files.
 */
object PrivacyShareHelper {

    private val SENSITIVE_EXIF_TAGS = listOf(
        ExifInterface.TAG_GPS_LATITUDE,
        ExifInterface.TAG_GPS_LATITUDE_REF,
        ExifInterface.TAG_GPS_LONGITUDE,
        ExifInterface.TAG_GPS_LONGITUDE_REF,
        ExifInterface.TAG_GPS_ALTITUDE,
        ExifInterface.TAG_GPS_ALTITUDE_REF,
        ExifInterface.TAG_GPS_TIMESTAMP,
        ExifInterface.TAG_GPS_DATESTAMP,
        ExifInterface.TAG_GPS_PROCESSING_METHOD,
        ExifInterface.TAG_GPS_AREA_INFORMATION,
        ExifInterface.TAG_GPS_SPEED,
        ExifInterface.TAG_GPS_SPEED_REF,
        ExifInterface.TAG_GPS_IMG_DIRECTION,
        ExifInterface.TAG_GPS_IMG_DIRECTION_REF,
        ExifInterface.TAG_GPS_DEST_LATITUDE,
        ExifInterface.TAG_GPS_DEST_LATITUDE_REF,
        ExifInterface.TAG_GPS_DEST_LONGITUDE,
        ExifInterface.TAG_GPS_DEST_LONGITUDE_REF,
        ExifInterface.TAG_GPS_DEST_BEARING,
        ExifInterface.TAG_GPS_DEST_BEARING_REF,
        ExifInterface.TAG_GPS_DEST_DISTANCE,
        ExifInterface.TAG_GPS_DEST_DISTANCE_REF,
        ExifInterface.TAG_GPS_TRACK,
        ExifInterface.TAG_GPS_TRACK_REF,
        ExifInterface.TAG_GPS_MAP_DATUM,
        ExifInterface.TAG_GPS_SATELLITES,
        ExifInterface.TAG_GPS_STATUS,
        ExifInterface.TAG_GPS_MEASURE_MODE,
        ExifInterface.TAG_GPS_DOP,
        ExifInterface.TAG_MAKE,
        ExifInterface.TAG_MODEL,
        ExifInterface.TAG_LENS_MAKE,
        ExifInterface.TAG_LENS_MODEL,
        ExifInterface.TAG_LENS_SPECIFICATION,
        ExifInterface.TAG_BODY_SERIAL_NUMBER,
        ExifInterface.TAG_LENS_SERIAL_NUMBER,
        ExifInterface.TAG_CAMERA_OWNER_NAME,
        ExifInterface.TAG_SOFTWARE,
        ExifInterface.TAG_DATETIME,
        ExifInterface.TAG_DATETIME_ORIGINAL,
        ExifInterface.TAG_DATETIME_DIGITIZED,
        ExifInterface.TAG_SUBSEC_TIME,
        ExifInterface.TAG_SUBSEC_TIME_ORIGINAL,
        ExifInterface.TAG_SUBSEC_TIME_DIGITIZED,
        ExifInterface.TAG_OFFSET_TIME,
        ExifInterface.TAG_OFFSET_TIME_ORIGINAL,
        ExifInterface.TAG_IMAGE_DESCRIPTION,
        ExifInterface.TAG_ARTIST,
        ExifInterface.TAG_COPYRIGHT,
        ExifInterface.TAG_USER_COMMENT,
        ExifInterface.TAG_MAKER_NOTE,
        ExifInterface.TAG_IMAGE_UNIQUE_ID,
        "UniqueCameraModel",
        "XPComment",
        "XPTitle",
        "XPSubject",
        "XPAuthor",
        "XPKeywords"
    )

    suspend fun createStrippedShareUri(
        context: Context,
        item: MediaItem
    ): Pair<Uri, String>? = withContext(Dispatchers.IO) {
        val sharedDir = File(context.cacheDir, "shared").apply { mkdirs() }
        pruneOldCache(sharedDir)

        if (item.isVideo) {
            val cleaned = createStrippedVideoCopy(context, item, sharedDir) ?: return@withContext null
            val shareUri = runCatching {
                FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", cleaned.first)
            }.getOrNull() ?: run {
                cleaned.first.delete()
                return@withContext null
            }
            return@withContext shareUri to cleaned.second
        }

        // Generic filename so the original photo name (dates, chat IDs, etc.) is not leaked.
        val rawExt = MetadataStripper.extensionOf(item.displayName, item.mimeType)
        val targetFile = File(sharedDir, "Sift_Share_${System.currentTimeMillis()}.$rawExt")
        val sourceUri = item.uriString.toUri()

        val copied = runCatching {
            context.contentResolver.openInputStream(sourceUri)?.use { input ->
                FileOutputStream(targetFile).use { output ->
                    input.copyTo(output, bufferSize = 16 * 1024)
                }
            } != null
        }.getOrDefault(false)

        if (!copied || !targetFile.exists() || targetFile.length() == 0L) {
            targetFile.delete()
            return@withContext null
        }

        val isJpeg = rawExt == "jpg" || rawExt == "jpeg" ||
            item.mimeType.equals("image/jpeg", ignoreCase = true)
        // Lossless in-place scrub keeps animations and exact pixels for JPEG, PNG, GIF and WebP.
        val scrubbedInPlace = runCatching {
            when {
                isJpeg -> {
                    scrubJpegExifTags(targetFile)
                    applyByteStripper(targetFile, MetadataStripper::stripJpeg)
                }
                rawExt == "png" -> applyByteStripper(targetFile, MetadataStripper::stripPng)
                rawExt == "gif" -> applyByteStripper(targetFile, MetadataStripper::stripGif)
                rawExt == "webp" -> applyByteStripper(targetFile, MetadataStripper::stripWebp)
                else -> false
            }
        }.getOrDefault(false)

        var outputFile = targetFile
        var outputMime = item.mimeType.ifBlank { "image/jpeg" }

        if (!scrubbedInPlace) {
            // Re-encode clean bitmap without any metadata container (e.g. HEIC or unusual files)
            val reencoded = reencodeCleanPngOrJpeg(context, sourceUri, targetFile, sharedDir)
            if (reencoded != null) {
                targetFile.delete()
                outputFile = reencoded.first
                outputMime = reencoded.second
            } else {
                targetFile.delete()
                return@withContext null
            }
        }

        val shareUri = runCatching {
            FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", outputFile)
        }.getOrNull() ?: run {
            outputFile.delete()
            return@withContext null
        }

        shareUri to outputMime
    }

    /**
     * Re-packages a video into a fresh container with only audio/video tracks. This drops
     * typical container-level tags (location, creation time, device), but Sift cannot verify
     * every codec or track-level tag. The UI must not claim a video is fully clean.
     */
    private fun createStrippedVideoCopy(
        context: Context,
        item: MediaItem,
        sharedDir: File
    ): Pair<File, String>? {
        val mime = item.mimeType.lowercase(Locale.ROOT)
        val nameLower = item.displayName.lowercase(Locale.ROOT)
        val isWebm = mime.contains("webm") || nameLower.endsWith(".webm")
        val isMp4 = mime.contains("mp4") || mime.contains("3gp") || mime.contains("m4v") ||
            mime.contains("quicktime") ||
            nameLower.endsWith(".mp4") || nameLower.endsWith(".3gp") ||
            nameLower.endsWith(".m4v") || nameLower.endsWith(".mov")
        if (!isWebm && !isMp4) return null

        val ext = if (isWebm) "webm" else "mp4"
        val outFile = File(sharedDir, "Sift_Share_${System.currentTimeMillis()}.$ext")
        val extractor = MediaExtractor()
        var muxer: MediaMuxer? = null
        var started = false
        try {
            extractor.setDataSource(context, item.uriString.toUri(), null)
            val outputFormat = if (isWebm) {
                MediaMuxer.OutputFormat.MUXER_OUTPUT_WEBM
            } else {
                MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4
            }
            val newMuxer = MediaMuxer(outFile.absolutePath, outputFormat)
            muxer = newMuxer
            val trackMap = HashMap<Int, Int>()
            var rotation = 0
            for (i in 0 until extractor.trackCount) {
                val format = extractor.getTrackFormat(i)
                val trackMime = format.getString(MediaFormat.KEY_MIME) ?: continue
                if (trackMime.startsWith("video/") || trackMime.startsWith("audio/")) {
                    extractor.selectTrack(i)
                    trackMap[i] = newMuxer.addTrack(format)
                    if (trackMime.startsWith("video/") && format.containsKey(MediaFormat.KEY_ROTATION)) {
                        rotation = format.getInteger(MediaFormat.KEY_ROTATION)
                    }
                }
            }
            if (trackMap.isEmpty()) {
                outFile.delete()
                return null
            }
            if (rotation != 0) newMuxer.setOrientationHint(rotation)
            newMuxer.start()
            started = true

            var buffer = ByteBuffer.allocate(8 shl 20)
            val info = MediaCodec.BufferInfo()
            while (true) {
                val trackIndex = extractor.sampleTrackIndex
                if (trackIndex < 0) break
                val outTrack = trackMap[trackIndex]
                if (outTrack != null) {
                    val sampleFlags = extractor.sampleFlags
                    if (sampleFlags and MediaExtractor.SAMPLE_FLAG_ENCRYPTED != 0) {
                        throw IllegalStateException("Encrypted video cannot be shared cleanly")
                    }
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                        val sampleSize = extractor.sampleSize
                        if (sampleSize > Int.MAX_VALUE.toLong()) {
                            throw IllegalStateException("Video sample is too large to share")
                        }
                        if (sampleSize > buffer.capacity()) buffer = ByteBuffer.allocate(sampleSize.toInt())
                    }
                    buffer.clear()
                    val size = extractor.readSampleData(buffer, 0)
                    if (size < 0) {
                        throw IllegalStateException("Could not read full video sample")
                    }
                    if (size > 0) {
                        buffer.position(0)
                        buffer.limit(size)
                        info.offset = 0
                        info.size = size
                        info.presentationTimeUs = extractor.sampleTime
                        // Map MediaExtractor sample flags to MediaCodec buffer flags explicitly.
                        var mappedFlags = 0
                        if (sampleFlags and MediaExtractor.SAMPLE_FLAG_SYNC != 0) {
                            mappedFlags = mappedFlags or MediaCodec.BUFFER_FLAG_KEY_FRAME
                        }
                        if (sampleFlags and MediaExtractor.SAMPLE_FLAG_PARTIAL_FRAME != 0) {
                            mappedFlags = mappedFlags or MediaCodec.BUFFER_FLAG_PARTIAL_FRAME
                        }
                        info.flags = mappedFlags
                        newMuxer.writeSampleData(outTrack, buffer, info)
                    }
                }
                if (!extractor.advance()) break
            }
            newMuxer.stop()
            started = false
            return outFile to (if (isWebm) "video/webm" else "video/mp4")
        } catch (_: Throwable) {
            outFile.delete()
            return null
        } finally {
            runCatching { if (started) muxer?.stop() }
            runCatching { muxer?.release() }
            runCatching { extractor.release() }
            if (!outFile.exists() || outFile.length() == 0L) outFile.delete()
        }
    }

    private fun scrubJpegExifTags(file: File) {
        val exif = ExifInterface(file)
        for (tag in SENSITIVE_EXIF_TAGS) {
            exif.setAttribute(tag, null)
        }
        exif.saveAttributes()
    }

    private const val MAX_IN_MEMORY_STRIP_BYTES = 64L * 1024L * 1024L

    private fun applyByteStripper(
        file: File,
        stripper: (ByteArray) -> ByteArray?
    ): Boolean {
        // Large files fall back to bounded-memory re-encoding instead of loading the whole file.
        if (file.length() > MAX_IN_MEMORY_STRIP_BYTES) return false
        val cleaned = stripper(file.readBytes()) ?: return false
        if (cleaned.isEmpty()) return false
        file.writeBytes(cleaned)
        return true
    }

    private fun reencodeCleanPngOrJpeg(
        context: Context,
        sourceUri: Uri,
        originalTemp: File,
        sharedDir: File
    ): Pair<File, String>? = runCatching {
        val orientation = runCatching {
            ExifInterface(originalTemp).getAttributeInt(
                ExifInterface.TAG_ORIENTATION,
                ExifInterface.ORIENTATION_NORMAL
            )
        }.getOrDefault(ExifInterface.ORIENTATION_NORMAL)

        // Avoid out-of-memory on very large images by downsampling only above ~50 megapixels.
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        context.contentResolver.openInputStream(sourceUri)?.use { stream ->
            BitmapFactory.decodeStream(stream, null, bounds)
        }
        val pixels = bounds.outWidth.toLong() * bounds.outHeight.toLong()
        var sampleSize = 1
        while (pixels / (sampleSize.toLong() * sampleSize) > 50_000_000L) {
            sampleSize *= 2
        }
        val decodeOptions = BitmapFactory.Options().apply {
            inSampleSize = sampleSize
            inPreferredConfig = Bitmap.Config.ARGB_8888
        }
        val decoded = context.contentResolver.openInputStream(sourceUri)?.use { stream ->
            BitmapFactory.decodeStream(stream, null, decodeOptions)
        } ?: return@runCatching null

        val oriented = applyOrientation(decoded, orientation)
        val cleanFile = File(sharedDir, "Sift_Share_${System.currentTimeMillis()}.jpg")
        try {
            FileOutputStream(cleanFile).use { out ->
                oriented.compress(Bitmap.CompressFormat.JPEG, 96, out)
            }
        } finally {
            if (oriented !== decoded) oriented.recycle()
            decoded.recycle()
        }
        cleanFile to "image/jpeg"
    }.getOrNull()

    private fun applyOrientation(bitmap: Bitmap, orientation: Int): Bitmap {
        val matrix = Matrix()
        when (orientation) {
            ExifInterface.ORIENTATION_ROTATE_90 -> matrix.postRotate(90f)
            ExifInterface.ORIENTATION_ROTATE_180 -> matrix.postRotate(180f)
            ExifInterface.ORIENTATION_ROTATE_270 -> matrix.postRotate(270f)
            ExifInterface.ORIENTATION_FLIP_HORIZONTAL -> matrix.preScale(-1f, 1f)
            ExifInterface.ORIENTATION_FLIP_VERTICAL -> matrix.preScale(1f, -1f)
            else -> return bitmap
        }
        return Bitmap.createBitmap(bitmap, 0, 0, bitmap.width, bitmap.height, matrix, true)
    }

    private fun pruneOldCache(dir: File) {
        val cutoff = System.currentTimeMillis() - 12L * 60L * 60L * 1000L
        dir.listFiles()?.forEach { file ->
            if (file.lastModified() < cutoff) {
                file.delete()
            }
        }
    }

    /** Removes all temporary clean-share copies. Called on app start so no sensitive copy lingers. */
    fun clearShareCache(context: Context) {
        runCatching {
            File(context.cacheDir, "shared").listFiles()?.forEach { it.delete() }
        }
    }
}
