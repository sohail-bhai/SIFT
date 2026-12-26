package com.sohail.sift.data.analysis

import com.sohail.sift.data.model.MediaInsight
import com.sohail.sift.data.model.MediaItem
import kotlin.math.abs

/**
 * Group of visually similar burst photos or cross-folder duplicate clones detected locally via dHash.
 */
data class SimilarCluster(
    val clusterId: String,
    val items: List<MediaItem>,
    val sharpestMediaId: Long,
    val totalBytes: Long
)

/**
 * On-device 64-bit Difference Hash (dHash) implementation for near-duplicate & cross-folder clone detection.
 */
object PerceptualHash {

    const val HASH_GRID_WIDTH = 9
    const val HASH_GRID_HEIGHT = 8
    const val DEFAULT_MAX_HAMMING_DISTANCE = 8
    const val CROSS_FOLDER_CLONE_HAMMING = 3
    const val DEFAULT_MAX_TIME_GAP_MS = 15L * 60L * 1000L

    /**
     * Computes a 64-bit horizontal gradient difference hash from a 9x8 (72-pixel) luminance array.
     */
    fun computeDHash(grayscale9x8: IntArray): Long {
        require(grayscale9x8.size >= HASH_GRID_WIDTH * HASH_GRID_HEIGHT) {
            "Expected at least 72 grayscale pixels (9x8), got ${grayscale9x8.size}"
        }
        var hash = 0L
        var bit = 0
        for (row in 0 until HASH_GRID_HEIGHT) {
            val rowOffset = row * HASH_GRID_WIDTH
            for (col in 0 until HASH_GRID_WIDTH - 1) {
                if (grayscale9x8[rowOffset + col] > grayscale9x8[rowOffset + col + 1]) {
                    hash = hash or (1L shl bit)
                }
                bit++
            }
        }
        return hash
    }

    fun hammingDistance(hashA: Long, hashB: Long): Int {
        return java.lang.Long.bitCount(hashA xor hashB)
    }

    /**
     * Groups near-identical bursts (time window) and cross-folder clones (matching resolution + <=3 bits diff),
     * ranking the sharpest photo in each cluster.
     */
    fun clusterSimilarItems(
        items: List<MediaItem>,
        insights: Map<Long, MediaInsight>,
        maxHammingDistance: Int = DEFAULT_MAX_HAMMING_DISTANCE,
        maxTimeGapMs: Long = DEFAULT_MAX_TIME_GAP_MS
    ): List<SimilarCluster> {
        val candidates = items
            .filter { !it.isVideo && insights[it.id]?.isAnalyzed == true }
            .sortedBy { it.dateTakenMs }

        if (candidates.size < 2) return emptyList()

        val assigned = HashSet<Long>(candidates.size)
        val clusters = mutableListOf<SimilarCluster>()

        // Pass 1: Chronological burst & same-scene clusters
        for (i in candidates.indices) {
            val seed = candidates[i]
            if (seed.id in assigned) continue

            val seedInsight = insights[seed.id] ?: continue
            val group = mutableListOf(seed)

            for (j in (i + 1) until candidates.size) {
                val other = candidates[j]
                if (other.id in assigned) continue

                val timeGap = abs(other.dateTakenMs - seed.dateTakenMs)
                if (timeGap > maxTimeGapMs) break

                val otherInsight = insights[other.id] ?: continue
                val dist = hammingDistance(seedInsight.dHash, otherInsight.dHash)
                val sameBurstWindow = seed.bucketName == other.bucketName && timeGap <= 30_000L
                val threshold = if (sameBurstWindow) maxHammingDistance + 2 else maxHammingDistance

                if (dist <= threshold) {
                    group.add(other)
                }
            }

            if (group.size >= 2) {
                group.forEach { assigned.add(it.id) }
                clusters.add(buildCluster(group, insights))
            }
        }

        // Pass 2: Cross-folder exact/near clones (same resolution, <= 3 bits apart).
        // Two 64-bit hashes within 3 bits must share at least one of four 16-bit bands.
        // Band indexing finds every match in near-linear time, so no slice cap is needed.
        val byResolution = candidates
            .filter { it.id !in assigned && it.width > 0 && it.height > 0 }
            .groupBy { it.width to it.height }

        for ((dims, bucket) in byResolution) {
            if (bucket.size < 2) continue
            val bandIndex = HashMap<HashBandKey, MutableList<MediaItem>>()
            for (item in bucket) {
                val hash = insights[item.id]?.dHash ?: continue
                for (band in 0 until HASH_BANDS) {
                    val key = HashBandKey(dims.first, dims.second, band, bandBits(hash, band))
                    bandIndex.getOrPut(key) { ArrayList() }.add(item)
                }
            }
            for (seed in bucket) {
                if (seed.id in assigned) continue
                val seedHash = insights[seed.id]?.dHash ?: continue
                val group = mutableListOf(seed)
                val seen = HashSet<Long>()
                for (band in 0 until HASH_BANDS) {
                    val key = HashBandKey(dims.first, dims.second, band, bandBits(seedHash, band))
                    val matches = bandIndex[key] ?: continue
                    for (other in matches) {
                        if (other.id == seed.id || other.id in assigned || !seen.add(other.id)) continue
                        val otherHash = insights[other.id]?.dHash ?: continue
                        if (hammingDistance(seedHash, otherHash) <= CROSS_FOLDER_CLONE_HAMMING) {
                            group.add(other)
                        }
                    }
                }
                if (group.size >= 2) {
                    group.forEach { assigned.add(it.id) }
                    clusters.add(buildCluster(group, insights))
                }
            }
        }

        // Pass 3: Cross-folder resized forwards (e.g. Camera original vs WhatsApp forward).
        // Hashes within 2 bits share a 16-bit band, and matching ratios land in nearby
        // 0.025-wide aspect buckets. Band lookup covers the whole library with no slice cap.
        val forwardIndex = HashMap<AspectBandKey, MutableList<MediaItem>>()
        for (item in candidates) {
            if (item.id in assigned || item.width <= 0 || item.height <= 0) continue
            if (!MissionClassifier.isChatOrDownload(item) || MissionClassifier.isScreenshot(item)) continue
            val hash = insights[item.id]?.dHash ?: continue
            val aspectBucket = aspectBucketOf(item.width, item.height)
            for (band in 0 until HASH_BANDS) {
                val key = AspectBandKey(aspectBucket, band, bandBits(hash, band))
                forwardIndex.getOrPut(key) { ArrayList() }.add(item)
            }
        }
        val originals = candidates.filter {
            it.id !in assigned && it.width > 0 && it.height > 0 &&
                !MissionClassifier.isChatOrDownload(it) && !MissionClassifier.isScreenshot(it)
        }
        for (orig in originals) {
            if (orig.id in assigned) continue
            val origHash = insights[orig.id]?.dHash ?: continue
            val origRatio = orig.width.toFloat() / orig.height.toFloat()
            val bucket = aspectBucketOf(orig.width, orig.height)
            val matchedForwards = mutableListOf<MediaItem>()
            val seen = HashSet<Long>()
            for (band in 0 until HASH_BANDS) {
                val bits = bandBits(origHash, band)
                for (candidateBucket in bucket - 1..bucket + 1) {
                    val matches = forwardIndex[AspectBandKey(candidateBucket, band, bits)] ?: continue
                    for (fwd in matches) {
                        if (fwd.id in assigned || fwd.id == orig.id || !seen.add(fwd.id)) continue
                        val fwdRatio = fwd.width.toFloat() / fwd.height.toFloat()
                        if (abs(origRatio - fwdRatio) > 0.025f) continue
                        val fwdHash = insights[fwd.id]?.dHash ?: continue
                        if (hammingDistance(origHash, fwdHash) <= 2) {
                            matchedForwards.add(fwd)
                        }
                    }
                }
            }
            if (matchedForwards.isNotEmpty()) {
                val group = listOf(orig) + matchedForwards
                group.forEach { assigned.add(it.id) }
                clusters.add(buildCluster(group, insights))
            }
        }

        return clusters.sortedByDescending { it.totalBytes }
    }

    /**
     * Collects secondary copy IDs in chat/download folders when a better Camera/original exists in the same cluster.
     */
    fun collectForwardDuplicateIds(clusters: List<SimilarCluster>): Set<Long> {
        val dupIds = HashSet<Long>()
        for (cluster in clusters) {
            val hasNonChatBest = cluster.items.any { it.id == cluster.sharpestMediaId && !MissionClassifier.isChatOrDownload(it) }
            if (!hasNonChatBest && cluster.items.map { it.bucketName }.distinct().size <= 1) continue
            for (item in cluster.items) {
                if (item.id != cluster.sharpestMediaId && MissionClassifier.isChatOrDownload(item)) {
                    dupIds.add(item.id)
                }
            }
        }
        return dupIds
    }

    private const val HASH_BANDS = 4

    private data class HashBandKey(val width: Int, val height: Int, val band: Int, val bits: Int)
    private data class AspectBandKey(val aspectBucket: Int, val band: Int, val bits: Int)

    private fun bandBits(hash: Long, band: Int): Int =
        ((hash ushr (band * 16)) and 0xFFFFL).toInt()

    private fun aspectBucketOf(width: Int, height: Int): Int =
        ((width.toDouble() / height.toDouble()) * 40.0).toInt()

    private fun buildCluster(
        group: List<MediaItem>,
        insights: Map<Long, MediaInsight>
    ): SimilarCluster {
        val best = group.maxByOrNull { item ->
            val sharpness = insights[item.id]?.sharpnessScore ?: 0.0
            val megapixels = (item.width.toLong() * item.height.toLong()) / 1_000_000.0
            val originalCameraBonus = if (!MissionClassifier.isChatOrDownload(item) && !MissionClassifier.isScreenshot(item)) 15.0 else 0.0
            sharpness + megapixels + originalCameraBonus
        } ?: group.first()

        return SimilarCluster(
            clusterId = "cluster_${group.first().id}",
            items = group,
            sharpestMediaId = best.id,
            totalBytes = group.sumOf { it.sizeBytes }
        )
    }
}
