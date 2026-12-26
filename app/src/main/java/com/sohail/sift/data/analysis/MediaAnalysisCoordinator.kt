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
import com.sohail.sift.data.local.SettingsRepository
import com.sohail.sift.data.local.TriageStore
import com.sohail.sift.data.media.MediaAnalyzer
import com.sohail.sift.data.model.MediaInsight
import com.sohail.sift.data.model.MediaItem
import com.sohail.sift.data.model.ScreenshotCategory
import com.sohail.sift.domain.ExactDigest
import com.sohail.sift.domain.ExactDuplicateFinder
import com.sohail.sift.domain.ScreenshotExtractor
import com.sohail.sift.domain.ScreenshotFacts
import com.sohail.sift.domain.ScreenshotTextClassifier
import com.sohail.sift.domain.StreamDigestSource
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn

data class AnalysisProgress(
    val processed: Int,
    val total: Int,
    val latestBatch: Map<Long, MediaInsight>,
    val latestDigests: Map<Long, ExactDigest> = emptyMap(),
    val latestFacts: Map<Long, ScreenshotFacts> = emptyMap()
)

/**
 * Incrementally computes:
 * - 64-bit dHash, Laplacian sharpness, brightness and clipping ratios on small thumbnails,
 * - full SHA-256 digests only for files that share a size with another gallery item (size cap 256 MB),
 * - OCR category for screenshots,
 * - optional derived screenshot facts (dates, amounts, merchants, URLs, reference codes) when the
 *   Screenshot Intelligence index is turned on. Raw OCR text and OTP digits are never stored.
 *
 * Results are cached in SQLite keyed by (mediaId, dateModifiedSec, analysis version).
 */
class MediaAnalysisCoordinator(
    private val context: Context,
    private val triageStore: TriageStore,
    private val settingsRepository: SettingsRepository? = null
) : MediaAnalyzer {

    private val resolver = context.contentResolver

    override fun analyzeMissing(
        items: List<MediaItem>,
        existingInsights: Map<Long, MediaInsight>,
        existingDigests: Map<Long, ExactDigest>,
        existingFacts: Map<Long, ScreenshotFacts>
    ): Flow<AnalysisProgress> = flow {
        val indexEnabled = settingsRepository?.let { repo ->
            runCatching { repo.settingsFlow.first().screenshotIndexEnabled }.getOrDefault(false)
        } ?: false

        val pendingDigestsEstimate = runCatching {
            ExactDuplicateFinder.missingDigestCount(items, existingDigests)
        }.getOrDefault(0)

        val pending = items.filter { item ->
            if (item.isVideo) return@filter false
            val cached = existingInsights[item.id]
            val sameVersion = cached != null && cached.isAnalyzed &&
                cached.dateModifiedSec == item.dateModifiedSec &&
                cached.analysisVersion >= MediaInsight.CURRENT_ANALYSIS_VERSION
            val missingQuality = !sameVersion
            val missingOcr = MissionClassifier.isScreenshot(item) &&
                (cached?.screenshotCategory ?: ScreenshotCategory.UNKNOWN) == ScreenshotCategory.UNKNOWN
            val missingFacts = indexEnabled && MissionClassifier.isScreenshot(item) && sameVersion &&
                cached?.screenshotCategory != null &&
                cached.screenshotCategory != ScreenshotCategory.UNKNOWN &&
                existingFacts[item.id] == null
            missingQuality || missingOcr || missingFacts
        }

        val total = pendingDigestsEstimate + pending.size
        if (total == 0) {
            emit(AnalysisProgress(0, 0, emptyMap()))
            return@flow
        }

        var processed = 0
        val digestDelta = HashMap<Long, ExactDigest>()
        if (pendingDigestsEstimate > 0) {
            val source = StreamDigestSource { mediaItem ->
                runCatching { resolver.openInputStream(mediaItem.uriString.toUri()) }.getOrNull()
            }
            ExactDuplicateFinder.findGroups(
                items = items,
                cached = existingDigests,
                source = source,
                onDigests = { chunk ->
                    triageStore.upsertDigests(chunk)
                    chunk.forEach { digestDelta[it.mediaId] = it }
                    emit(
                        AnalysisProgress(
                            processed = processed + chunk.size,
                            total = total,
                            latestBatch = emptyMap(),
                            latestDigests = digestDelta.toMap()
                        )
                    )
                }
            )
            // Report the digest pass as done even when the probe filter skipped full hashing.
            processed = pendingDigestsEstimate
        }

        val dbBatch = mutableListOf<MediaInsight>()
        val factBatch = mutableListOf<Pair<Long, ScreenshotFacts>>()
        val deltaMap = HashMap<Long, MediaInsight>()
        val factDelta = HashMap<Long, ScreenshotFacts>()
        var processedInsights = 0

        for (item in pending) {
            currentCoroutineContext().ensureActive()
            val analyzed = analyzeSingleItem(item, existingInsights[item.id], indexEnabled, existingFacts)
            if (analyzed != null) {
                val (insight, facts) = analyzed
                dbBatch.add(insight)
                deltaMap[insight.mediaId] = insight
                if (facts != null) {
                    factBatch.add(insight.mediaId to facts)
                    factDelta[insight.mediaId] = facts
                }
            }
            processedInsights++

            val isLast = processedInsights == pending.size
            if (processedInsights % 64 == 0 || isLast) {
                if (dbBatch.isNotEmpty()) {
                    triageStore.upsertInsights(dbBatch.toList())
                    dbBatch.clear()
                }
                if (factBatch.isNotEmpty()) {
                    triageStore.upsertScreenshotFacts(factBatch.toList())
                    factBatch.clear()
                }
                emit(
                    AnalysisProgress(
                        processed = processed + processedInsights,
                        total = total,
                        latestBatch = deltaMap.toMap(),
                        latestFacts = factDelta.toMap()
                    )
                )
                deltaMap.clear()
                factDelta.clear()
                // Yield briefly so UI rendering and thermal headroom stay responsive on huge libraries.
                delay(8)
            }
        }
        if (pending.isEmpty()) {
            emit(AnalysisProgress(processed = total, total = total, latestBatch = emptyMap()))
        }
    }.flowOn(Dispatchers.IO)

    private suspend fun analyzeSingleItem(
        item: MediaItem,
        existing: MediaInsight?,
        indexEnabled: Boolean,
        existingFacts: Map<Long, ScreenshotFacts>
    ): Pair<MediaInsight, ScreenshotFacts?>? {
        val uri = item.uriString.toUri()
        val isScreenshot = MissionClassifier.isScreenshot(item)
        val sameVersion = existing != null && existing.isAnalyzed &&
            existing.dateModifiedSec == item.dateModifiedSec &&
            existing.analysisVersion >= MediaInsight.CURRENT_ANALYSIS_VERSION

        val cachedInsight = if (sameVersion) existing else null
        val qualityResult: Pair<Long, QualityMetrics> = (if (cachedInsight != null) {
            Triple(
                cachedInsight.dHash,
                QualityMetrics(
                    sharpnessScore = cachedInsight.sharpnessScore,
                    meanBrightness = cachedInsight.meanBrightness,
                    highlightClippingRatio = cachedInsight.highlightClippingRatio,
                    shadowClippingRatio = cachedInsight.shadowClippingRatio
                ),
                true
            )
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
                    Triple(dHash, quality, true)
                } finally {
                    bitmap.recycle()
                }
            }.getOrNull()
        })?.let { (hash, metrics, _) -> hash to metrics } ?: return null

        val category: ScreenshotCategory
        var facts: ScreenshotFacts? = null

        if (!isScreenshot) {
            category = ScreenshotCategory.NONE
        } else {
            val cachedCategory = existing?.screenshotCategory ?: ScreenshotCategory.UNKNOWN
            val categoryKnown = sameVersion && cachedCategory != ScreenshotCategory.UNKNOWN
            val needsFacts = indexEnabled && existingFacts[item.id] == null
            if (categoryKnown && !needsFacts) {
                category = cachedCategory
            } else {
                val recognizedText = ScreenshotOcrRecognizer.recognizeText(context, uri)
                if (recognizedText == null) {
                    // OCR failed or was cancelled: keep UNKNOWN so the next session retries it.
                    category = existing?.screenshotCategory ?: ScreenshotCategory.UNKNOWN
                } else {
                    val classified = if (categoryKnown) {
                        cachedCategory
                    } else {
                        ScreenshotTextClassifier.classify(recognizedText, item.width, item.height)
                    }
                    if (indexEnabled) {
                        facts = ScreenshotExtractor.extract(recognizedText, categoryHint = classified).toFacts()
                    }
                    category = classified
                }
            }
        }

        val insight = MediaInsight(
            mediaId = item.id,
            dateModifiedSec = item.dateModifiedSec,
            dHash = qualityResult.first,
            sharpnessScore = qualityResult.second.sharpnessScore,
            meanBrightness = qualityResult.second.meanBrightness,
            isAnalyzed = true,
            screenshotCategory = category,
            highlightClippingRatio = qualityResult.second.highlightClippingRatio,
            shadowClippingRatio = qualityResult.second.shadowClippingRatio,
            analysisVersion = MediaInsight.CURRENT_ANALYSIS_VERSION
        )
        return insight to facts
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
