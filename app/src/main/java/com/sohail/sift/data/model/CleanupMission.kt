package com.sohail.sift.data.model

/**
 * Categories of cleanup missions designed to eliminate gallery fatigue.
 */
enum class MissionType {
    QUICK_SPRINT,
    OTP_CODES,
    SENT_AND_FORWARDS,
    SCREENSHOTS,
    CHAT_AND_DOWNLOADS,
    SIMILAR_SHOTS,
    BLURRY_OR_DARK,
    HEAVY_FILES,
    ON_THIS_DAY,
    PHOTO_ROULETTE,
    MAYBE_LATER,
    ALL_UNSORTED,
    MONTH_BUCKET,
    FOLDER_BUCKET,
    AUTOPILOT_PLAN,
    SEARCH_RESULTS
}

/**
 * Actionable mission card displayed on the Home Hub with real preview thumbnails.
 */
data class CleanupMission(
    val id: String,
    val type: MissionType,
    val title: String,
    val subtitle: String,
    val itemCount: Int,
    val totalBytes: Long,
    val qualifier: String? = null,
    val previewUris: List<String> = emptyList()
)

/**
 * Chronological monthly bucket with progress tracking and cover thumbnail.
 */
data class MonthSummary(
    val monthKey: String,
    val displayLabel: String,
    val totalCount: Int,
    val reviewedCount: Int,
    val remainingCount: Int,
    val remainingBytes: Long,
    val coverUri: String? = null
) {
    val progressFraction: Float
        get() = if (totalCount == 0) 1f else reviewedCount.toFloat() / totalCount.toFloat()
}

/**
 * Folder/bucket summary sorted by remaining unsorted volume with cover thumbnail.
 */
data class FolderSummary(
    val bucketName: String,
    val totalCount: Int,
    val remainingCount: Int,
    val remainingBytes: Long,
    val coverUri: String? = null
)

/**
 * Live storage footprint breakdown across gallery media categories.
 */
data class StorageBreakdown(
    val totalBytes: Long = 0L,
    val videoBytes: Long = 0L,
    val screenshotBytes: Long = 0L,
    val chatAndDownloadBytes: Long = 0L,
    val cameraPhotoBytes: Long = 0L
)
