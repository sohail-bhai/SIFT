package com.sohail.sift.domain

import com.sohail.sift.data.media.MediaAccessLevel
import com.sohail.sift.data.model.MediaItem
import com.sohail.sift.data.model.TriageDecision
import kotlinx.coroutines.CancellationException

/** Which destructive system request is being validated. */
enum class DestructiveMode {
    MOVE_TO_PHONE_TRASH,
    PERMANENT_DELETE
}

/**
 * A recommendation that relies on another copy surviving.
 *
 * [verifiedSha256] is set only for byte-for-byte identical copies. When it is set, the
 * retained sibling and the candidate must both be re-hashed before final execution.
 * [retainedSizeBytes] and [retainedModifiedSec] pin the retained copy identity that
 * was seen during planning, so a modified retained file cannot silently satisfy the rule.
 */
data class RetentionRequirement(
    val candidateId: Long,
    val retainedId: Long,
    val verifiedSha256: String? = null,
    val retainedSizeBytes: Long? = null,
    val retainedModifiedSec: Long? = null
)

sealed interface DeletionGuardResult {
    data class Allowed(val items: List<MediaItem>) : DeletionGuardResult
    data class Rejected(val reason: String, val blockedIds: Set<Long> = emptySet()) : DeletionGuardResult
}

/**
 * Centralized, fail-closed validation that runs immediately before a destructive operation
 * and again before a pending operation is finalized after system confirmation or process death.
 *
 * It is pure Kotlin so every rule is unit tested with synthetic media.
 */
object DeletionGuard {

    private const val FAIL_SAFE_REASON = "Safety check could not finish. Nothing was moved."

    fun sameIdentity(planned: MediaItem, current: MediaItem): Boolean =
        planned.id == current.id &&
            planned.uriString == current.uriString &&
            planned.displayName == current.displayName &&
            planned.sizeBytes == current.sizeBytes &&
            planned.dateModifiedSec == current.dateModifiedSec &&
            planned.bucketName == current.bucketName &&
            planned.relativePath == current.relativePath &&
            planned.isVideo == current.isVideo

    /**
     * Validates a fresh selection before the system trash/delete request is created.
     * Any missing fact, query failure, stale item, changed decision or protection match
     * rejects the whole batch. Filtering never happens silently.
     */
    fun validateBeforeRequest(
        requestedIds: Set<Long>,
        requestedSnapshots: List<MediaItem>,
        currentGallery: List<MediaItem>?,
        currentDecisions: Map<Long, TriageDecision>?,
        protectedIds: Set<Long>,
        protectedFolders: Set<String>,
        accessLevel: MediaAccessLevel,
        mode: DestructiveMode,
        retentions: List<RetentionRequirement> = emptyList(),
        freshDigests: Map<Long, String?> = emptyMap(),
        operationInFlight: Boolean = false
    ): DeletionGuardResult = runCatching {
        if (operationInFlight) {
            return Rejected("Another trash or delete request is still open.")
        }
        if (requestedIds.isEmpty()) {
            return Rejected("No items were selected.")
        }
        if (requestedSnapshots.isEmpty() || requestedSnapshots.map { it.id }.toSet() != requestedIds) {
            return Rejected("The selection changed. Review the Bin again.")
        }
        if (accessLevel == MediaAccessLevel.NONE) {
            return Rejected("Storage access is off. Nothing was moved.")
        }
        if (currentGallery == null) {
            return Rejected("Could not confirm the current gallery state. Nothing was moved.")
        }
        if (currentDecisions == null) {
            return Rejected("Could not confirm the current Bin state. Nothing was moved.")
        }

        val currentById = currentGallery.associateBy { it.id }
        val currentByUri = currentGallery.associateBy { it.uriString }
        val protectedNow = protectedIds.toSet()
        val foldersNow = protectedFolders.toSet()
        val requestedSet = requestedIds.toSet()

        for (snapshot in requestedSnapshots) {
            val current = currentById[snapshot.id] ?: currentByUri[snapshot.uriString]
            if (current == null) {
                return Rejected(
                    "\"${snapshot.displayName}\" is no longer in the gallery. Review the Bin again.",
                    setOf(snapshot.id)
                )
            }
            if (!sameIdentity(snapshot, current)) {
                return Rejected(
                    "\"${snapshot.displayName}\" changed since you staged it. Review the Bin again.",
                    setOf(snapshot.id)
                )
            }
            if (current.id != snapshot.id) {
                return Rejected(
                    "\"${snapshot.displayName}\" has a different media identity now. Review the Bin again.",
                    setOf(snapshot.id)
                )
            }
            if (currentDecisions[current.id] != TriageDecision.STAGED_BIN) {
                return Rejected(
                    "\"${current.displayName}\" is no longer in the staging Bin.",
                    setOf(current.id)
                )
            }
            if (ProtectionEngine.isHardProtected(current, protectedNow, foldersNow)) {
                return Rejected(
                    "\"${current.displayName}\" is protected now. Nothing was moved.",
                    setOf(current.id)
                )
            }
            if (mode == DestructiveMode.PERMANENT_DELETE && current.isVideo && current.durationMs < 0L) {
                return Rejected("Invalid media metadata. Nothing was moved.", setOf(current.id))
            }
        }

        validateRetention(
            requestedIds = requestedSet,
            currentById = currentById,
            currentDecisions = currentDecisions,
            retentions = retentions,
            freshDigests = freshDigests,
            requireFreshDigest = true
        )?.let { return it }

        DeletionGuardResult.Allowed(requestedSnapshots.map { currentById[it.id] ?: it })
    }.getOrElse { error ->
        if (error is CancellationException) throw error
        Rejected(FAIL_SAFE_REASON)
    }

    /**
     * Validates a confirmed batch before decisions and accounting are recorded.
     * The system dialog already returned OK, so the target must be gone from the active
     * gallery (or present in Phone Trash with the same identity), still be a protected-free
     * staged item, and its retained siblings must still exist.
     */
    fun validateAfterConfirmation(
        batchItems: List<MediaItem>,
        currentGallery: List<MediaItem>?,
        phoneTrash: List<MediaItem>?,
        currentDecisions: Map<Long, TriageDecision>?,
        protectedIds: Set<Long>,
        protectedFolders: Set<String>,
        accessLevel: MediaAccessLevel,
        retentions: List<RetentionRequirement> = emptyList(),
        mode: DestructiveMode,
        operationInFlight: Boolean = false
    ): DeletionGuardResult = runCatching {
        if (batchItems.isEmpty()) return Rejected("The pending batch is empty.")
        if (batchItems.map { it.id }.toSet().size != batchItems.size) {
            return Rejected("The pending batch contains duplicate media ids.")
        }
        if (operationInFlight) {
            return Rejected("Another trash or delete request is still open.")
        }
        if (accessLevel == MediaAccessLevel.NONE) {
            return Rejected("Storage access is off. Nothing was recorded.")
        }
        if (currentGallery == null) {
            return Rejected("Could not verify the gallery state. Nothing was recorded.")
        }
        if (currentDecisions == null) {
            return Rejected("Could not verify the Bin state. Nothing was recorded.")
        }

        val protectedNow = protectedIds.toSet()
        val foldersNow = protectedFolders.toSet()
        val batchIds = batchItems.mapTo(HashSet(batchItems.size)) { it.id }
        val galleryById = currentGallery.associateBy { it.id }
        val galleryByUri = currentGallery.associateBy { it.uriString }
        val trashById = phoneTrash?.associateBy { it.id }
        val trashByUri = phoneTrash?.associateBy { it.uriString }

        for (item in batchItems) {
            if (currentDecisions[item.id] != TriageDecision.STAGED_BIN) {
                return Rejected(
                    "\"${item.displayName}\" changed in the Bin while the system dialog was open.",
                    setOf(item.id)
                )
            }
            if (ProtectionEngine.isHardProtected(item, protectedNow, foldersNow)) {
                return Rejected(
                    "\"${item.displayName}\" is protected now. Nothing was recorded.",
                    setOf(item.id)
                )
            }
            val active = galleryById[item.id] ?: galleryByUri[item.uriString]
            if (active != null) {
                return Rejected(
                    if (sameIdentity(item, active)) {
                        "\"${item.displayName}\" is still in the gallery. Nothing was recorded."
                    } else {
                        "\"${item.displayName}\" media identity changed. Nothing was recorded."
                    },
                    setOf(item.id)
                )
            }
            if (phoneTrash != null) {
                val trashed = trashById?.get(item.id) ?: trashByUri?.get(item.uriString)
                if (trashed != null && !sameIdentity(item, trashed)) {
                    return Rejected(
                        "\"${item.displayName}\" does not match the Phone Trash copy. Nothing was recorded.",
                        setOf(item.id)
                    )
                }
                if (mode == DestructiveMode.PERMANENT_DELETE && trashed != null && sameIdentity(item, trashed)) {
                    return Rejected(
                        "\"${item.displayName}\" is still in Phone Trash. Nothing was recorded.",
                        setOf(item.id)
                    )
                }
            }
        }

        validateRetention(
            requestedIds = batchIds,
            currentById = galleryById,
            currentDecisions = currentDecisions,
            retentions = retentions,
            freshDigests = emptyMap(),
            requireFreshDigest = false
        )?.let { return it }

        DeletionGuardResult.Allowed(batchItems)
    }.getOrElse { error ->
        if (error is CancellationException) throw error
        Rejected(FAIL_SAFE_REASON)
    }

    private fun validateRetention(
        requestedIds: Set<Long>,
        currentById: Map<Long, MediaItem>,
        currentDecisions: Map<Long, TriageDecision>,
        retentions: List<RetentionRequirement>,
        freshDigests: Map<Long, String?>,
        requireFreshDigest: Boolean
    ): DeletionGuardResult.Rejected? {
        val relevant = retentions.filter { it.candidateId in requestedIds }
        for (requirement in relevant) {
            if (requirement.candidateId == requirement.retainedId) {
                return Rejected("A retained copy cannot be the same item as the candidate.", setOf(requirement.candidateId))
            }
            if (requirement.retainedId in requestedIds) {
                return Rejected(
                    "The retained copy for one item is also in this delete batch. Restore it first.",
                    setOf(requirement.candidateId, requirement.retainedId)
                )
            }
            val keeper = currentById[requirement.retainedId]
                ?: return Rejected(
                    "The retained copy for this item is missing. Nothing was moved.",
                    setOf(requirement.candidateId)
                )
            if (requirement.retainedSizeBytes != null && keeper.sizeBytes != requirement.retainedSizeBytes) {
                return Rejected(
                    "The retained copy changed size. Rebuild the plan before removing the copy.",
                    setOf(requirement.candidateId)
                )
            }
            if (requirement.retainedModifiedSec != null && keeper.dateModifiedSec != requirement.retainedModifiedSec) {
                return Rejected(
                    "The retained copy changed on disk. Rebuild the plan before removing the copy.",
                    setOf(requirement.candidateId)
                )
            }
            val keeperDecision = currentDecisions[keeper.id]
            if (keeperDecision == TriageDecision.STAGED_BIN || keeperDecision == TriageDecision.COMMITTED_TRASH) {
                return Rejected(
                    "The retained copy is also in the Bin. Restore it before removing other copies.",
                    setOf(requirement.candidateId, keeper.id)
                )
            }
            val expectedSha = requirement.verifiedSha256
            if (expectedSha != null) {
                if (!requireFreshDigest) {
                    // Post-confirmation validation cannot re-read a deleted candidate. The
                    // pre-request validation already checked fresh hashes.
                    continue
                }
                val candidateSha = freshDigests[requirement.candidateId]
                val keeperSha = freshDigests[keeper.id]
                if (candidateSha == null || keeperSha == null) {
                    return Rejected(
                        "Could not re-check the bytes of the verified copies. Nothing was moved.",
                        setOf(requirement.candidateId)
                    )
                }
                if (candidateSha != expectedSha || keeperSha != expectedSha) {
                    return Rejected(
                        "A verified copy changed bytes. Rebuild the plan before removing anything.",
                        setOf(requirement.candidateId)
                    )
                }
            }
        }
        return null
    }

    private fun Rejected(reason: String, blockedIds: Set<Long> = emptySet()): DeletionGuardResult.Rejected =
        DeletionGuardResult.Rejected(reason, blockedIds)
}
