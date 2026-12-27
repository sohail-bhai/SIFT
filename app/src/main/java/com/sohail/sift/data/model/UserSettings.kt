package com.sohail.sift.data.model

import com.sohail.sift.domain.AlbumSanitizer

enum class ThemePreference {
    SYSTEM,
    DARK,
    LIGHT
}

enum class ThemeSkin {
    DARKROOM,
    FILM_LAB,
    NEON_ARCADE,
    PAPER_STUDIO
}

enum class AppLockDelay(val delayMs: Long) {
    IMMEDIATE(0L),
    ONE_MINUTE(60_000L),
    FIVE_MINUTES(300_000L)
}

/**
 * User-configurable behavior for the swipe deck, collections, dynamic color, and safety controls.
 */
data class UserSettings(
    val swapLeftRight: Boolean = false,
    val hapticsEnabled: Boolean = true,
    val autoplayVideos: Boolean = true,
    val showFilmstrip: Boolean = true,
    val themePreference: ThemePreference = ThemePreference.DARK,
    val useDynamicColor: Boolean = false,
    val savedAlbums: List<String> = AlbumSanitizer.DEFAULT_SAVED_ALBUMS,
    val moveWhenSavingToAlbum: Boolean = false,
    val quickCornerLeftAlbum: String? = "Memes",
    val quickCornerRightAlbum: String? = "Favorites",
    val stripExifOnShare: Boolean = true,
    val swipeSoundsEnabled: Boolean = false,
    val shakeToShuffleEnabled: Boolean = false,
    val voiceSwipeEnabled: Boolean = false,
    val themeSkin: ThemeSkin = ThemeSkin.DARKROOM,
    val appLockEnabled: Boolean = false,
    val blockScreenshots: Boolean = false,
    val weeklyGoal: Int = 50,
    val appLockDelay: AppLockDelay = AppLockDelay.IMMEDIATE,
    val albumLastSavedUris: Map<String, String> = emptyMap(),
    val protectedFolders: Set<String> = emptySet(),
    /** Opt-in local Screenshot Intelligence index. Stores derived facts only, never RAW OCR or OTP digits. */
    val screenshotIndexEnabled: Boolean = false,
    /** Opt-in ordering preferences learned from local swipes. Off by default. */
    val preferenceLearningEnabled: Boolean = false,
    /** Learned preferences only use decisions after this time (reset button). */
    val preferenceResetAtMs: Long = 0L,
    /** Opt-in SIFT Radar new-clutter scan. Off by default. */
    val radarEnabled: Boolean = false,
    /** Radar baseline time: new means dated strictly after this moment. */
    val radarBaselineAtMs: Long = 0L
)
