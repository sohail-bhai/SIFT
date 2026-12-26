package com.sohail.sift.ui.components

import android.view.ViewGroup
import androidx.annotation.OptIn
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.VolumeOff
import androidx.compose.material.icons.automirrored.rounded.VolumeUp
import androidx.compose.material.icons.rounded.CreateNewFolder
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.ZoomIn
import androidx.compose.material.icons.rounded.ZoomOut
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.net.toUri
import androidx.media3.common.MediaItem as ExoMediaItem
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import coil3.compose.AsyncImage
import coil3.request.ImageRequest
import coil3.request.crossfade
import com.sohail.sift.data.analysis.MissionClassifier
import com.sohail.sift.data.model.MediaInsight
import com.sohail.sift.data.model.MediaItem
import com.sohail.sift.data.model.ScreenshotCategory
import com.sohail.sift.data.model.TriageDecision
import com.sohail.sift.domain.Formatters
import com.sohail.sift.domain.SwipeGestureMath
import com.sohail.sift.domain.SwipeOutcome
import kotlinx.coroutines.launch
import kotlin.math.abs

data class ProgrammaticSwipeRequest(
    val mediaId: Long,
    val decision: TriageDecision,
    val nonce: Int
)

@Composable
fun SwipeablePhotoCard(
    item: MediaItem,
    insight: MediaInsight?,
    isTopCard: Boolean,
    stackIndex: Int,
    swapLeftRight: Boolean,
    hapticsEnabled: Boolean,
    autoplayVideos: Boolean,
    programmaticRequest: ProgrammaticSwipeRequest?,
    onSwiped: (TriageDecision) -> Unit,
    onInspectDetails: () -> Unit,
    modifier: Modifier = Modifier,
    swipeSoundsEnabled: Boolean = false,
    onShare: (() -> Unit)? = null,
    onSaveToAlbum: (() -> Unit)? = null,
    cornerLeftAlbum: String? = null,
    cornerRightAlbum: String? = null,
    cornerLeftCoverUri: String? = null,
    cornerRightCoverUri: String? = null,
    onFlickToCornerAlbum: ((String) -> Unit)? = null,
    resetNonce: Int = 0,
    interactionEnabled: Boolean = true
) {
    val context = LocalContext.current
    val haptic = LocalHapticFeedback.current
    val scope = rememberCoroutineScope()
    val density = LocalDensity.current

    val offsetX = remember(item.id) { Animatable(0f) }
    val offsetY = remember(item.id) { Animatable(0f) }
    var cardSize by remember { mutableStateOf(IntSize(1080, 1440)) }
    var zoomScale by remember(item.id) { mutableFloatStateOf(1f) }
    var panX by remember(item.id) { mutableFloatStateOf(0f) }
    var panY by remember(item.id) { mutableFloatStateOf(0f) }
    var crossedThreshold by remember(item.id) { mutableStateOf(false) }

    // Bring the card back if a flick-to-album save failed and the deck did not advance.
    LaunchedEffect(resetNonce) {
        if (resetNonce > 0) {
            launch {
                offsetX.animateTo(
                    0f,
                    spring(dampingRatio = Spring.DampingRatioMediumBouncy, stiffness = Spring.StiffnessMedium)
                )
            }
            launch {
                offsetY.animateTo(
                    0f,
                    spring(dampingRatio = Spring.DampingRatioMediumBouncy, stiffness = Spring.StiffnessMedium)
                )
            }
        }
    }

    val swipeThresholdPx = with(density) { 92.dp.toPx() }
    val verticalThresholdPx = with(density) { 92.dp.toPx() }
    val flickVelocityThresholdPx = 850f
    val minFlickDistancePx = with(density) { 42.dp.toPx() }

    val rightDecision = if (swapLeftRight) TriageDecision.STAGED_BIN else TriageDecision.KEPT
    val leftDecision = if (swapLeftRight) TriageDecision.KEPT else TriageDecision.STAGED_BIN

    suspend fun animateCommitOutcome(outcome: SwipeOutcome) {
        val (targetX, targetY) = when (outcome) {
            is SwipeOutcome.QuickAlbum -> {
                val x = if (outcome.isLeftCorner) -cardSize.width * 1.35f else cardSize.width * 1.35f
                x to (-cardSize.height * 1.25f)
            }
            is SwipeOutcome.Decision -> when (outcome.decision) {
                rightDecision -> (cardSize.width * 1.45f) to (offsetY.value * 1.2f)
                leftDecision -> (-cardSize.width * 1.45f) to (offsetY.value * 1.2f)
                TriageDecision.FAVORITE -> 0f to (-cardSize.height * 1.35f)
                else -> 0f to (cardSize.height * 1.35f)
            }
        }
        coroutineScopeLaunchPair(
            onX = { offsetX.animateTo(targetX, tween(durationMillis = 210)) },
            onY = { offsetY.animateTo(targetY, tween(durationMillis = 210)) }
        )
        when (outcome) {
            is SwipeOutcome.Decision -> {
                SiftHaptics.perform(context, outcome.decision, hapticsEnabled)
                SiftSounds.play(context, outcome.decision, swipeSoundsEnabled)
                onSwiped(outcome.decision)
            }
            is SwipeOutcome.QuickAlbum -> {
                SiftHaptics.perform(context, TriageDecision.KEPT, hapticsEnabled, quickAlbum = true)
                SiftSounds.play(context, TriageDecision.KEPT, swipeSoundsEnabled, quickAlbum = true)
                val handler = onFlickToCornerAlbum
                if (handler != null) {
                    handler(outcome.albumName)
                } else {
                    onSwiped(TriageDecision.KEPT)
                }
            }
        }
    }

    LaunchedEffect(programmaticRequest?.nonce, isTopCard, item.id, interactionEnabled) {
        if (interactionEnabled && isTopCard && programmaticRequest != null && programmaticRequest.mediaId == item.id) {
            animateCommitOutcome(SwipeOutcome.Decision(programmaticRequest.decision))
        }
    }

    val effectiveLeftCorner = if (onFlickToCornerAlbum != null) cornerLeftAlbum else null
    val effectiveRightCorner = if (onFlickToCornerAlbum != null) cornerRightAlbum else null

    // Determine dominant swipe direction or corner-pocket folder match
    val dx = offsetX.value
    val dy = offsetY.value
    val activeOutcome = SwipeGestureMath.previewOutcome(
        dx = dx,
        dy = dy,
        horizontalThresholdPx = swipeThresholdPx,
        verticalThresholdPx = verticalThresholdPx,
        swapLeftRight = swapLeftRight,
        cornerLeftAlbum = effectiveLeftCorner,
        cornerRightAlbum = effectiveRightCorner
    )
    val isHorizontalDominant = abs(dx) >= abs(dy) * 0.9f

    // Light tick the first time a corner album target lights up.
    val leftCornerLit = isTopCard && (activeOutcome as? SwipeOutcome.QuickAlbum)?.isLeftCorner == true
    val rightCornerLit = isTopCard && (activeOutcome as? SwipeOutcome.QuickAlbum)?.isLeftCorner == false
    var cornerTargetLit by remember(item.id) { mutableStateOf(false) }
    LaunchedEffect(leftCornerLit, rightCornerLit) {
        val anyLit = leftCornerLit || rightCornerLit
        if (anyLit && !cornerTargetLit) {
            SiftHaptics.tick(context, hapticsEnabled)
        }
        cornerTargetLit = anyLit
    }

    val dragFraction = when (activeOutcome) {
        is SwipeOutcome.QuickAlbum -> (maxOf(abs(dx), abs(dy)) / swipeThresholdPx).coerceIn(0f, 1f)
        else -> if (isHorizontalDominant) {
            (abs(dx) / swipeThresholdPx).coerceIn(0f, 1f)
        } else {
            (abs(dy) / verticalThresholdPx).coerceIn(0f, 1f)
        }
    }

    val stampColor = when (activeOutcome) {
        is SwipeOutcome.QuickAlbum -> MaterialTheme.colorScheme.primary
        is SwipeOutcome.Decision -> when (activeOutcome.decision) {
            TriageDecision.KEPT -> MaterialTheme.colorScheme.primary
            TriageDecision.STAGED_BIN -> MaterialTheme.colorScheme.error
            TriageDecision.FAVORITE -> MaterialTheme.colorScheme.tertiary
            TriageDecision.MAYBE -> MaterialTheme.colorScheme.secondary
            TriageDecision.COMMITTED_TRASH -> MaterialTheme.colorScheme.error
        }
        null -> Color.Transparent
    }

    val targetScale = when (stackIndex) {
        0 -> 1f
        1 -> 0.93f
        2 -> 0.86f
        else -> 0.79f
    }
    val targetTranslateY = with(density) {
        when (stackIndex) {
            0 -> 0.dp
            1 -> 24.dp
            2 -> 52.dp
            else -> 80.dp
        }.toPx()
    }
    val targetRotation = when (stackIndex) {
        0 -> 0f
        1 -> 2.5f
        2 -> -3f
        else -> 4f
    }
    val baseScale by animateFloatAsState(
        targetValue = targetScale,
        animationSpec = spring(dampingRatio = 0.7f, stiffness = 260f),
        label = "stackScale"
    )
    val stackTranslateY by animateFloatAsState(
        targetValue = targetTranslateY,
        animationSpec = spring(dampingRatio = 0.7f, stiffness = 260f),
        label = "stackTranslateY"
    )
    val stackRotation by animateFloatAsState(
        targetValue = targetRotation,
        animationSpec = spring(dampingRatio = 0.7f, stiffness = 260f),
        label = "stackRotation"
    )
    val stackShadowElevation = when (stackIndex) {
        0 -> if (isTopCard) 18.dp else 12.dp
        1 -> 10.dp
        2 -> 7.dp
        else -> 4.dp
    }
    val stackDim = when (stackIndex) {
        0 -> 0f
        1 -> 0.08f
        2 -> 0.16f
        else -> 0.24f
    }

    val smartTag = remember(item.id, insight) {
        when (insight?.screenshotCategory) {
            ScreenshotCategory.OTP_CODE -> "Temporary OTP"
            ScreenshotCategory.PAYMENT_RECEIPT -> "Payment receipt"
            ScreenshotCategory.MEME_QUOTE -> "Meme / Quote"
            ScreenshotCategory.NOTES_DOC -> "Notes / Doc"
            else -> when {
                MissionClassifier.isScreenshot(item) -> "Screenshot"
                MissionClassifier.isBlurryOrDark(item, insight) -> {
                    if ((insight?.meanBrightness ?: 128.0) < 14.0) "Pocket Dark" else "Likely Blurry"
                }
                MissionClassifier.isChatOrDownload(item) -> "Chat / Saved"
                MissionClassifier.isHeavyFile(item) -> "Large File"
                else -> null
            }
        }
    }

    val dragModifier = if (isTopCard && interactionEnabled) {
        Modifier
            .pointerInput(item.id) {
                detectTapGestures(
                    onDoubleTap = {
                        if (zoomScale > 1.05f) {
                            zoomScale = 1f
                            panX = 0f
                            panY = 0f
                        } else {
                            zoomScale = 2.4f
                        }
                    }
                )
            }
            .pointerInput(item.id, swapLeftRight, hapticsEnabled, effectiveLeftCorner, effectiveRightCorner) {
                val velocityTracker = VelocityTracker()
                detectDragGestures(
                    onDragStart = {
                        velocityTracker.resetTracking()
                    },
                    onDragEnd = {
                        if (zoomScale > 1.05f) return@detectDragGestures
                        crossedThreshold = false
                        val vel = velocityTracker.calculateVelocity()
                        val committedOutcome = SwipeGestureMath.resolveCommitOutcome(
                            dx = offsetX.value,
                            dy = offsetY.value,
                            vx = vel.x,
                            vy = vel.y,
                            horizontalThresholdPx = swipeThresholdPx,
                            verticalThresholdPx = verticalThresholdPx,
                            flickVelocityPx = flickVelocityThresholdPx,
                            minFlickDistancePx = minFlickDistancePx,
                            swapLeftRight = swapLeftRight,
                            cornerLeftAlbum = effectiveLeftCorner,
                            cornerRightAlbum = effectiveRightCorner
                        )
                        scope.launch {
                            if (committedOutcome != null) {
                                animateCommitOutcome(committedOutcome)
                            } else {
                                launch {
                                    offsetX.animateTo(
                                        0f,
                                        spring(
                                            dampingRatio = Spring.DampingRatioMediumBouncy,
                                            stiffness = Spring.StiffnessMedium
                                        )
                                    )
                                }
                                launch {
                                    offsetY.animateTo(
                                        0f,
                                        spring(
                                            dampingRatio = Spring.DampingRatioMediumBouncy,
                                            stiffness = Spring.StiffnessMedium
                                        )
                                    )
                                }
                            }
                        }
                    },
                    onDragCancel = {
                        crossedThreshold = false
                        scope.launch {
                            launch { offsetX.animateTo(0f, spring()) }
                            launch { offsetY.animateTo(0f, spring()) }
                        }
                    },
                    onDrag = { change, dragAmount ->
                        change.consume()
                        if (zoomScale > 1.05f) {
                            val maxPanX = (cardSize.width * (zoomScale - 1f)) / 2f
                            val maxPanY = (cardSize.height * (zoomScale - 1f)) / 2f
                            panX = (panX + dragAmount.x).coerceIn(-maxPanX, maxPanX)
                            panY = (panY + dragAmount.y).coerceIn(-maxPanY, maxPanY)
                            return@detectDragGestures
                        }
                        scope.launch {
                            val nextX = offsetX.value + dragAmount.x
                            val nextY = offsetY.value + dragAmount.y
                            velocityTracker.addPosition(change.uptimeMillis, Offset(nextX, nextY))
                            offsetX.snapTo(nextX)
                            offsetY.snapTo(nextY)
                            val pastThreshold = abs(offsetX.value) > swipeThresholdPx || abs(offsetY.value) > verticalThresholdPx
                            if (pastThreshold && !crossedThreshold) {
                                crossedThreshold = true
                                if (hapticsEnabled) {
                                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                }
                            } else if (!pastThreshold) {
                                crossedThreshold = false
                            }
                        }
                    }
                )
            }
    } else {
        Modifier
    }

    Surface(
        modifier = modifier
            .onSizeChanged { cardSize = it }
            .graphicsLayer {
                translationX = if (isTopCard) offsetX.value else 0f
                translationY = if (isTopCard) offsetY.value else stackTranslateY
                rotationZ = if (isTopCard) (offsetX.value / 42f).coerceIn(-12f, 12f) else stackRotation
                scaleX = baseScale
                scaleY = baseScale
            }
            .then(dragModifier),
        shape = RoundedCornerShape(30.dp),
        color = Color(0xFF12151B),
        shadowElevation = stackShadowElevation,
        border = BorderStroke(
            width = if (dragFraction > 0.08f) 2.5.dp else 1.dp,
            brush = if (dragFraction > 0.08f && activeOutcome != null) {
                Brush.linearGradient(
                    listOf(
                        stampColor.copy(alpha = (0.35f + dragFraction * 0.65f).coerceIn(0f, 1f)),
                        stampColor.copy(alpha = (0.12f + dragFraction * 0.35f).coerceIn(0f, 1f))
                    )
                )
            } else {
                Brush.linearGradient(
                    listOf(
                        Color.White.copy(alpha = 0.16f),
                        Color.White.copy(alpha = 0.04f),
                        MaterialTheme.colorScheme.primary.copy(alpha = 0.10f)
                    )
                )
            }
        )
    ) {
        Box(modifier = Modifier.fillMaxSize()) {
            // Media surface (zoomable photo or inline ExoPlayer video)
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .graphicsLayer {
                        scaleX = zoomScale
                        scaleY = zoomScale
                        translationX = panX
                        translationY = panY
                    }
            ) {
                AsyncImage(
                    model = ImageRequest.Builder(context)
                        .data(item.uriString)
                        .crossfade(180)
                        .build(),
                    contentDescription = if (isTopCard) item.displayName else null,
                    contentScale = ContentScale.Fit,
                    modifier = Modifier.fillMaxSize()
                )

                if (item.isVideo && isTopCard) {
                    InlineVideoOverlay(
                        uriString = item.uriString,
                        autoplay = autoplayVideos,
                        durationMs = item.durationMs
                    )
                }
            }

            if (!isTopCard && stackDim > 0f) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(Color.Black.copy(alpha = stackDim))
                )
            }

            // Bottom subtle dark vignette for legibility + glossy top edge
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(
                        Brush.verticalGradient(
                            0.0f to Color.Black.copy(alpha = 0.46f),
                            0.18f to Color.Transparent,
                            0.70f to Color.Transparent,
                            1.0f to Color.Black.copy(alpha = 0.74f)
                        )
                    )
            )
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(1.dp)
                    .background(
                        Brush.horizontalGradient(
                            listOf(
                                Color.Transparent,
                                Color.White.copy(alpha = 0.35f),
                                Color.Transparent
                            )
                        )
                    )
            )
            if (isTopCard && activeOutcome != null && dragFraction > 0.02f) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(
                            Brush.radialGradient(
                                colors = listOf(
                                    stampColor.copy(alpha = 0.16f * dragFraction),
                                    Color.Transparent
                                ),
                                radius = cardSize.width * 0.9f
                            )
                        )
                )
            }

            // Top card chips: smart category clue + zoom button
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .align(Alignment.TopCenter)
                    .padding(14.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (smartTag != null) {
                        Surface(
                            shape = RoundedCornerShape(99.dp),
                            color = Color.Black.copy(alpha = 0.58f),
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.tertiary.copy(alpha = 0.5f))
                        ) {
                            Text(
                                text = smartTag,
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.tertiary,
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp)
                            )
                        }
                    }
                    Surface(
                        shape = RoundedCornerShape(99.dp),
                        color = Color.Black.copy(alpha = 0.54f)
                    ) {
                        Text(
                            text = item.bucketName,
                            style = MaterialTheme.typography.labelMedium,
                            color = Color.White.copy(alpha = 0.92f),
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp)
                        )
                    }
                }

                if (!item.isVideo && isTopCard) {
                    Surface(
                        onClick = {
                            if (zoomScale > 1.05f) {
                                zoomScale = 1f
                                panX = 0f
                                panY = 0f
                            } else {
                                zoomScale = 2.4f
                            }
                        },
                        shape = CircleShape,
                        color = Color.Black.copy(alpha = 0.56f),
                        modifier = Modifier.size(34.dp)
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                imageVector = if (zoomScale > 1.05f) Icons.Rounded.ZoomOut else Icons.Rounded.ZoomIn,
                                contentDescription = "Toggle zoom",
                                tint = Color.White,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                    }
                }
            }

            // Bottom card info & share pills
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .align(Alignment.BottomCenter)
                    .padding(16.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.Bottom
            ) {
                Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
                    Text(
                        text = Formatters.formatFullDate(item.dateTakenMs),
                        style = MaterialTheme.typography.titleMedium,
                        color = Color.White
                    )
                    Text(
                        text = buildString {
                            append(Formatters.formatBytes(item.sizeBytes))
                            if (item.width > 0 && item.height > 0) {
                                append("  •  ${item.width}×${item.height}")
                            }
                            if (item.isVideo && item.durationMs > 0L) {
                                append("  •  ${Formatters.formatDuration(item.durationMs)}")
                            }
                        },
                        style = MaterialTheme.typography.bodyMedium,
                        color = Color.White.copy(alpha = 0.82f)
                    )
                }

                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    if (onSaveToAlbum != null) {
                        Surface(
                            onClick = onSaveToAlbum,
                            shape = RoundedCornerShape(99.dp),
                            color = MaterialTheme.colorScheme.primary.copy(alpha = 0.24f)
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 11.dp, vertical = 7.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.CreateNewFolder,
                                    contentDescription = "Save to album",
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(16.dp)
                                )
                                Spacer(modifier = Modifier.width(5.dp))
                                Text(
                                    text = "Album",
                                    style = MaterialTheme.typography.labelMedium,
                                    fontWeight = FontWeight.SemiBold,
                                    color = Color.White
                                )
                            }
                        }
                    }
                    if (onShare != null) {
                        Surface(
                            onClick = onShare,
                            shape = CircleShape,
                            color = Color.White.copy(alpha = 0.16f),
                            modifier = Modifier.size(34.dp)
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Icon(
                                    imageVector = Icons.Rounded.Share,
                                    contentDescription = "Share item",
                                    tint = Color.White,
                                    modifier = Modifier.size(16.dp)
                                )
                            }
                        }
                    }

                    Surface(
                        onClick = onInspectDetails,
                        shape = RoundedCornerShape(99.dp),
                        color = Color.White.copy(alpha = 0.16f)
                    ) {
                        Text(
                            text = "Info",
                            style = MaterialTheme.typography.labelMedium,
                            color = Color.White,
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp)
                        )
                    }
                }
            }

            // Directional tactile stamp overlay during drag
            if (isTopCard && activeOutcome != null && dragFraction > 0.12f) {
                val label = when (activeOutcome) {
                    is SwipeOutcome.QuickAlbum -> "→ ${activeOutcome.albumName.uppercase()}"
                    is SwipeOutcome.Decision -> when (activeOutcome.decision) {
                        TriageDecision.KEPT -> "KEEP"
                        TriageDecision.STAGED_BIN -> "BIN"
                        TriageDecision.FAVORITE -> "STAR"
                        TriageDecision.MAYBE -> "LATER"
                        TriageDecision.COMMITTED_TRASH -> "BIN"
                    }
                }
                val stampAlignment = when (activeOutcome) {
                    is SwipeOutcome.QuickAlbum -> Alignment.Center
                    is SwipeOutcome.Decision -> when {
                        isHorizontalDominant && dx > 0 -> Alignment.TopStart
                        isHorizontalDominant && dx < 0 -> Alignment.TopEnd
                        dy < 0 -> Alignment.BottomCenter
                        else -> Alignment.TopCenter
                    }
                }
                val stampTilt = when (activeOutcome) {
                    is SwipeOutcome.QuickAlbum -> if (activeOutcome.isLeftCorner) -8f else 8f
                    is SwipeOutcome.Decision -> when {
                        isHorizontalDominant && dx > 0 -> -12f
                        isHorizontalDominant && dx < 0 -> 12f
                        else -> 0f
                    }
                }
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(28.dp),
                    contentAlignment = stampAlignment
                ) {
                    Box(
                        modifier = Modifier
                            .alpha((dragFraction * 1.15f).coerceIn(0f, 1f))
                            .graphicsLayer {
                                rotationZ = stampTilt
                                val stampScale = 0.78f + 0.22f * dragFraction
                                scaleX = stampScale
                                scaleY = stampScale
                            }
                            .clip(RoundedCornerShape(12.dp))
                            .background(Color.Black.copy(alpha = 0.62f))
                            .border(3.dp, stampColor, RoundedCornerShape(12.dp))
                            .padding(horizontal = 18.dp, vertical = 8.dp)
                    ) {
                        Text(
                            text = label,
                            color = stampColor,
                            fontSize = if (activeOutcome is SwipeOutcome.QuickAlbum) 22.sp else 26.sp,
                            fontWeight = FontWeight.ExtraBold,
                            letterSpacing = 1.5.sp
                        )
                    }
                }
            }

            // Album flick targets with album cover previews in the top corners while dragging
            val isDragging = abs(dx) > 20f || abs(dy) > 20f
            if (isTopCard && isDragging && (effectiveLeftCorner != null || effectiveRightCorner != null)) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .align(Alignment.TopCenter)
                        .padding(horizontal = 14.dp, vertical = 58.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.Top
                ) {
                    if (effectiveLeftCorner != null) {
                        val lit = (activeOutcome as? SwipeOutcome.QuickAlbum)?.isLeftCorner == true
                        AlbumFlickTarget(
                            album = effectiveLeftCorner,
                            coverUri = cornerLeftCoverUri,
                            lit = lit,
                            arrow = "↖"
                        )
                    } else {
                        Spacer(modifier = Modifier.width(1.dp))
                    }
                    if (effectiveRightCorner != null) {
                        val lit = (activeOutcome as? SwipeOutcome.QuickAlbum)?.isLeftCorner == false
                        AlbumFlickTarget(
                            album = effectiveRightCorner,
                            coverUri = cornerRightCoverUri,
                            lit = lit,
                            arrow = "↗"
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun AlbumFlickTarget(
    album: String,
    coverUri: String?,
    lit: Boolean,
    arrow: String
) {
    val scale by animateFloatAsState(
        targetValue = if (lit) 1.12f else 1f,
        animationSpec = spring(dampingRatio = 0.45f, stiffness = 360f),
        label = "flickTargetScale"
    )
    Surface(
        shape = RoundedCornerShape(18.dp),
        color = if (lit) MaterialTheme.colorScheme.primary else Color.Black.copy(alpha = 0.78f),
        border = BorderStroke(
            width = 1.5.dp,
            color = if (lit) Color(0xFF062617) else Color.White.copy(alpha = 0.22f)
        ),
        shadowElevation = if (lit) 10.dp else 4.dp,
        modifier = Modifier.graphicsLayer {
            scaleX = scale
            scaleY = scale
        }
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            modifier = Modifier.padding(6.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(46.dp)
                    .clip(RoundedCornerShape(13.dp))
                    .background(Color.White.copy(alpha = 0.10f)),
                contentAlignment = Alignment.Center
            ) {
                if (coverUri != null) {
                    AsyncImage(
                        model = coverUri,
                        contentDescription = null,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize()
                    )
                } else {
                    Icon(
                        imageVector = Icons.Rounded.CreateNewFolder,
                        contentDescription = null,
                        tint = if (lit) Color(0xFF062617) else Color.White.copy(alpha = 0.85f),
                        modifier = Modifier.size(20.dp)
                    )
                }
            }
            Spacer(modifier = Modifier.height(4.dp))
            Text(
                text = "$arrow $album",
                style = MaterialTheme.typography.labelSmall,
                fontWeight = FontWeight.Bold,
                color = if (lit) Color(0xFF062617) else Color.White,
                maxLines = 1
            )
        }
    }
}

@OptIn(UnstableApi::class)
@Composable
private fun InlineVideoOverlay(
    uriString: String,
    autoplay: Boolean,
    durationMs: Long
) {
    val context = LocalContext.current
    var isPlaying by remember(uriString, autoplay) { mutableStateOf(autoplay) }
    var isMuted by remember(uriString) { mutableStateOf(true) }

    val exoPlayer = remember(uriString) {
        ExoPlayer.Builder(context).build().apply {
            setMediaItem(ExoMediaItem.fromUri(uriString.toUri()))
            repeatMode = Player.REPEAT_MODE_ONE
            volume = 0f
            prepare()
            playWhenReady = autoplay
        }
    }

    LaunchedEffect(isPlaying, isMuted) {
        exoPlayer.volume = if (isMuted) 0f else 1f
        exoPlayer.playWhenReady = isPlaying
    }

    DisposableEffect(exoPlayer) {
        onDispose {
            exoPlayer.release()
        }
    }

    Box(modifier = Modifier.fillMaxSize()) {
        if (isPlaying) {
            AndroidView(
                factory = { ctx ->
                    PlayerView(ctx).apply {
                        useController = false
                        resizeMode = AspectRatioFrameLayout.RESIZE_MODE_FIT
                        layoutParams = ViewGroup.LayoutParams(
                            ViewGroup.LayoutParams.MATCH_PARENT,
                            ViewGroup.LayoutParams.MATCH_PARENT
                        )
                        player = exoPlayer
                    }
                },
                update = { view ->
                    view.player = exoPlayer
                },
                modifier = Modifier.fillMaxSize()
            )
        } else {
            Surface(
                onClick = { isPlaying = true },
                shape = CircleShape,
                color = Color.Black.copy(alpha = 0.62f),
                modifier = Modifier
                    .size(64.dp)
                    .align(Alignment.Center)
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        imageVector = Icons.Rounded.PlayArrow,
                        contentDescription = "Play video",
                        tint = Color.White,
                        modifier = Modifier.size(36.dp)
                    )
                }
            }
        }

        Row(
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .padding(end = 16.dp, bottom = 68.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            if (durationMs > 0L) {
                Surface(
                    shape = RoundedCornerShape(99.dp),
                    color = Color.Black.copy(alpha = 0.62f)
                ) {
                    Text(
                        text = Formatters.formatDuration(durationMs),
                        style = MaterialTheme.typography.labelMedium,
                        color = Color.White,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp)
                    )
                }
            }
            Surface(
                shape = CircleShape,
                color = Color.Black.copy(alpha = 0.62f)
            ) {
                IconButton(
                    onClick = { isMuted = !isMuted },
                    modifier = Modifier.size(34.dp)
                ) {
                    Icon(
                        imageVector = if (isMuted) Icons.AutoMirrored.Rounded.VolumeOff else Icons.AutoMirrored.Rounded.VolumeUp,
                        contentDescription = if (isMuted) "Unmute video" else "Mute video",
                        tint = Color.White,
                        modifier = Modifier.size(18.dp)
                    )
                }
            }
        }
    }
}

private suspend fun coroutineScopeLaunchPair(
    onX: suspend () -> Unit,
    onY: suspend () -> Unit
) {
    kotlinx.coroutines.coroutineScope {
        launch { onX() }
        launch { onY() }
    }
}
