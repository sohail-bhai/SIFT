package com.sohail.sift.data.model

/**
 * Immutable representation of a local image or video queried from Android MediaStore.
 */
data class MediaItem(
    val id: Long,
    val uriString: String,
    val displayName: String,
    val mimeType: String,
    val sizeBytes: Long,
    val dateTakenMs: Long,
    val dateModifiedSec: Long,
    val width: Int,
    val height: Int,
    val durationMs: Long,
    val bucketName: String,
    val relativePath: String,
    val isVideo: Boolean
)
