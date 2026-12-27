package com.sohail.sift.domain

import com.sohail.sift.data.analysis.MissionClassifier
import com.sohail.sift.data.model.MediaInsight
import com.sohail.sift.data.model.MediaItem
import com.sohail.sift.data.model.TriageDecision
import kotlin.math.pow

/**
 * Smoothed, time-decayed preference weights learned from local swipe decisions.
 *
 * Weights are 0..1 (1 = the folder or type the user bins most). A profile is used only
 * to order Quick Sprint suggestions. It never changes protection, decisions or plans.
 */
data class PreferenceProfile(
    val folderWeights: Map<String, Double> = emptyMap(),
    val categoryWeights: Map<String, Double> = emptyMap(),
    val signalCount: Int = 0
) {
    val isEmpty: Boolean get() = folderWeights.isEmpty() && categoryWeights.isEmpty()

    fun topFolders(limit: Int = 3): List<Pair<String, Double>> =
        folderWeights.entries.sortedByDescending { it.value }.take(limit).map { it.key to it.value }

    fun topCategories(limit: Int = 3): List<Pair<String, Double>> =
        categoryWeights.entries.sortedByDescending { it.value }.take(limit).map { it.key to it.value }
}

/**
 * Pure, deterministic preference model. Off by default in settings.
 *
 * Signal for one item = its latest decision in the window:
 * - STAGED_BIN / COMMITTED_TRASH: +1 (the user tends to clean this folder or type)
 * - KEPT / FAVORITE: -0.5 (the user tends to keep it)
 * - MAYBE: no signal
 *
 * Each signal is decayed by 2^(-ageDays / halfLifeDays), summed per folder and per type,
 * negatives are dropped and both maps are scaled by their own maximum. Fewer than
 * [MIN_SIGNALS] real signals yields an empty profile, so early noise is ignored.
 */
object PreferenceModel {

    const val HALF_LIFE_DAYS = 14.0
    const val LOOKBACK_DAYS = 120
    const val MIN_SIGNALS = 5
    const val MAX_BONUS = 10
    private const val BIN_WEIGHT = 1.0
    private const val KEEP_WEIGHT = 0.5
    private const val DAY_MS = 86_400_000.0

    fun categoryOf(item: MediaItem, insight: MediaInsight?): String = when {
        item.isVideo -> "Videos"
        MissionClassifier.isScreenshot(item) -> when (insight?.screenshotCategory) {
            com.sohail.sift.data.model.ScreenshotCategory.OTP_CODE -> "OTP screenshots"
            com.sohail.sift.data.model.ScreenshotCategory.PAYMENT_RECEIPT -> "Receipts"
            com.sohail.sift.data.model.ScreenshotCategory.NOTES_DOC -> "Notes"
            com.sohail.sift.data.model.ScreenshotCategory.MEME_QUOTE -> "Memes"
            else -> "Screenshots"
        }
        MissionClassifier.isChatOrDownload(item) -> "Chat & downloads"
        else -> "Camera photos"
    }

    fun compute(
        entries: List<DecisionLogEntry>,
        itemsById: Map<Long, MediaItem>,
        insights: Map<Long, MediaInsight>,
        nowMs: Long,
        halfLifeDays: Double = HALF_LIFE_DAYS
    ): PreferenceProfile {
        val safeHalfLife = halfLifeDays.coerceAtLeast(0.5)
        val latestById = entries
            .filter { it.updatedAtMs > 0L }
            .sortedBy { it.updatedAtMs }
            .associateBy { it.mediaId }
        val folder = HashMap<String, Double>()
        val category = HashMap<String, Double>()
        var signals = 0

        for (entry in latestById.values) {
            val item = itemsById[entry.mediaId] ?: continue
            val base = when (entry.decision) {
                TriageDecision.STAGED_BIN, TriageDecision.COMMITTED_TRASH -> BIN_WEIGHT
                TriageDecision.KEPT, TriageDecision.FAVORITE -> -KEEP_WEIGHT
                TriageDecision.MAYBE -> 0.0
            }
            if (base == 0.0) continue
            signals++
            val ageDays = (nowMs - entry.updatedAtMs).coerceAtLeast(0L) / DAY_MS
            val decay = 2.0.pow(-ageDays / safeHalfLife)
            val value = base * decay
            val folderKey = item.bucketName.ifBlank { "Other" }
            folder[folderKey] = (folder[folderKey] ?: 0.0) + value
            val categoryKey = categoryOf(item, insights[item.id])
            category[categoryKey] = (category[categoryKey] ?: 0.0) + value
        }

        if (signals < MIN_SIGNALS) return PreferenceProfile(signalCount = signals)
        return PreferenceProfile(
            folderWeights = normalize(folder),
            categoryWeights = normalize(category),
            signalCount = signals
        )
    }

    /**
     * Ordering bonus for the Quick Sprint score, 0..[MAX_BONUS].
     * Small on purpose: strong clutter signals (blurry, OTP, screenshot) still rank first.
     */
    fun sprintBonus(item: MediaItem, insight: MediaInsight?, profile: PreferenceProfile?): Int {
        if (profile == null || profile.isEmpty) return 0
        val folder = profile.folderWeights[item.bucketName.ifBlank { "Other" }] ?: 0.0
        val category = profile.categoryWeights[categoryOf(item, insight)] ?: 0.0
        val raw = folder * 6.0 + category * 4.0
        return raw.toInt().coerceIn(0, MAX_BONUS)
    }

    /** Short human-readable summary for the settings sheet. Never says "AI". */
    fun summary(profile: PreferenceProfile): String {
        if (profile.isEmpty) return "Not enough swipes yet to learn ordering preferences."
        val folders = profile.topFolders(3).joinToString(", ") { it.first }
        val categories = profile.topCategories(3).joinToString(", ") { it.first }
        return "Folders you clean most often: $folders. Types: $categories."
    }

    private fun normalize(raw: Map<String, Double>): Map<String, Double> {
        val positive = raw.filterValues { it > 0.0 }
        val max = positive.values.maxOrNull() ?: return emptyMap()
        if (max <= 0.0) return emptyMap()
        return positive.mapValues { (_, value) -> (value / max).coerceIn(0.0, 1.0) }
    }
}
