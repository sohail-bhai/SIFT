package com.sohail.sift.data.model

/**
 * User triage status for a media item inside Sift.
 */
enum class TriageDecision {
    /** Swiped right or explicitly kept. Hidden from future unsorted queues. */
    KEPT,

    /** Swiped left into the safe in-app staging bin. Not yet passed to OS trash. */
    STAGED_BIN,

    /** Swiped up as a favorite / priority keeper. */
    FAVORITE,

    /** Swiped down to decide later; accessible in the "Unsure / Maybe" mission. */
    MAYBE,

    /** Committed to Android OS Trash or deleted via system MediaStore request. */
    COMMITTED_TRASH
}
