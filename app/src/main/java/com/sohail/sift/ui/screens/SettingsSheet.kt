package com.sohail.sift.ui.screens

import android.os.Build
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import com.sohail.sift.data.model.AppLockDelay
import com.sohail.sift.data.model.ThemePreference
import com.sohail.sift.data.model.ThemeSkin
import com.sohail.sift.data.model.UserSettings
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun SettingsSheet(
    settings: UserSettings,
    onSwapLeftRight: (Boolean) -> Unit,
    onHapticsChanged: (Boolean) -> Unit,
    onAutoplayChanged: (Boolean) -> Unit,
    onShowFilmstripChanged: (Boolean) -> Unit,
    onDynamicColorChanged: (Boolean) -> Unit,
    onStripExifChanged: (Boolean) -> Unit,
    onCornerLeftChanged: (String?) -> Unit,
    onCornerRightChanged: (String?) -> Unit,
    onThemeChanged: (ThemePreference) -> Unit,
    onThemeSkinChanged: (ThemeSkin) -> Unit,
    onSwipeSoundsChanged: (Boolean) -> Unit,
    onShakeToShuffleChanged: (Boolean) -> Unit,
    onVoiceSwipeChanged: (Boolean) -> Unit,
    onAppLockChanged: (Boolean) -> Unit,
    onBlockScreenshotsChanged: (Boolean) -> Unit,
    onResetSortingHistory: () -> Unit,
    onDismiss: () -> Unit,
    onWeeklyGoalChanged: (Int) -> Unit = {},
    onAppLockDelayChanged: (AppLockDelay) -> Unit = {},
    onExportBackup: () -> Unit = {},
    onImportBackup: () -> Unit = {},
    onScreenshotIndexChanged: (Boolean) -> Unit = {},
    onClearScreenshotIndex: () -> Unit = {},
    deviceSecure: Boolean = true,
    preferenceSummary: String = "",
    onPreferenceLearningChanged: (Boolean) -> Unit = {},
    onResetLearnedPreferences: () -> Unit = {},
    onRadarEnabledChanged: (Boolean) -> Unit = {}
) {
    var confirmReset by remember { mutableStateOf(false) }
    var query by remember { mutableStateOf("") }
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val q = query.trim().lowercase(Locale.ROOT)
    fun matches(vararg texts: String): Boolean =
        q.isEmpty() || texts.any { it.lowercase(Locale.ROOT).contains(q) }

    val showSecurity = matches("Privacy & security", "App lock", "device PIN", "biometric", "device lock") ||
        (settings.appLockEnabled && matches("App lock delay", "Immediately", "1 minute", "5 minutes", "after")) ||
        matches("Block screenshots", "recents preview", "screen capture") ||
        matches("Screenshot index", "screenshot facts", "screenshot inbox", "clear screenshot index")
    val showFeel = matches(
        "Swipe feel", "Swap Left / Right swipes", "Tactile haptic feedback", "Swipe sounds",
        "Shake to shuffle", "Voice swipe", "Autoplay videos", "filmstrip"
    )
    val showGoal = matches("Weekly sorting goal", "weekly goal", "photos", "25", "50", "100", "200")
    val showPersonalization = matches(
        "Personalized ordering", "preference", "learned", "ordering", "reset learned",
        "SIFT Radar", "radar", "new clutter"
    )
    val showBackup = matches("Backup & restore", "backup", "export", "import", "file")
    val showTheme = matches(
        "Theme & studio", "Theme skins", "Darkroom", "Film Lab", "Neon Arcade", "Paper Studio",
        "Material You", "light mode", "theme", "dark", "system"
    )
    val showCorners = matches("Quick-flick corners", "corner", "Top-left", "Top-right", "flick", "Off")
    val showSharing = matches("Sharing", "Strip GPS & EXIF when sharing", "metadata", "EXIF", "GPS")
    val anyVisible = showSecurity || showFeel || showGoal || showPersonalization || showBackup || showTheme || showCorners || showSharing

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp),
        containerColor = MaterialTheme.colorScheme.surface
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp)
                .padding(bottom = 28.dp)
        ) {
            Text(
                text = "Studio Settings",
                style = MaterialTheme.typography.headlineMedium,
                color = MaterialTheme.colorScheme.onSurface
            )
            Spacer(modifier = Modifier.height(12.dp))
            OutlinedTextField(
                value = query,
                onValueChange = { query = it },
                placeholder = { Text("Search settings") },
                leadingIcon = { Icon(Icons.Rounded.Search, contentDescription = null) },
                trailingIcon = {
                    if (query.isNotEmpty()) {
                        IconButton(onClick = { query = "" }) {
                            Icon(Icons.Rounded.Close, contentDescription = "Clear search")
                        }
                    }
                },
                singleLine = true,
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier.fillMaxWidth()
            )
            Spacer(modifier = Modifier.height(10.dp))

            if (q.isNotEmpty() && !anyVisible) {
                Text(
                    text = "No settings match \"${query.trim()}\"",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(vertical = 16.dp)
                )
            }

            if (showSecurity) {
                SectionHeader("Privacy & security")
                if (matches("Privacy & security", "App lock", "device PIN", "biometric", "device lock")) {
                    SettingsSwitchRow(
                        title = "App lock",
                        subtitle = if (deviceSecure) {
                            "Ask for device PIN, pattern, or biometric when opening Sift"
                        } else {
                            "Set a device PIN, pattern, or biometric lock first"
                        },
                        checked = settings.appLockEnabled,
                        onCheckedChange = onAppLockChanged
                    )
                }
                if (settings.appLockEnabled) {
                    if (matches("App lock delay", "Immediately", "1 minute", "5 minutes", "after")) {
                        val delayOptions = listOf(
                            AppLockDelay.IMMEDIATE to "Immediately",
                            AppLockDelay.ONE_MINUTE to "1 minute",
                            AppLockDelay.FIVE_MINUTES to "5 minutes"
                        )
                        Text(
                            text = "Lock after leaving the app",
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(top = 4.dp)
                        )
                        Spacer(modifier = Modifier.height(6.dp))
                        SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                            delayOptions.forEachIndexed { index, (delay, label) ->
                                SegmentedButton(
                                    selected = settings.appLockDelay == delay,
                                    onClick = { onAppLockDelayChanged(delay) },
                                    shape = SegmentedButtonDefaults.itemShape(index = index, count = delayOptions.size)
                                ) {
                                    Text(label, maxLines = 1)
                                }
                            }
                        }
                        Spacer(modifier = Modifier.height(6.dp))
                    }
                    if (settings.appLockEnabled && !deviceSecure) {
                        OutlinedButton(
                            onClick = { onAppLockChanged(false) },
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(14.dp)
                        ) {
                            Text("Turn off App lock")
                        }
                    }
                }
                if (matches("Block screenshots", "recents preview", "screen capture")) {
                    SettingsSwitchRow(
                        title = "Block screenshots & recents preview",
                        subtitle = "Hides Sift in the app switcher and blocks screen capture",
                        checked = settings.blockScreenshots,
                        onCheckedChange = onBlockScreenshotsChanged
                    )
                }
                if (matches("Screenshot index", "screenshot facts", "screenshot inbox", "clear screenshot index")) {
                    SettingsSwitchRow(
                        title = "Screenshot index (optional)",
                        subtitle = "Offline facts from screenshots: dates, amounts, links. Never raw codes. Stays on this phone.",
                        checked = settings.screenshotIndexEnabled,
                        onCheckedChange = onScreenshotIndexChanged
                    )
                    if (settings.screenshotIndexEnabled) {
                        OutlinedButton(
                            onClick = onClearScreenshotIndex,
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(14.dp)
                        ) {
                            Text("Clear screenshot index")
                        }
                    }
                }
            }

            if (showFeel) {
                SectionHeader("Swipe feel")
                if (matches("Swap Left / Right swipes")) {
                    SettingsSwitchRow(
                        title = "Swap Left / Right swipes",
                        subtitle = if (settings.swapLeftRight) "Left = Keep • Right = Bin" else "Right = Keep • Left = Bin",
                        checked = settings.swapLeftRight,
                        onCheckedChange = onSwapLeftRight
                    )
                }
                if (matches("Tactile haptic feedback")) {
                    SettingsSwitchRow(
                        title = "Tactile haptic feedback",
                        subtitle = "Different small pulses for Keep, Bin, Star, and Later",
                        checked = settings.hapticsEnabled,
                        onCheckedChange = onHapticsChanged
                    )
                }
                if (matches("Swipe sounds")) {
                    SettingsSwitchRow(
                        title = "Swipe sounds",
                        subtitle = "Soft card shuffle sounds made offline",
                        checked = settings.swipeSoundsEnabled,
                        onCheckedChange = onSwipeSoundsChanged
                    )
                }
                if (matches("Shake to shuffle")) {
                    SettingsSwitchRow(
                        title = "Shake to shuffle",
                        subtitle = "Shake the phone to jump to a random unsorted photo",
                        checked = settings.shakeToShuffleEnabled,
                        onCheckedChange = onShakeToShuffleChanged
                    )
                }
                if (matches("Voice swipe")) {
                    SettingsSwitchRow(
                        title = "Voice swipe",
                        subtitle = "Say keep, bin, star, or later (English, on-device speech, Android 12+)",
                        checked = settings.voiceSwipeEnabled,
                        onCheckedChange = onVoiceSwipeChanged
                    )
                }
                if (matches("Autoplay videos")) {
                    SettingsSwitchRow(
                        title = "Autoplay videos silently",
                        subtitle = "Preview video clips inline while muted",
                        checked = settings.autoplayVideos,
                        onCheckedChange = onAutoplayChanged
                    )
                }
                if (matches("filmstrip")) {
                    SettingsSwitchRow(
                        title = "Show bottom filmstrip",
                        subtitle = "Jump directly to upcoming or past cards",
                        checked = settings.showFilmstrip,
                        onCheckedChange = onShowFilmstripChanged
                    )
                }
            }

            if (showGoal) {
                SectionHeader("Weekly sorting goal")
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    listOf(25, 50, 100, 200).forEach { goal ->
                        FilterChip(
                            selected = settings.weeklyGoal == goal,
                            onClick = { onWeeklyGoalChanged(goal) },
                            label = { Text("$goal photos") },
                            colors = FilterChipDefaults.filterChipColors(
                                selectedContainerColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.2f),
                                selectedLabelColor = MaterialTheme.colorScheme.primary
                            )
                        )
                    }
                }
            }

            if (showPersonalization) {
                if (matches("Personalized ordering", "preference", "learned", "ordering", "reset learned")) {
                    SectionHeader("Personalized ordering (optional)")
                    SettingsSwitchRow(
                        title = "Personalized ordering",
                        subtitle = "Learns from your swipes on this phone only. Used only to order Quick Sprint suggestions. Never changes protection or plans.",
                        checked = settings.preferenceLearningEnabled,
                        onCheckedChange = onPreferenceLearningChanged
                    )
                    if (settings.preferenceLearningEnabled) {
                        Text(
                            text = preferenceSummary.ifBlank { "Not enough swipes yet to learn ordering preferences." },
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Spacer(modifier = Modifier.height(6.dp))
                        OutlinedButton(
                            onClick = onResetLearnedPreferences,
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(14.dp)
                        ) {
                            Text("Reset learned preferences")
                        }
                    }
                }
                if (matches("SIFT Radar", "radar", "new clutter")) {
                    SectionHeader("SIFT Radar")
                    SettingsSwitchRow(
                        title = "SIFT Radar (optional)",
                        subtitle = "Reports new items and likely clutter since your last check. Reports only. Never bins anything.",
                        checked = settings.radarEnabled,
                        onCheckedChange = onRadarEnabledChanged
                    )
                }
            }

            if (showSharing) {
                SectionHeader("Sharing")
                SettingsSwitchRow(
                    title = "Strip GPS & EXIF when sharing",
                    subtitle = "Confirm metadata scrubbing before sharing photos",
                    checked = settings.stripExifOnShare,
                    onCheckedChange = onStripExifChanged
                )
            }

            if (showTheme) {
                SectionHeader("Theme & studio")
                if (matches("Theme skins", "Darkroom", "Film Lab", "Neon Arcade", "Paper Studio", "theme")) {
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        ThemeSkin.values().forEach { skin ->
                            FilterChip(
                                selected = settings.themeSkin == skin,
                                onClick = { onThemeSkinChanged(skin) },
                                label = { Text(themeSkinLabel(skin)) },
                                colors = FilterChipDefaults.filterChipColors(
                                    selectedContainerColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.2f),
                                    selectedLabelColor = MaterialTheme.colorScheme.primary
                                )
                            )
                        }
                    }
                }
                if (settings.themeSkin == ThemeSkin.DARKROOM && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                    if (matches("Material You", "wallpaper", "dynamic")) {
                        SettingsSwitchRow(
                            title = "Material You accents",
                            subtitle = "Blend system wallpaper tones with Darkroom surfaces",
                            checked = settings.useDynamicColor,
                            onCheckedChange = onDynamicColorChanged
                        )
                    }
                }
                if (settings.themeSkin == ThemeSkin.DARKROOM) {
                    if (matches("light mode", "dark", "system", "theme")) {
                        Text(
                            text = "Darkroom light mode",
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(top = 6.dp)
                        )
                        Spacer(modifier = Modifier.height(6.dp))
                        val options = listOf(
                            ThemePreference.DARK to "Dark",
                            ThemePreference.LIGHT to "Light",
                            ThemePreference.SYSTEM to "System"
                        )
                        SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                            options.forEachIndexed { idx, (pref, label) ->
                                SegmentedButton(
                                    selected = settings.themePreference == pref,
                                    onClick = { onThemeChanged(pref) },
                                    shape = SegmentedButtonDefaults.itemShape(index = idx, count = options.size)
                                ) {
                                    Text(label)
                                }
                            }
                        }
                    }
                }
            }

            if (showCorners) {
                SectionHeader("Quick-flick corners (drag up + left/right)")
                if (matches("Quick-flick corners", "corner", "Top-left", "flick", "Off")) {
                    CornerAlbumPickerRow(
                        label = "Top-left corner",
                        selected = settings.quickCornerLeftAlbum,
                        albums = settings.savedAlbums,
                        onSelect = onCornerLeftChanged
                    )
                }
                if (matches("Quick-flick corners", "corner", "Top-right", "flick", "Off")) {
                    Spacer(modifier = Modifier.height(6.dp))
                    CornerAlbumPickerRow(
                        label = "Top-right corner",
                        selected = settings.quickCornerRightAlbum,
                        albums = settings.savedAlbums,
                        onSelect = onCornerRightChanged
                    )
                }
            }

            if (showBackup) {
                SectionHeader("Backup & restore")
                Text(
                    text = "One file with your sorting decisions and settings. Use the system file picker to save or load it. Nothing leaves your phone.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(modifier = Modifier.height(8.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedButton(
                        onClick = onExportBackup,
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier.weight(1f)
                    ) {
                        Text("Export backup")
                    }
                    OutlinedButton(
                        onClick = onImportBackup,
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier.weight(1f)
                    ) {
                        Text("Import backup")
                    }
                }
            }

            Spacer(modifier = Modifier.height(10.dp))
            HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.5f))
            Spacer(modifier = Modifier.height(14.dp))

            OutlinedButton(
                onClick = { confirmReset = true },
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(14.dp)
            ) {
                Text("Reset Kept & Unsure Queue", color = MaterialTheme.colorScheme.error)
            }
        }
    }

    if (confirmReset) {
        AlertDialog(
            onDismissRequest = { confirmReset = false },
            title = { Text("Reset sorting history?") },
            text = {
                Text("Kept, Starred, Maybe, and Staging Bin statuses will be cleared so you can re-triage photos. Already trashed files stay in Phone Trash.")
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        confirmReset = false
                        onResetSortingHistory()
                    }
                ) {
                    Text("Reset", color = MaterialTheme.colorScheme.error, fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                TextButton(onClick = { confirmReset = false }) {
                    Text("Cancel")
                }
            }
        )
    }
}

@Composable
private fun SectionHeader(title: String) {
    Spacer(modifier = Modifier.height(14.dp))
    Text(
        text = title,
        style = MaterialTheme.typography.titleMedium,
        color = MaterialTheme.colorScheme.onSurface
    )
    Spacer(modifier = Modifier.height(4.dp))
}

private fun themeSkinLabel(skin: ThemeSkin): String = when (skin) {
    ThemeSkin.DARKROOM -> "Darkroom"
    ThemeSkin.FILM_LAB -> "Film Lab"
    ThemeSkin.NEON_ARCADE -> "Neon Arcade"
    ThemeSkin.PAPER_STUDIO -> "Paper Studio"
}

@Composable
private fun SettingsSwitchRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(role = Role.Switch) { onCheckedChange(!checked) }
            .padding(vertical = 8.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f).padding(end = 12.dp)) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSurface
            )
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        Switch(checked = checked, onCheckedChange = null)
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun CornerAlbumPickerRow(
    label: String,
    selected: String?,
    albums: List<String>,
    onSelect: (String?) -> Unit
) {
    Column(modifier = Modifier.fillMaxWidth()) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Spacer(modifier = Modifier.height(6.dp))
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            FilterChip(
                selected = selected == null,
                onClick = { onSelect(null) },
                label = { Text("Off") },
                colors = FilterChipDefaults.filterChipColors(
                    selectedContainerColor = MaterialTheme.colorScheme.error.copy(alpha = 0.18f),
                    selectedLabelColor = MaterialTheme.colorScheme.error
                )
            )
            albums.take(6).forEach { album ->
                val isSelected = selected?.equals(album, ignoreCase = true) == true
                FilterChip(
                    selected = isSelected,
                    onClick = { onSelect(album) },
                    label = { Text(album) },
                    colors = FilterChipDefaults.filterChipColors(
                        selectedContainerColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.2f),
                        selectedLabelColor = MaterialTheme.colorScheme.primary
                    )
                )
            }
        }
    }
}
