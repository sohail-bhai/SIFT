package com.sohail.sift.domain

import com.sohail.sift.data.analysis.QualityMetrics
import com.sohail.sift.data.analysis.ImageQualityAnalyzer
import com.sohail.sift.data.model.MediaInsight
import com.sohail.sift.data.model.MediaItem
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class BestShotEngineTest {

    private fun item(
        id: Long,
        bucket: String = "Camera",
        width: Int = 4000,
        height: Int = 3000,
        size: Long = 4_000_000L
    ) = MediaItem(
        id = id,
        uriString = "content://media/$id",
        displayName = "shot_$id.jpg",
        mimeType = "image/jpeg",
        sizeBytes = size,
        dateTakenMs = 1_700_000_000_000L + id,
        dateModifiedSec = 100L,
        width = width,
        height = height,
        durationMs = 0L,
        bucketName = bucket,
        relativePath = "DCIM/$bucket/",
        isVideo = false
    )

    private fun insight(
        id: Long,
        sharpness: Double = 200.0,
        brightness: Double = 125.0,
        highlight: Double = 0.01,
        shadow: Double = 0.01,
        analyzed: Boolean = true
    ) = MediaInsight(
        mediaId = id,
        dateModifiedSec = 100L,
        dHash = id,
        sharpnessScore = sharpness,
        meanBrightness = brightness,
        isAnalyzed = analyzed,
        highlightClippingRatio = highlight,
        shadowClippingRatio = shadow
    )

    @Test
    fun `sharp well exposed unclipped photo wins with explanations`() {
        val sharp = item(1L)
        val clipped = item(2L)
        val blurry = item(3L)
        val insights = mapOf(
            1L to insight(1L, sharpness = 300.0, brightness = 128.0, highlight = 0.01, shadow = 0.01),
            2L to insight(2L, sharpness = 280.0, brightness = 128.0, highlight = 0.45, shadow = 0.20),
            3L to insight(3L, sharpness = 5.0, brightness = 20.0, highlight = 0.0, shadow = 0.40)
        )
        val result = BestShotEngine.rank(listOf(sharp, clipped, blurry), insights)
        assertEquals(1L, result.bestMediaId)
        assertEquals(1L, result.ranked.first().mediaId)
        assertTrue(result.explanation.contains("shot_1.jpg"))
        assertNotNull(result.alternativeMediaId)
        assertTrue(result.ranked.first().reasons.any { it.contains("clipped", ignoreCase = true) } ||
            result.ranked.first().reasons.any { it.contains("detail", ignoreCase = true) })
        assertTrue(result.ranked.first { it.mediaId == 2L }.reasons.any { it.contains("clipped", ignoreCase = true) })
    }

    @Test
    fun `original camera photo beats an identical quality chat copy`() {
        val camera = item(1L, bucket = "Camera")
        val chat = item(2L, bucket = "WhatsApp Images")
        val insights = mapOf(
            1L to insight(1L, sharpness = 150.0, brightness = 120.0),
            2L to insight(2L, sharpness = 150.0, brightness = 120.0)
        )
        val result = BestShotEngine.rank(listOf(chat, camera), insights)
        assertEquals(1L, result.bestMediaId)
        assertTrue(result.ranked.first { it.mediaId == 1L }.reasons.any { it.contains("Original") })
        assertFalse(result.ranked.first { it.mediaId == 2L }.reasons.any { it.contains("Original") })
    }

    @Test
    fun `suggestMultiple returns distinct suggestions and unanalyzed items score zero`() {
        val a = item(1L)
        val b = item(2L)
        val c = item(3L)
        val insights = mapOf(
            1L to insight(1L, sharpness = 400.0, brightness = 60.0), // sharp but dark
            2L to insight(2L, sharpness = 150.0, brightness = 128.0), // balanced exposure
            3L to insight(3L, analyzed = false)
        )
        val suggestions = BestShotEngine.suggestMultiple(listOf(a, b, c), insights, count = 2)
        assertEquals(2, suggestions.size)
        assertEquals(2, suggestions.map { it.mediaId }.toSet().size)
        assertEquals(0.0, BestShotEngine.rank(listOf(c), insights).ranked.first().score, 0.0001)
    }

    @Test
    fun `smartphone quality analyzer measures clipping ratios`() {
        // Half the pixels are white and half are black.
        val grid = IntArray(32 * 32) { i -> if (i < 512) 255 else 0 }
        val metrics = ImageQualityAnalyzer.analyzeGrayscaleGrid(grid, 32, 32)
        assertEquals(0.5, metrics.highlightClippingRatio, 0.0001)
        assertEquals(0.5, metrics.shadowClippingRatio, 0.0001)
        assertEquals(127.5, metrics.meanBrightness, 0.001)

        val flat = IntArray(16 * 16) { 120 }
        val normal = ImageQualityAnalyzer.analyzeGrayscaleGrid(flat, 16, 16)
        assertEquals(0.0, normal.highlightClippingRatio, 0.0001)
        assertEquals(0.0, normal.shadowClippingRatio, 0.0001)
        // Two-argument constructor stays compatible with cached data.
        assertEquals(0.0, QualityMetrics(10.0, 100.0).highlightClippingRatio, 0.0001)
    }
}
