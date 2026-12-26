package com.sohail.sift.data.model

/**
 * Offline OCR-derived semantic category for screenshots.
 *
 * Payment receipts and notes are kept separate from temporary OTP codes so that
 * financial records and important documents are never treated as disposable.
 */
enum class ScreenshotCategory {
    UNKNOWN,
    NONE,

    /** Screenshot that contains a temporary verification / one-time password code. */
    OTP_CODE,

    /** Transaction receipt, invoice, bank confirmation, ticket or other payment record. */
    PAYMENT_RECEIPT,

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
