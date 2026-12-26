package com.sohail.sift.domain

import com.sohail.sift.data.analysis.MissionClassifier
import com.sohail.sift.data.analysis.PerceptualHash
import com.sohail.sift.data.model.MediaInsight
import com.sohail.sift.data.model.MediaItem
import com.sohail.sift.data.model.MissionType
import com.sohail.sift.data.model.ScreenshotCategory
import com.sohail.sift.data.model.TriageDecision
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class StorageAutopilotTest {

    private val day = 86_400_000L
    private val now = 1_800_000_000_000L
    private val gb = 1L shl 30

    private fun item(
        id: Long,
        name: String,
        bucket: String = "Camera",
        sizeBytes: Long = 1_000_000L,
        ageDays: Long = 1,
        isVideo: Boolean = false,
        width: Int = 4000,
        height: Int = 3000,
        path: String = "DCIM/$bucket/"
    ) = MediaItem(
        id = id,
        uriString = "content://media/$id",
        displayName = name,
        mimeType = if (isVideo) "video/mp4" else "image/jpeg",
        sizeBytes = sizeBytes,
        dateTakenMs = now - ageDays * day,
        dateModifiedSec = 100L,
        width = width,
        height = height,
        durationMs = if (isVideo) 30_000L else 0L,
        bucketName = bucket,
        relativePath = path,
        isVideo = isVideo
    )

    private fun insight(
        id: Long,
        category: ScreenshotCategory = ScreenshotCategory.NONE,
        sharpness: Double = 100.0,
        brightness: Double = 120.0,
        hash: Long = id
    ) = MediaInsight(
        mediaId = id,
        dateModifiedSec = 1L,
        dHash = hash,
        sharpnessScore = sharpness,
        meanBrightness = brightness,
        isAnalyzed = true,
        screenshotCategory = category
    )

    @Test
    fun `payment receipts and notes are never classified as disposable OTPs`() {
        assertEquals(
            ScreenshotCategory.PAYMENT_RECEIPT,
            ScreenshotTextClassifier.classify("Payment successful. Paid ₹1,299 to Amazon. Order #123-456")
        )
        assertEquals(
            ScreenshotCategory.PAYMENT_RECEIPT,
            ScreenshotTextClassifier.classify("HDFC Bank: Rs. 2,500 debited from A/c XX1234. UTR 456789012345")
        )
        assertNotEquals(
            ScreenshotCategory.OTP_CODE,
            ScreenshotTextClassifier.classify("Paid ₹ 450.00 to Swiggy via UPI · UTR 432109876543")
        )
        assertEquals(
            ScreenshotCategory.OTP_CODE,
            ScreenshotTextClassifier.classify("482913 is your OTP for login. Do not share it with anyone.")
        )

        val otpShot = item(1L, "Screenshot_OTP.png", "Screenshots")
        val receiptShot = item(2L, "Screenshot_Receipt.png", "Screenshots")
        val insights = mapOf(
            otpShot.id to insight(otpShot.id, ScreenshotCategory.OTP_CODE),
            receiptShot.id to insight(receiptShot.id, ScreenshotCategory.PAYMENT_RECEIPT)
        )
        val missions = MissionClassifier.buildMissions(
            items = listOf(otpShot, receiptShot),
            insights = insights,
            decisions = emptyMap(),
            similarClusters = emptyList(),
            nowMs = now
        )
        val otpMission = missions.first { it.type == MissionType.OTP_CODES }
        assertEquals(1, otpMission.itemCount)
        val deckItems = MissionClassifier.filterItemsForMission(
            mission = otpMission,
            items = listOf(otpShot, receiptShot),
            insights = insights,
            decisions = emptyMap(),
            similarClusters = emptyList(),
            nowMs = now
        )
        assertEquals(listOf(otpShot.id), deckItems.map { it.id })
        assertFalse(MissionClassifier.isDisposableOtp(receiptShot, insights[receiptShot.id]))
    }

    @Test
    fun `hard protected items and protected folders never enter a cleanup plan`() {
        val otp = item(1L, "Screenshot_OTP.png", "Screenshots", 900_000L)
        val blurry = item(2L, "blurry.jpg", "Camera", 2_000_000L)
        val insights = mapOf(
            otp.id to insight(otp.id, ScreenshotCategory.OTP_CODE),
            blurry.id to insight(blurry.id, sharpness = 5.0)
        )

        val pinned = CleanupPlanner.build(
            items = listOf(otp, blurry),
            insights = insights,
            decisions = emptyMap(),
            similarClusters = emptyList(),
            protectedIds = setOf(otp.id),
            protectedFolders = emptySet(),
            nowMs = now,
            request = CleanupRequest(0L, CleanupMode.BALANCED)
        )
        assertEquals(listOf(blurry.id), pinned.selectedItems.map { it.item.id })
        assertEquals(1, pinned.protectedExcludedCount)

        val folderProtected = CleanupPlanner.build(
            items = listOf(otp, blurry),
            insights = insights,
            decisions = emptyMap(),
            similarClusters = emptyList(),
            protectedIds = emptySet(),
            protectedFolders = setOf("camera"),
            nowMs = now,
            request = CleanupRequest(0L, CleanupMode.BALANCED)
        )
        assertTrue(folderProtected.selectedItems.none { it.item.id == blurry.id })
        assertEquals(1, folderProtected.protectedExcludedCount)
        assertTrue(ProtectionEngine.isHardProtected(blurry, emptySet(), setOf("Camera")))
    }

    @Test
    fun `receipts documents unknown screenshots and decided items stay out of plans`() {
        val receipt = item(1L, "Screenshot_Bill.png", "Screenshots", 600_000L, ageDays = 200)
        val notes = item(2L, "Screenshot_Notes.png", "Screenshots", 700_000L, ageDays = 200)
        val unknown = item(3L, "Screenshot_New.png", "Screenshots", 800_000L, ageDays = 200)
        val keptBlurry = item(4L, "kept_blurry.jpg", "Camera", 900_000L)
        val maybeBlurry = item(5L, "maybe_blurry.jpg", "Camera", 950_000L)
        val freshPhoto = item(6L, "fresh.jpg", "Camera", 400_000L)
        val insights = mapOf(
            receipt.id to insight(receipt.id, ScreenshotCategory.PAYMENT_RECEIPT),
            notes.id to insight(notes.id, ScreenshotCategory.NOTES_DOC),
            unknown.id to insight(unknown.id, ScreenshotCategory.UNKNOWN),
            keptBlurry.id to insight(keptBlurry.id, sharpness = 3.0),
            maybeBlurry.id to insight(maybeBlurry.id, sharpness = 3.0)
        )
        val plan = CleanupPlanner.build(
            items = listOf(receipt, notes, unknown, keptBlurry, maybeBlurry, freshPhoto),
            insights = insights,
            decisions = mapOf(
                keptBlurry.id to TriageDecision.KEPT,
                maybeBlurry.id to TriageDecision.MAYBE
            ),
            similarClusters = emptyList(),
            protectedIds = emptySet(),
            protectedFolders = emptySet(),
            nowMs = now,
            request = CleanupRequest(0L, CleanupMode.THOROUGH)
        )
        assertTrue(plan.selectedItems.isEmpty())
        assertEquals(2, plan.softExcludedCount)
        assertTrue(plan.reviewNeededCount >= 1)
        assertTrue(plan.selectedItems.none { it.item.id in setOf(1L, 2L, 3L, 4L, 5L) })
    }

    @Test
    fun `similar clusters keep one retained copy and count each item once`() {
        val keeper = item(1L, "IMG_100.jpg", "Camera", 5_000_000L, ageDays = 40, width = 4000, height = 3000)
        val copyA = item(2L, "IMG_100_edit.jpg", "Edited", 4_000_000L, ageDays = 39, width = 4000, height = 3000, path = "Pictures/Edited/")
        val copyB = item(3L, "IMG_100_copy.jpg", "Edited", 3_000_000L, ageDays = 38, width = 4000, height = 3000, path = "Pictures/Edited/")
        val hash = 0x5555555555555555L
        val insights = mapOf(
            keeper.id to insight(keeper.id, sharpness = 120.0, hash = hash),
            copyA.id to insight(copyA.id, sharpness = 60.0, hash = hash xor 1L),
            copyB.id to insight(copyB.id, sharpness = 40.0, hash = hash xor 2L)
        )
        val clusters = PerceptualHash.clusterSimilarItems(listOf(keeper, copyA, copyB), insights)
        assertEquals(1, clusters.size)
        assertEquals(keeper.id, clusters.first().sharpestMediaId)

        val plan = CleanupPlanner.build(
            items = listOf(keeper, copyA, copyB),
            insights = insights,
            decisions = emptyMap(),
            similarClusters = clusters,
            protectedIds = emptySet(),
            protectedFolders = emptySet(),
            nowMs = now,
            request = CleanupRequest(0L, CleanupMode.CONSERVATIVE)
        )
        val selectedIds = plan.selectedItems.map { it.item.id }
        assertFalse(keeper.id in selectedIds)
        assertTrue(copyA.id in selectedIds && copyB.id in selectedIds)
        assertEquals(selectedIds.size, selectedIds.toSet().size)
        assertTrue(plan.selectedItems.all { it.category == CleanupCategory.SIMILAR_COPY })
        assertEquals(plan.potentialBytes, plan.selectedBytes)
    }

    @Test
    fun `target selection is honest about shortfall and mode restrictions`() {
        val otps = (1L..3L).map { id ->
            item(id, "Screenshot_OTP_$id.png", "Screenshots", 600L * 1024L * 1024L, ageDays = id.toLong())
        }
        val insights = otps.associate { it.id to insight(it.id, ScreenshotCategory.OTP_CODE, hash = it.id * 10) }
        val recording = item(10L, "Screen_recording_01.mp4", "Screen Recorder", 50_000_000L, ageDays = 60, isVideo = true)
        val oldShot = item(11L, "Screenshot_old.png", "Screenshots", 900_000L, ageDays = 200)
        val screenshotInsights = insights + mapOf(
            recording.id to insight(recording.id, ScreenshotCategory.NONE, hash = 900L),
            oldShot.id to insight(oldShot.id, ScreenshotCategory.NONE, hash = 901L)
        )
        val all = otps + recording + oldShot

        // 1 GB target: first two OTP screenshots are enough. No shortfall.
        val oneGbPlan = CleanupPlanner.build(
            items = all, insights = screenshotInsights, decisions = emptyMap(),
            similarClusters = emptyList(), protectedIds = emptySet(), protectedFolders = emptySet(),
            nowMs = now, request = CleanupRequest(gb, CleanupMode.CONSERVATIVE)
        )
        assertEquals(2, oneGbPlan.selectedItems.size)
        assertEquals(0L, oneGbPlan.shortfallBytes)
        assertTrue(oneGbPlan.selectedBytes >= gb)
        assertTrue(oneGbPlan.selectedItems.all { it.category == CleanupCategory.TEMPORARY_OTP })

        // 5 GB target cannot be reached: report the real shortfall, never fake extra bytes.
        val fiveGbPlan = CleanupPlanner.build(
            items = all, insights = screenshotInsights, decisions = emptyMap(),
            similarClusters = emptyList(), protectedIds = emptySet(), protectedFolders = emptySet(),
            nowMs = now, request = CleanupRequest(5L * gb, CleanupMode.CONSERVATIVE)
        )
        assertEquals(fiveGbPlan.potentialBytes, fiveGbPlan.selectedBytes)
        assertEquals(5L * gb - fiveGbPlan.selectedBytes, fiveGbPlan.shortfallBytes)
        assertTrue(fiveGbPlan.warnings.isNotEmpty())

        // Mode gates: recording and old screenshot only appear in looser modes.
        val balanced = CleanupPlanner.build(
            items = all, insights = screenshotInsights, decisions = emptyMap(),
            similarClusters = emptyList(), protectedIds = emptySet(), protectedFolders = emptySet(),
            nowMs = now, request = CleanupRequest(0L, CleanupMode.BALANCED)
        )
        val balancedCategories = balanced.selectedItems.map { it.category }.toSet()
        assertTrue(CleanupCategory.OLD_SCREEN_RECORDING in balancedCategories)
        assertTrue(CleanupCategory.OLD_SCREENSHOT !in balancedCategories)

        val thorough = CleanupPlanner.build(
            items = all, insights = screenshotInsights, decisions = emptyMap(),
            similarClusters = emptyList(), protectedIds = emptySet(), protectedFolders = emptySet(),
            nowMs = now, request = CleanupRequest(0L, CleanupMode.THOROUGH)
        )
        assertTrue(thorough.selectedItems.any { it.category == CleanupCategory.OLD_SCREENSHOT })
        assertTrue(thorough.selectedItems.any { it.category == CleanupCategory.OLD_SCREEN_RECORDING })

        // Excluded category disappears from the plan.
        val excluded = CleanupPlanner.build(
            items = all, insights = screenshotInsights, decisions = emptyMap(),
            similarClusters = emptyList(), protectedIds = emptySet(), protectedFolders = emptySet(),
            nowMs = now,
            request = CleanupRequest(0L, CleanupMode.THOROUGH, setOf(CleanupCategory.OLD_SCREEN_RECORDING))
        )
        assertTrue(excluded.selectedItems.none { it.category == CleanupCategory.OLD_SCREEN_RECORDING })
    }

    @Test
    fun `saved plan is revalidated before review and drops newly protected or decided items`() {
        val a = item(1L, "Screenshot_OTP_a.png", "Screenshots")
        val b = item(2L, "Screenshot_OTP_b.png", "Screenshots")
        val insights = mapOf(
            a.id to insight(a.id, ScreenshotCategory.OTP_CODE, hash = 1L),
            b.id to insight(b.id, ScreenshotCategory.OTP_CODE, hash = 2L)
        )
        val plan = CleanupPlanner.build(
            items = listOf(a, b), insights = insights, decisions = emptyMap(),
            similarClusters = emptyList(), protectedIds = emptySet(), protectedFolders = emptySet(),
            nowMs = now, request = CleanupRequest(0L, CleanupMode.BALANCED)
        )
        assertEquals(2, plan.selectedItems.size)

        val afterProtect = CleanupPlanner.filterStillSafe(
            candidates = plan.selectedItems,
            itemsById = mapOf(a.id to a, b.id to b),
            decisions = mapOf(b.id to TriageDecision.KEPT),
            protectedIds = setOf(a.id),
            protectedFolders = emptySet()
        )
        assertTrue(afterProtect.isEmpty())

        val stillSafe = CleanupPlanner.filterStillSafe(
            candidates = plan.selectedItems,
            itemsById = mapOf(a.id to a, b.id to b),
            decisions = emptyMap(),
            protectedIds = emptySet(),
            protectedFolders = emptySet()
        )
        assertEquals(setOf(a.id, b.id), stillSafe.map { it.item.id }.toSet())
    }
}
