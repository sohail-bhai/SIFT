package com.sohail.sift.data.model

/**
 * Single item mutation inside an undoable triage action.
 */
data class ItemDecisionDelta(
    val mediaId: Long,
    val previousDecision: TriageDecision?,
    val newDecision: TriageDecision?
)

/**
 * Undo stack entry representing either a single card swipe or a batch cluster triage.
 */
data class TriageAction(
    val deltas: List<ItemDecisionDelta>,
    val previousIndex: Int,
    val nextIndex: Int,
    val timestampMs: Long
)
