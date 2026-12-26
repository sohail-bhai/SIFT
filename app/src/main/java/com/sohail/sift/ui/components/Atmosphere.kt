package com.sohail.sift.ui.components

import android.provider.Settings
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp

/**
 * True when the user has turned off system animations.
 */
@Composable
fun isReducedMotionEnabled(): Boolean {
    val context = LocalContext.current
    return remember(context) {
        runCatching {
            Settings.Global.getFloat(
                context.contentResolver,
                Settings.Global.ANIMATOR_DURATION_SCALE,
                1f
            ) == 0f
        }.getOrDefault(false)
    }
}

/**
 * Slow drifting ambient glow behind the whole app. Adds depth without distracting from photos.
 */
@Composable
fun AmbientBackdrop(
    modifier: Modifier = Modifier,
    primaryGlow: Color = MaterialTheme.colorScheme.primary,
    secondaryGlow: Color = MaterialTheme.colorScheme.primary,
    accentGlow: Color = MaterialTheme.colorScheme.tertiary
) {
    val baseColor = MaterialTheme.colorScheme.background
    val dark = baseColor.luminance() < 0.5f
    val driftA: Float
    val driftB: Float
    val pulse: Float
    if (isReducedMotionEnabled()) {
        driftA = 0.5f
        driftB = 0.5f
        pulse = 1f
    } else {
        val transition = rememberInfiniteTransition(label = "ambientBackdrop")
        val a by transition.animateFloat(
            initialValue = 0f,
            targetValue = 1f,
            animationSpec = infiniteRepeatable(tween(16_000, easing = LinearEasing), RepeatMode.Reverse),
            label = "driftA"
        )
        val b by transition.animateFloat(
            initialValue = 0f,
            targetValue = 1f,
            animationSpec = infiniteRepeatable(tween(21_000, easing = LinearEasing), RepeatMode.Reverse),
            label = "driftB"
        )
        val p by transition.animateFloat(
            initialValue = 0.82f,
            targetValue = 1.08f,
            animationSpec = infiniteRepeatable(tween(9_000, easing = FastOutSlowInEasing), RepeatMode.Reverse),
            label = "pulse"
        )
        driftA = a
        driftB = b
        pulse = p
    }

    val baseAlpha = if (dark) 0.15f else 0.10f

    Canvas(modifier = modifier.fillMaxSize()) {
        val w = size.width
        val h = size.height

        drawRect(brush = Brush.linearGradient(listOf(baseColor, baseColor)))

        // Top-left emerald aurora
        val topCenter = Offset(w * (0.1f + 0.22f * driftA), h * (0.04f + 0.06f * driftB))
        val topRadius = w * 0.95f * pulse
        drawCircle(
            brush = Brush.radialGradient(
                colors = listOf(primaryGlow.copy(alpha = baseAlpha), Color.Transparent),
                center = topCenter,
                radius = topRadius
            ),
            radius = topRadius,
            center = topCenter
        )

        // Right-middle teal bloom
        val sideCenter = Offset(w * (1.05f - 0.28f * driftB), h * (0.32f + 0.12f * driftA))
        val sideRadius = w * 0.85f * pulse
        drawCircle(
            brush = Brush.radialGradient(
                colors = listOf(secondaryGlow.copy(alpha = baseAlpha * 0.72f), Color.Transparent),
                center = sideCenter,
                radius = sideRadius
            ),
            radius = sideRadius,
            center = sideCenter
        )

        // Bottom amber warmth
        val bottomCenter = Offset(w * (0.25f + 0.5f * driftA), h * 1.06f)
        val bottomRadius = w * 0.9f
        drawCircle(
            brush = Brush.radialGradient(
                colors = listOf(accentGlow.copy(alpha = baseAlpha * 0.42f), Color.Transparent),
                center = bottomCenter,
                radius = bottomRadius
            ),
            radius = bottomRadius,
            center = bottomCenter
        )
    }
}

/**
 * Springy press feedback for cards, tiles, and buttons.
 */
@Composable
fun Modifier.pressScale(
    interactionSource: MutableInteractionSource,
    pressedScale: Float = 0.96f
): Modifier {
    val pressed by interactionSource.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (pressed) pressedScale else 1f,
        animationSpec = spring(dampingRatio = 0.42f, stiffness = 620f),
        label = "pressScale"
    )
    return this.graphicsLayer {
        scaleX = scale
        scaleY = scale
    }
}

/**
 * Staggered fade + rise entry used to choreograph lists and cards on first draw.
 */
@Composable
fun Modifier.staggeredEntrance(
    index: Int = 0,
    key: Any? = null,
    durationMs: Int = 420
): Modifier {
    val progress = remember(key) { Animatable(0f) }
    LaunchedEffect(key) {
        progress.snapTo(0f)
        progress.animateTo(
            targetValue = 1f,
            animationSpec = tween(
                durationMillis = durationMs,
                delayMillis = (index.coerceIn(0, 8)) * 42,
                easing = FastOutSlowInEasing
            )
        )
    }
    return this.graphicsLayer {
        val p = progress.value
        alpha = p
        translationY = (1f - p) * 34.dp.toPx()
        scaleX = 0.965f + 0.035f * p
        scaleY = 0.965f + 0.035f * p
    }
}
