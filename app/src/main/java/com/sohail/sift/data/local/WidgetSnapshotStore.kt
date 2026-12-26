package com.sohail.sift.data.local

import android.content.Context
import androidx.core.content.edit

data class WidgetSnapshot(
    val unsortedCount: Int = 0,
    val totalCount: Int = 0,
    val videoBytes: Long = 0L,
    val reclaimedBytes: Long = 0L,
    val streakDays: Int = 0,
    val isLocked: Boolean = false
)

interface WidgetSync {
    suspend fun publish(snapshot: WidgetSnapshot)
}

object NoOpWidgetSync : WidgetSync {
    override suspend fun publish(snapshot: WidgetSnapshot) = Unit
}

class WidgetSnapshotStore(private val context: Context) {

    private val prefs by lazy {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    }

    fun save(snapshot: WidgetSnapshot) {
        prefs.edit {
            putInt(KEY_UNSORTED, snapshot.unsortedCount)
            putInt(KEY_TOTAL, snapshot.totalCount)
            putLong(KEY_VIDEO_BYTES, snapshot.videoBytes)
            putLong(KEY_RECLAIMED_BYTES, snapshot.reclaimedBytes)
            putInt(KEY_STREAK_DAYS, snapshot.streakDays)
            putBoolean(KEY_LOCKED, snapshot.isLocked)
        }
    }

    fun load(): WidgetSnapshot = WidgetSnapshot(
        unsortedCount = prefs.getInt(KEY_UNSORTED, 0),
        totalCount = prefs.getInt(KEY_TOTAL, 0),
        videoBytes = prefs.getLong(KEY_VIDEO_BYTES, 0L),
        reclaimedBytes = prefs.getLong(KEY_RECLAIMED_BYTES, 0L),
        streakDays = prefs.getInt(KEY_STREAK_DAYS, 0),
        isLocked = prefs.getBoolean(KEY_LOCKED, false)
    )

    private companion object {
        const val PREFS_NAME = "sift_widget_snapshot"
        const val KEY_UNSORTED = "unsorted_count"
        const val KEY_TOTAL = "total_count"
        const val KEY_VIDEO_BYTES = "video_bytes"
        const val KEY_RECLAIMED_BYTES = "reclaimed_bytes"
        const val KEY_STREAK_DAYS = "streak_days"
        const val KEY_LOCKED = "is_locked"
    }
}
