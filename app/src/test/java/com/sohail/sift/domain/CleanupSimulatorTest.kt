package com.sohail.sift.domain

import com.sohail.sift.data.model.MediaInsight
import com.sohail.sift.data.model.MediaItem
import com.sohail.sift.data.model.ScreenshotCategory
import com.sohail.sift.data.model.TriageDecision
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CleanupSimulatorTest {

    private val now = 1_800_000_000_000L
    private val day = 86_400_000L
    private val gb = 1L shl 30

    private fun item(
        id: Long,
        name: String,
        bucket: String,
        sizeBytes: Long,
        ageDays: Long,
        isVideo: Boolean = false
    ) = MediaItem(
        id = id,
        uriString = "content://media/$id",
        displayName = name,
        mimeType = if (isVideo) "video/mp4" else "image/jpeg",
        sizeBytes = sizeBytes,
        dateTakenMs = now - ageDays * day,
        dateModifiedSec = 100L,
        width = 4000,
        height = 3000,
        durationMs = if (isVideo) 30_000L else 0L,
        bucketName = bucket,
        relativePath = "DCIM/$bucket/",
        isVideo = isVideo
    )

    private fun insight(
        id: Long,
        category: ScreenshotCategory = ScreenshotCategory.NONE,
        sharpness: Double = 100.0
    ) = MediaInsight(
        mediaId = id,
        dateModifiedSec = 100L,
        dHash = id,
        sharpnessScore = sharpness,
        meanBrightness = 120.0,
        isAnalyzed = true,
        screenshotCategory = category
    )

    private val otp = item(1L, "Screenshot_OTP.png", "Screenshots", 300L * 1024L * 1024L, ageDays = 2)
    private val cameraBlurry = item(2L, "blurry.jpg", "Camera", 2_000_000L, ageDays = 5)
    private val chatOld = item(3L, "WA_old.jpg", "WhatsApp Images", 5_000_000L, ageDays = 40)
    private val bigVideo = item(4L, "old_video.mp4", "Camera", 500L * 1024L * 1024L, ageDays = 300, isVideo = true)
    private val oldScreenshot = item(5L, "Screenshot_old.png", "Screenshots", 800_000L, ageDays = 200)
    private val all = listOf(otp, cameraBlurry, chatOld, bigVideo, oldScreenshot)
    private val insights = mapOf(
        otp.id to insight(otp.id, ScreenshotCategory.OTP_CODE),
        cameraBlurry.id to insight(cameraBlurry.id, sharpness = 5.0),
        chatOld.id to insight(chatOld.id),
        bigVideo.id to insight(bigVideo.id),
        oldScreenshot.id to insight(oldScreenshot.id)
    )

    @Test
    fun `simulator compares options without double counting and keeps camera option clean`() {
        val options = CleanupSimulator.compare(
            items = all,
            insights = insights,
            decisions = emptyMap(),
            similarClusters = emptyList(),
            exactDuplicateGroups = emptyList(),
            protectedIds = emptySet(),
            protectedFolders = emptySet(),
            nowMs = now,
            oneGb = gb
        )
        assertEquals(5, options.size)
        assertTrue(options.all { it.plan.selectedItems.map { c -> c.item.id }.toSet().size == it.plan.selectedItems.size })
        assertTrue(options.all { option -> option.plan.selectedBytes == option.plan.selectedItems.sumOf { it.item.sizeBytes } })

        val conservative = options.first { it.id == "lowest_risk" }
        assertTrue(conservative.plan.selectedItems.all { it.category == CleanupCategory.TEMPORARY_OTP })

        val keepCamera = options.first { it.id == "keep_camera" }
        assertTrue(keepCamera.plan.selectedItems.none { it.item.bucketName == "Camera" })
        assertTrue(keepCamera.plan.protectedExcludedCount >= 2) // blurry photo + big video in Camera

        val thorough = options.first { it.id == "thorough_1gb" }
        val thoroughCategories = thorough.plan.selectedItems.map { it.category }.toSet()
        assertTrue(CleanupCategory.OLD_SCREENSHOT in thoroughCategories)
        assertTrue(CleanupCategory.REPEATED_CHAT_MEDIA in thoroughCategories)

        val allSafe = options.first { it.id == "safe_max" }
        assertEquals(0L, allSafe.plan.requestedBytes)
        assertEquals(allSafe.plan.potentialBytes, allSafe.plan.selectedBytes)
    }

    @Test
    fun `simulator enforces hard protection in every option`() {
        val options = CleanupSimulator.compare(
            items = all,
            insights = insights,
            decisions = emptyMap(),
            similarClusters = emptyList(),
            exactDuplicateGroups = emptyList(),
            protectedIds = setOf(otp.id),
            protectedFolders = setOf("Screenshots"),
            nowMs = now,
            oneGb = gb
        )
        assertTrue(options.all { option ->
            option.plan.selectedItems.none { it.item.bucketName == "Screenshots" }
        })
    }

    @Test
    fun `saved plan revalidation drops protected decided and vanished items`() {
        val plan = CleanupPlanner.build(
            items = all,
            insights = insights,
            decisions = emptyMap(),
            similarClusters = emptyList(),
            protectedIds = emptySet(),
            protectedFolders = emptySet(),
            nowMs = now,
            request = CleanupRequest(gb, CleanupMode.THOROUGH)
        )
        val saved = SavedCleanupPlan(
            id = 7L,
            name = "thorough · 1 GB",
            targetBytes = gb,
            mode = CleanupMode.THOROUGH,
            excludedCategories = emptySet(),
            candidateIds = plan.selectedItems.map { it.item.id },
            savedBytes = plan.selectedBytes,
            createdAtMs = now
        )
        assertTrue(saved.candidateIds.isNotEmpty())

        val revalidated = SavedCleanupPlans.revalidate(
            saved = saved,
            items = all.filterNot { it.id == bigVideo.id }, // video vanished
            insights = insights,
            decisions = mapOf(chatOld.id to TriageDecision.KEPT),
            similarClusters = emptyList(),
            exactDuplicateGroups = emptyList(),
            protectedIds = setOf(otp.id),
            protectedFolders = emptySet(),
            nowMs = now
        )
        val keptIds = revalidated.selectedItems.map { it.item.id }.toSet()
        assertFalse(otp.id in keptIds)
        assertFalse(chatOld.id in keptIds)
        assertFalse(bigVideo.id in keptIds)
        assertTrue(oldScreenshot.id in keptIds)
        assertEquals(revalidated.selectedItems.sumOf { it.item.sizeBytes }, revalidated.selectedBytes)
        // After dropping invalid items the real shortfall must be reported, never hidden.
        assertEquals((gb - revalidated.selectedBytes).coerceAtLeast(0L), revalidated.shortfallBytes)
        assertTrue(revalidated.shortfallBytes > 0L)
    }
}
