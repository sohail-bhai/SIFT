package com.sohail.sift.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class AlbumSanitizerTest {

    @Test
    fun `sanitizeAlbumName removes path traversal and illegal characters`() {
        assertEquals("Memes", AlbumSanitizer.sanitizeAlbumName("  Memes  "))
        assertEquals("Road Trip 2026", AlbumSanitizer.sanitizeAlbumName("Road/Trip\\2026:..*?"))
        assertEquals("", AlbumSanitizer.sanitizeAlbumName("...///"))
        assertEquals("", AlbumSanitizer.sanitizeAlbumName("   "))
    }

    @Test
    fun `promoteAlbumPreset deduplicates case-insensitively and promotes newest to front`() {
        val (clean, updated) = AlbumSanitizer.promoteAlbumPreset(
            existing = listOf("Favorites", "memes", "Receipts"),
            rawAlbum = "Memes"
        )
        assertEquals("Memes", clean)
        assertEquals(listOf("Memes", "Favorites", "Receipts"), updated)

        val (invalid, unchanged) = AlbumSanitizer.promoteAlbumPreset(updated, "///")
        assertNull(invalid)
        assertEquals(updated, unchanged)
    }

    @Test
    fun `serialize and parse round-trip user albums cleanly`() {
        val input = listOf("Memes", "Study Notes", "Travel")
        val encoded = AlbumSanitizer.serializeSavedAlbums(input)
        assertEquals(input, AlbumSanitizer.parseSavedAlbums(encoded))
        assertEquals(AlbumSanitizer.DEFAULT_SAVED_ALBUMS, AlbumSanitizer.parseSavedAlbums(null))
    }
}
