package com.sohail.sift.domain

import java.util.Locale

/**
 * Pure Kotlin helpers for validating and persisting user-defined gallery album presets.
 */
object AlbumSanitizer {

    val DEFAULT_SAVED_ALBUMS = listOf("Memes", "Favorites", "Wallpapers", "Receipts")
    private const val MAX_SAVED_ALBUMS = 24
    private const val MAX_NAME_LENGTH = 48
    private val INVALID_FILENAME_CHARS = Regex("[/\\\\:*?\"<>|\\p{Cntrl}.]")
    private val MULTI_SPACE = Regex("\\s+")

    /**
     * Strips path separators and illegal characters so an album name safely maps to
     * `Pictures/<Album>` or `Movies/<Album>`. Returns empty string if nothing valid remains.
     */
    fun sanitizeAlbumName(raw: String): String {
        val cleaned = raw
            .replace(INVALID_FILENAME_CHARS, " ")
            .replace(MULTI_SPACE, " ")
            .trim()
        if (cleaned.isEmpty() || cleaned == "." || cleaned == "..") return ""
        return cleaned.take(MAX_NAME_LENGTH).trim()
    }

    /**
     * Promotes [rawAlbum] to the top of the user's saved collections without case duplicates.
     */
    fun promoteAlbumPreset(existing: List<String>, rawAlbum: String): Pair<String?, List<String>> {
        val clean = sanitizeAlbumName(rawAlbum)
        if (clean.isEmpty()) return null to existing
        val remaining = existing.filterNot { it.equals(clean, ignoreCase = true) }
        val updated = (listOf(clean) + remaining).take(MAX_SAVED_ALBUMS)
        return clean to updated
    }

    fun serializeSavedAlbums(albums: List<String>): String =
        albums.mapNotNull { sanitizeAlbumName(it).takeIf(String::isNotEmpty) }
            .distinctBy { it.lowercase(Locale.ROOT) }
            .take(MAX_SAVED_ALBUMS)
            .joinToString("\n")

    fun parseSavedAlbums(serialized: String?): List<String> {
        if (serialized == null) return DEFAULT_SAVED_ALBUMS
        val parsed = serialized
            .split('\n')
            .map { sanitizeAlbumName(it) }
            .filter { it.isNotEmpty() }
            .distinctBy { it.lowercase(Locale.ROOT) }
            .take(MAX_SAVED_ALBUMS)
        return parsed.ifEmpty { DEFAULT_SAVED_ALBUMS }
    }
}
