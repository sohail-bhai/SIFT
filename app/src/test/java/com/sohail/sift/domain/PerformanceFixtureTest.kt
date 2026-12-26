package com.sohail.sift.domain

import com.sohail.sift.data.analysis.MissionClassifier
import com.sohail.sift.data.analysis.PerceptualHash
import com.sohail.sift.data.model.MediaInsight
import com.sohail.sift.data.model.MediaItem
import com.sohail.sift.data.model.MissionType
import com.sohail.sift.data.model.ScreenshotCategory
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Synthetic large-library fixture. This is a correctness and anti-quadratic sanity check on the JVM.
 * It is NOT a phone performance measurement. Real timings need a device benchmark (see PERFORMANCE_BASELINE.md).
 */
class PerformanceFixtureTest {

    private val now = 1_800_000_000_000L
    private val day = 86_400_000L

    @Test
    fun `four thousand mixed items go through clustering missions and planning without double counting`() {
        val total = 4_000
        val base = 1_700_000_000_000L
        val items = ArrayList<MediaItem>(total)
        val insights = HashMap<Long, MediaInsight>(total)

        for (i in 0 until total) {
            val id = i + 1L
            val isOtp = i % 50 == 0
            val isBlurry = i % 37 == 0
            val bucket = when {
                isOtp -> "Screenshots"
                i % 5 == 0 -> "WhatsApp Images"
                i % 7 == 0 -> "Downloads"
                else -> "Camera"
            }
            val isVideo = i % 23 == 0 && i % 50 != 0
            val size = if (isVideo) 120L * 1024L * 1024L else 1_500_000L + (i % 17) * 100_000L
            val dateTaken = base + (i.toLong() / 4L) * day + (i % 4) * 3_600_000L
            items.add(
                MediaItem(
                    id = id,
                    uriString = "content://media/$id",
                    displayName = if (isOtp) "Screenshot_OTP_$id.png" else "media_$id." + if (isVideo) "mp4" else "jpg",
                    mimeType = if (isVideo) "video/mp4" else "image/jpeg",
                    sizeBytes = size,
                    dateTakenMs = dateTaken,
                    dateModifiedSec = dateTaken / 1000L,
                    width = 4000,
                    height = 3000,
                    durationMs = if (isVideo) 60_000L else 0L,
                    bucketName = bucket,
                    relativePath = "DCIM/$bucket/",
                    isVideo = isVideo
                )
            )
            // Deterministic spread-out perceptual hashes so unrelated photos do not cluster.
            val hash = spreadHash(i)
            insights[id] = MediaInsight(
                mediaId = id,
                dateModifiedSec = dateTaken / 1000L,
                dHash = hash,
                sharpnessScore = if (isBlurry) 3.0 else 140.0,
                meanBrightness = 120.0,
                isAnalyzed = true,
                screenshotCategory = if (isOtp) ScreenshotCategory.OTP_CODE else ScreenshotCategory.NONE
            )
        }

        val clusters = PerceptualHash.clusterSimilarItems(items, insights)
        // Every item must appear in at most one cluster.
        val clusteredIds = clusters.flatMap { cluster -> cluster.items.map { it.id } }
        assertEquals(clusteredIds.size, clusteredIds.toSet().size)

        val missions = MissionClassifier.buildMissions(
            items = items,
            insights = insights,
            decisions = emptyMap(),
            similarClusters = clusters,
            nowMs = now
        )
        val unsorted = missions.first { it.type == MissionType.ALL_UNSORTED }
        assertEquals(total, unsorted.itemCount)
        val otp = missions.first { it.type == MissionType.OTP_CODES }
        assertEquals(80, otp.itemCount) // 4000 / 50

        // Exact duplicates: one byte-identical copy proven by cached full digests.
        val shaA = "a".repeat(64)
        val shared = items[0]
        val copy = shared.copy(id = 900_001L, displayName = "copy_of_1.jpg", dateTakenMs = shared.dateTakenMs + day)
        val allWithCopy = items + copy
        val digests = mapOf(
            shared.id to ExactDigest(shared.id, shared.sizeBytes, shared.dateModifiedSec, shaA),
            copy.id to ExactDigest(copy.id, copy.sizeBytes, copy.dateModifiedSec, shaA)
        )
        val insightsWithCopy = insights + (
            copy.id to insights.getValue(shared.id).copy(mediaId = copy.id, dateModifiedSec = copy.dateModifiedSec)
            )
        val exactGroups = ExactDuplicateFinder.groupsFromDigests(allWithCopy, digests)
        assertEquals(1, exactGroups.size)
        assertEquals(setOf(shared.id, copy.id), exactGroups.first().items.map { it.id }.toSet())

        val plan = CleanupPlanner.build(
            items = allWithCopy,
            insights = insightsWithCopy,
            decisions = emptyMap(),
            similarClusters = clusters,
            protectedIds = setOf(items[10].id),
            protectedFolders = setOf("Downloads"),
            nowMs = now,
            request = CleanupRequest(1L shl 30, CleanupMode.BALANCED),
            exactDuplicateGroups = exactGroups
        )
        val selectedIds = plan.selectedItems.map { it.item.id }
        assertEquals(selectedIds.size, selectedIds.toSet().size)
        assertTrue(plan.selectedItems.none { it.item.bucketName == "Downloads" })
        assertTrue(plan.selectedItems.none { it.item.id == items[10].id })
        assertTrue(plan.selectedItems.none { it.item.id == shared.id })
        assertTrue(plan.selectedItems.any { it.item.id == copy.id && it.category == CleanupCategory.VERIFIED_IDENTICAL })
        assertEquals(plan.selectedItems.sumOf { it.item.sizeBytes }, plan.selectedBytes)
        assertTrue(plan.shortfallBytes >= 0L)

        // Simulator runs the planner for five options on the same fixture.
        val options = CleanupSimulator.compare(
            items = allWithCopy,
            insights = insightsWithCopy,
            decisions = emptyMap(),
            similarClusters = clusters,
            exactDuplicateGroups = exactGroups,
            protectedIds = setOf(items[10].id),
            protectedFolders = setOf("Downloads"),
            nowMs = now
        )
        assertEquals(5, options.size)
        assertTrue(options.all { option -> option.plan.selectedItems.none { it.item.bucketName == "Downloads" } })
    }

    private fun spreadHash(seed: Int): Long {
        var x = (seed + 1).toLong() * 0x9E3779B97F4A7C15uL.toLong()
        x = x xor (x ushr 30)
        x *= 0xBF58476D1CE4E5B9uL.toLong()
        x = x xor (x ushr 27)
        x *= 0x94D049BB133111EBuL.toLong()
        return x xor (x ushr 31)
    }
}
