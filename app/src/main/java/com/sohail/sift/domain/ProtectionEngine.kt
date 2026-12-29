package com.sohail.sift.domain

import com.sohail.sift.data.analysis.MissionClassifier
import com.sohail.sift.data.model.MediaInsight
import com.sohail.sift.data.model.MediaItem
import com.sohail.sift.data.model.ScreenshotCategory
import java.util.Locale

/** Strength of a protection rule that applies to one media item. */
enum class ProtectionLevel {
    /** Hard protection chosen by the user. Never enters cleanup proposals or execution. */
    HARD,

    /** Heuristic safety rule (financial records, documents). Kept out of automatic plans. */
    SOFT,

    /** Analysis is missing or uncertain. The user must look before it enters a plan. */
    REVIEW
}

/** Explainable protection decision for one item. */
data class ProtectionVerdict(
    val level: ProtectionLevel,
    val reason: String
)

/**
 * One policy for how hard protection behaves in every surface.
 *
 * Deletion protection and visibility privacy are different things:
 * - Browsing, search, smart collections, folder/month buckets and file details keep
 *   ordinary protected media visible. Sift never silently hides them.
 * - Cleanup plans, saved plans, simulator options, Quick Sprint, cleanup missions,
 *   Wrapped, Radar and final destructive execution exclude or reject hard-protected media.
 * - Time Machine shows aggregate gallery totals only. It never lists media and does not
 *   hide protected items from the user's own library statistics.
 * - Sharing is always an explicit single-item choice from the Share sheet; the clean-copy
 *   path never falls back to the original file.
 */
object ProtectionPolicy {
    fun isHardProtected(item: MediaItem, protectedIds: Set<Long>, protectedFolders: Set<String>): Boolean =
        ProtectionEngine.isHardProtected(item, protectedIds, protectedFolders)

    /** Ordinary protected photos stay visible while browsing. */
    fun isVisibleInBrowsing(item: MediaItem, protectedIds: Set<Long>, protectedFolders: Set<String>): Boolean = true

    fun canEnterCleanupPlan(item: MediaItem, protectedIds: Set<Long>, protectedFolders: Set<String>): Boolean =
        !isHardProtected(item, protectedIds, protectedFolders)

    fun canAppearInRecap(item: MediaItem, protectedIds: Set<Long>, protectedFolders: Set<String>): Boolean =
        !isHardProtected(item, protectedIds, protectedFolders)

    fun canBeFinallyDeleted(item: MediaItem, protectedIds: Set<Long>, protectedFolders: Set<String>): Boolean =
        !isHardProtected(item, protectedIds, protectedFolders)
}

/**
 * Single protection layer that sits above every cleanup recommendation.
 *
 * The planner and the execution step both consult this object, so hard protection
 * cannot be bypassed by a stale plan.
 */
object ProtectionEngine {

    fun evaluate(
        item: MediaItem,
        insight: MediaInsight?,
        explicitProtectedIds: Set<Long>,
        protectedFolders: Set<String>
    ): ProtectionVerdict? {
        if (item.id in explicitProtectedIds) {
            return ProtectionVerdict(ProtectionLevel.HARD, "You protected this item.")
        }
        val folder = matchingProtectedFolder(item, protectedFolders)
        if (folder != null) {
            return ProtectionVerdict(ProtectionLevel.HARD, "The folder \"$folder\" is protected.")
        }
        if (item.isVideo) return null

        val category = insight?.screenshotCategory ?: ScreenshotCategory.UNKNOWN
        if (MissionClassifier.isScreenshot(item)) {
            when (category) {
                ScreenshotCategory.PAYMENT_RECEIPT -> return ProtectionVerdict(
                    ProtectionLevel.SOFT,
                    "Payment or transaction record. Sift keeps receipts out of cleanup plans."
                )
                ScreenshotCategory.NOTES_DOC -> return ProtectionVerdict(
                    ProtectionLevel.SOFT,
                    "Notes or document screenshot. Sift keeps documents out of cleanup plans."
                )
                ScreenshotCategory.UNKNOWN -> return ProtectionVerdict(
                    ProtectionLevel.REVIEW,
                    "Screenshot has not been read on this device yet. Review it before removing."
                )
                else -> Unit
            }
        }
        if (insight == null || !insight.isAnalyzed) {
            return ProtectionVerdict(
                ProtectionLevel.REVIEW,
                "Local quality scan has not finished for this photo yet."
            )
        }
        return null
    }

    /** Returns true when the item has hard protection that execution must never bypass. */
    fun isHardProtected(
        item: MediaItem,
        explicitProtectedIds: Set<Long>,
        protectedFolders: Set<String>
    ): Boolean =
        item.id in explicitProtectedIds || matchingProtectedFolder(item, protectedFolders) != null

    private fun matchingProtectedFolder(item: MediaItem, protectedFolders: Set<String>): String? {
        if (protectedFolders.isEmpty()) return null
        val bucket = item.bucketName.trim()
        val path = item.relativePath.replace('\\', '/').trim('/')
        for (folder in protectedFolders) {
            val clean = folder.trim()
            if (clean.isEmpty()) continue
            if (bucket.equals(clean, ignoreCase = true)) return clean
            val pathSegmentMatch = path.split('/').any { it.equals(clean, ignoreCase = true) }
            if (pathSegmentMatch) return clean
            if (item.displayName.lowercase(Locale.ROOT).startsWith(clean.lowercase(Locale.ROOT))) return clean
        }
        return null
    }
}
