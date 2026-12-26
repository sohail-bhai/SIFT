package com.sohail.sift.domain

import com.sohail.sift.data.model.TriageDecision
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.TextStyle
import java.util.Locale

data class DecisionLogEntry(
    val mediaId: Long,
    val decision: TriageDecision,
    val sizeBytes: Long,
    val updatedAtMs: Long
)

data class DailyActivityPoint(
    val date: LocalDate,
    val shortLabel: String,
    val triagedCount: Int,
    val freedOrStagedBytes: Long
)

data class WeeklyActivityStats(
    val streakDays: Int = 0,
    val todayTriagedCount: Int = 0,
    val weekTotalTriaged: Int = 0,
    val weekFreedOrStagedBytes: Long = 0L,
    val dailyPoints: List<DailyActivityPoint> = emptyList()
)

/**
 * Pure Kotlin calculator for 7-day gallery triage activity and active streak calculation.
 */
object StreakStatsCalculator {

    fun computeWeeklyStats(
        entries: List<DecisionLogEntry>,
        nowMs: Long,
        zoneId: ZoneId = ZoneId.systemDefault(),
        days: Int = 7
    ): WeeklyActivityStats {
        val today = Instant.ofEpochMilli(nowMs).atZone(zoneId).toLocalDate()
        val countByDay = HashMap<LocalDate, Int>()
        val bytesByDay = HashMap<LocalDate, Long>()

        for (entry in entries) {
            if (entry.updatedAtMs <= 0L) continue
            val day = Instant.ofEpochMilli(entry.updatedAtMs).atZone(zoneId).toLocalDate()
            countByDay[day] = (countByDay[day] ?: 0) + 1
            if (entry.decision == TriageDecision.COMMITTED_TRASH || entry.decision == TriageDecision.STAGED_BIN) {
                bytesByDay[day] = (bytesByDay[day] ?: 0L) + entry.sizeBytes.coerceAtLeast(0L)
            }
        }

        // Active streak counts consecutive days backward from today (or yesterday if nothing sorted yet today)
        var cursorDay = if ((countByDay[today] ?: 0) > 0) today else today.minusDays(1)
        var streak = 0
        while ((countByDay[cursorDay] ?: 0) > 0) {
            streak++
            cursorDay = cursorDay.minusDays(1)
        }

        val points = (days - 1 downTo 0).map { offset ->
            val day = today.minusDays(offset.toLong())
            DailyActivityPoint(
                date = day,
                shortLabel = day.dayOfWeek.getDisplayName(TextStyle.NARROW, Locale.getDefault()),
                triagedCount = countByDay[day] ?: 0,
                freedOrStagedBytes = bytesByDay[day] ?: 0L
            )
        }

        return WeeklyActivityStats(
            streakDays = streak,
            todayTriagedCount = countByDay[today] ?: 0,
            weekTotalTriaged = points.sumOf { it.triagedCount },
            weekFreedOrStagedBytes = points.sumOf { it.freedOrStagedBytes },
            dailyPoints = points
        )
    }
}
