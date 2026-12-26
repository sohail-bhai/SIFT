package com.sohail.sift.data.model

/**
 * Offline OCR-derived semantic category for screenshots.
 */
enum class ScreenshotCategory {
    UNKNOWN,
    NONE,
    RECEIPT_OTP,
    MEME_QUOTE,
    NOTES_DOC
}

/**
 * Cached on-device perceptual, quality, and screenshot classification metrics for a [MediaItem].
 */
data class MediaInsight(
    val mediaId: Long,
    val dateModifiedSec: Long,
    val dHash: Long,
    val sharpnessScore: Double,
    val meanBrightness: Double,
    val isAnalyzed: Boolean,
    val screenshotCategory: ScreenshotCategory = ScreenshotCategory.UNKNOWN
)
