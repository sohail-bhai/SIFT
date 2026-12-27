package com.sohail.sift.data.local

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.sohail.sift.data.model.AppLockDelay
import com.sohail.sift.data.model.ThemePreference
import com.sohail.sift.data.model.ThemeSkin
import com.sohail.sift.data.model.UserSettings
import com.sohail.sift.domain.AlbumSanitizer
import java.util.Locale
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

private val Context.settingsDataStore: DataStore<Preferences> by preferencesDataStore(name = "sift_settings")

interface SettingsRepository {
    val settingsFlow: Flow<UserSettings>
    suspend fun setSwapLeftRight(enabled: Boolean)
    suspend fun setHapticsEnabled(enabled: Boolean)
    suspend fun setAutoplayVideos(enabled: Boolean)
    suspend fun setShowFilmstrip(enabled: Boolean)
    suspend fun setThemePreference(preference: ThemePreference)
    suspend fun setUseDynamicColor(enabled: Boolean)
    suspend fun setSavedAlbums(albums: List<String>)
    suspend fun setMoveWhenSavingToAlbum(enabled: Boolean)
    suspend fun setQuickCornerLeftAlbum(album: String?)
    suspend fun setQuickCornerRightAlbum(album: String?)
    suspend fun setStripExifOnShare(enabled: Boolean)

    // Newer settings have no-op defaults so existing test doubles stay compatible.
    suspend fun setSwipeSoundsEnabled(enabled: Boolean) {}
    suspend fun setShakeToShuffleEnabled(enabled: Boolean) {}
    suspend fun setVoiceSwipeEnabled(enabled: Boolean) {}
    suspend fun setThemeSkin(skin: ThemeSkin) {}
    suspend fun setAppLockEnabled(enabled: Boolean) {}
    suspend fun setBlockScreenshots(enabled: Boolean) {}
    suspend fun setWeeklyGoal(goal: Int) {}
    suspend fun setAlbumCover(album: String, uriString: String?) {}
    suspend fun setAppLockDelay(delay: AppLockDelay) {}
    suspend fun replaceAllSettings(settings: UserSettings) {}
    suspend fun setProtectedFolders(folders: Set<String>) {}
    suspend fun setScreenshotIndexEnabled(enabled: Boolean) {}
    suspend fun setPreferenceLearningEnabled(enabled: Boolean) {}
    suspend fun setPreferenceResetAtMs(timestampMs: Long) {}
    suspend fun setRadarEnabled(enabled: Boolean) {}
    suspend fun setRadarBaselineAtMs(timestampMs: Long) {}
}

class DataStoreSettingsRepository(private val context: Context) : SettingsRepository {

    private companion object {
        const val CORNER_DISABLED_SENTINEL = "__OFF__"
    }

    private object Keys {
        val SWAP_LEFT_RIGHT = booleanPreferencesKey("swap_left_right")
        val HAPTICS_ENABLED = booleanPreferencesKey("haptics_enabled")
        val AUTOPLAY_VIDEOS = booleanPreferencesKey("autoplay_videos")
        val SHOW_FILMSTRIP = booleanPreferencesKey("show_filmstrip")
        val THEME_PREFERENCE = stringPreferencesKey("theme_preference")
        val USE_DYNAMIC_COLOR = booleanPreferencesKey("use_dynamic_color")
        val SAVED_ALBUMS = stringPreferencesKey("saved_albums")
        val MOVE_WHEN_SAVING_ALBUM = booleanPreferencesKey("move_when_saving_album")
        val CORNER_LEFT_ALBUM = stringPreferencesKey("corner_left_album")
        val CORNER_RIGHT_ALBUM = stringPreferencesKey("corner_right_album")
        val STRIP_EXIF_ON_SHARE = booleanPreferencesKey("strip_exif_on_share")
        val SWIPE_SOUNDS = booleanPreferencesKey("swipe_sounds")
        val SHAKE_TO_SHUFFLE = booleanPreferencesKey("shake_to_shuffle")
        val VOICE_SWIPE = booleanPreferencesKey("voice_swipe")
        val THEME_SKIN = stringPreferencesKey("theme_skin")
        val APP_LOCK = booleanPreferencesKey("app_lock")
        val BLOCK_SCREENSHOTS = booleanPreferencesKey("block_screenshots")
        val WEEKLY_GOAL = intPreferencesKey("weekly_goal")
        val ALBUM_COVERS = stringPreferencesKey("album_last_saved_uris")
        val APP_LOCK_DELAY = stringPreferencesKey("app_lock_delay")
        val PROTECTED_FOLDERS = stringPreferencesKey("protected_folders")
        val SCREENSHOT_INDEX = booleanPreferencesKey("screenshot_index_enabled")
        val PREFERENCE_LEARNING = booleanPreferencesKey("preference_learning_enabled")
        val PREFERENCE_RESET_AT = longPreferencesKey("preference_reset_at_ms")
        val RADAR_ENABLED = booleanPreferencesKey("radar_enabled")
        val RADAR_BASELINE_AT = longPreferencesKey("radar_baseline_at_ms")
    }

    private fun decodeFolders(raw: String?): Set<String> =
        raw.orEmpty().split('\n').map { it.trim() }.filter { it.isNotEmpty() }.toSet()

    private fun encodeFolders(folders: Set<String>): String =
        folders.map { it.trim() }.filter { it.isNotEmpty() }.distinct().joinToString("\n")

    private fun decodeAlbumCovers(raw: String?): Map<String, String> {
        if (raw.isNullOrBlank()) return emptyMap()
        val result = LinkedHashMap<String, String>()
        for (line in raw.split('\n')) {
            val separator = line.indexOf('\t')
            if (separator <= 0) continue
            val album = AlbumSanitizer.sanitizeAlbumName(line.substring(0, separator))
            val uri = line.substring(separator + 1).trim()
            if (album.isNotEmpty() && uri.isNotEmpty()) {
                result[album.lowercase(Locale.ROOT)] = uri
            }
        }
        return result
    }

    private fun encodeAlbumCovers(covers: Map<String, String>): String =
        covers.entries
            .filter { it.key.isNotBlank() && it.value.isNotBlank() }
            .joinToString("\n") { "${it.key}\t${it.value}" }

    override val settingsFlow: Flow<UserSettings> = context.settingsDataStore.data.map { prefs ->
        val themeName = prefs[Keys.THEME_PREFERENCE] ?: ThemePreference.DARK.name
        val theme = runCatching { ThemePreference.valueOf(themeName) }.getOrDefault(ThemePreference.DARK)
        val skinName = prefs[Keys.THEME_SKIN] ?: ThemeSkin.DARKROOM.name
        val skin = runCatching { ThemeSkin.valueOf(skinName) }.getOrDefault(ThemeSkin.DARKROOM)
        val rawLeftCorner = prefs[Keys.CORNER_LEFT_ALBUM]
        val rawRightCorner = prefs[Keys.CORNER_RIGHT_ALBUM]
        UserSettings(
            swapLeftRight = prefs[Keys.SWAP_LEFT_RIGHT] ?: false,
            hapticsEnabled = prefs[Keys.HAPTICS_ENABLED] ?: true,
            autoplayVideos = prefs[Keys.AUTOPLAY_VIDEOS] ?: true,
            showFilmstrip = prefs[Keys.SHOW_FILMSTRIP] ?: true,
            themePreference = theme,
            useDynamicColor = prefs[Keys.USE_DYNAMIC_COLOR] ?: false,
            savedAlbums = AlbumSanitizer.parseSavedAlbums(prefs[Keys.SAVED_ALBUMS]),
            moveWhenSavingToAlbum = prefs[Keys.MOVE_WHEN_SAVING_ALBUM] ?: false,
            quickCornerLeftAlbum = when (rawLeftCorner) {
                null -> "Memes"
                CORNER_DISABLED_SENTINEL -> null
                else -> AlbumSanitizer.sanitizeAlbumName(rawLeftCorner).ifEmpty { null }
            },
            quickCornerRightAlbum = when (rawRightCorner) {
                null -> "Favorites"
                CORNER_DISABLED_SENTINEL -> null
                else -> AlbumSanitizer.sanitizeAlbumName(rawRightCorner).ifEmpty { null }
            },
            stripExifOnShare = prefs[Keys.STRIP_EXIF_ON_SHARE] ?: true,
            swipeSoundsEnabled = prefs[Keys.SWIPE_SOUNDS] ?: false,
            shakeToShuffleEnabled = prefs[Keys.SHAKE_TO_SHUFFLE] ?: false,
            voiceSwipeEnabled = prefs[Keys.VOICE_SWIPE] ?: false,
            themeSkin = skin,
            appLockEnabled = prefs[Keys.APP_LOCK] ?: false,
            blockScreenshots = prefs[Keys.BLOCK_SCREENSHOTS] ?: false,
            weeklyGoal = (prefs[Keys.WEEKLY_GOAL] ?: 50).coerceIn(10, 500),
            appLockDelay = runCatching {
                AppLockDelay.valueOf(prefs[Keys.APP_LOCK_DELAY] ?: AppLockDelay.IMMEDIATE.name)
            }.getOrDefault(AppLockDelay.IMMEDIATE),
            albumLastSavedUris = decodeAlbumCovers(prefs[Keys.ALBUM_COVERS]),
            protectedFolders = decodeFolders(prefs[Keys.PROTECTED_FOLDERS]),
            screenshotIndexEnabled = prefs[Keys.SCREENSHOT_INDEX] ?: false,
            preferenceLearningEnabled = prefs[Keys.PREFERENCE_LEARNING] ?: false,
            preferenceResetAtMs = (prefs[Keys.PREFERENCE_RESET_AT] ?: 0L).coerceAtLeast(0L),
            radarEnabled = prefs[Keys.RADAR_ENABLED] ?: false,
            radarBaselineAtMs = (prefs[Keys.RADAR_BASELINE_AT] ?: 0L).coerceAtLeast(0L)
        )
    }

    override suspend fun setSwapLeftRight(enabled: Boolean) {
        context.settingsDataStore.edit { it[Keys.SWAP_LEFT_RIGHT] = enabled }
    }

    override suspend fun setHapticsEnabled(enabled: Boolean) {
        context.settingsDataStore.edit { it[Keys.HAPTICS_ENABLED] = enabled }
    }

    override suspend fun setAutoplayVideos(enabled: Boolean) {
        context.settingsDataStore.edit { it[Keys.AUTOPLAY_VIDEOS] = enabled }
    }

    override suspend fun setShowFilmstrip(enabled: Boolean) {
        context.settingsDataStore.edit { it[Keys.SHOW_FILMSTRIP] = enabled }
    }

    override suspend fun setThemePreference(preference: ThemePreference) {
        context.settingsDataStore.edit { it[Keys.THEME_PREFERENCE] = preference.name }
    }

    override suspend fun setUseDynamicColor(enabled: Boolean) {
        context.settingsDataStore.edit { it[Keys.USE_DYNAMIC_COLOR] = enabled }
    }

    override suspend fun setSavedAlbums(albums: List<String>) {
        context.settingsDataStore.edit { it[Keys.SAVED_ALBUMS] = AlbumSanitizer.serializeSavedAlbums(albums) }
    }

    override suspend fun setMoveWhenSavingToAlbum(enabled: Boolean) {
        context.settingsDataStore.edit { it[Keys.MOVE_WHEN_SAVING_ALBUM] = enabled }
    }

    override suspend fun setQuickCornerLeftAlbum(album: String?) {
        val encoded = album?.let(AlbumSanitizer::sanitizeAlbumName)?.ifEmpty { null } ?: CORNER_DISABLED_SENTINEL
        context.settingsDataStore.edit { it[Keys.CORNER_LEFT_ALBUM] = encoded }
    }

    override suspend fun setQuickCornerRightAlbum(album: String?) {
        val encoded = album?.let(AlbumSanitizer::sanitizeAlbumName)?.ifEmpty { null } ?: CORNER_DISABLED_SENTINEL
        context.settingsDataStore.edit { it[Keys.CORNER_RIGHT_ALBUM] = encoded }
    }

    override suspend fun setStripExifOnShare(enabled: Boolean) {
        context.settingsDataStore.edit { it[Keys.STRIP_EXIF_ON_SHARE] = enabled }
    }

    override suspend fun setSwipeSoundsEnabled(enabled: Boolean) {
        context.settingsDataStore.edit { it[Keys.SWIPE_SOUNDS] = enabled }
    }

    override suspend fun setShakeToShuffleEnabled(enabled: Boolean) {
        context.settingsDataStore.edit { it[Keys.SHAKE_TO_SHUFFLE] = enabled }
    }

    override suspend fun setVoiceSwipeEnabled(enabled: Boolean) {
        context.settingsDataStore.edit { it[Keys.VOICE_SWIPE] = enabled }
    }

    override suspend fun setThemeSkin(skin: ThemeSkin) {
        context.settingsDataStore.edit { it[Keys.THEME_SKIN] = skin.name }
    }

    override suspend fun setAppLockEnabled(enabled: Boolean) {
        context.settingsDataStore.edit { it[Keys.APP_LOCK] = enabled }
    }

    override suspend fun setBlockScreenshots(enabled: Boolean) {
        context.settingsDataStore.edit { it[Keys.BLOCK_SCREENSHOTS] = enabled }
    }

    override suspend fun setWeeklyGoal(goal: Int) {
        context.settingsDataStore.edit { it[Keys.WEEKLY_GOAL] = goal.coerceIn(10, 500) }
    }

    override suspend fun setAlbumCover(album: String, uriString: String?) {
        val cleanAlbum = AlbumSanitizer.sanitizeAlbumName(album)
        if (cleanAlbum.isEmpty()) return
        context.settingsDataStore.edit { prefs ->
            val covers = decodeAlbumCovers(prefs[Keys.ALBUM_COVERS]).toMutableMap()
            val key = cleanAlbum.lowercase(Locale.ROOT)
            if (uriString.isNullOrBlank()) covers.remove(key) else covers[key] = uriString
            prefs[Keys.ALBUM_COVERS] = encodeAlbumCovers(covers)
        }
    }

    override suspend fun setAppLockDelay(delay: AppLockDelay) {
        context.settingsDataStore.edit { it[Keys.APP_LOCK_DELAY] = delay.name }
    }

    override suspend fun replaceAllSettings(settings: UserSettings) {
        context.settingsDataStore.edit { prefs ->
            prefs[Keys.SWAP_LEFT_RIGHT] = settings.swapLeftRight
            prefs[Keys.HAPTICS_ENABLED] = settings.hapticsEnabled
            prefs[Keys.AUTOPLAY_VIDEOS] = settings.autoplayVideos
            prefs[Keys.SHOW_FILMSTRIP] = settings.showFilmstrip
            prefs[Keys.THEME_PREFERENCE] = settings.themePreference.name
            prefs[Keys.USE_DYNAMIC_COLOR] = settings.useDynamicColor
            prefs[Keys.SAVED_ALBUMS] = AlbumSanitizer.serializeSavedAlbums(settings.savedAlbums)
            prefs[Keys.MOVE_WHEN_SAVING_ALBUM] = settings.moveWhenSavingToAlbum
            prefs[Keys.CORNER_LEFT_ALBUM] = settings.quickCornerLeftAlbum
                ?.let(AlbumSanitizer::sanitizeAlbumName)?.ifEmpty { null } ?: CORNER_DISABLED_SENTINEL
            prefs[Keys.CORNER_RIGHT_ALBUM] = settings.quickCornerRightAlbum
                ?.let(AlbumSanitizer::sanitizeAlbumName)?.ifEmpty { null } ?: CORNER_DISABLED_SENTINEL
            prefs[Keys.STRIP_EXIF_ON_SHARE] = settings.stripExifOnShare
            prefs[Keys.SWIPE_SOUNDS] = settings.swipeSoundsEnabled
            prefs[Keys.SHAKE_TO_SHUFFLE] = settings.shakeToShuffleEnabled
            prefs[Keys.VOICE_SWIPE] = settings.voiceSwipeEnabled
            prefs[Keys.THEME_SKIN] = settings.themeSkin.name
            prefs[Keys.APP_LOCK] = settings.appLockEnabled
            prefs[Keys.BLOCK_SCREENSHOTS] = settings.blockScreenshots
            prefs[Keys.WEEKLY_GOAL] = settings.weeklyGoal.coerceIn(10, 500)
            prefs[Keys.APP_LOCK_DELAY] = settings.appLockDelay.name
            prefs[Keys.ALBUM_COVERS] = encodeAlbumCovers(settings.albumLastSavedUris)
            prefs[Keys.PROTECTED_FOLDERS] = encodeFolders(settings.protectedFolders)
            prefs[Keys.SCREENSHOT_INDEX] = settings.screenshotIndexEnabled
            prefs[Keys.PREFERENCE_LEARNING] = settings.preferenceLearningEnabled
            prefs[Keys.PREFERENCE_RESET_AT] = settings.preferenceResetAtMs.coerceAtLeast(0L)
            prefs[Keys.RADAR_ENABLED] = settings.radarEnabled
            prefs[Keys.RADAR_BASELINE_AT] = settings.radarBaselineAtMs.coerceAtLeast(0L)
        }
    }

    override suspend fun setProtectedFolders(folders: Set<String>) {
        context.settingsDataStore.edit { it[Keys.PROTECTED_FOLDERS] = encodeFolders(folders) }
    }

    override suspend fun setScreenshotIndexEnabled(enabled: Boolean) {
        context.settingsDataStore.edit { it[Keys.SCREENSHOT_INDEX] = enabled }
    }

    override suspend fun setPreferenceLearningEnabled(enabled: Boolean) {
        context.settingsDataStore.edit { it[Keys.PREFERENCE_LEARNING] = enabled }
    }

    override suspend fun setPreferenceResetAtMs(timestampMs: Long) {
        context.settingsDataStore.edit { it[Keys.PREFERENCE_RESET_AT] = timestampMs.coerceAtLeast(0L) }
    }

    override suspend fun setRadarEnabled(enabled: Boolean) {
        context.settingsDataStore.edit { it[Keys.RADAR_ENABLED] = enabled }
    }

    override suspend fun setRadarBaselineAtMs(timestampMs: Long) {
        context.settingsDataStore.edit { it[Keys.RADAR_BASELINE_AT] = timestampMs.coerceAtLeast(0L) }
    }
}
