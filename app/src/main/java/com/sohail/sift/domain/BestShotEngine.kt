package com.sohail.sift.domain

import com.sohail.sift.data.analysis.MissionClassifier
import com.sohail.sift.data.model.MediaInsight
import com.sohail.sift.data.model.MediaItem
import kotlin.math.abs

/** One explainable best-shot score for a media item. */
data class BestShotScore(
    val mediaId: Long,
    val score: Double,
    val reasons: List<String>
)

/** Ranked best-shot result for a group of similar photos. */
data class BestShotResult(
    val bestMediaId: Long,
    val ranked: List<BestShotScore>,
    val alternativeMediaId: Long? = null,
    val explanation: String
)

/**
 * Pure local "best shot" ranking for a burst or similar-photo group.
 *
 * Ranking uses only measured quality signals: sharpness, exposure, highlight clipping,
 * shadow clipping, resolution, and whether the photo is an original rather than a chat copy.
 * It never judges identity, beauty or attractiveness, and it never deletes anything.
 */
object BestShotEngine {

    private const val IDEAL_BRIGHTNESS = 128.0
    private const val CLIPPING_PENALTY = 60.0
    private const val MAX_CLIP_RATIO = 0.35

    fun rank(
        items: List<MediaItem>,
        insights: Map<Long, MediaInsight>
    ): BestShotResult {
        require(items.isNotEmpty()) { "A best-shot group needs at least one item" }
        val scored = items.map { item -> score(item, insights[item.id]) }
            .sortedWith(compareByDescending<BestShotScore> { it.score }.thenByDescending { it.mediaId })

        val best = scored.first()
        // Alternative suggestion favors a clearly different strength (usually exposure/softness trade-off).
        val alternative = if (scored.size > 1) {
            scored.drop(1).maxByOrNull { candidate ->
                candidate.score * 0.65 + signalDiversity(candidate, best)
            }?.takeIf { it.score >= best.score * 0.6 }
        } else {
            null
        }
        val bestItem = items.first { it.id == best.mediaId }
        val explanation = buildExplanation(bestItem, best)
        return BestShotResult(
            bestMediaId = best.mediaId,
            ranked = scored,
            alternativeMediaId = alternative?.mediaId,
            explanation = explanation
        )
    }

    /** Returns up to [count] distinct suggestions: the top score, plus the best exposure alternative. */
    fun suggestMultiple(
        items: List<MediaItem>,
        insights: Map<Long, MediaInsight>,
        count: Int = 2
    ): List<BestShotScore> {
        val result = rank(items, insights)
        val picked = mutableListOf(result.ranked.first())
        if (count > 1 && result.alternativeMediaId != null) {
            result.ranked.firstOrNull { it.mediaId == result.alternativeMediaId }?.let { picked.add(it) }
        }
        for (candidate in result.ranked) {
            if (picked.size >= count) break
            if (picked.none { it.mediaId == candidate.mediaId }) picked.add(candidate)
        }
        return picked.take(count)
    }

    private fun score(item: MediaItem, insight: MediaInsight?): BestShotScore {
        if (insight == null || !insight.isAnalyzed) {
            return BestShotScore(item.id, 0.0, listOf("Not scanned yet"))
        }
        val reasons = ArrayList<String>()

        val sharpness = insight.sharpnessScore.coerceAtLeast(0.0)
        val sharpnessPoints = kotlin.math.sqrt(sharpness) * 2.5
        if (sharpness >= 120.0) reasons.add("Sharp details")

        val brightnessGap = abs(insight.meanBrightness - IDEAL_BRIGHTNESS)
        val exposurePoints = (30.0 - brightnessGap * 0.35).coerceAtLeast(0.0)
        if (brightnessGap <= 35.0) reasons.add("Balanced brightness")

        val highlight = insight.highlightClippingRatio.coerceIn(0.0, 1.0)
        val shadow = insight.shadowClippingRatio.coerceIn(0.0, 1.0)
        val clipping = (highlight + shadow).coerceAtMost(1.0)
        val clippingPoints = (1.0 - clipping / MAX_CLIP_RATIO).coerceAtLeast(0.0) * CLIPPING_PENALTY
        if (highlight >= 0.1) reasons.add("Bright areas are clipped")
        if (shadow >= 0.1) reasons.add("Dark areas are crushed")
        if (clipping < 0.05) reasons.add("Good highlight and shadow detail")

        val megapixels = (item.width.toLong() * item.height.toLong()) / 1_000_000.0
        val resolutionPoints = minOf(megapixels, 24.0) * 1.5
        if (item.width > 0 && item.height > 0) reasons.add("${item.width}×${item.height}")

        val originalBonus = if (!MissionClassifier.isChatOrDownload(item) && !MissionClassifier.isScreenshot(item)) {
            8.0
        } else {
            0.0
        }
        if (originalBonus > 0.0) reasons.add("Original, not a chat copy")

        val total = sharpnessPoints + exposurePoints + clippingPoints + resolutionPoints + originalBonus
        if (reasons.isEmpty()) reasons.add("Only local quality check available")
        return BestShotScore(item.id, total, reasons)
    }

    private fun signalDiversity(candidate: BestShotScore, best: BestShotScore): Double {
        val candidateText = candidate.reasons.toSet()
        val bestText = best.reasons.toSet()
        val unique = candidateText.count { reason -> reason !in bestText }
        return unique * 4.0
    }

    private fun buildExplanation(item: MediaItem, score: BestShotScore): String {
        val highlights = score.reasons.take(3).joinToString(" · ")
        return "Sift picks \"${item.displayName}\" because of: $highlights."
    }
}
