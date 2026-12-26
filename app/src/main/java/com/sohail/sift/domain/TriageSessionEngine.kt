package com.sohail.sift.domain

import com.sohail.sift.data.analysis.SimilarCluster
import com.sohail.sift.data.model.ItemDecisionDelta
import com.sohail.sift.data.model.MediaItem
import com.sohail.sift.data.model.TriageAction
import com.sohail.sift.data.model.TriageDecision

/**
 * Result of applying a triage action or undo step on [TriageSessionEngine].
 */
data class TriageTransition(
    val nextState: TriageSessionEngine,
    val changedDeltas: List<ItemDecisionDelta>
)

/**
 * Immutable session state machine driving swipe gestures, multi-step undo, batch cluster picks, and bin recovery.
 */
data class TriageSessionEngine(
    val deck: List<MediaItem>,
    val currentIndex: Int = 0,
    val decisions: Map<Long, TriageDecision> = emptyMap(),
    val undoStack: List<TriageAction> = emptyList()
) {
    val currentItem: MediaItem?
        get() = deck.getOrNull(currentIndex)

    val upcomingItems: List<MediaItem>
        get() = if (currentIndex >= deck.size) {
            emptyList()
        } else {
            val end = minOf(currentIndex + 4, deck.size)
            (currentIndex until end).map { deck[it] }
        }

    val isSessionComplete: Boolean
        get() = currentIndex >= deck.size

    val undoCount: Int
        get() = undoStack.size

    val stagedBinItems: List<MediaItem>
        get() = deck.filter { decisions[it.id] == TriageDecision.STAGED_BIN }

    val stagedBinCount: Int
        get() = stagedBinItems.size

    val stagedBinBytes: Long
        get() = stagedBinItems.sumOf { it.sizeBytes }

    val keptCount: Int
        get() = deck.count { item ->
            val decision = decisions[item.id]
            decision == TriageDecision.KEPT || decision == TriageDecision.FAVORITE
        }

    fun swipeCurrent(decision: TriageDecision, nowMs: Long): TriageTransition {
        val item = currentItem ?: return TriageTransition(this, emptyList())
        val delta = ItemDecisionDelta(
            mediaId = item.id,
            previousDecision = decisions[item.id],
            newDecision = decision
        )
        val nextDecisions = decisions.toMutableMap().apply {
            put(item.id, decision)
        }
        val nextIndex = (currentIndex + 1).coerceAtMost(deck.size)
        val action = TriageAction(
            deltas = listOf(delta),
            previousIndex = currentIndex,
            nextIndex = nextIndex,
            timestampMs = nowMs
        )
        return TriageTransition(
            nextState = copy(
                currentIndex = nextIndex,
                decisions = nextDecisions,
                undoStack = undoStack + action
            ),
            changedDeltas = listOf(delta)
        )
    }

    fun undo(): TriageTransition {
        val lastAction = undoStack.lastOrNull() ?: return TriageTransition(this, emptyList())
        val nextDecisions = decisions.toMutableMap()
        val revertedDeltas = mutableListOf<ItemDecisionDelta>()

        for (delta in lastAction.deltas) {
            if (delta.previousDecision == null) {
                nextDecisions.remove(delta.mediaId)
            } else {
                nextDecisions[delta.mediaId] = delta.previousDecision
            }
            revertedDeltas.add(
                ItemDecisionDelta(
                    mediaId = delta.mediaId,
                    previousDecision = delta.newDecision,
                    newDecision = delta.previousDecision
                )
            )
        }

        return TriageTransition(
            nextState = copy(
                currentIndex = lastAction.previousIndex.coerceIn(0, deck.size),
                decisions = nextDecisions,
                undoStack = undoStack.dropLast(1)
            ),
            changedDeltas = revertedDeltas
        )
    }

    fun restoreFromBin(mediaId: Long): TriageSessionEngine {
        if (decisions[mediaId] != TriageDecision.STAGED_BIN) return this
        val nextDecisions = decisions.toMutableMap().apply {
            put(mediaId, TriageDecision.KEPT)
        }
        return copy(
            decisions = nextDecisions,
            undoStack = pruneUndoForRestored(undoStack, setOf(mediaId))
        )
    }

    fun restoreAllFromBin(): TriageSessionEngine {
        val nextDecisions = decisions.toMutableMap()
        val restoredIds = HashSet<Long>()
        for ((id, decision) in decisions) {
            if (decision == TriageDecision.STAGED_BIN) {
                nextDecisions[id] = TriageDecision.KEPT
                restoredIds.add(id)
            }
        }
        if (restoredIds.isEmpty()) return this
        return copy(
            decisions = nextDecisions,
            undoStack = pruneUndoForRestored(undoStack, restoredIds)
        )
    }

    // Restoring from Bin changes decisions outside the swipe history. Drop those items from
    // older undo entries so a later Undo cannot overwrite the restored KEPT status.
    private fun pruneUndoForRestored(
        stack: List<TriageAction>,
        restoredIds: Set<Long>
    ): List<TriageAction> = stack.mapNotNull { action ->
        val remaining = action.deltas.filterNot { it.mediaId in restoredIds }
        if (remaining.isEmpty()) null else action.copy(deltas = remaining)
    }

    fun keepBestAndBinClusterRest(
        cluster: SimilarCluster,
        keepIds: Set<Long>,
        nowMs: Long
    ): TriageSessionEngine {
        if (cluster.items.isEmpty()) return this
        val nextDecisions = decisions.toMutableMap()
        val deltas = mutableListOf<ItemDecisionDelta>()

        for (item in cluster.items) {
            val targetDecision = if (item.id in keepIds) {
                TriageDecision.KEPT
            } else {
                TriageDecision.STAGED_BIN
            }
            deltas.add(
                ItemDecisionDelta(
                    mediaId = item.id,
                    previousDecision = decisions[item.id],
                    newDecision = targetDecision
                )
            )
            nextDecisions[item.id] = targetDecision
        }

        val clusterIds = cluster.items.map { it.id }.toSet()
        var nextIndex = currentIndex
        while (nextIndex < deck.size && deck[nextIndex].id in clusterIds) {
            nextIndex++
        }

        val action = TriageAction(
            deltas = deltas,
            previousIndex = currentIndex,
            nextIndex = nextIndex,
            timestampMs = nowMs
        )
        return copy(
            currentIndex = nextIndex,
            decisions = nextDecisions,
            undoStack = undoStack + action
        )
    }

    fun batchSetDecision(
        mediaIds: Set<Long>,
        decision: TriageDecision,
        nowMs: Long
    ): TriageTransition {
        if (mediaIds.isEmpty()) return TriageTransition(this, emptyList())
        val nextDecisions = decisions.toMutableMap()
        val deltas = mutableListOf<ItemDecisionDelta>()

        // Apply to every requested id, including items outside the current deck (e.g. folder batch).
        for (id in mediaIds) {
            val previous = nextDecisions[id]
            if (previous != decision) {
                deltas.add(
                    ItemDecisionDelta(
                        mediaId = id,
                        previousDecision = previous,
                        newDecision = decision
                    )
                )
                nextDecisions[id] = decision
            }
        }

        if (deltas.isEmpty()) return TriageTransition(this, emptyList())

        var nextIndex = currentIndex
        while (nextIndex < deck.size && deck[nextIndex].id in mediaIds) {
            nextIndex++
        }

        val action = TriageAction(
            deltas = deltas,
            previousIndex = currentIndex,
            nextIndex = nextIndex,
            timestampMs = nowMs
        )
        return TriageTransition(
            nextState = copy(
                currentIndex = nextIndex,
                decisions = nextDecisions,
                undoStack = undoStack + action
            ),
            changedDeltas = deltas
        )
    }

    fun jumpToIndex(index: Int): TriageSessionEngine {
        val clamped = index.coerceIn(0, deck.size)
        return if (clamped == currentIndex) this else copy(currentIndex = clamped)
    }
}
