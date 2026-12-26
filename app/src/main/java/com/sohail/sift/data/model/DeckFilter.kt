package com.sohail.sift.data.model

enum class MediaFilterKind {
    ALL,
    PHOTOS_ONLY,
    VIDEOS_ONLY
}

enum class DeckSortOrder {
    DEFAULT,
    NEWEST_FIRST,
    OLDEST_FIRST,
    LARGEST_FIRST
}

/**
 * In-session filter and sort rules for the Swipe Studio and Grid Multi-Select modes.
 */
data class DeckFilter(
    val mediaKind: MediaFilterKind = MediaFilterKind.ALL,
    val sortOrder: DeckSortOrder = DeckSortOrder.DEFAULT
)
