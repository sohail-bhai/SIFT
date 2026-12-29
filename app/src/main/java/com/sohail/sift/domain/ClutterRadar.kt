package com.sohail.sift.domain

import com.sohail.sift.data.analysis.ImageQualityAnalyzer
import com.sohail.sift.data.analysis.MissionClassifier
import com.sohail.sift.data.analysis.QualityMetrics
import com.sohail.sift.data.model.MediaInsight
import com.sohail.sift.data.model.MediaItem
import com.sohail.sift.data.model.TriageDecision

/** One clutter category found by the radar among new items. */
data class RadarClutterBucket(
    val label: String,
    val count: Int,
    val bytes: Long
)

/**
 * Result of one radar scan. [newCount] counts unsorted items that arrived after the
 * baseline time; [clutterCount] is the subset that looks like clutter.
 */
data class RadarReport(
    val isEnabled: Boolean = false,
    val isBaselineSet: Boolean = false,
    val baselineAtMs: Long = 0L,
    val newCount: Int = 0,
    val newBytes: Long = 0L,
    val clutterCount: Int = 0,
    val clutterBytes: Long = 0L,
    val buckets: List<RadarClutterBucket> = emptyList(),
    val newestNewMs: Long? = null
) {
    val hasNews: Boolean get() = newCount > 0
}

/**
 * Pure SIFT Radar detection. Opt-in. It compares the current unsorted gallery against a
 * baseline time set when radar was enabled or the last report was dismissed.
 *
 * New means: item date (date taken, else modified time) is strictly after the baseline,
 * and the item has no decision yet. Nothing is deleted or binned by the radar; it only
 * reports. Notifications need a device and are not part of this class.
 */
object ClutterRadar {

    fun scan(
        items: List<MediaItem>,
        insights: Map<Long, MediaInsight>,
        decisions: Map<Long, TriageDecision>,
        isEnabled: Boolean,
        baselineAtMs: Long,
        nowMs: Long,
        protectedIds: Set<Long> = emptySet(),
        protectedFolders: Set<String> = emptySet()
    ): RadarReport {
        if (!isEnabled) return RadarReport(isEnabled = false)
        if (baselineAtMs <= 0L) {
            return RadarReport(isEnabled = true, isBaselineSet = false, baselineAtMs = 0L)
        }

        var newCount = 0
        var newBytes = 0L
        var clutterCount = 0
        var clutterBytes = 0L
        var newestMs: Long? = null
        var screenshotCount = 0
        var screenshotBytes = 0L
        var chatCount = 0
        var chatBytes = 0L
        var blurryCount = 0
        var blurryBytes = 0L
        var heavyVideoCount = 0
        var heavyVideoBytes = 0L

        for (item in items) {
            if (ProtectionEngine.isHardProtected(item, protectedIds, protectedFolders)) continue
            if (decisions[item.id] != null) continue
            val stamp = item.dateTakenMs.takeIf { it > 0L } ?: (item.dateModifiedSec * 1000L)
            if (stamp <= baselineAtMs || stamp > nowMs) continue
            newCount++
            newBytes += item.sizeBytes.coerceAtLeast(0L)
            if (newestMs == null || stamp > newestMs) newestMs = stamp

            val insight = insights[item.id]
            val screenshot = MissionClassifier.isScreenshot(item)
            val chat = MissionClassifier.isChatOrDownload(item)
            val blurry = !item.isVideo && insight != null && insight.isAnalyzed &&
                ImageQualityAnalyzer.isLikelyBlurryOrBlank(
                    metrics = QualityMetrics(insight.sharpnessScore, insight.meanBrightness),
                    isScreenshot = screenshot
                )
            val heavyVideo = item.isVideo && item.sizeBytes >= MissionClassifier.HEAVY_FILE_THRESHOLD_BYTES

            var isClutter = false
            if (screenshot) {
                screenshotCount++
                screenshotBytes += item.sizeBytes
                isClutter = true
            }
            if (chat) {
                chatCount++
                chatBytes += item.sizeBytes
                isClutter = true
            }
            if (blurry) {
                blurryCount++
                blurryBytes += item.sizeBytes
                isClutter = true
            }
            if (heavyVideo) {
                heavyVideoCount++
                heavyVideoBytes += item.sizeBytes
                isClutter = true
            }
            if (isClutter) {
                clutterCount++
                clutterBytes += item.sizeBytes
            }
        }

        val buckets = buildList {
            if (screenshotCount > 0) add(RadarClutterBucket("New screenshots", screenshotCount, screenshotBytes))
            if (chatCount > 0) add(RadarClutterBucket("Chat & downloads", chatCount, chatBytes))
            if (blurryCount > 0) add(RadarClutterBucket("Blurry or dark", blurryCount, blurryBytes))
            if (heavyVideoCount > 0) add(RadarClutterBucket("Large videos", heavyVideoCount, heavyVideoBytes))
        }

        return RadarReport(
            isEnabled = true,
            isBaselineSet = true,
            baselineAtMs = baselineAtMs,
            newCount = newCount,
            newBytes = newBytes,
            clutterCount = clutterCount,
            clutterBytes = clutterBytes,
            buckets = buckets,
            newestNewMs = newestMs
        )
    }
}
