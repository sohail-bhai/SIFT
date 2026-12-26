package com.sohail.sift.data.analysis

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.net.Uri
import android.os.Build
import android.util.Size
import androidx.core.graphics.scale
import androidx.core.net.toUri
import com.sohail.sift.data.local.TriageStore
import com.sohail.sift.data.media.MediaAnalyzer
import com.sohail.sift.data.model.MediaInsight
import com.sohail.sift.data.model.MediaItem
import com.sohail.sift.data.model.ScreenshotCategory
import com.sohail.sift.domain.ScreenshotTextClassifier
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn

data class AnalysisProgress(
    val processed: Int,
    val total: Int,
    val latestBatch: Map<Long, MediaInsight>
)

/**
 * Incrementally computes 64-bit dHash and Laplacian sharpness/brightness scores on small thumbnails
 * and caches results in SQLite keyed by (mediaId, dateModifiedSec).
 */
class MediaAnalysisCoordinator(
    private val context: Context,
    private val triageStore: TriageStore
) : MediaAnalyzer {

    private val resolver = context.contentResolver

    override fun analyzeMissing(
        items: List<MediaItem>,
        existingInsights: Map<Long, MediaInsight>
    ): Flow<AnalysisProgress> = flow {
        val pending = items.filter { item ->
            if (item.isVideo) return@filter false
            val cached = existingInsights[item.id]
            val missingQuality = cached == null || !cached.isAnalyzed || cached.dateModifiedSec != item.dateModifiedSec
            val missingOcr = MissionClassifier.isScreenshot(item) &&
                (cached?.screenshotCategory ?: ScreenshotCategory.UNKNOWN) == ScreenshotCategory.UNKNOWN
            missingQuality || missingOcr
        }

        if (pending.isEmpty()) {
            emit(AnalysisProgress(0, 0, emptyMap()))
            return@flow
        }

        val dbBatch = mutableListOf<MediaInsight>()
        val deltaMap = HashMap<Long, MediaInsight>()
        var processed = 0
        val total = pending.size

        for (item in pending) {
            currentCoroutineContext().ensureActive()
            val insight = analyzeSingleItem(item, existingInsights[item.id])
            if (insight != null) {
                dbBatch.add(insight)
                deltaMap[insight.mediaId] = insight
            }
            processed++

            if (processed % 64 == 0 || processed == total) {
                if (dbBatch.isNotEmpty()) {
                    triageStore.upsertInsights(dbBatch.toList())
                    dbBatch.clear()
                }
                emit(AnalysisProgress(processed = processed, total = total, latestBatch = deltaMap.toMap()))
                deltaMap.clear()
                // Yield briefly so UI rendering and thermal headroom stay responsive on huge libraries.
                delay(8)
            }
        }
    }.flowOn(Dispatchers.IO)

    private suspend fun analyzeSingleItem(
        item: MediaItem,
        existing: MediaInsight?
    ): MediaInsight? {
        val uri = item.uriString.toUri()
        val isScreenshot = MissionClassifier.isScreenshot(item)

        val qualityResult: Pair<Long, QualityMetrics> = (if (
            existing != null && existing.isAnalyzed && existing.dateModifiedSec == item.dateModifiedSec
        ) {
            existing.dHash to QualityMetrics(existing.sharpnessScore, existing.meanBrightness)
        } else {
            runCatching {
                val bitmap = loadSmallThumbnail(uri) ?: return@runCatching null
                try {
                    val hashGrid = sampleGrayscale(bitmap, PerceptualHash.HASH_GRID_WIDTH, PerceptualHash.HASH_GRID_HEIGHT)
                    val dHash = PerceptualHash.computeDHash(hashGrid)
                    val qualityGridSize = 32
                    val qualityGrid = sampleGrayscale(bitmap, qualityGridSize, qualityGridSize)
                    val quality = ImageQualityAnalyzer.analyzeGrayscaleGrid(
                        pixels = qualityGrid,
                        width = qualityGridSize,
                        height = qualityGridSize
                    )
                    dHash to quality
                } finally {
                    bitmap.recycle()
                }
            }.getOrNull()
        }) ?: return null

        val screenshotCategory = if (!isScreenshot) {
            ScreenshotCategory.NONE
        } else if (existing != null &&
            existing.dateModifiedSec == item.dateModifiedSec &&
            existing.screenshotCategory != ScreenshotCategory.UNKNOWN
        ) {
            existing.screenshotCategory
        } else {
            val recognizedText = ScreenshotOcrRecognizer.recognizeText(context, uri)
            if (recognizedText == null) {
                // OCR failed or was cancelled: keep UNKNOWN so the next session retries it.
                existing?.screenshotCategory ?: ScreenshotCategory.UNKNOWN
            } else {
                ScreenshotTextClassifier.classify(recognizedText, item.width, item.height)
            }
        }

        return MediaInsight(
            mediaId = item.id,
            dateModifiedSec = item.dateModifiedSec,
            dHash = qualityResult.first,
            sharpnessScore = qualityResult.second.sharpnessScore,
            meanBrightness = qualityResult.second.meanBrightness,
            isAnalyzed = true,
            screenshotCategory = screenshotCategory
        )
    }

    private fun loadSmallThumbnail(uri: Uri): Bitmap? {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val thumb = runCatching {
                resolver.loadThumbnail(uri, Size(96, 96), null)
            }.getOrNull()
            if (thumb != null) return thumb
        }

        return runCatching {
            val boundsOpts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            resolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, boundsOpts) }
            val maxDim = maxOf(boundsOpts.outWidth, boundsOpts.outHeight).coerceAtLeast(1)
            val sampleSize = (maxDim / 96).coerceAtLeast(1)
            val decodeOpts = BitmapFactory.Options().apply {
                inSampleSize = sampleSize
                inPreferredConfig = Bitmap.Config.RGB_565
            }
            resolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, decodeOpts) }
        }.getOrNull()
    }

    private fun sampleGrayscale(source: Bitmap, targetWidth: Int, targetHeight: Int): IntArray {
        val scaled = source.scale(targetWidth, targetHeight)
        return try {
            val pixels = IntArray(targetWidth * targetHeight)
            scaled.getPixels(pixels, 0, targetWidth, 0, 0, targetWidth, targetHeight)
            IntArray(pixels.size) { i ->
                val c = pixels[i]
                // Standard Rec. 601 integer luma approximation
                (299 * Color.red(c) + 587 * Color.green(c) + 114 * Color.blue(c)) / 1000
            }
        } finally {
            if (scaled !== source) {
                scaled.recycle()
            }
        }
    }
}
