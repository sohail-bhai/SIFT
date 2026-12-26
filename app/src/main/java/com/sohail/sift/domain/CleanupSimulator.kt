package com.sohail.sift.domain

import com.sohail.sift.data.analysis.SimilarCluster
import com.sohail.sift.data.model.MediaInsight
import com.sohail.sift.data.model.MediaItem
import com.sohail.sift.data.model.TriageDecision

/** One hypothetical cleanup option in the simulator comparison. */
data class CleanupSimulationOption(
    val id: String,
    val label: String,
    val detail: String,
    val request: CleanupRequest,
    val extraProtectedFolders: Set<String>,
    val plan: CleanupPlan
)

/**
 * Runs the real [CleanupPlanner] with several hypothetical requests so the user can compare
 * trade-offs before choosing. Because every option builds a normal plan:
 * - each media item is counted at most once (no overlap double counting),
 * - protection rules are enforced in every option,
 * - estimates are never shown as verified freed bytes.
 */
object CleanupSimulator {

    fun compare(
        items: List<MediaItem>,
        insights: Map<Long, MediaInsight>,
        decisions: Map<Long, TriageDecision>,
        similarClusters: List<SimilarCluster>,
        exactDuplicateGroups: List<ExactDuplicateGroup>,
        protectedIds: Set<Long>,
        protectedFolders: Set<String>,
        nowMs: Long,
        oneGb: Long = 1L shl 30
    ): List<CleanupSimulationOption> {
        val cameraLegacy = setOf("Camera")
        data class Spec(
            val id: String,
            val label: String,
            val detail: String,
            val request: CleanupRequest,
            val extraFolders: Set<String>
        )
        val specs = listOf(
            Spec(
                id = "lowest_risk",
                label = "Lowest risk",
                detail = "Cautious mode: old codes and proven identical copies only.",
                request = CleanupRequest(0L, CleanupMode.CONSERVATIVE),
                extraFolders = emptySet()
            ),
            Spec(
                id = "balanced_1gb",
                label = "Balanced 1 GB",
                detail = "Adds old screen recordings and blurry or dark photos.",
                request = CleanupRequest(oneGb, CleanupMode.BALANCED),
                extraFolders = emptySet()
            ),
            Spec(
                id = "keep_camera",
                label = "Keep Camera",
                detail = "Balanced 1 GB target, with the Camera folder protected.",
                request = CleanupRequest(oneGb, CleanupMode.BALANCED),
                extraFolders = cameraLegacy
            ),
            Spec(
                id = "thorough_1gb",
                label = "Thorough 1 GB",
                detail = "All categories, including old screenshots, chat media and large videos.",
                request = CleanupRequest(oneGb, CleanupMode.THOROUGH),
                extraFolders = emptySet()
            ),
            Spec(
                id = "safe_max",
                label = "All safe items",
                detail = "Thorough mode with no byte target. Shows the full potential.",
                request = CleanupRequest(0L, CleanupMode.THOROUGH),
                extraFolders = emptySet()
            )
        )
        return specs.map { spec ->
            val folders = protectedFolders + spec.extraFolders
            val plan = CleanupPlanner.build(
                items = items,
                insights = insights,
                decisions = decisions,
                similarClusters = similarClusters,
                protectedIds = protectedIds,
                protectedFolders = folders,
                nowMs = nowMs,
                request = spec.request,
                exactDuplicateGroups = exactDuplicateGroups
            )
            CleanupSimulationOption(
                id = spec.id,
                label = spec.label,
                detail = spec.detail,
                request = spec.request,
                extraProtectedFolders = spec.extraFolders,
                plan = plan
            )
        }
    }
}

/** A saved Autopilot plan: the request plus the IDs the user reviewed, re-validated on load. */
data class SavedCleanupPlan(
    val id: Long = 0L,
    val name: String,
    val targetBytes: Long,
    val mode: CleanupMode,
    val excludedCategories: Set<CleanupCategory>,
    val candidateIds: List<Long>,
    val savedBytes: Long,
    val createdAtMs: Long
)

/** Rebuilds a saved plan against the current gallery state so stale or protected items drop out. */
object SavedCleanupPlans {

    fun revalidate(
        saved: SavedCleanupPlan,
        items: List<MediaItem>,
        insights: Map<Long, MediaInsight>,
        decisions: Map<Long, TriageDecision>,
        similarClusters: List<SimilarCluster>,
        exactDuplicateGroups: List<ExactDuplicateGroup>,
        protectedIds: Set<Long>,
        protectedFolders: Set<String>,
        nowMs: Long
    ): CleanupPlan {
        val rebuilt = CleanupPlanner.build(
            items = items,
            insights = insights,
            decisions = decisions,
            similarClusters = similarClusters,
            protectedIds = protectedIds,
            protectedFolders = protectedFolders,
            nowMs = nowMs,
            request = CleanupRequest(
                targetBytes = saved.targetBytes,
                mode = saved.mode,
                excludedCategories = saved.excludedCategories
            ),
            exactDuplicateGroups = exactDuplicateGroups
        )
        val savedIds = saved.candidateIds.toSet()
        val kept = rebuilt.selectedItems.filter { it.item.id in savedIds }
        val keptIds = kept.mapTo(HashSet(kept.size)) { it.item.id }
        val keptBytes = kept.sumOf { it.item.sizeBytes }
        val target = saved.targetBytes.coerceAtLeast(0L)
        val summaries = rebuilt.categories.map { summary ->
            val inCategorySelected = rebuilt.selectedItems.filter {
                it.category == summary.category && it.item.id in keptIds
            }
            summary.copy(
                selectedCount = inCategorySelected.size,
                selectedBytes = inCategorySelected.sumOf { it.item.sizeBytes }
            )
        }.filter { it.itemCount > 0 }
        return rebuilt.copy(
            categories = summaries,
            selectedItems = kept,
            selectedBytes = keptBytes,
            shortfallBytes = if (target > 0L) (target - keptBytes).coerceAtLeast(0L) else 0L
        )
    }
}
