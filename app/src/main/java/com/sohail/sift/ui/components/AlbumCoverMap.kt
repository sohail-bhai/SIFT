package com.sohail.sift.ui.components

import com.sohail.sift.data.model.MediaItem
import java.util.Locale

/**
 * Builds a lowercase album-name -> preview URI map for album chips and corner flick targets.
 * Saved album covers take priority over the first gallery item in that album.
 */
fun buildAlbumCoverMap(
    items: List<MediaItem>,
    savedCovers: Map<String, String> = emptyMap()
): Map<String, String> {
    val covers = HashMap<String, String>()
    for ((rawKey, uri) in savedCovers) {
        val key = rawKey.trim().lowercase(Locale.ROOT)
        if (key.isNotEmpty() && uri.isNotBlank()) {
            covers[key] = uri
        }
    }
    for (item in items) {
        val key = item.bucketName.trim().lowercase(Locale.ROOT)
        if (key.isNotEmpty() && !covers.containsKey(key)) {
            covers[key] = item.uriString
        }
    }
    return covers
}
