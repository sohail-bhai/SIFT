package com.sohail.sift.ui.screens

import android.os.Build
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowForward
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.sohail.sift.ui.components.pressScale
import com.sohail.sift.ui.components.staggeredEntrance
import com.sohail.sift.ui.theme.BinCoral
import com.sohail.sift.ui.theme.KeepEmerald
import com.sohail.sift.ui.theme.StarAmber
import kotlinx.coroutines.launch
import kotlin.math.abs

private data class DemoNegative(
    val title: String,
    val detail: String,
    val gradientStart: Color,
    val gradientEnd: Color,
    val accent: Color
)

private val onboardingNegatives = listOf(
    DemoNegative(
        title = "IMG_4821.HEIC",
        detail = "Camera · 4.6 MB · Sharp",
        gradientStart = Color(0xFF1E3A34),
        gradientEnd = Color(0xFF0E1618),
        accent = KeepEmerald
    ),
    DemoNegative(
        title = "Screenshot_Chat.png",
        detail = "Screenshots · 1.4 MB · 14d old",
        gradientStart = Color(0xFF3E2125),
        gradientEnd = Color(0xFF141116),
        accent = BinCoral
    ),
    DemoNegative(
        title = "Sunset_4K.mp4",
        detail = "DCIM · 184 MB · 0:38",
        gradientStart = Color(0xFF3A301A),
        gradientEnd = Color(0xFF141310),
        accent = StarAmber
    )
)

@Composable
fun PermissionOnboardingScreen(
    onRequestAccess: () -> Unit,
    onOpenSettings: () -> Unit,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier
            .fillMaxSize()
            .padding(horizontal = 24.dp, vertical = 20.dp),
        verticalArrangement = Arrangement.SpaceBetween
    ) {
        InteractiveDarkroomDemo(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f)
                .padding(top = 10.dp, bottom = 18.dp)
                .staggeredEntrance(index = 0, key = "onboardingDemo")
        )

        val ctaInteraction = remember { MutableInteractionSource() }
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .staggeredEntrance(index = 1, key = "onboardingCopy")
        ) {
            Text(
                text = "Clear gallery clutter without the stress.",
                style = MaterialTheme.typography.displaySmall,
                color = MaterialTheme.colorScheme.onBackground
            )

            Spacer(modifier = Modifier.height(10.dp))

            Text(
                text = "100% offline · zero internet permission · swipes stage in a review bin before Android Trash.",
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            Spacer(modifier = Modifier.height(22.dp))

            Surface(
                onClick = onRequestAccess,
                interactionSource = ctaInteraction,
                shape = RoundedCornerShape(19.dp),
                color = Color.Transparent,
                shadowElevation = 12.dp,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(58.dp)
                    .pressScale(ctaInteraction, pressedScale = 0.97f)
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(
                            Brush.linearGradient(listOf(MaterialTheme.colorScheme.primary, MaterialTheme.colorScheme.primary))
                        ),
                    contentAlignment = Alignment.Center
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            text = "Allow Photo & Video Access",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onPrimary
                        )
                        Spacer(modifier = Modifier.padding(start = 8.dp))
                        Icon(
                            imageVector = Icons.AutoMirrored.Rounded.ArrowForward,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onPrimary,
                            modifier = Modifier.padding(start = 8.dp)
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(10.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                        "Select full library or individual photos."
                    } else {
                        "Allow access to your photos and videos."
                    },
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.weight(1f)
                )
                TextButton(onClick = onOpenSettings) {
                    Text("App Settings")
                }
            }
        }
    }
}

@Composable
private fun InteractiveDarkroomDemo(modifier: Modifier = Modifier) {
    val scope = rememberCoroutineScope()
    var frontIndex by remember { mutableIntStateOf(0) }
    val offsetX = remember { Animatable(0f) }

    val front = onboardingNegatives[frontIndex % onboardingNegatives.size]
    val back = onboardingNegatives[(frontIndex + 1) % onboardingNegatives.size]
    val stampAlpha = (abs(offsetX.value) / 220f).coerceIn(0f, 1f)
    val isKeepDirection = offsetX.value >= 0f

    Box(
        modifier = modifier,
        contentAlignment = Alignment.Center
    ) {
        // Back stack preview card
        Surface(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 24.dp, vertical = 14.dp)
                .graphicsLayer {
                    scaleX = 0.94f
                    scaleY = 0.94f
                    rotationZ = -3.2f
                },
            shape = RoundedCornerShape(26.dp),
            color = MaterialTheme.colorScheme.surfaceContainerHigh
        ) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(
                        Brush.linearGradient(
                            colors = listOf(back.gradientStart, back.gradientEnd)
                        )
                    )
            )
        }

        // Draggable front sample card
        Surface(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 12.dp, vertical = 4.dp)
                .graphicsLayer {
                    translationX = offsetX.value
                    rotationZ = (offsetX.value / 32f).coerceIn(-12f, 12f)
                }
                .pointerInput(frontIndex) {
                    detectDragGestures(
                        onDragEnd = {
                            scope.launch {
                                if (abs(offsetX.value) > 190f) {
                                    val target = if (offsetX.value > 0f) 900f else -900f
                                    offsetX.animateTo(target, spring(stiffness = Spring.StiffnessMediumLow))
                                    frontIndex = (frontIndex + 1) % onboardingNegatives.size
                                    offsetX.snapTo(0f)
                                } else {
                                    offsetX.animateTo(
                                        0f,
                                        spring(
                                            dampingRatio = Spring.DampingRatioMediumBouncy,
                                            stiffness = Spring.StiffnessMedium
                                        )
                                    )
                                }
                            }
                        },
                        onDragCancel = {
                            scope.launch { offsetX.animateTo(0f) }
                        }
                    ) { change, dragAmount ->
                        change.consume()
                        scope.launch { offsetX.snapTo(offsetX.value + dragAmount.x) }
                    }
                },
            shape = RoundedCornerShape(26.dp),
            color = MaterialTheme.colorScheme.surfaceContainer
        ) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(
                        Brush.verticalGradient(
                            colors = listOf(front.gradientStart, front.gradientEnd)
                        )
                    )
            ) {
                // Subtle camera viewfinder grid aesthetic
                Canvas(modifier = Modifier.fillMaxSize()) {
                    val stroke = 1.dp.toPx()
                    val guideColor = Color.White.copy(alpha = 0.08f)
                    drawLine(
                        color = guideColor,
                        start = Offset(size.width / 3f, 0f),
                        end = Offset(size.width / 3f, size.height),
                        strokeWidth = stroke
                    )
                    drawLine(
                        color = guideColor,
                        start = Offset(size.width * 2f / 3f, 0f),
                        end = Offset(size.width * 2f / 3f, size.height),
                        strokeWidth = stroke
                    )
                    drawLine(
                        color = guideColor,
                        start = Offset(0f, size.height / 3f),
                        end = Offset(size.width, size.height / 3f),
                        strokeWidth = stroke
                    )
                    drawLine(
                        color = guideColor,
                        start = Offset(0f, size.height * 2f / 3f),
                        end = Offset(size.width, size.height * 2f / 3f),
                        strokeWidth = stroke
                    )
                    drawCircle(
                        color = front.accent.copy(alpha = 0.14f),
                        radius = size.minDimension * 0.28f,
                        center = Offset(size.width * 0.52f, size.height * 0.44f)
                    )
                }

                // Dynamic swipe stamp
                if (stampAlpha > 0.06f) {
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = (if (isKeepDirection) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error).copy(alpha = 0.22f),
                        modifier = Modifier
                            .align(if (isKeepDirection) Alignment.TopStart else Alignment.TopEnd)
                            .padding(20.dp)
                            .alpha(stampAlpha)
                    ) {
                        Text(
                            text = if (isKeepDirection) "KEEP" else "BIN",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                            color = if (isKeepDirection) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error,
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 6.dp)
                        )
                    }
                }

                // Film metadata bar at bottom
                Row(
                    modifier = Modifier
                        .align(Alignment.BottomStart)
                        .fillMaxWidth()
                        .background(
                            Brush.verticalGradient(
                                0f to Color.Transparent,
                                1f to Color.Black.copy(alpha = 0.82f)
                            )
                        )
                        .padding(18.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.Bottom
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = front.title,
                            style = MaterialTheme.typography.titleLarge,
                            color = Color.White
                        )
                        Text(
                            text = front.detail,
                            style = MaterialTheme.typography.bodyMedium,
                            color = Color.White.copy(alpha = 0.72f)
                        )
                    }
                    Text(
                        text = "← Bin   Keep →",
                        style = MaterialTheme.typography.labelMedium,
                        color = Color.White.copy(alpha = 0.78f)
                    )
                }
            }
        }
    }
}
