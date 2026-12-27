package com.sohail.sift.domain

import com.sohail.sift.data.model.MediaItem
import com.sohail.sift.data.model.TriageDecision
import java.time.YearMonth
import java.time.ZoneId

/** One month of gallery growth, built from real photo/video dates. */
data class TimeMachineMonth(
    val monthKey: String,
    val label: String,
    val addedCount: Int,
    val addedBytes: Long,
    val cumulativeCount: Int,
    val cumulativeBytes: Long,
    /** Change in bytes against the previous month in the list (can be negative). */
    val growthBytes: Long,
    val isCurrentMonth: Boolean
)

/** A local snapshot recorded from install onward. Never fabricated for past months. */
data class GallerySnapshotRecord(
    val monthKey: String,
    val totalCount: Int,
    val totalBytes: Long,
    val unsortedCount: Int,
    val recordedAtMs: Long
)

data class TimeMachineReport(
    val months: List<TimeMachineMonth> = emptyList(),
    val totalCount: Int = 0,
    val totalBytes: Long = 0L,
    val busiestMonth: TimeMachineMonth? = null,
    val averageMonthlyBytes: Long = 0L,
    val snapshotCount: Int = 0,
    val firstSnapshotMonthKey: String? = null,
    val note: String = ""
) {
    val isEmpty: Boolean get() = months.isEmpty()
}

/**
 * Pure Gallery Time Machine model.
 *
 * Growth history comes from item dates (date taken, else modified time). It is grouped by
 * calendar month in the local zone. Local snapshots record the real library totals seen in
 * each month after install; Sift never invents data for months before install.
 */
object GalleryTimeMachine {

    const val MAX_MONTHS = 24

    fun build(
        items: List<MediaItem>,
        decisions: Map<Long, TriageDecision>,
        snapshots: List<GallerySnapshotRecord>,
        zoneId: ZoneId,
        nowMs: Long
    ): TimeMachineReport {
        val countByMonth = HashMap<String, Int>()
        val bytesByMonth = HashMap<String, Long>()
        var totalCount = 0
        var totalBytes = 0L

        for (item in items) {
            if (decisions[item.id] == TriageDecision.COMMITTED_TRASH) continue
            val stamp = item.dateTakenMs.takeIf { it > 0L } ?: (item.dateModifiedSec * 1000L)
            if (stamp <= 0L) continue
            val key = Formatters.formatMonthKey(stamp, zoneId)
            countByMonth[key] = (countByMonth[key] ?: 0) + 1
            bytesByMonth[key] = (bytesByMonth[key] ?: 0L) + item.sizeBytes.coerceAtLeast(0L)
            totalCount++
            totalBytes += item.sizeBytes.coerceAtLeast(0L)
        }

        if (countByMonth.isEmpty()) {
            return TimeMachineReport(note = "No dated photos or videos yet.")
        }

        val currentKey = Formatters.formatMonthKey(nowMs, zoneId)
        val keys = countByMonth.keys.sorted().takeLast(MAX_MONTHS)
        val months = ArrayList<TimeMachineMonth>(keys.size)
        var cumulativeCount = 0
        var cumulativeBytes = 0L
        var previousBytes: Long? = null
        for (key in keys) {
            val addedCount = countByMonth[key] ?: 0
            val addedBytes = bytesByMonth[key] ?: 0L
            cumulativeCount += addedCount
            cumulativeBytes += addedBytes
            val growth = if (previousBytes == null) addedBytes else addedBytes - previousBytes
            months.add(
                TimeMachineMonth(
                    monthKey = key,
                    label = Formatters.formatMonthDisplay(key),
                    addedCount = addedCount,
                    addedBytes = addedBytes,
                    cumulativeCount = cumulativeCount,
                    cumulativeBytes = cumulativeBytes,
                    growthBytes = growth,
                    isCurrentMonth = key == currentKey
                )
            )
            previousBytes = addedBytes
        }

        val busiest = months.maxWithOrNull(
            compareBy<TimeMachineMonth> { it.addedBytes }.thenByDescending { it.monthKey }
        )
        val average = if (months.isEmpty()) 0L else months.sumOf { it.addedBytes } / months.size
        val validSnapshots = snapshots
            .filter { it.monthKey.isNotBlank() && it.totalCount >= 0 }
            .sortedBy { it.monthKey }
        val note = if (validSnapshots.isEmpty()) {
            "Growth comes from photo dates. Monthly snapshots start after you install Sift."
        } else {
            "Growth comes from photo dates. ${validSnapshots.size} local snapshot${if (validSnapshots.size > 1) "s" else ""} recorded since install."
        }

        return TimeMachineReport(
            months = months,
            totalCount = totalCount,
            totalBytes = totalBytes,
            busiestMonth = busiest,
            averageMonthlyBytes = average,
            snapshotCount = validSnapshots.size,
            firstSnapshotMonthKey = validSnapshots.firstOrNull()?.monthKey,
            note = note
        )
    }

    /** Replaces the snapshot for the same month, or adds a new one. Keeps at most [MAX_MONTHS]. */
    fun mergeSnapshot(
        existing: List<GallerySnapshotRecord>,
        record: GallerySnapshotRecord
    ): List<GallerySnapshotRecord> {
        val map = LinkedHashMap<String, GallerySnapshotRecord>()
        for (entry in existing) map[entry.monthKey] = entry
        map[record.monthKey] = record
        return map.values.sortedBy { it.monthKey }.takeLast(MAX_MONTHS)
    }

    /** True when the stored list already holds exactly this snapshot (no DB write needed). */
    fun hasSameSnapshot(existing: List<GallerySnapshotRecord>, record: GallerySnapshotRecord): Boolean {
        val current = existing.firstOrNull { it.monthKey == record.monthKey } ?: return false
        return current.totalCount == record.totalCount &&
            current.totalBytes == record.totalBytes &&
            current.unsortedCount == record.unsortedCount
    }

    /** Latest month key that has date-only data; used by tests and labels. */
    fun latestMonthKey(months: List<TimeMachineMonth>): String? = months.lastOrNull()?.monthKey

    /** Parses a month key into [YearMonth], or null when malformed. */
    fun parseMonthKey(key: String): YearMonth? =
        runCatching { YearMonth.parse(key) }.getOrNull()
}
