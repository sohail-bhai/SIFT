package com.sohail.sift.domain

import java.time.Instant
import java.time.YearMonth
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

/**
 * Deterministic formatting helpers for sizes, video durations, and dates.
 */
object Formatters {

    private val monthKeyFormatter = DateTimeFormatter.ofPattern("yyyy-MM", Locale.US)
    private val monthDisplayFormatter = DateTimeFormatter.ofPattern("MMM yyyy", Locale.US)
    private val dateDisplayFormatter = DateTimeFormatter.ofPattern("MMM d, yyyy", Locale.US)

    fun formatBytes(bytes: Long): String {
        if (bytes <= 0L) return "0 B"
        val kb = 1024.0
        val mb = kb * 1024.0
        val gb = mb * 1024.0
        return when {
            bytes < 1024L -> "$bytes B"
            bytes < mb -> String.format(Locale.US, "%.1f KB", bytes / kb)
            bytes < gb -> String.format(Locale.US, "%.1f MB", bytes / mb)
            else -> String.format(Locale.US, "%.2f GB", bytes / gb)
        }
    }

    fun formatDuration(durationMs: Long): String {
        if (durationMs <= 0L) return "0:00"
        val totalSeconds = durationMs / 1000L
        val hours = totalSeconds / 3600L
        val minutes = (totalSeconds % 3600L) / 60L
        val seconds = totalSeconds % 60L
        return if (hours > 0L) {
            String.format(Locale.US, "%d:%02d:%02d", hours, minutes, seconds)
        } else {
            String.format(Locale.US, "%d:%02d", minutes, seconds)
        }
    }

    fun formatMonthKey(timestampMs: Long, zoneId: ZoneId = ZoneId.systemDefault()): String {
        val localDate = Instant.ofEpochMilli(timestampMs).atZone(zoneId).toLocalDate()
        return monthKeyFormatter.format(localDate)
    }

    fun formatMonthDisplay(monthKey: String): String {
        return runCatching {
            val ym = YearMonth.parse(monthKey, monthKeyFormatter)
            monthDisplayFormatter.format(ym)
        }.getOrDefault(monthKey)
    }

    fun formatFullDate(timestampMs: Long, zoneId: ZoneId = ZoneId.systemDefault()): String {
        if (timestampMs <= 0L) return "Unknown date"
        val localDate = Instant.ofEpochMilli(timestampMs).atZone(zoneId).toLocalDate()
        return dateDisplayFormatter.format(localDate)
    }
}
