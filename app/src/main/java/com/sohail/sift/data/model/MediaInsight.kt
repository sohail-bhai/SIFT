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
    val screenshotCategory: ScreenshotCategory = ScreenshotCategory.UNKNOWN,
    /** Fraction of sampled pixels that are nearly white (0..1). Used by Best Shot scoring. */
    val highlightClippingRatio: Double = 0.0,
    /** Fraction of sampled pixels that are nearly black (0..1). Used by Best Shot scoring. */
    val shadowClippingRatio: Double = 0.0,
    /** Analyzer version that produced this row. Older rows are re-analyzed once. */
    val analysisVersion: Int = CURRENT_ANALYSIS_VERSION
) {
    companion object {
        const val CURRENT_ANALYSIS_VERSION = 2
    }
}
