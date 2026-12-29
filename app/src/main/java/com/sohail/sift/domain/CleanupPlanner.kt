package com.sohail.sift.domain

import com.sohail.sift.data.analysis.ImageQualityAnalyzer
import com.sohail.sift.data.analysis.MissionClassifier
import com.sohail.sift.data.analysis.PerceptualHash
import com.sohail.sift.data.analysis.QualityMetrics
import com.sohail.sift.data.analysis.SimilarCluster
import com.sohail.sift.data.model.MediaInsight
import com.sohail.sift.data.model.MediaItem
import com.sohail.sift.data.model.ScreenshotCategory
import com.sohail.sift.data.model.TriageDecision

/** How aggressive the cleanup proposal may be. Every mode still needs user review. */
enum class CleanupMode {
    /** Only temporary OTP screenshots and extra similar copies. */
    CONSERVATIVE,

    /** Adds old screen recordings and blurry or dark photos. */
    BALANCED,

    /** Adds old screenshots, chat media and large old videos for manual review. */
    THOROUGH
}

/**
 * Cleanup categories ranked by estimated risk. Risk is about confidence and reversibility,
 * never about file size alone.
 */
enum class CleanupCategory(val title: String, val risk: Int, val note: String) {
    VERIFIED_IDENTICAL(
        title = "Verified identical copies",
        risk = 0,
        note = "Byte-for-byte copies proven by full SHA-256. One copy always stays."
    ),
    TEMPORARY_OTP(
        title = "Temporary OTP codes",
        risk = 1,
        note = "Verification codes expire quickly. Never includes receipts or tickets."
    ),
    SIMILAR_COPY(
        title = "Similar copies",
        risk = 1,
        note = "One copy in each group always stays out of the plan."
    ),
    OLD_SCREEN_RECORDING(
        title = "Old screen recordings",
        risk = 2,
        note = "Recordings older than 30 days. Review what they show before removing."
    ),
    BLURRY_OR_DARK(
        title = "Blurry or dark photos",
        risk = 2,
        note = "Local sharpness and exposure check. A blurry photo can still matter to you."
    ),
    OLD_SCREENSHOT(
        title = "Old screenshots",
        risk = 3,
        note = "Screenshots older than 90 days. Receipts and documents are kept out."
    ),
    REPEATED_CHAT_MEDIA(
        title = "Repeated chat media",
        risk = 3,
        note = "Media from chat and download folders, older than 14 days."
    ),
    LARGE_OLD_VIDEO(
        title = "Large old videos",
        risk = 4,
        note = "Videos of 100 MB or more, older than 180 days."
    );

    companion object {
        fun allowedFor(mode: CleanupMode): List<CleanupCategory> = when (mode) {
            CleanupMode.CONSERVATIVE -> listOf(VERIFIED_IDENTICAL, TEMPORARY_OTP, SIMILAR_COPY)
            CleanupMode.BALANCED -> listOf(
                VERIFIED_IDENTICAL, TEMPORARY_OTP, SIMILAR_COPY, OLD_SCREEN_RECORDING, BLURRY_OR_DARK
            )
            CleanupMode.THOROUGH -> entries.toList()
        }
    }
}

/** User request for a cleanup plan. targetBytes = 0 means "as much as is safe". */
data class CleanupRequest(
    val targetBytes: Long = 0L,
    val mode: CleanupMode = CleanupMode.BALANCED,
    val excludedCategories: Set<CleanupCategory> = emptySet()
)

/** One explainable candidate in a cleanup proposal. */
data class CleanupCandidate(
    val item: MediaItem,
    val category: CleanupCategory,
    val reason: String,
    val risk: Int,
    /** Full SHA-256 for VERIFIED_IDENTICAL candidates. Null for every other category. */
    val verifiedDigest: String? = null,
    /** The kept copy ID for VERIFIED_IDENTICAL or SIMILAR_COPY candidates. */
    val retainedMediaId: Long? = null,
    /** Size of the retained copy seen during planning. Used to detect a changed survivor. */
    val retainedSizeBytes: Long? = null,
    /** Modified time of the retained copy seen during planning. */
    val retainedModifiedSec: Long? = null
)

/** Per-category totals for the plan UI. */
data class CleanupCategorySummary(
    val category: CleanupCategory,
    val itemCount: Int,
    val totalBytes: Long,
    val selectedCount: Int,
    val selectedBytes: Long
)

/** Complete, non-destructive cleanup proposal. Nothing here has been moved or deleted. */
data class CleanupPlan(
    val requestedBytes: Long = 0L,
    val mode: CleanupMode = CleanupMode.BALANCED,
    val categories: List<CleanupCategorySummary> = emptyList(),
    val selectedItems: List<CleanupCandidate> = emptyList(),
    val potentialBytes: Long = 0L,
    val selectedBytes: Long = 0L,
    val shortfallBytes: Long = 0L,
    val protectedExcludedCount: Int = 0,
    val softExcludedCount: Int = 0,
    val reviewNeededCount: Int = 0,
    val warnings: List<String> = emptyList(),
    val excludedCategories: Set<CleanupCategory> = emptySet()
) {
    val reviewCount: Int get() = selectedItems.size
}

/**
 * Storage Autopilot planner.
 *
 * Design rules:
 * - Only unreviewed media (no user decision yet) can enter a plan.
 * - Hard protected media and protected folders are excluded first.
 * - Payment receipts, documents and not-yet-analyzed media stay out of automatic plans.
 * - Each media item is counted at most once (assigned to one category).
 * - Within a similar cluster the retained copy is never a candidate.
 * - The plan is an estimate. It becomes real only after user review and Android Trash confirmation.
 */
object CleanupPlanner {

    private const val DAY_MS = 86_400_000L
    private const val SCREEN_RECORDING_MIN_AGE_MS = 30L * DAY_MS
    private const val CHAT_MIN_AGE_MS = 14L * DAY_MS
    private const val OLD_SCREENSHOT_MIN_AGE_MS = 90L * DAY_MS
    private const val LARGE_VIDEO_MIN_BYTES = 100L * 1024L * 1024L
    private const val LARGE_VIDEO_MIN_AGE_MS = 180L * DAY_MS

    fun build(
        items: List<MediaItem>,
        insights: Map<Long, MediaInsight>,
        decisions: Map<Long, TriageDecision>,
        similarClusters: List<SimilarCluster>,
        protectedIds: Set<Long>,
        protectedFolders: Set<String>,
        nowMs: Long,
        request: CleanupRequest,
        exactDuplicateGroups: List<ExactDuplicateGroup> = emptyList()
    ): CleanupPlan {
        val allowed = CleanupCategory.allowedFor(request.mode).toSet() - request.excludedCategories
        val candidatesById = LinkedHashMap<Long, CleanupCandidate>()
        val evaluatedIds = HashSet<Long>()
        var hardProtected = 0
        var softExcluded = 0
        var reviewNeeded = 0

        val unsortedIds = HashSet<Long>()
        for (item in items) {
            if (decisions[item.id] == null) unsortedIds.add(item.id)
        }

        // Global retention: collect every keeper first. A keeper must never become a candidate
        // in ANY category, including overlapping groups and independent single-item rules.
        // If a planned keeper is already staged or trashed, its whole group is held back.
        val globalKeepers = HashSet<Long>()
        val heldBackIds = HashSet<Long>()
        for (group in exactDuplicateGroups) {
            if (group.items.size < 2) continue
            val keeper = pickIdenticalKeeper(group.items, decisions)
            val keeperDecision = decisions[keeper.id]
            if (keeperDecision == TriageDecision.STAGED_BIN || keeperDecision == TriageDecision.COMMITTED_TRASH) {
                for (item in group.items) heldBackIds.add(item.id)
            } else {
                globalKeepers.add(keeper.id)
            }
        }
        for (cluster in similarClusters) {
            if (cluster.items.size < 2) continue
            val keeper = retainedCopy(cluster, insights) ?: continue
            val keeperDecision = decisions[keeper.id]
            if (keeperDecision == TriageDecision.STAGED_BIN || keeperDecision == TriageDecision.COMMITTED_TRASH) {
                for (item in cluster.items) heldBackIds.add(item.id)
            } else {
                globalKeepers.add(keeper.id)
            }
        }
        // Held-back groups never enter proposals. Keepers are still evaluated below so
        // protection counters stay accurate, but they are never classified as candidates.
        evaluatedIds.addAll(heldBackIds)

        // 0. Byte-identical copies: proven by full SHA-256. Keep one copy per digest group.
        if (CleanupCategory.VERIFIED_IDENTICAL in allowed) {
            for (group in exactDuplicateGroups) {
                if (group.items.size < 2) continue
                val keeper = pickIdenticalKeeper(group.items, decisions)
                if (keeper.id in heldBackIds) continue
                for (item in group.items) {
                    if (item.id == keeper.id) continue
                    if (item.id !in unsortedIds) continue
                    if (item.id in candidatesById) continue
                    if (!evaluatedIds.add(item.id)) continue
                    val verdict = ProtectionEngine.evaluate(item, insights[item.id], protectedIds, protectedFolders)
                    when (verdict?.level) {
                        ProtectionLevel.HARD -> { hardProtected++; continue }
                        ProtectionLevel.SOFT -> { softExcluded++; continue }
                        ProtectionLevel.REVIEW -> { reviewNeeded++; continue }
                        null -> Unit
                    }
                    candidatesById[item.id] = CleanupCandidate(
                        item = item,
                        category = CleanupCategory.VERIFIED_IDENTICAL,
                        reason = "Byte-for-byte copy of \"${keeper.displayName}\". SHA-256 matches exactly.",
                        risk = 0,
                        verifiedDigest = group.sha256,
                        retainedMediaId = keeper.id,
                        retainedSizeBytes = keeper.sizeBytes,
                        retainedModifiedSec = keeper.dateModifiedSec
                    )
                }
            }
        }

        // 1. Similar clusters: keep one retained copy per group, propose only the extras.
        if (CleanupCategory.SIMILAR_COPY in allowed) {
            for (cluster in similarClusters) {
                if (cluster.items.size < 2) continue
                val keeper = retainedCopy(cluster, insights) ?: continue
                if (keeper.id in heldBackIds) continue
                for (item in cluster.items) {
                    if (item.id == keeper.id) continue
                    if (item.id !in unsortedIds) continue
                    if (item.id in candidatesById) continue
                    if (!evaluatedIds.add(item.id)) continue
                    val verdict = ProtectionEngine.evaluate(item, insights[item.id], protectedIds, protectedFolders)
                    when (verdict?.level) {
                        ProtectionLevel.HARD -> { hardProtected++; continue }
                        ProtectionLevel.SOFT -> { softExcluded++; continue }
                        ProtectionLevel.REVIEW -> { reviewNeeded++; continue }
                        null -> Unit
                    }
                    val distance = hamming(insights, keeper, item)
                    val nearIdentical = distance <= PerceptualHash.CROSS_FOLDER_CLONE_HAMMING
                    candidatesById[item.id] = CleanupCandidate(
                        item = item,
                        category = CleanupCategory.SIMILAR_COPY,
                        reason = if (nearIdentical) {
                            "\"${keeper.displayName}\" is kept as the retained copy. This copy looks nearly identical."
                        } else {
                            "\"${keeper.displayName}\" is kept as the retained copy. This burst photo is similar."
                        },
                        risk = if (nearIdentical) 1 else 2,
                        retainedMediaId = keeper.id,
                        retainedSizeBytes = keeper.sizeBytes,
                        retainedModifiedSec = keeper.dateModifiedSec
                    )
                }
            }
        }

        // 2. Single-item rules for every other unsorted item.
        for (item in items) {
            if (item.id !in unsortedIds) continue
            if (item.id in candidatesById) continue
            if (!evaluatedIds.add(item.id)) continue

            val verdict = ProtectionEngine.evaluate(item, insights[item.id], protectedIds, protectedFolders)
            when (verdict?.level) {
                ProtectionLevel.HARD -> { hardProtected++; continue }
                ProtectionLevel.SOFT -> { softExcluded++; continue }
                ProtectionLevel.REVIEW -> { reviewNeeded++; continue }
                null -> Unit
            }

            // A retained copy from ANY duplicate or similarity group cannot become a
            // candidate through an independent single-item rule.
            if (item.id in globalKeepers) continue
            val category = classifySingle(item, insights[item.id], nowMs, allowed) ?: continue
            candidatesById[item.id] = category
        }

        val candidates = candidatesById.values.sortedWith(
            compareBy<CleanupCandidate> { it.risk }
                .thenBy { it.category.ordinal }
                .thenByDescending { it.item.sizeBytes }
                .thenBy { it.item.dateTakenMs }
        )

        val potentialBytes = candidates.sumOf { it.item.sizeBytes }
        val target = request.targetBytes.coerceAtLeast(0L)
        val selected = ArrayList<CleanupCandidate>()
        var selectedBytes = 0L
        for (candidate in candidates) {
            if (target > 0L && selectedBytes >= target) break
            selected.add(candidate)
            selectedBytes += candidate.item.sizeBytes
        }
        val selectedIds = selected.mapTo(HashSet(selected.size)) { it.item.id }
        val shortfall = if (target > 0L) (target - selectedBytes).coerceAtLeast(0L) else 0L

        val summaries = allowed
            .mapNotNull { category ->
                val inCategory = candidates.filter { it.category == category }
                if (inCategory.isEmpty()) return@mapNotNull null
                CleanupCategorySummary(
                    category = category,
                    itemCount = inCategory.size,
                    totalBytes = inCategory.sumOf { it.item.sizeBytes },
                    selectedCount = inCategory.count { it.item.id in selectedIds },
                    selectedBytes = inCategory.filter { it.item.id in selectedIds }.sumOf { it.item.sizeBytes }
                )
            }
            .sortedWith(compareBy<CleanupCategorySummary> { it.category.risk }.thenByDescending { it.totalBytes })

        val warnings = buildList {
            if (shortfall > 0L) {
                add(
                    "These settings can safely offer ${Formatters.formatBytes(selectedBytes)}. " +
                        "You are ${Formatters.formatBytes(shortfall)} short of the target. " +
                        "Enable more categories, choose Thorough mode, or remove items yourself."
                )
            }
        }

        return CleanupPlan(
            requestedBytes = target,
            mode = request.mode,
            categories = summaries,
            selectedItems = selected,
            potentialBytes = potentialBytes,
            selectedBytes = selectedBytes,
            shortfallBytes = shortfall,
            protectedExcludedCount = hardProtected,
            softExcludedCount = softExcluded,
            reviewNeededCount = reviewNeeded,
            warnings = warnings,
            excludedCategories = request.excludedCategories
        )
    }

    /**
     * Re-checks a saved plan right before review or execution. Items that became protected,
     * were already decided, or no longer exist are dropped.
     */
    fun filterStillSafe(
        candidates: List<CleanupCandidate>,
        itemsById: Map<Long, MediaItem>,
        decisions: Map<Long, TriageDecision>,
        protectedIds: Set<Long>,
        protectedFolders: Set<String>,
        digests: Map<Long, ExactDigest> = emptyMap()
    ): List<CleanupCandidate> {
        val deletionIds = candidates.mapTo(HashSet(candidates.size)) { it.item.id }
        return candidates.filter { candidate ->
            val current = itemsById[candidate.item.id] ?: return@filter false
            // A reused media id with different file facts is a changed file, not the candidate.
            if (current.uriString != candidate.item.uriString ||
                current.sizeBytes != candidate.item.sizeBytes ||
                current.dateModifiedSec != candidate.item.dateModifiedSec
            ) return@filter false
            if (decisions[current.id] != null) return@filter false
            if (ProtectionEngine.isHardProtected(current, protectedIds, protectedFolders)) return@filter false
            val needsSurvivor = candidate.category == CleanupCategory.VERIFIED_IDENTICAL ||
                candidate.retainedMediaId != null
            if (needsSurvivor) {
                val keeperId = candidate.retainedMediaId ?: return@filter false
                val keeper = itemsById[keeperId] ?: return@filter false
                if (keeper.id == current.id) return@filter false
                // The survivor must not be in the same delete batch.
                if (keeper.id in deletionIds) return@filter false
                val keeperDecision = decisions[keeper.id]
                if (keeperDecision == TriageDecision.STAGED_BIN ||
                    keeperDecision == TriageDecision.COMMITTED_TRASH
                ) return@filter false
                // If the retained file changed on disk, it no longer satisfies the plan rule.
                if (candidate.retainedSizeBytes != null && keeper.sizeBytes != candidate.retainedSizeBytes) {
                    return@filter false
                }
                if (candidate.retainedModifiedSec != null &&
                    keeper.dateModifiedSec != candidate.retainedModifiedSec
                ) return@filter false
                if (candidate.category == CleanupCategory.VERIFIED_IDENTICAL) {
                    val proven = candidate.verifiedDigest ?: return@filter false
                    if (digests.isNotEmpty()) {
                        val candidateDigest = digests[current.id] ?: return@filter false
                        val keeperDigest = digests[keeper.id] ?: return@filter false
                        if (!candidateDigest.matches(current) || candidateDigest.sha256 != proven) {
                            return@filter false
                        }
                        if (!keeperDigest.matches(keeper) || keeperDigest.sha256 != proven) {
                            return@filter false
                        }
                    }
                }
            }
            true
        }
    }

    private fun pickIdenticalKeeper(
        items: List<MediaItem>,
        decisions: Map<Long, TriageDecision>
    ): MediaItem {
        val decidedKeeper = items
            .filter { item ->
                val decision = decisions[item.id]
                decision == TriageDecision.KEPT || decision == TriageDecision.FAVORITE
            }
            .minWithOrNull(compareBy({ it.dateTakenMs }, { it.id }))
        if (decidedKeeper != null) return decidedKeeper
        // No explicit keep yet: treat the oldest copy as the original and keep it.
        return items.minWithOrNull(compareBy({ it.dateTakenMs }, { it.id })) ?: items.first()
    }

    private fun classifySingle(
        item: MediaItem,
        insight: MediaInsight?,
        nowMs: Long,
        allowed: Set<CleanupCategory>
    ): CleanupCandidate? {
        val age = if (item.dateTakenMs > 0L) nowMs - item.dateTakenMs else 0L
        val screenshot = MissionClassifier.isScreenshot(item)
        val category = insight?.screenshotCategory ?: ScreenshotCategory.UNKNOWN

        if (screenshot && !item.isVideo && category == ScreenshotCategory.OTP_CODE) {
            return candidateIfAllowed(
                allowed, CleanupCategory.TEMPORARY_OTP, item, 1,
                "Temporary verification code screenshot. The code has no lasting use."
            )
        }
        if (item.isVideo && screenshot && age >= SCREEN_RECORDING_MIN_AGE_MS) {
            return candidateIfAllowed(
                allowed, CleanupCategory.OLD_SCREEN_RECORDING, item, 2,
                "Screen recording from ${Formatters.formatBytes(item.sizeBytes)}, older than 30 days."
            )
        }
        if (!item.isVideo && insight != null && insight.isAnalyzed &&
            ImageQualityAnalyzer.isLikelyBlurryOrBlank(
                QualityMetrics(insight.sharpnessScore, insight.meanBrightness),
                isScreenshot = screenshot
            )
        ) {
            return candidateIfAllowed(
                allowed, CleanupCategory.BLURRY_OR_DARK, item, 2,
                "Local check found low sharpness (${insight.sharpnessScore.toInt()}) or poor exposure " +
                    "(brightness ${insight.meanBrightness.toInt()}/255)."
            )
        }
        if (!screenshot && MissionClassifier.isChatOrDownload(item) && age >= CHAT_MIN_AGE_MS) {
            return candidateIfAllowed(
                allowed, CleanupCategory.REPEATED_CHAT_MEDIA, item, 3,
                "Saved from a chat or download folder, older than 14 days."
            )
        }
        if (screenshot && !item.isVideo && age >= OLD_SCREENSHOT_MIN_AGE_MS && category != ScreenshotCategory.PAYMENT_RECEIPT &&
            category != ScreenshotCategory.NOTES_DOC
        ) {
            return candidateIfAllowed(
                allowed, CleanupCategory.OLD_SCREENSHOT, item, 3,
                "Screenshot older than 90 days."
            )
        }
        if (item.isVideo && item.sizeBytes >= LARGE_VIDEO_MIN_BYTES && age >= LARGE_VIDEO_MIN_AGE_MS) {
            return candidateIfAllowed(
                allowed, CleanupCategory.LARGE_OLD_VIDEO, item, 4,
                "Large video of ${Formatters.formatBytes(item.sizeBytes)}, older than 180 days."
            )
        }
        return null
    }

    private fun candidateIfAllowed(
        allowed: Set<CleanupCategory>,
        category: CleanupCategory,
        item: MediaItem,
        risk: Int,
        reason: String
    ): CleanupCandidate? {
        if (category !in allowed) return null
        return CleanupCandidate(item = item, category = category, reason = reason, risk = risk)
    }

    private fun retainedCopy(
        cluster: SimilarCluster,
        insights: Map<Long, MediaInsight>
    ): MediaItem? {
        cluster.items.firstOrNull { it.id == cluster.sharpestMediaId }?.let { return it }
        return cluster.items.maxByOrNull { item ->
            val sharpness = insights[item.id]?.sharpnessScore ?: 0.0
            val megapixels = (item.width.toLong() * item.height.toLong()) / 1_000_000.0
            sharpness + megapixels
        }
    }

    private fun hamming(
        insights: Map<Long, MediaInsight>,
        a: MediaItem,
        b: MediaItem
    ): Int {
        val hashA = insights[a.id]?.dHash ?: return Int.MAX_VALUE
        val hashB = insights[b.id]?.dHash ?: return Int.MAX_VALUE
        return PerceptualHash.hammingDistance(hashA, hashB)
    }
}
