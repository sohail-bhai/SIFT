package com.sohail.sift.ui.theme

import android.app.Activity
import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.core.view.WindowCompat
import com.sohail.sift.data.model.ThemePreference
import com.sohail.sift.data.model.ThemeSkin

private val SiftDarkScheme = darkColorScheme(
    primary = KeepEmerald,
    onPrimary = Color(0xFF062617),
    primaryContainer = KeepEmeraldContainer,
    onPrimaryContainer = Color(0xFF9DF5C6),
    secondary = MaybeSlate,
    onSecondary = Color(0xFF0E1525),
    secondaryContainer = MaybeSlateContainer,
    onSecondaryContainer = Color(0xFFD2DDF7),
    tertiary = StarAmber,
    onTertiary = Color(0xFF281800),
    tertiaryContainer = StarAmberContainer,
    onTertiaryContainer = Color(0xFFFFE0A6),
    error = BinCoral,
    onError = Color(0xFF330609),
    errorContainer = BinCoralContainer,
    onErrorContainer = Color(0xFFFFD6D7),
    background = CanvasObsidian,
    onBackground = InkPrimaryDark,
    surface = SurfaceElevatedDark,
    onSurface = InkPrimaryDark,
    surfaceVariant = SurfaceTonalDark,
    onSurfaceVariant = InkMutedDark,
    surfaceContainerLow = Color(0xFF0E1015),
    surfaceContainer = SurfaceElevatedDark,
    surfaceContainerHigh = SurfaceTonalDark,
    outline = OutlineDark
)

private val SiftLightScheme = lightColorScheme(
    primary = Color(0xFF159B5E),
    onPrimary = Color.White,
    primaryContainer = Color(0xFFD6F7E5),
    onPrimaryContainer = Color(0xFF06321D),
    secondary = Color(0xFF4B6294),
    onSecondary = Color.White,
    secondaryContainer = Color(0xFFE1E8F7),
    onSecondaryContainer = Color(0xFF152039),
    tertiary = Color(0xFFD18508),
    onTertiary = Color.White,
    tertiaryContainer = Color(0xFFFFECC9),
    onTertiaryContainer = Color(0xFF3A2100),
    error = Color(0xFFE03E44),
    onError = Color.White,
    errorContainer = Color(0xFFFFE1E2),
    onErrorContainer = Color(0xFF470B0E),
    background = CanvasStudioLight,
    onBackground = InkPrimaryLight,
    surface = SurfaceElevatedLight,
    onSurface = InkPrimaryLight,
    surfaceVariant = SurfaceTonalLight,
    onSurfaceVariant = InkMutedLight,
    surfaceContainerLow = Color(0xFFF3F1EB),
    surfaceContainer = SurfaceElevatedLight,
    surfaceContainerHigh = SurfaceTonalLight,
    outline = OutlineLight
)

// Film Lab: warm darkroom amber, sepia shadows, cream highlights.
private val FilmLabScheme = darkColorScheme(
    primary = Color(0xFFFFB347),
    onPrimary = Color(0xFF2B1700),
    primaryContainer = Color(0xFF4A2C0B),
    onPrimaryContainer = Color(0xFFFFE0B2),
    secondary = Color(0xFFC7A37A),
    onSecondary = Color(0xFF2A1A0A),
    secondaryContainer = Color(0xFF3A2A1A),
    onSecondaryContainer = Color(0xFFF2DEC6),
    tertiary = Color(0xFFE07A5F),
    onTertiary = Color(0xFF2E0E07),
    tertiaryContainer = Color(0xFF4A2118),
    onTertiaryContainer = Color(0xFFFFD7CC),
    error = Color(0xFFFF6B6B),
    onError = Color(0xFF330808),
    errorContainer = Color(0xFF421A1A),
    onErrorContainer = Color(0xFFFFD6D6),
    background = Color(0xFF14100C),
    onBackground = Color(0xFFF5EBDD),
    surface = Color(0xFF1C1611),
    onSurface = Color(0xFFF5EBDD),
    surfaceVariant = Color(0xFF272019),
    onSurfaceVariant = Color(0xFFB8A48C),
    surfaceContainerLow = Color(0xFF18130E),
    surfaceContainer = Color(0xFF1C1611),
    surfaceContainerHigh = Color(0xFF272019),
    outline = Color(0xFF3A2F24)
)

// Neon Arcade: deep midnight violet, electric cyan, hot magenta.
private val NeonArcadeScheme = darkColorScheme(
    primary = Color(0xFF22E3FF),
    onPrimary = Color(0xFF031A20),
    primaryContainer = Color(0xFF0B3440),
    onPrimaryContainer = Color(0xFFB6F5FF),
    secondary = Color(0xFFFF4FD8),
    onSecondary = Color(0xFF2A0522),
    secondaryContainer = Color(0xFF3D1036),
    onSecondaryContainer = Color(0xFFFFD6F6),
    tertiary = Color(0xFFB48CFF),
    onTertiary = Color(0xFF1B0A3A),
    tertiaryContainer = Color(0xFF2A1A4F),
    onTertiaryContainer = Color(0xFFE6DBFF),
    error = Color(0xFFFF5A7A),
    onError = Color(0xFF33050D),
    errorContainer = Color(0xFF45101D),
    onErrorContainer = Color(0xFFFFD6DE),
    background = Color(0xFF090615),
    onBackground = Color(0xFFF1ECFF),
    surface = Color(0xFF120D24),
    onSurface = Color(0xFFF1ECFF),
    surfaceVariant = Color(0xFF1B1433),
    onSurfaceVariant = Color(0xFFA79BC9),
    surfaceContainerLow = Color(0xFF0D091B),
    surfaceContainer = Color(0xFF120D24),
    surfaceContainerHigh = Color(0xFF1B1433),
    outline = Color(0xFF2C2250)
)

// Paper Studio: warm paper, ink typography, teal accent.
private val PaperStudioScheme = lightColorScheme(
    primary = Color(0xFF0F7C78),
    onPrimary = Color.White,
    primaryContainer = Color(0xFFD2F3F0),
    onPrimaryContainer = Color(0xFF052C2A),
    secondary = Color(0xFFB45F3A),
    onSecondary = Color.White,
    secondaryContainer = Color(0xFFF7E1D7),
    onSecondaryContainer = Color(0xFF3A1A0C),
    tertiary = Color(0xFFB8860B),
    onTertiary = Color.White,
    tertiaryContainer = Color(0xFFF8EBC8),
    onTertiaryContainer = Color(0xFF3A2A00),
    error = Color(0xFFC0392B),
    onError = Color.White,
    errorContainer = Color(0xFFF9DDD9),
    onErrorContainer = Color(0xFF450F09),
    background = Color(0xFFF5EFE2),
    onBackground = Color(0xFF221D15),
    surface = Color(0xFFFFFBF2),
    onSurface = Color(0xFF221D15),
    surfaceVariant = Color(0xFFECE4D3),
    onSurfaceVariant = Color(0xFF6A5F4D),
    surfaceContainerLow = Color(0xFFF0E9DB),
    surfaceContainer = Color(0xFFFFFBF2),
    surfaceContainerHigh = Color(0xFFECE4D3),
    outline = Color(0xFFD5CBB7)
)

@Composable
fun SiftTheme(
    preference: ThemePreference = ThemePreference.DARK,
    useDynamicColor: Boolean = false,
    skin: ThemeSkin = ThemeSkin.DARKROOM,
    content: @Composable () -> Unit
) {
    val darkTheme = when (skin) {
        ThemeSkin.FILM_LAB, ThemeSkin.NEON_ARCADE -> true
        ThemeSkin.PAPER_STUDIO -> false
        ThemeSkin.DARKROOM -> when (preference) {
            ThemePreference.DARK -> true
            ThemePreference.LIGHT -> false
            ThemePreference.SYSTEM -> isSystemInDarkTheme()
        }
    }

    val context = LocalContext.current
    val colorScheme = when {
        skin == ThemeSkin.DARKROOM && useDynamicColor && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S -> {
            if (darkTheme) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
        }
        skin == ThemeSkin.FILM_LAB -> FilmLabScheme
        skin == ThemeSkin.NEON_ARCADE -> NeonArcadeScheme
        skin == ThemeSkin.PAPER_STUDIO -> PaperStudioScheme
        darkTheme -> SiftDarkScheme
        else -> SiftLightScheme
    }

    val view = LocalView.current
    if (!view.isInEditMode) {
        SideEffect {
            val window = (view.context as? Activity)?.window ?: return@SideEffect
            WindowCompat.getInsetsController(window, view).isAppearanceLightStatusBars = !darkTheme
            WindowCompat.getInsetsController(window, view).isAppearanceLightNavigationBars = !darkTheme
        }
    }

    MaterialTheme(
        colorScheme = colorScheme,
        typography = SiftTypography,
        content = content
    )
}
