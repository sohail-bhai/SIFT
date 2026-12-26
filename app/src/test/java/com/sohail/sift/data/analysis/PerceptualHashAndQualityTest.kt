package com.sohail.sift.data.analysis

import com.sohail.sift.data.model.MediaInsight
import com.sohail.sift.data.model.MediaItem
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PerceptualHashAndQualityTest {

    @Test
    fun `computeDHash detects identical gradients as zero Hamming distance`() {
        val gradientA = IntArray(9 * 8) { idx ->
            val x = idx % 9
            x * 25
        }
        val gradientB = IntArray(9 * 8) { idx ->
            val x = idx % 9
            x * 26
        }
        val hashA = PerceptualHash.computeDHash(gradientA)
        val hashB = PerceptualHash.computeDHash(gradientB)

        assertEquals(0, PerceptualHash.hammingDistance(hashA, hashB))
    }

    @Test
    fun `computeDHash separates opposite patterns with large Hamming distance`() {
        val leftBright = IntArray(9 * 8) { idx -> 255 - (idx % 9) * 28 }
        val rightBright = IntArray(9 * 8) { idx -> (idx % 9) * 28 }

        val hashLeft = PerceptualHash.computeDHash(leftBright)
        val hashRight = PerceptualHash.computeDHash(rightBright)

        assertTrue(PerceptualHash.hammingDistance(hashLeft, hashRight) >= 48)
    }

    @Test
    fun `analyzeGrayscaleGrid distinguishes sharp checkerboard from blurry flat image and dark pocket frame`() {
        val width = 32
        val height = 32

        val sharpGrid = IntArray(width * height) { i ->
            val x = i % width
            val y = i / width
            if ((x + y) % 2 == 0) 240 else 20
        }
        val flatBlurry = IntArray(width * height) { 120 }
        val pocketDark = IntArray(width * height) { 4 }

        val sharpMetrics = ImageQualityAnalyzer.analyzeGrayscaleGrid(sharpGrid, width, height)
        val blurryMetrics = ImageQualityAnalyzer.analyzeGrayscaleGrid(flatBlurry, width, height)
        val darkMetrics = ImageQualityAnalyzer.analyzeGrayscaleGrid(pocketDark, width, height)

        assertTrue(sharpMetrics.sharpnessScore > 1000.0)
        assertFalse(ImageQualityAnalyzer.isLikelyBlurryOrBlank(sharpMetrics, isScreenshot = false))

        assertTrue(blurryMetrics.sharpnessScore < 5.0)
        assertTrue(ImageQualityAnalyzer.isLikelyBlurryOrBlank(blurryMetrics, isScreenshot = false))
        // Screenshots can have large flat regions and should not be flagged purely by low variance
        assertFalse(ImageQualityAnalyzer.isLikelyBlurryOrBlank(blurryMetrics, isScreenshot = true))

        assertTrue(darkMetrics.meanBrightness < 10.0)
        assertTrue(ImageQualityAnalyzer.isLikelyBlurryOrBlank(darkMetrics, isScreenshot = false))
    }

    @Test
    fun `clusterSimilarItems groups near-identical burst photos and marks sharpest candidate`() {
        val baseTime = 1_700_000_000_000L
        val items = listOf(
            fakePhoto(1L, "Camera", baseTime, 2_000_000L),
            fakePhoto(2L, "Camera", baseTime + 5_000L, 2_100_000L),
            fakePhoto(3L, "Camera", baseTime + 9_000L, 1_900_000L),
            fakePhoto(4L, "Camera", baseTime + 86_400_000L, 3_000_000L)
        )
        val insights = mapOf(
            1L to MediaInsight(1L, 100L, dHash = 0b10101010L, sharpnessScore = 180.0, meanBrightness = 120.0, isAnalyzed = true),
            2L to MediaInsight(2L, 100L, dHash = 0b10101011L, sharpnessScore = 490.0, meanBrightness = 125.0, isAnalyzed = true),
            3L to MediaInsight(3L, 100L, dHash = 0b10101110L, sharpnessScore = 95.0, meanBrightness = 118.0, isAnalyzed = true),
            4L to MediaInsight(4L, 100L, dHash = -1L, sharpnessScore = 300.0, meanBrightness = 130.0, isAnalyzed = true)
        )

        val clusters = PerceptualHash.clusterSimilarItems(items, insights)
        assertEquals(1, clusters.size)
        val cluster = clusters.first()
        assertEquals(listOf(1L, 2L, 3L), cluster.items.map { it.id })
        assertEquals(2L, cluster.sharpestMediaId)
        assertEquals(6_000_000L, cluster.totalBytes)
    }

    @Test
    fun `clusterSimilarItems also catches cross-folder exact or near clones days apart`() {
        val day1 = 1_700_000_000_000L
        val day5 = day1 + 5L * 86_400_000L
        val items = listOf(
            fakePhoto(10L, "WhatsApp Images", day1, 500_000L),
            fakePhoto(11L, "Download", day5, 500_000L)
        )
        val insights = mapOf(
            10L to MediaInsight(10L, 100L, dHash = 0x12345678L, sharpnessScore = 240.0, meanBrightness = 140.0, isAnalyzed = true),
            11L to MediaInsight(11L, 100L, dHash = 0x12345679L, sharpnessScore = 210.0, meanBrightness = 140.0, isAnalyzed = true)
        )

        val clusters = PerceptualHash.clusterSimilarItems(items, insights)
        assertEquals(1, clusters.size)
        assertEquals(setOf(10L, 11L), clusters.first().items.map { it.id }.toSet())
        assertEquals(10L, clusters.first().sharpestMediaId)
    }

    private fun fakePhoto(id: Long, bucket: String, dateTakenMs: Long, sizeBytes: Long) = MediaItem(
        id = id,
        uriString = "content://media/external/images/media/$id",
        displayName = "IMG_$id.jpg",
        mimeType = "image/jpeg",
        sizeBytes = sizeBytes,
        dateTakenMs = dateTakenMs,
        dateModifiedSec = dateTakenMs / 1000L,
        width = 4000,
        height = 3000,
        durationMs = 0L,
        bucketName = bucket,
        relativePath = "DCIM/$bucket/",
        isVideo = false
    )
}
