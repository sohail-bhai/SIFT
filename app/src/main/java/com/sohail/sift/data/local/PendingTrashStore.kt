package com.sohail.sift.data.local

import android.content.Context
import androidx.core.content.edit
import com.sohail.sift.data.model.MediaItem
import org.json.JSONArray
import org.json.JSONObject

enum class PendingTrashMode {
    MOVE_TO_PHONE_TRASH,
    RESTORE_FROM_PHONE_TRASH,
    PERMANENT_DELETE,
    RESTORE_TIMESTAMPS
}

data class PendingTrashBatch(
    val mediaIds: List<Long>,
    val bytesTotal: Long,
    val mode: PendingTrashMode,
    val items: List<MediaItem> = emptyList()
)

/**
 * Small SharedPreferences store so a pending Android Trash confirmation survives process death.
 */
class PendingTrashStore(context: Context) {

    private val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    fun save(batch: PendingTrashBatch) {
        val root = JSONObject()
        root.put("mode", batch.mode.name)
        root.put("bytesTotal", batch.bytesTotal)
        val ids = JSONArray()
        batch.mediaIds.forEach { ids.put(it) }
        root.put("mediaIds", ids)
        val items = JSONArray()
        for (item in batch.items) {
            items.put(
                JSONObject().apply {
                    put("id", item.id)
                    put("uriString", item.uriString)
                    put("displayName", item.displayName)
                    put("mimeType", item.mimeType)
                    put("sizeBytes", item.sizeBytes)
                    put("dateTakenMs", item.dateTakenMs)
                    put("dateModifiedSec", item.dateModifiedSec)
                    put("width", item.width)
                    put("height", item.height)
                    put("durationMs", item.durationMs)
                    put("bucketName", item.bucketName)
                    put("relativePath", item.relativePath)
                    put("isVideo", item.isVideo)
                }
            )
        }
        root.put("items", items)
        prefs.edit { putString(KEY_BATCH, root.toString()) }
    }

    fun load(): PendingTrashBatch? {
        val raw = prefs.getString(KEY_BATCH, null) ?: return null
        return runCatching {
            val root = JSONObject(raw)
            val mode = PendingTrashMode.valueOf(root.getString("mode"))
            val idsJson = root.optJSONArray("mediaIds") ?: JSONArray()
            val mediaIds = ArrayList<Long>(idsJson.length())
            for (i in 0 until idsJson.length()) mediaIds.add(idsJson.getLong(i))
            val itemsJson = root.optJSONArray("items") ?: JSONArray()
            val items = ArrayList<MediaItem>(itemsJson.length())
            for (i in 0 until itemsJson.length()) {
                val o = itemsJson.getJSONObject(i)
                items.add(
                    MediaItem(
                        id = o.getLong("id"),
                        uriString = o.getString("uriString"),
                        displayName = o.optString("displayName"),
                        mimeType = o.optString("mimeType"),
                        sizeBytes = o.optLong("sizeBytes"),
                        dateTakenMs = o.optLong("dateTakenMs"),
                        dateModifiedSec = o.optLong("dateModifiedSec"),
                        width = o.optInt("width"),
                        height = o.optInt("height"),
                        durationMs = o.optLong("durationMs"),
                        bucketName = o.optString("bucketName"),
                        relativePath = o.optString("relativePath"),
                        isVideo = o.optBoolean("isVideo")
                    )
                )
            }
            PendingTrashBatch(
                mediaIds = mediaIds,
                bytesTotal = root.optLong("bytesTotal"),
                mode = mode,
                items = items
            )
        }.getOrNull()
    }

    fun clear() {
        prefs.edit { remove(KEY_BATCH) }
    }

    private companion object {
        const val PREFS_NAME = "sift_pending_trash"
        const val KEY_BATCH = "pending_batch"
    }
}
