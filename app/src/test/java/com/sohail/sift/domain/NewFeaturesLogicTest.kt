package com.sohail.sift.domain

import com.sohail.sift.data.analysis.MissionClassifier
import com.sohail.sift.data.analysis.PerceptualHash
import com.sohail.sift.data.model.MediaInsight
import com.sohail.sift.data.model.MediaItem
import com.sohail.sift.data.model.MissionType
import com.sohail.sift.data.model.ScreenshotCategory
import com.sohail.sift.data.model.TriageDecision
import com.sohail.sift.ui.components.parseVoiceDecision
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.ZoneId

class NewFeaturesLogicTest {

    @Test
    fun `voice commands map keep bin star later and ignore chatter`() {
        assertEquals(TriageDecision.KEPT, parseVoiceDecision(listOf("Keep this photo")))
        assertEquals(TriageDecision.STAGED_BIN, parseVoiceDecision(listOf("bin it")))
        assertEquals(TriageDecision.FAVORITE, parseVoiceDecision(listOf("star")))
        assertEquals(TriageDecision.MAYBE, parseVoiceDecision(listOf("maybe later")))
        assertNull(parseVoiceDecision(listOf("hello there")))
    }

    @Test
    fun `voice commands ignore negations and reject ambiguous phrases`() {
        assertNull(parseVoiceDecision(listOf("don't delete this")))
        assertNull(parseVoiceDecision(listOf("do not bin it")))
        assertNull(parseVoiceDecision(listOf("never remove")))
        assertEquals(TriageDecision.KEPT, parseVoiceDecision(listOf("don't bin, keep it")))
        assertNull(parseVoiceDecision(listOf("keep it or bin it")))
        assertNull(parseVoiceDecision(listOf("star and delete")))
        assertEquals(TriageDecision.STAGED_BIN, parseVoiceDecision(listOf("No keep, bin it")))
    }

    @Test
    fun `batch decision outside current deck is undone completely`() {
        val inDeck = MediaItem(
            id = 1L, uriString = "c://1", displayName = "a.jpg", mimeType = "image/jpeg",
            sizeBytes = 100L, dateTakenMs = 1L, dateModifiedSec = 1L,
            width = 10, height = 10, durationMs = 0L, bucketName = "Camera",
            relativePath = "DCIM/Camera/", isVideo = false
        )
        val outsideDeck = inDeck.copy(id = 2L, uriString = "c://2", displayName = "b.jpg")
        val engine = TriageSessionEngine(deck = listOf(inDeck))
        val transition = engine.batchSetDecision(setOf(1L, 2L), TriageDecision.STAGED_BIN, nowMs = 100L)
        assertEquals(2, transition.changedDeltas.size)
        assertEquals(TriageDecision.STAGED_BIN, transition.nextState.decisions[2L])
        assertEquals(TriageDecision.STAGED_BIN, transition.nextState.decisions[1L])

        val undone = transition.nextState.undo()
        assertNull(undone.nextState.decisions[1L])
        assertNull(undone.nextState.decisions[2L])
        assertEquals(2, undone.changedDeltas.size)
        assertTrue(undone.changedDeltas.any { it.mediaId == outsideDeck.id })
    }

    @Test
    fun `quick sprint tile selection matches opened deck and includes receipts`() {
        val items = (1L..30L).map { id ->
            MediaItem(
                id = id,
                uriString = "c://$id",
                displayName = if (id == 1L) "Screenshot_UPI.png" else "IMG_$id.jpg",
                mimeType = "image/jpeg",
                sizeBytes = 1000L,
                dateTakenMs = id * 1000L,
                dateModifiedSec = 1L,
                width = 1000,
                height = 1000,
                durationMs = 0L,
                bucketName = "Camera",
                relativePath = "DCIM/Camera/",
                isVideo = false
            )
        }
        val insights = mapOf(
            1L to MediaInsight(
                1L, 100L, dHash = 1L, sharpnessScore = 200.0, meanBrightness = 120.0,
                isAnalyzed = true, screenshotCategory = ScreenshotCategory.RECEIPT_OTP
            )
        )
        val missions = MissionClassifier.buildMissions(
            items = items,
            insights = insights,
            decisions = emptyMap(),
            similarClusters = emptyList(),
            nowMs = 5_000_000L
        )
        val quick = missions.first { it.type == MissionType.QUICK_SPRINT }
        val filtered = MissionClassifier.filterItemsForMission(
            mission = quick,
            items = items,
            insights = insights,
            decisions = emptyMap(),
            similarClusters = emptyList(),
            nowMs = 5_000_000L
        )
        assertEquals(filtered.size, quick.itemCount)
        assertEquals(filtered.take(quick.previewUris.size).map { it.uriString }, quick.previewUris)
        assertEquals(true, filtered.any { it.id == 1L })
    }

    @Test
    fun `screenshot text classifier separates OTPs, receipts, notes, and memes accurately`() {
        assertEquals(
            ScreenshotCategory.RECEIPT_OTP,
            ScreenshotTextClassifier.classify("Your verification code is 492811. Do not share OTP.")
        )
        assertEquals(
            ScreenshotCategory.RECEIPT_OTP,
            ScreenshotTextClassifier.classify("Paid ₹ 450.00 to Swiggy via UPI · UTR 432109876543")
        )
        assertEquals(
            ScreenshotCategory.NOTES_DOC,
            ScreenshotTextClassifier.classify("Monday 9:00 AM Lecture Timetable\nTuesday Syllabus Chapter 4\nhttps://notes.example.org")
        )
        assertEquals(
            ScreenshotCategory.MEME_QUOTE,
            ScreenshotTextClassifier.classify("Nobody:\nMe at 3am fixing Android builds", width = 1080, height = 1920)
        )
        assertEquals(ScreenshotCategory.NONE, ScreenshotTextClassifier.classify("  "))
    }

    @Test
    fun `swipe gesture math distinguishes top corners from cardinal directions cleanly`() {
        val t = 100f

        // Pure up -> Star (not corner)
        assertEquals(
            SwipeOutcome.Decision(TriageDecision.FAVORITE),
            SwipeGestureMath.resolveCommitOutcome(
                dx = 10f, dy = -120f, vx = 0f, vy = -200f,
                horizontalThresholdPx = t, verticalThresholdPx = t,
                flickVelocityPx = 800f, minFlickDistancePx = 40f,
                swapLeftRight = false, cornerLeftAlbum = "Memes", cornerRightAlbum = "Favorites"
            )
        )

        // Up-left -> Memes quick corner pocket
        assertEquals(
            SwipeOutcome.QuickAlbum("Memes", isLeftCorner = true),
            SwipeGestureMath.resolveCommitOutcome(
                dx = -90f, dy = -95f, vx = 0f, vy = 0f,
                horizontalThresholdPx = t, verticalThresholdPx = t,
                flickVelocityPx = 800f, minFlickDistancePx = 40f,
                swapLeftRight = false, cornerLeftAlbum = "Memes", cornerRightAlbum = "Favorites"
            )
        )

        // Pure right -> Keep
        assertEquals(
            SwipeOutcome.Decision(TriageDecision.KEPT),
            SwipeGestureMath.resolveCommitOutcome(
                dx = 115f, dy = 10f, vx = 0f, vy = 0f,
                horizontalThresholdPx = t, verticalThresholdPx = t,
                flickVelocityPx = 800f, minFlickDistancePx = 40f,
                swapLeftRight = false, cornerLeftAlbum = "Memes", cornerRightAlbum = "Favorites"
            )
        )

        // Small wobble -> cancel
        assertNull(
            SwipeGestureMath.resolveCommitOutcome(
                dx = 12f, dy = -10f, vx = 10f, vy = -10f,
                horizontalThresholdPx = t, verticalThresholdPx = t,
                flickVelocityPx = 800f, minFlickDistancePx = 40f,
                swapLeftRight = false, cornerLeftAlbum = "Memes", cornerRightAlbum = "Favorites"
            )
        )
    }

    @Test
    fun `streak calculator counts consecutive days backward and 7-day rolling points`() {
        val zone = ZoneId.of("UTC")
        val dayMs = 86_400_000L
        val nowMs = 10L * dayMs + 12L * 3600_000L // Day 10 noon

        val entries = listOf(
            DecisionLogEntry(1L, TriageDecision.STAGED_BIN, 100_000L, nowMs),
            DecisionLogEntry(2L, TriageDecision.COMMITTED_TRASH, 500_000L, nowMs - dayMs),
            DecisionLogEntry(3L, TriageDecision.KEPT, 200_000L, nowMs - 2 * dayMs),
            // Gap on day 7, activity on day 6 shouldn't extend streak past 3
            DecisionLogEntry(4L, TriageDecision.STAGED_BIN, 300_000L, nowMs - 4 * dayMs)
        )

        val stats = StreakStatsCalculator.computeWeeklyStats(entries, nowMs, zoneId = zone, days = 7)
        assertEquals(3, stats.streakDays)
        assertEquals(1, stats.todayTriagedCount)
        assertEquals(4, stats.weekTotalTriaged)
        assertEquals(900_000L, stats.weekFreedOrStagedBytes)
        assertEquals(7, stats.dailyPoints.size)
    }

    @Test
    fun `resized WhatsApp forward of Camera original is detected and ranks Camera best`() {
        val cameraOrig = MediaItem(
            id = 1L, uriString = "c://1", displayName = "IMG_orig.jpg", mimeType = "image/jpeg",
            sizeBytes = 6_000_000L, dateTakenMs = 1_000L, dateModifiedSec = 1L,
            width = 4000, height = 3000, durationMs = 0L, bucketName = "Camera",
            relativePath = "DCIM/Camera/", isVideo = false
        )
        val waResized = MediaItem(
            id = 2L, uriString = "c://2", displayName = "IMG-WA001.jpg", mimeType = "image/jpeg",
            sizeBytes = 180_000L, dateTakenMs = 999_000_000L, dateModifiedSec = 2L,
            width = 1600, height = 1200, durationMs = 0L, bucketName = "WhatsApp Images",
            relativePath = "Android/media/com.whatsapp/WhatsApp/Media/WhatsApp Images/", isVideo = false
        )
        val waSent = MediaItem(
            id = 3L, uriString = "c://3", displayName = "VID-WA002.mp4", mimeType = "video/mp4",
            sizeBytes = 9_000_000L, dateTakenMs = 2_000L, dateModifiedSec = 3L,
            width = 1280, height = 720, durationMs = 5_000L, bucketName = "Sent",
            relativePath = "WhatsApp/Media/WhatsApp Video/Sent/", isVideo = true
        )

        val hash = 0x5555555555555555L
        val insights = mapOf(
            1L to MediaInsight(1L, 1L, dHash = hash, sharpnessScore = 18.0, meanBrightness = 120.0, isAnalyzed = true),
            2L to MediaInsight(2L, 2L, dHash = hash xor 1L, sharpnessScore = 18.0, meanBrightness = 120.0, isAnalyzed = true)
        )

        val clusters = PerceptualHash.clusterSimilarItems(listOf(cameraOrig, waResized, waSent), insights)
        assertEquals(1, clusters.size)
        assertEquals(cameraOrig.id, clusters.first().sharpestMediaId)

        val forwardDups = PerceptualHash.collectForwardDuplicateIds(clusters)
        assertTrue(waResized.id in forwardDups)

        val missions = MissionClassifier.buildMissions(
            items = listOf(cameraOrig, waResized, waSent),
            insights = insights,
            decisions = emptyMap(),
            similarClusters = clusters,
            nowMs = 10_000_000_000L
        )
        val sentMission = missions.first { it.type == MissionType.SENT_AND_FORWARDS }
        assertEquals(2, sentMission.itemCount) // waResized + waSent
    }
}
