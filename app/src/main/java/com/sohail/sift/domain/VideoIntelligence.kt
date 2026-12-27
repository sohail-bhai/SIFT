package com.sohail.sift.domain

import com.sohail.sift.data.analysis.MissionClassifier
import com.sohail.sift.data.model.MediaItem
import java.util.Locale

/** Explainable metadata flags for one video. No frame analysis is done. */
enum class VideoFlag(val label: String) {
    SCREEN_RECORDING("Screen recording"),
    CHAT_VIDEO("Saved from chat or downloads"),
    RESOLUTION_4K("4K or higher"),
    HEAVY_VIDEO("Large video (100 MB+)"),
    LONG_VIDEO("Long video (1 minute+)"),
    SHORT_CLIP("Short clip (under 3 seconds)"),
    OLD_VIDEO("Older than one year")
}

/** Metadata-based facts for one item. Empty for photos. */
data class VideoFacts(
    val isVideo: Boolean,
    val flags: List<VideoFlag> = emptyList(),
    val summary: List<String> = emptyList()
) {
    val isEmpty: Boolean get() = flags.isEmpty()
}

/**
 * Pure offline video classifier. It uses only fields that MediaStore already gives us
 * (name, folder, path, size, dimensions, duration, date). It never opens the video file.
 *
 * Keyframe sampling and trim export need MediaMetadataRetriever/MediaMuxer and a device,
 * so they are not part of this classifier.
 */
object VideoIntelligence {

    const val HEAVY_VIDEO_BYTES = 100L * 1024L * 1024L
    const val LONG_VIDEO_MS = 60_000L
    const val SHORT_CLIP_MS = 3_000L
    const val OLD_VIDEO_MS = 365L * 86_400_000L
    const val FOUR_K_WIDTH = 3840
    const val FOUR_K_HEIGHT = 2160

    private val screenRecordingKeywords = arrayOf(
        "screen_recording",
        "screen recording",
        "screenrecord",
        "screen record",
        "screenrecorder",
        "screen recorder",
        "screencast"
    )

    fun isScreenRecording(item: MediaItem): Boolean {
        val bucket = item.bucketName.lowercase(Locale.ROOT)
        val path = item.relativePath.lowercase(Locale.ROOT)
        val name = item.displayName.lowercase(Locale.ROOT)
        return screenRecordingKeywords.any { keyword ->
            bucket.contains(keyword) || path.contains(keyword) || name.contains(keyword)
        }
    }

    fun is4KOrHigher(item: MediaItem): Boolean =
        item.width >= FOUR_K_WIDTH || item.height >= FOUR_K_HEIGHT

    fun analyze(
        item: MediaItem,
        nowMs: Long
    ): VideoFacts {
        if (!item.isVideo) return VideoFacts(isVideo = false)
        val flags = ArrayList<VideoFlag>()
        if (isScreenRecording(item)) flags.add(VideoFlag.SCREEN_RECORDING)
        if (MissionClassifier.isChatOrDownload(item)) flags.add(VideoFlag.CHAT_VIDEO)
        if (is4KOrHigher(item)) flags.add(VideoFlag.RESOLUTION_4K)
        if (item.sizeBytes >= HEAVY_VIDEO_BYTES) flags.add(VideoFlag.HEAVY_VIDEO)
        if (item.durationMs >= LONG_VIDEO_MS) flags.add(VideoFlag.LONG_VIDEO)
        if (item.durationMs in 1 until SHORT_CLIP_MS) flags.add(VideoFlag.SHORT_CLIP)
        val takenMs = if (item.dateTakenMs > 0L) item.dateTakenMs else item.dateModifiedSec * 1000L
        if (takenMs > 0L && nowMs - takenMs >= OLD_VIDEO_MS) flags.add(VideoFlag.OLD_VIDEO)

        val summary = ArrayList<String>()
        summary.add(Formatters.formatDuration(item.durationMs))
        if (item.width > 0 && item.height > 0) summary.add("${item.width} × ${item.height}")
        summary.add(Formatters.formatBytes(item.sizeBytes))
        return VideoFacts(
            isVideo = true,
            flags = flags,
            summary = summary
        )
    }
}
