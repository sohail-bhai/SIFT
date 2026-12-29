package com.sohail.sift.data.media

import android.content.ContentResolver
import android.content.ContentUris
import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Environment
import android.os.StatFs
import android.provider.MediaStore
import androidx.core.net.toUri
import androidx.exifinterface.media.ExifInterface
import com.sohail.sift.data.model.MediaItem
import com.sohail.sift.domain.AlbumSanitizer
import com.sohail.sift.domain.StreamDigestSource
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.util.Locale

data class MediaExifDetails(
    val cameraModel: String?,
    val aperture: String?,
    val shutterSpeed: String?,
    val iso: String?,
    val focalLength: String?,
    val hasLocationTag: Boolean
)

/**
 * Reads local device images & videos via Android MediaStore, plus trashed system items and EXIF metadata.
 */
class MediaStoreRepository(private val context: Context) : GalleryDataSource {

    private val resolver: ContentResolver = context.contentResolver

    @Volatile
    private var lastLoadError: String? = null

    @Volatile
    private var galleryLoadIncomplete: Boolean = false

    @Volatile
    private var trashLoadIncomplete: Boolean = false

    override fun consumeLastLoadError(): String? {
        val error = lastLoadError
        lastLoadError = null
        return error
    }

    override fun lastLoadWasIncomplete(): Boolean = galleryLoadIncomplete

    override suspend fun loadPhoneTrashMediaOrNull(): List<MediaItem>? {
        val items = loadPhoneTrashMedia()
        return if (trashLoadIncomplete) null else items
    }

    override suspend fun readAvailableBytes(): Long? = withContext(Dispatchers.IO) {
        runCatching { StatFs(context.filesDir.absolutePath).availableBytes }.getOrNull()
    }

    override suspend fun deleteOwnedMedia(uriStrings: List<String>): Int = withContext(Dispatchers.IO) {
        var deleted = 0
        for (raw in uriStrings) {
            val uri = runCatching { raw.toUri() }.getOrNull() ?: continue
            deleted += runCatching { resolver.delete(uri, null, null) }.getOrDefault(0)
        }
        deleted
    }

    override suspend fun readExactDigest(item: MediaItem): String? = withContext(Dispatchers.IO) {
        val source = StreamDigestSource { mediaItem ->
            runCatching { resolver.openInputStream(mediaItem.uriString.toUri()) }.getOrNull()
        }
        source.sha256(item)
    }

    override suspend fun loadGalleryMedia(): List<MediaItem> = withContext(Dispatchers.IO) {
        lastLoadError = null
        galleryLoadIncomplete = false
        val images = queryCollection(
            baseUri = MediaStore.Images.Media.EXTERNAL_CONTENT_URI,
            isVideo = false,
            trashedOnly = false
        )
        val videos = queryCollection(
            baseUri = MediaStore.Video.Media.EXTERNAL_CONTENT_URI,
            isVideo = true,
            trashedOnly = false
        )
        (images + videos).sortedByDescending { it.dateTakenMs }
    }

    override suspend fun loadPhoneTrashMedia(): List<MediaItem> = withContext(Dispatchers.IO) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) return@withContext emptyList()
        trashLoadIncomplete = false
        val images = queryCollection(
            baseUri = MediaStore.Images.Media.EXTERNAL_CONTENT_URI,
            isVideo = false,
            trashedOnly = true
        )
        val videos = queryCollection(
            baseUri = MediaStore.Video.Media.EXTERNAL_CONTENT_URI,
            isVideo = true,
            trashedOnly = true
        )
        (images + videos).sortedByDescending { it.dateModifiedSec }
    }

    override suspend fun readExifDetails(item: MediaItem): MediaExifDetails? = withContext(Dispatchers.IO) {
        if (item.isVideo) return@withContext null
        runCatching {
            resolver.openInputStream(item.uriString.toUri())?.use { stream ->
                val exif = ExifInterface(stream)
                val make = exif.getAttribute(ExifInterface.TAG_MAKE)?.trim().orEmpty()
                val model = exif.getAttribute(ExifInterface.TAG_MODEL)?.trim().orEmpty()
                val camera = listOf(make, model).filter { it.isNotEmpty() }.distinct().joinToString(" ")
                val aperture = exif.getAttribute(ExifInterface.TAG_F_NUMBER)?.let { "f/$it" }
                val exposure = exif.getAttribute(ExifInterface.TAG_EXPOSURE_TIME)?.toDoubleOrNull()?.let { sec ->
                    if (sec > 0 && sec < 1.0) "1/${(1.0 / sec).toInt()}s" else "${sec}s"
                }
                val iso = exif.getAttribute(ExifInterface.TAG_PHOTOGRAPHIC_SENSITIVITY)?.let { "ISO $it" }
                val focal = exif.getAttribute(ExifInterface.TAG_FOCAL_LENGTH)?.let { raw ->
                    val parts = raw.split("/")
                    val mm = if (parts.size == 2) {
                        val den = parts[1].toDoubleOrNull() ?: 1.0
                        if (den != 0.0) (parts[0].toDoubleOrNull() ?: 0.0) / den else 0.0
                    } else {
                        raw.toDoubleOrNull() ?: 0.0
                    }
                    if (mm > 0.0) "${mm.toInt()}mm" else null
                }
                val hasGps = exif.latLong != null
                MediaExifDetails(
                    cameraModel = camera.ifBlank { null },
                    aperture = aperture,
                    shutterSpeed = exposure,
                    iso = iso,
                    focalLength = focal,
                    hasLocationTag = hasGps
                )
            }
        }.getOrNull()
    }

    override suspend fun saveItemsToAlbum(
        items: List<MediaItem>,
        albumName: String
    ): AlbumSaveResult = withContext(Dispatchers.IO) {
        val cleanAlbum = AlbumSanitizer.sanitizeAlbumName(albumName)
        if (cleanAlbum.isEmpty() || items.isEmpty()) {
            return@withContext AlbumSaveResult(failedCount = items.size)
        }
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) {
            return@withContext AlbumSaveResult(failedCount = items.size)
        }

        val savedItems = mutableListOf<MediaItem>()
        val succeededIds = mutableSetOf<Long>()
        val skippedIds = mutableSetOf<Long>()
        var skipped = 0
        var failed = 0
        val existingAlbumFiles = HashMap<String, MutableSet<String>>()
        val uniqueItems = items.distinctBy { it.uriString }

        for (item in uniqueItems) {
            val collectionUri = if (item.isVideo) {
                MediaStore.Video.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
            } else {
                MediaStore.Images.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
            }
            val baseDir = if (item.isVideo) Environment.DIRECTORY_MOVIES else Environment.DIRECTORY_PICTURES
            val targetRelPath = "$baseDir/$cleanAlbum/"
            val fallbackExt = if (item.isVideo) "mp4" else "jpg"
            val targetName = item.displayName.ifBlank { "sift_${item.id}.$fallbackExt" }
            val mime = item.mimeType.ifBlank { if (item.isVideo) "video/mp4" else "image/jpeg" }

            if (isAlreadyInAlbum(item, cleanAlbum)) {
                skipped++
                skippedIds.add(item.id)
                continue
            }

            // Guard against creating a second copy in the album when the same file is saved
            // again (e.g. a video saved twice before the list refreshes).
            val albumKey = "$collectionUri|$targetRelPath"
            val existing = existingAlbumFiles.getOrPut(albumKey) {
                queryAlbumFileSignatures(collectionUri, targetRelPath)
            }
            val signature = fileSignature(targetName, item.sizeBytes, item.dateTakenMs)
            if (signature in existing) {
                skipped++
                skippedIds.add(item.id)
                continue
            }

            val takenMs = item.dateTakenMs
            val modifiedSec = if (item.dateModifiedSec > 0L) {
                item.dateModifiedSec
            } else {
                takenMs / 1000L
            }

            val values = ContentValues().apply {
                put(MediaStore.MediaColumns.DISPLAY_NAME, targetName)
                put(MediaStore.MediaColumns.MIME_TYPE, mime)
                put(MediaStore.MediaColumns.RELATIVE_PATH, targetRelPath)
                if (takenMs > 0L) {
                    put(MediaStore.MediaColumns.DATE_TAKEN, takenMs)
                    put(MediaStore.MediaColumns.DATE_ADDED, takenMs / 1000L)
                }
                if (modifiedSec > 0L) {
                    put(MediaStore.MediaColumns.DATE_MODIFIED, modifiedSec)
                }
                put(MediaStore.MediaColumns.IS_PENDING, 1)
            }

            val destUri = runCatching { resolver.insert(collectionUri, values) }.getOrNull()
            if (destUri == null) {
                failed++
                continue
            }

            val copied = runCatching {
                resolver.openInputStream(item.uriString.toUri())?.use { input ->
                    resolver.openOutputStream(destUri)?.use { output ->
                        input.copyTo(output, bufferSize = 16 * 1024)
                        true
                    } ?: false
                } ?: false
            }.getOrDefault(false)

            if (!copied) {
                runCatching { resolver.delete(destUri, null, null) }
                failed++
                continue
            }

            val publish = ContentValues().apply {
                put(MediaStore.MediaColumns.IS_PENDING, 0)
            }
            val published = runCatching {
                resolver.update(destUri, publish, null, null) > 0
            }.getOrDefault(false)
            if (!published) {
                runCatching { resolver.delete(destUri, null, null) }
                failed++
                continue
            }

            existing.add(signature)

            val newId = runCatching { ContentUris.parseId(destUri) }.getOrDefault(-item.id)
            val created = item.copy(
                id = newId,
                uriString = destUri.toString(),
                displayName = targetName,
                mimeType = mime,
                dateTakenMs = takenMs,
                dateModifiedSec = modifiedSec,
                bucketName = cleanAlbum,
                relativePath = targetRelPath
            )
            savedItems.add(created)
            succeededIds.add(item.id)
        }

        AlbumSaveResult(
            savedItems = savedItems,
            succeededSourceIds = succeededIds,
            skippedCount = skipped,
            failedCount = failed,
            skippedSourceIds = skippedIds
        )
    }

    private fun isAlreadyInAlbum(item: MediaItem, album: String): Boolean {
        val folder = item.relativePath
            .trimEnd('/', '\\')
            .substringAfterLast('/')
            .substringAfterLast('\\')
        return item.bucketName.equals(album, ignoreCase = true) ||
            (folder.isNotEmpty() && folder.equals(album, ignoreCase = true))
    }

    private fun fileSignature(name: String, sizeBytes: Long, dateTakenMs: Long): String =
        "${name.lowercase(Locale.ROOT)}|$sizeBytes|$dateTakenMs"

    private fun queryAlbumFileSignatures(collectionUri: Uri, targetRelPath: String): MutableSet<String> {
        val signatures = HashSet<String>()
        val selection = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            "LOWER(${MediaStore.MediaColumns.RELATIVE_PATH}) = LOWER(?) AND ${MediaStore.MediaColumns.IS_TRASHED} = 0"
        } else {
            "LOWER(${MediaStore.MediaColumns.RELATIVE_PATH}) = LOWER(?)"
        }
        val projection = arrayOf(
            MediaStore.MediaColumns.DISPLAY_NAME,
            MediaStore.MediaColumns.SIZE,
            MediaStore.MediaColumns.DATE_TAKEN
        )
        runCatching {
            resolver.query(collectionUri, projection, selection, arrayOf(targetRelPath), null)?.use { c ->
                val nameCol = c.getColumnIndex(MediaStore.MediaColumns.DISPLAY_NAME)
                val sizeCol = c.getColumnIndex(MediaStore.MediaColumns.SIZE)
                val takenCol = c.getColumnIndex(MediaStore.MediaColumns.DATE_TAKEN)
                if (nameCol >= 0) {
                    while (c.moveToNext()) {
                        val name = c.getString(nameCol).orEmpty()
                        val size = if (sizeCol >= 0 && !c.isNull(sizeCol)) c.getLong(sizeCol) else 0L
                        val taken = if (takenCol >= 0 && !c.isNull(takenCol)) c.getLong(takenCol) else 0L
                        signatures.add(fileSignature(name, size, taken))
                    }
                }
            }
        }
        return signatures
    }

    private fun queryCollection(
        baseUri: Uri,
        isVideo: Boolean,
        trashedOnly: Boolean
    ): List<MediaItem> {
        val projection = buildList {
            add(MediaStore.MediaColumns._ID)
            add(MediaStore.MediaColumns.DISPLAY_NAME)
            add(MediaStore.MediaColumns.MIME_TYPE)
            add(MediaStore.MediaColumns.SIZE)
            add(MediaStore.MediaColumns.DATE_TAKEN)
            add(MediaStore.MediaColumns.DATE_MODIFIED)
            add(MediaStore.MediaColumns.WIDTH)
            add(MediaStore.MediaColumns.HEIGHT)
            add(MediaStore.MediaColumns.BUCKET_DISPLAY_NAME)
            if (isVideo) {
                add(MediaStore.Video.Media.DURATION)
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                add(MediaStore.MediaColumns.RELATIVE_PATH)
                add(MediaStore.MediaColumns.IS_PENDING)
            } else {
                @Suppress("DEPRECATION")
                add(MediaStore.MediaColumns.DATA)
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                add(MediaStore.MediaColumns.IS_TRASHED)
            }
        }.toTypedArray()

        val items = mutableListOf<MediaItem>()

        runCatching {
            val cursor = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                val queryArgs = Bundle().apply {
                    putInt(
                        MediaStore.QUERY_ARG_MATCH_TRASHED,
                        if (trashedOnly) MediaStore.MATCH_ONLY else MediaStore.MATCH_EXCLUDE
                    )
                    putString(
                        ContentResolver.QUERY_ARG_SQL_SORT_ORDER,
                        "${MediaStore.MediaColumns.DATE_MODIFIED} DESC"
                    )
                }
                resolver.query(baseUri, projection, queryArgs, null)
            } else {
                if (trashedOnly) return emptyList()
                resolver.query(
                    baseUri,
                    projection,
                    null,
                    null,
                    "${MediaStore.MediaColumns.DATE_MODIFIED} DESC"
                )
            }
            if (cursor == null) {
                if (trashedOnly) trashLoadIncomplete = true else galleryLoadIncomplete = true
                return@runCatching
            }

            cursor.use { c ->
                val idCol = c.getColumnIndexOrThrow(MediaStore.MediaColumns._ID)
                val nameCol = c.getColumnIndex(MediaStore.MediaColumns.DISPLAY_NAME)
                val mimeCol = c.getColumnIndex(MediaStore.MediaColumns.MIME_TYPE)
                val sizeCol = c.getColumnIndex(MediaStore.MediaColumns.SIZE)
                val takenCol = c.getColumnIndex(MediaStore.MediaColumns.DATE_TAKEN)
                val modCol = c.getColumnIndex(MediaStore.MediaColumns.DATE_MODIFIED)
                val widthCol = c.getColumnIndex(MediaStore.MediaColumns.WIDTH)
                val heightCol = c.getColumnIndex(MediaStore.MediaColumns.HEIGHT)
                val bucketCol = c.getColumnIndex(MediaStore.MediaColumns.BUCKET_DISPLAY_NAME)
                val durationCol = if (isVideo) c.getColumnIndex(MediaStore.Video.Media.DURATION) else -1
                val relPathCol = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    c.getColumnIndex(MediaStore.MediaColumns.RELATIVE_PATH)
                } else {
                    -1
                }
                val pendingCol = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    c.getColumnIndex(MediaStore.MediaColumns.IS_PENDING)
                } else {
                    -1
                }
                @Suppress("DEPRECATION")
                val dataCol = if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) {
                    c.getColumnIndex(MediaStore.MediaColumns.DATA)
                } else {
                    -1
                }

                while (c.moveToNext()) {
                    if (pendingCol >= 0 && c.getInt(pendingCol) == 1) continue
                    val id = c.getLong(idCol)
                    val sizeBytes = if (sizeCol >= 0 && !c.isNull(sizeCol)) c.getLong(sizeCol).coerceAtLeast(0L) else 0L

                    val dateModSec = if (modCol >= 0) c.getLong(modCol) else 0L
                    val rawTakenMs = if (takenCol >= 0) c.getLong(takenCol) else 0L
                    val dateTakenMs = if (rawTakenMs > 0L) rawTakenMs else dateModSec * 1000L

                    val relPath = when {
                        relPathCol >= 0 -> c.getString(relPathCol).orEmpty()
                        dataCol >= 0 -> File(c.getString(dataCol).orEmpty()).parent.orEmpty()
                        else -> ""
                    }
                    val bucket = if (bucketCol >= 0) {
                        c.getString(bucketCol).orEmpty()
                    } else {
                        ""
                    }.ifBlank { "Gallery" }

                    val itemUri = ContentUris.withAppendedId(baseUri, id).toString()

                    items.add(
                        MediaItem(
                            id = id,
                            uriString = itemUri,
                            displayName = if (nameCol >= 0) c.getString(nameCol).orEmpty() else "media_$id",
                            mimeType = if (mimeCol >= 0) c.getString(mimeCol).orEmpty() else if (isVideo) "video/mp4" else "image/jpeg",
                            sizeBytes = sizeBytes,
                            dateTakenMs = dateTakenMs,
                            dateModifiedSec = dateModSec,
                            width = if (widthCol >= 0) c.getInt(widthCol) else 0,
                            height = if (heightCol >= 0) c.getInt(heightCol) else 0,
                            durationMs = if (durationCol >= 0) c.getLong(durationCol) else 0L,
                            bucketName = bucket,
                            relativePath = relPath,
                            isVideo = isVideo
                        )
                    )
                }
            }
        }.onFailure { error ->
            if (error is kotlinx.coroutines.CancellationException) throw error
            if (trashedOnly) trashLoadIncomplete = true else galleryLoadIncomplete = true
            lastLoadError = "Couldn't read part of your gallery. Check storage access and try again."
        }

        return items
    }
}
