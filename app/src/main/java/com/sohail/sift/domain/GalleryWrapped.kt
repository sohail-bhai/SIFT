package com.sohail.sift.domain

import com.sohail.sift.data.model.MediaItem
import com.sohail.sift.data.model.TriageDecision
import java.time.Instant
import java.time.ZoneId

/** One highlighted line in the locally built recap. All values are real local data. */
data class WrappedHighlight(
    val title: String,
    val value: String,
    val detail: String
)

/**
 * Gallery Wrapped recap. Built from real items, decisions and weekly stats.
 * Protected items are excluded by default so the recap never surfaces pinned media.
 */
data class GalleryWrappedRecap(
    val year: Int = 0,
    val totalItems: Int = 0,
    val reviewedCount: Int = 0,
    val keptCount: Int = 0,
    val favoriteCount: Int = 0,
    val binnedCount: Int = 0,
    val sortedBytes: Long = 0L,
    val topFolder: String? = null,
    val topFolderCount: Int = 0,
    val busiestMonthKey: String? = null,
    val busiestMonthCount: Int = 0,
    val weeklyTriaged: Int = 0,
    val streakDays: Int = 0,
    val highlights: List<WrappedHighlight> = emptyList()
) {
    val isEmpty: Boolean get() = totalItems == 0 && keptCount == 0 && binnedCount == 0
}

object GalleryWrapped {

    fun build(
        items: List<MediaItem>,
        decisions: Map<Long, TriageDecision>,
        insights: Map<Long, com.sohail.sift.data.model.MediaInsight>,
        weeklyStats: WeeklyActivityStats,
        protectedIds: Set<Long>,
        year: Int,
        zoneId: ZoneId,
        protectedFolders: Set<String> = emptySet()
    ): GalleryWrappedRecap {
        var totalItems = 0
        var reviewedCount = 0
        var keptCount = 0
        var favoriteCount = 0
        var binnedCount = 0
        var sortedBytes = 0L
        val folderCounts = HashMap<String, Int>()
        val monthCounts = HashMap<String, Int>()

        for (item in items) {
            if (!ProtectionPolicy.canAppearInRecap(item, protectedIds, protectedFolders)) continue
            val decision = decisions[item.id]
            if (decision == TriageDecision.COMMITTED_TRASH) continue
            val stamp = item.dateTakenMs.takeIf { it > 0L } ?: (item.dateModifiedSec * 1000L)
            if (stamp <= 0L) continue
            val itemYear = Instant.ofEpochMilli(stamp).atZone(zoneId).year
            if (itemYear != year) continue
            totalItems++
            val folder = item.bucketName.ifBlank { "Other" }
            folderCounts[folder] = (folderCounts[folder] ?: 0) + 1
            val monthKey = Formatters.formatMonthKey(stamp, zoneId)
            monthCounts[monthKey] = (monthCounts[monthKey] ?: 0) + 1
            when (decision) {
                null -> Unit
                TriageDecision.KEPT -> {
                    reviewedCount++
                    keptCount++
                    sortedBytes += item.sizeBytes.coerceAtLeast(0L)
                }
                TriageDecision.FAVORITE -> {
                    reviewedCount++
                    keptCount++
                    favoriteCount++
                    sortedBytes += item.sizeBytes.coerceAtLeast(0L)
                }
                TriageDecision.STAGED_BIN -> {
                    reviewedCount++
                    binnedCount++
                    sortedBytes += item.sizeBytes.coerceAtLeast(0L)
                }
                TriageDecision.MAYBE -> reviewedCount++
                TriageDecision.COMMITTED_TRASH -> Unit
            }
        }

        val topFolderEntry = folderCounts.entries.maxWithOrNull(
            compareBy<Map.Entry<String, Int>> { it.value }.thenByDescending { it.key }
        )
        val busiestMonthEntry = monthCounts.entries.maxWithOrNull(
            compareBy<Map.Entry<String, Int>> { it.value }.thenByDescending { it.key }
        )

        val highlights = ArrayList<WrappedHighlight>()
        if (keptCount > 0) {
            highlights.add(
                WrappedHighlight(
                    title = "Saved in $year",
                    value = "$keptCount",
                    detail = "photos and videos you kept"
                )
            )
        }
        if (favoriteCount > 0) {
            highlights.add(
                WrappedHighlight(
                    title = "Stars",
                    value = "$favoriteCount",
                    detail = "items marked as favorites"
                )
            )
        }
        if (binnedCount > 0) {
            highlights.add(
                WrappedHighlight(
                    title = "Cleaned up",
                    value = "$binnedCount",
                    detail = "items moved toward the Bin"
                )
            )
        }
        if (sortedBytes > 0L) {
            highlights.add(
                WrappedHighlight(
                    title = "Sorted space",
                    value = Formatters.formatBytes(sortedBytes),
                    detail = "size of items you handled this year"
                )
            )
        }
        topFolderEntry?.let { entry ->
            highlights.add(
                WrappedHighlight(
                    title = "Top folder",
                    value = entry.key,
                    detail = "${entry.value} items from $year"
                )
            )
        }
        busiestMonthEntry?.let { entry ->
            highlights.add(
                WrappedHighlight(
                    title = "Busiest month",
                    value = Formatters.formatMonthDisplay(entry.key),
                    detail = "${entry.value} items from $year"
                )
            )
        }
        if (weeklyStats.weekTotalTriaged > 0 || weeklyStats.streakDays > 0) {
            highlights.add(
                WrappedHighlight(
                    title = "Right now",
                    value = "${weeklyStats.weekTotalTriaged} this week",
                    detail = "streak ${weeklyStats.streakDays} day${if (weeklyStats.streakDays == 1) "" else "s"}"
                )
            )
        }

        return GalleryWrappedRecap(
            year = year,
            totalItems = totalItems,
            reviewedCount = reviewedCount,
            keptCount = keptCount,
            favoriteCount = favoriteCount,
            binnedCount = binnedCount,
            sortedBytes = sortedBytes,
            topFolder = topFolderEntry?.key,
            topFolderCount = topFolderEntry?.value ?: 0,
            busiestMonthKey = busiestMonthEntry?.key,
            busiestMonthCount = busiestMonthEntry?.value ?: 0,
            weeklyTriaged = weeklyStats.weekTotalTriaged,
            streakDays = weeklyStats.streakDays,
            highlights = highlights
        )
    }
}
