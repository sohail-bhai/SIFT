package com.sohail.sift.domain

import com.sohail.sift.data.model.MediaItem

/**
 * What actually happened to one media item after a system trash/delete confirmation.
 *
 * - TRASHED: moved to Android's 30-day Phone Trash. The bytes are not physically free yet.
 * - REMOVED_CONFIRMED: a permanent delete finished and a fresh gallery query no longer lists it.
 * - UNKNOWN: the verification query failed or could not be completed. Never treated as success.
 * - STILL_PRESENT: the item is still listed after the system reported success.
 */
enum class RemovalOutcome {
    TRASHED,
    REMOVED_CONFIRMED,
    UNKNOWN,
    STILL_PRESENT
}

data class RemovalLedgerEntry(
    val mediaId: Long,
    val sizeBytes: Long,
    val outcome: RemovalOutcome,
    val verifiedAtMs: Long
)

/**
 * Separate storage numbers. None of these values is a measurement of physical free space
 * except [observedFreeSpaceDeltaBytes], which is a device-wide filesystem observation.
 */
data class StorageAccountingSummary(
    val potentialSavingsBytes: Long = 0L,
    val selectedBytes: Long = 0L,
    val stagedBytes: Long = 0L,
    val trashedBytes: Long = 0L,
    val confirmedRemovedBytes: Long = 0L,
    val unknownVerificationBytes: Long = 0L,
    val stillPresentBytes: Long = 0L,
    val observedFreeSpaceDeltaBytes: Long? = null
)

object StorageAccountingRules {

    /**
     * Classifies a confirmed batch without guessing.
     *
     * Moving to Phone Trash is always [RemovalOutcome.TRASHED]. For permanent deletion, a
     * failed or missing gallery query yields [RemovalOutcome.UNKNOWN] for every item, never
     * confirmed removal of the selected size.
     */
    fun classifyAfterConfirmation(
        items: List<MediaItem>,
        mode: DestructiveMode,
        freshGallery: List<MediaItem>?,
        verifiedAtMs: Long
    ): List<RemovalLedgerEntry> {
        if (items.isEmpty()) return emptyList()
        if (mode == DestructiveMode.MOVE_TO_PHONE_TRASH) {
            return items.map { item ->
                RemovalLedgerEntry(
                    mediaId = item.id,
                    sizeBytes = item.sizeBytes.coerceAtLeast(0L),
                    outcome = RemovalOutcome.TRASHED,
                    verifiedAtMs = verifiedAtMs
                )
            }
        }
        return items.map { item ->
            val outcome = when {
                freshGallery == null -> RemovalOutcome.UNKNOWN
                freshGallery.any { it.id == item.id || it.uriString == item.uriString } ->
                    RemovalOutcome.STILL_PRESENT
                else -> RemovalOutcome.REMOVED_CONFIRMED
            }
            RemovalLedgerEntry(
                mediaId = item.id,
                sizeBytes = item.sizeBytes.coerceAtLeast(0L),
                outcome = outcome,
                verifiedAtMs = verifiedAtMs
            )
        }
    }

    /** Observed free-space change is known only when both readings succeeded. */
    fun observedFreeSpaceDelta(beforeBytes: Long?, afterBytes: Long?): Long? =
        if (beforeBytes != null && afterBytes != null) afterBytes - beforeBytes else null

    fun summarize(
        ledger: List<RemovalLedgerEntry>,
        potentialSavingsBytes: Long,
        selectedBytes: Long,
        stagedBytes: Long,
        observedFreeSpaceDeltaBytes: Long?
    ): StorageAccountingSummary {
        var trashed = 0L
        var confirmed = 0L
        var unknown = 0L
        var present = 0L
        for (entry in ledger) {
            val size = entry.sizeBytes.coerceAtLeast(0L)
            when (entry.outcome) {
                RemovalOutcome.TRASHED -> trashed += size
                RemovalOutcome.REMOVED_CONFIRMED -> confirmed += size
                RemovalOutcome.UNKNOWN -> unknown += size
                RemovalOutcome.STILL_PRESENT -> present += size
            }
        }
        return StorageAccountingSummary(
            potentialSavingsBytes = potentialSavingsBytes.coerceAtLeast(0L),
            selectedBytes = selectedBytes.coerceAtLeast(0L),
            stagedBytes = stagedBytes.coerceAtLeast(0L),
            trashedBytes = trashed,
            confirmedRemovedBytes = confirmed,
            unknownVerificationBytes = unknown,
            stillPresentBytes = present,
            observedFreeSpaceDeltaBytes = observedFreeSpaceDeltaBytes
        )
    }

    /** Replaces older rows for the same media id, so a retried operation never double counts. */
    fun mergeLedger(
        existing: List<RemovalLedgerEntry>,
        additions: List<RemovalLedgerEntry>
    ): List<RemovalLedgerEntry> {
        val byId = LinkedHashMap<Long, RemovalLedgerEntry>()
        for (entry in existing) byId[entry.mediaId] = entry
        for (entry in additions) byId[entry.mediaId] = entry
        return byId.values.toList()
    }
}
