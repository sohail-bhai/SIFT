package com.sohail.sift.ui.components

import androidx.compose.material3.MaterialTheme
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.dp
import kotlin.math.cos
import kotlin.math.sin

/**
 * Animated "All clear" illustration: pulsing check badge with orbiting sparkles.
 */
@Composable
fun AllClearIllustration(
    modifier: Modifier = Modifier,
    tint: Color = MaterialTheme.colorScheme.primary
) {
    val pulse: Float
    val orbit: Float
    val sparkle: Float
    if (isReducedMotionEnabled()) {
        pulse = 1f
        orbit = 0f
        sparkle = 0.8f
    } else {
        val transition = rememberInfiniteTransition(label = "allClearArt")
        val p by transition.animateFloat(
            initialValue = 0.94f,
            targetValue = 1.06f,
            animationSpec = infiniteRepeatable(tween(1_700), RepeatMode.Reverse),
            label = "allClearPulse"
        )
        val o by transition.animateFloat(
            initialValue = 0f,
            targetValue = 360f,
            animationSpec = infiniteRepeatable(tween(7_500, easing = LinearEasing), RepeatMode.Restart),
            label = "allClearOrbit"
        )
        val s by transition.animateFloat(
            initialValue = 0.4f,
            targetValue = 1f,
            animationSpec = infiniteRepeatable(tween(1_150), RepeatMode.Reverse),
            label = "allClearSparkle"
        )
        pulse = p
        orbit = o
        sparkle = s
    }

    Canvas(modifier = modifier.size(132.dp)) {
        val center = Offset(size.width / 2f, size.height / 2f)
        val minDim = size.minDimension
        val radius = minDim * 0.27f

        drawCircle(
            brush = Brush.radialGradient(
                colors = listOf(tint.copy(alpha = 0.28f), Color.Transparent),
                center = center,
                radius = minDim * 0.52f
            ),
            radius = minDim * 0.52f,
            center = center
        )
        drawCircle(
            color = tint.copy(alpha = 0.28f),
            radius = radius * 1.38f,
            center = center,
            style = Stroke(width = 2.5f)
        )
        drawCircle(
            color = tint.copy(alpha = 0.16f),
            radius = radius * pulse,
            center = center
        )
        drawCircle(
            color = tint,
            radius = radius * 0.92f,
            center = center,
            style = Stroke(width = 5f)
        )

        val check = Path().apply {
            moveTo(center.x - radius * 0.42f, center.y + radius * 0.02f)
            lineTo(center.x - radius * 0.10f, center.y + radius * 0.34f)
            lineTo(center.x + radius * 0.48f, center.y - radius * 0.30f)
        }
        drawPath(
            path = check,
            color = tint,
            style = Stroke(width = 7f, cap = StrokeCap.Round, join = StrokeJoin.Round)
        )

        for (i in 0..3) {
            val angle = Math.toRadians((orbit + i * 90f).toDouble())
            val point = Offset(
                x = center.x + cos(angle).toFloat() * radius * 1.38f,
                y = center.y + sin(angle).toFloat() * radius * 1.38f
            )
            drawCircle(
                color = tint.copy(alpha = 0.8f),
                radius = 4.2f * pulse * sparkle,
                center = point
            )
        }
    }
}

/**
 * Animated empty-bin illustration: gentle bobbing lid, breathing bin outline, drifting dust motes.
 */
@Composable
fun EmptyTrashIllustration(
    modifier: Modifier = Modifier,
    tint: Color = MaterialTheme.colorScheme.primary
) {
    val bob: Float
    val floatA: Float
    val floatB: Float
    if (isReducedMotionEnabled()) {
        bob = 0f
        floatA = 0.6f
        floatB = 0.6f
    } else {
        val transition = rememberInfiniteTransition(label = "emptyBinArt")
        val b by transition.animateFloat(
            initialValue = 0f,
            targetValue = 1f,
            animationSpec = infiniteRepeatable(tween(1_900), RepeatMode.Reverse),
            label = "binBob"
        )
        val fa by transition.animateFloat(
            initialValue = 0.25f,
            targetValue = 1f,
            animationSpec = infiniteRepeatable(tween(2_400), RepeatMode.Reverse),
            label = "binFloatA"
        )
        val fb by transition.animateFloat(
            initialValue = 0.9f,
            targetValue = 0.3f,
            animationSpec = infiniteRepeatable(tween(2_800), RepeatMode.Reverse),
            label = "binFloatB"
        )
        bob = b
        floatA = fa
        floatB = fb
    }

    Canvas(modifier = modifier.size(132.dp)) {
        val w = size.width
        val h = size.height
        val centerX = w / 2f
        val lift = bob * 4f

        drawCircle(
            brush = Brush.radialGradient(
                colors = listOf(tint.copy(alpha = 0.20f), Color.Transparent),
                center = Offset(centerX, h * 0.52f),
                radius = w * 0.48f
            ),
            radius = w * 0.48f,
            center = Offset(centerX, h * 0.52f)
        )

        val bodyTop = h * 0.37f + lift
        val bodyWidth = w * 0.38f
        val bodyHeight = h * 0.36f
        val bodyRect = Rect(
            left = centerX - bodyWidth / 2f,
            top = bodyTop,
            right = centerX + bodyWidth / 2f,
            bottom = bodyTop + bodyHeight
        )
        drawRoundRect(
            color = tint.copy(alpha = 0.14f),
            topLeft = bodyRect.topLeft,
            size = Size(bodyRect.width, bodyRect.height),
            cornerRadius = CornerRadius(14f, 14f)
        )
        drawRoundRect(
            color = tint,
            topLeft = bodyRect.topLeft,
            size = Size(bodyRect.width, bodyRect.height),
            cornerRadius = CornerRadius(14f, 14f),
            style = Stroke(width = 4f)
        )

        val lidY = bodyTop - 7f - bob * 4f
        drawLine(
            color = tint,
            start = Offset(centerX - w * 0.25f, lidY),
            end = Offset(centerX + w * 0.25f, lidY),
            strokeWidth = 6f,
            cap = StrokeCap.Round
        )
        drawLine(
            color = tint,
            start = Offset(centerX - w * 0.07f, lidY - 7f),
            end = Offset(centerX + w * 0.07f, lidY - 7f),
            strokeWidth = 5f,
            cap = StrokeCap.Round
        )

        // Vertical grooves inside the bin
        val grooveTop = bodyTop + bodyHeight * 0.22f
        val grooveBottom = bodyTop + bodyHeight * 0.78f
        for (offset in listOf(-0.10f, 0f, 0.10f)) {
            val x = centerX + bodyWidth * offset
            drawLine(
                color = tint.copy(alpha = 0.55f),
                start = Offset(x, grooveTop),
                end = Offset(x, grooveBottom),
                strokeWidth = 3f,
                cap = StrokeCap.Round
            )
        }

        // Drifting dust motes above the empty bin
        drawCircle(
            color = tint.copy(alpha = 0.35f + 0.45f * floatA),
            radius = 4.5f,
            center = Offset(centerX - w * 0.17f, h * 0.20f - floatA * 6f)
        )
        drawCircle(
            color = tint.copy(alpha = 0.30f + 0.40f * floatB),
            radius = 3.5f,
            center = Offset(centerX + w * 0.15f, h * 0.16f - floatB * 5f)
        )
        drawCircle(
            color = tint.copy(alpha = 0.30f + 0.35f * floatA),
            radius = 2.8f,
            center = Offset(centerX + w * 0.02f, h * 0.10f - floatB * 4f)
        )
    }
}
