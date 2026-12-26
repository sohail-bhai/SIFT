package com.sohail.sift.domain

import com.sohail.sift.data.model.TriageDecision
import kotlin.math.abs

/**
 * Outcome resolved from a drag release or live drag preview on [SwipeablePhotoCard].
 */
sealed interface SwipeOutcome {
    data class Decision(val decision: TriageDecision) : SwipeOutcome
    data class QuickAlbum(val albumName: String, val isLeftCorner: Boolean) : SwipeOutcome
}

/**
 * Pure geometry helpers distinguishing 4 cardinal swipes from optional top-corner flick-to-folder pockets.
 */
object SwipeGestureMath {

    fun previewOutcome(
        dx: Float,
        dy: Float,
        horizontalThresholdPx: Float,
        verticalThresholdPx: Float,
        swapLeftRight: Boolean,
        cornerLeftAlbum: String?,
        cornerRightAlbum: String?
    ): SwipeOutcome? {
        if (abs(dx) < 24f && abs(dy) < 24f) return null

        val cornerXThreshold = horizontalThresholdPx * 0.72f
        val cornerYThreshold = verticalThresholdPx * 0.75f
        if (dy < -cornerYThreshold) {
            if (cornerLeftAlbum != null && dx < -cornerXThreshold) {
                return SwipeOutcome.QuickAlbum(cornerLeftAlbum, isLeftCorner = true)
            }
            if (cornerRightAlbum != null && dx > cornerXThreshold) {
                return SwipeOutcome.QuickAlbum(cornerRightAlbum, isLeftCorner = false)
            }
        }

        val rightDecision = if (swapLeftRight) TriageDecision.STAGED_BIN else TriageDecision.KEPT
        val leftDecision = if (swapLeftRight) TriageDecision.KEPT else TriageDecision.STAGED_BIN
        val isHorizontalDominant = abs(dx) >= abs(dy) * 0.9f

        return when {
            isHorizontalDominant && dx > 0f -> SwipeOutcome.Decision(rightDecision)
            isHorizontalDominant && dx < 0f -> SwipeOutcome.Decision(leftDecision)
            dy < 0f -> SwipeOutcome.Decision(TriageDecision.FAVORITE)
            else -> SwipeOutcome.Decision(TriageDecision.MAYBE)
        }
    }

    fun resolveCommitOutcome(
        dx: Float,
        dy: Float,
        vx: Float,
        vy: Float,
        horizontalThresholdPx: Float,
        verticalThresholdPx: Float,
        flickVelocityPx: Float,
        minFlickDistancePx: Float,
        swapLeftRight: Boolean,
        cornerLeftAlbum: String?,
        cornerRightAlbum: String?
    ): SwipeOutcome? {
        val cornerXThreshold = horizontalThresholdPx * 0.72f
        val cornerYThreshold = verticalThresholdPx * 0.75f
        if (dy < -cornerYThreshold) {
            if (cornerLeftAlbum != null && dx < -cornerXThreshold) {
                return SwipeOutcome.QuickAlbum(cornerLeftAlbum, isLeftCorner = true)
            }
            if (cornerRightAlbum != null && dx > cornerXThreshold) {
                return SwipeOutcome.QuickAlbum(cornerRightAlbum, isLeftCorner = false)
            }
        }

        val rightDecision = if (swapLeftRight) TriageDecision.STAGED_BIN else TriageDecision.KEPT
        val leftDecision = if (swapLeftRight) TriageDecision.KEPT else TriageDecision.STAGED_BIN
        val horiz = abs(dx) >= abs(dy) * 0.9f

        return when {
            horiz && (dx > horizontalThresholdPx || (vx > flickVelocityPx && dx > minFlickDistancePx)) ->
                SwipeOutcome.Decision(rightDecision)
            horiz && (dx < -horizontalThresholdPx || (vx < -flickVelocityPx && dx < -minFlickDistancePx)) ->
                SwipeOutcome.Decision(leftDecision)
            !horiz && (dy < -verticalThresholdPx || (vy < -flickVelocityPx && dy < -minFlickDistancePx)) ->
                SwipeOutcome.Decision(TriageDecision.FAVORITE)
            !horiz && (dy > verticalThresholdPx || (vy > flickVelocityPx && dy > minFlickDistancePx)) ->
                SwipeOutcome.Decision(TriageDecision.MAYBE)
            else -> null
        }
    }
}
