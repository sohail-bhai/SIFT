package com.sohail.sift.data.media

import com.sohail.sift.data.analysis.AnalysisProgress
import com.sohail.sift.data.model.MediaInsight
import com.sohail.sift.data.model.MediaItem
import com.sohail.sift.domain.ExactDigest
import com.sohail.sift.domain.ScreenshotFacts
import kotlinx.coroutines.flow.Flow

/**
 * Result of saving one or more media items into a target device gallery album via MediaStore.
 */
data class AlbumSaveResult(
    val savedItems: List<MediaItem> = emptyList(),
    val succeededSourceIds: Set<Long> = emptySet(),
    val skippedCount: Int = 0,
    val failedCount: Int = 0,
    val skippedSourceIds: Set<Long> = emptySet()
)

interface GalleryDataSource {
    suspend fun loadGalleryMedia(): List<MediaItem>
    suspend fun loadPhoneTrashMedia(): List<MediaItem>
    suspend fun readExifDetails(item: MediaItem): MediaExifDetails?
    suspend fun saveItemsToAlbum(items: List<MediaItem>, albumName: String): AlbumSaveResult

    /** Returns and clears a user-facing message if the last gallery load hit a query error. */
    fun consumeLastLoadError(): String? = null

    /** Deletes media rows/files that this app created (e.g. album copies) for Undo. */
    suspend fun deleteOwnedMedia(uriStrings: List<String>): Int = 0

    /** Reads a fresh full SHA-256 of the item bytes for exact-duplicate revalidation. Null if unreadable. */
    suspend fun readExactDigest(item: MediaItem): String? = null

    /** True when the last gallery load failed for one collection or returned a null cursor. */
    fun lastLoadWasIncomplete(): Boolean = false

    /** Null when the Phone Trash query failed. Used by final confirmation checks. */
    suspend fun loadPhoneTrashMediaOrNull(): List<MediaItem>? =
        runCatching { loadPhoneTrashMedia() }.getOrNull()

    /** Available bytes on the storage filesystem, or null if it cannot be read. */
    suspend fun readAvailableBytes(): Long? = null
}

data class RestoredMediaTimestamp(
    val uriString: String,
    val dateTakenMs: Long,
    val dateModifiedSec: Long
)

interface TrashCoordinator {
    suspend fun requestMoveToTrash(uriStrings: List<String>): TrashCommitResult
    suspend fun requestRestoreFromPhoneTrash(uriStrings: List<String>): TrashCommitResult
    suspend fun requestPermanentDelete(uriStrings: List<String>): TrashCommitResult
    /** Finishes a permanent delete after a legacy recoverable-security prompt. */
    suspend fun finishPermanentDelete(uriStrings: List<String>): TrashCommitResult =
        TrashCommitResult.CompletedImmediately(0)
    suspend fun applyRestoredTimestamps(entries: List<RestoredMediaTimestamp>): TrashCommitResult =
        TrashCommitResult.CompletedImmediately(entries.size)
}

interface MediaAnalyzer {
    fun analyzeMissing(
        items: List<MediaItem>,
        existingInsights: Map<Long, MediaInsight>,
        existingDigests: Map<Long, ExactDigest> = emptyMap(),
        existingFacts: Map<Long, ScreenshotFacts> = emptyMap()
    ): Flow<AnalysisProgress>
}
