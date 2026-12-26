package com.sohail.sift.data.local

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import androidx.core.database.sqlite.transaction
import com.sohail.sift.data.model.MediaInsight
import com.sohail.sift.data.model.ScreenshotCategory
import com.sohail.sift.data.model.TriageDecision
import com.sohail.sift.domain.DecisionLogEntry
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Contract for persistent triage decisions and cached on-device image insights.
 * Abstracted behind an interface so ViewModels and workflows can be unit tested cleanly.
 */
interface TriageStore {
    suspend fun getAllDecisions(): Map<Long, TriageDecision>

    /** Media IDs the user explicitly protected. Defaults keep older test doubles compatible. */
    suspend fun getProtectedIds(): Set<Long> = emptySet()
    suspend fun setProtected(mediaId: Long, isProtected: Boolean) {}
    suspend fun getRecentDecisionLog(sinceMs: Long): List<DecisionLogEntry>
    suspend fun getTotalCommittedReclaimedBytes(): Long
    suspend fun upsertDecision(mediaId: Long, decision: TriageDecision, sizeBytes: Long, timestampMs: Long)
    suspend fun upsertDecisions(entries: List<Triple<Long, TriageDecision, Long>>, timestampMs: Long)
    suspend fun removeDecision(mediaId: Long)
    suspend fun clearNonCommittedDecisions()

    /** Merges decisions from an offline backup file without adding activity log rows. */
    suspend fun importDecisions(decisions: Map<Long, TriageDecision>) {
        for ((mediaId, decision) in decisions) {
            upsertDecision(mediaId, decision, 0L, 0L)
        }
    }

    /** Restores a previous decision without adding a new activity log row (used by Undo). */
    suspend fun undoDecision(
        mediaId: Long,
        previousDecision: TriageDecision?,
        sizeBytes: Long,
        timestampMs: Long
    ) {
        if (previousDecision == null) removeDecision(mediaId) else upsertDecision(mediaId, previousDecision, sizeBytes, timestampMs)
    }
    suspend fun getAllInsights(): Map<Long, MediaInsight>
    suspend fun upsertInsights(insights: List<MediaInsight>)
    suspend fun clearInsights()
}

private const val DB_NAME = "sift_triage.db"
private const val DB_VERSION = 4

private const val TABLE_DECISIONS = "triage_decisions"
private const val TABLE_INSIGHTS = "media_insights"
private const val TABLE_DECISION_LOG = "decision_log"
private const val TABLE_PROTECTED = "protected_media"

class SiftDatabaseHelper(context: Context) : SQLiteOpenHelper(context, DB_NAME, null, DB_VERSION) {

    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL(
            """
            CREATE TABLE $TABLE_DECISIONS (
                media_id INTEGER PRIMARY KEY,
                decision TEXT NOT NULL,
                size_bytes INTEGER NOT NULL,
                updated_at_ms INTEGER NOT NULL
            )
            """.trimIndent()
        )
        db.execSQL(
            """
            CREATE TABLE $TABLE_INSIGHTS (
                media_id INTEGER PRIMARY KEY,
                date_modified_sec INTEGER NOT NULL,
                dhash INTEGER NOT NULL,
                sharpness_score REAL NOT NULL,
                mean_brightness REAL NOT NULL,
                is_analyzed INTEGER NOT NULL,
                screenshot_category TEXT NOT NULL DEFAULT 'UNKNOWN'
            )
            """.trimIndent()
        )
        createDecisionLogTable(db)
        createProtectedTable(db)
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
        if (oldVersion < 2) {
            db.execSQL(
                "ALTER TABLE $TABLE_INSIGHTS ADD COLUMN screenshot_category TEXT NOT NULL DEFAULT 'UNKNOWN'"
            )
        }
        if (oldVersion < 3) {
            createDecisionLogTable(db)
            db.execSQL(
                "INSERT INTO $TABLE_DECISION_LOG (media_id, decision, size_bytes, updated_at_ms) " +
                    "SELECT media_id, decision, size_bytes, updated_at_ms FROM $TABLE_DECISIONS"
            )
        }
        if (oldVersion < 4) {
            createProtectedTable(db)
        }
    }

    private fun createProtectedTable(db: SQLiteDatabase) {
        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS $TABLE_PROTECTED (
                media_id INTEGER PRIMARY KEY,
                protected_at_ms INTEGER NOT NULL
            )
            """.trimIndent()
        )
    }

    private fun createDecisionLogTable(db: SQLiteDatabase) {
        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS $TABLE_DECISION_LOG (
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                media_id INTEGER NOT NULL,
                decision TEXT NOT NULL,
                size_bytes INTEGER NOT NULL,
                updated_at_ms INTEGER NOT NULL
            )
            """.trimIndent()
        )
    }
}

class SqliteTriageStore(private val dbHelper: SiftDatabaseHelper) : TriageStore {

    override suspend fun getAllDecisions(): Map<Long, TriageDecision> = withContext(Dispatchers.IO) {
        val result = HashMap<Long, TriageDecision>()
        val db = dbHelper.readableDatabase
        db.rawQuery("SELECT media_id, decision FROM $TABLE_DECISIONS", null).use { cursor ->
            val idCol = cursor.getColumnIndexOrThrow("media_id")
            val decCol = cursor.getColumnIndexOrThrow("decision")
            while (cursor.moveToNext()) {
                val id = cursor.getLong(idCol)
                val rawDecision = cursor.getString(decCol)
                runCatching { TriageDecision.valueOf(rawDecision) }.getOrNull()?.let { decision ->
                    result[id] = decision
                }
            }
        }
        result
    }

    override suspend fun getRecentDecisionLog(sinceMs: Long): List<DecisionLogEntry> = withContext(Dispatchers.IO) {
        val result = mutableListOf<DecisionLogEntry>()
        val db = dbHelper.readableDatabase
        db.rawQuery(
            "SELECT media_id, decision, size_bytes, updated_at_ms FROM $TABLE_DECISION_LOG WHERE updated_at_ms >= ? ORDER BY updated_at_ms ASC",
            arrayOf(sinceMs.toString())
        ).use { cursor ->
            val idCol = cursor.getColumnIndexOrThrow("media_id")
            val decCol = cursor.getColumnIndexOrThrow("decision")
            val sizeCol = cursor.getColumnIndexOrThrow("size_bytes")
            val tsCol = cursor.getColumnIndexOrThrow("updated_at_ms")
            while (cursor.moveToNext()) {
                val rawDecision = cursor.getString(decCol)
                val dec = runCatching { TriageDecision.valueOf(rawDecision) }.getOrNull() ?: continue
                result.add(
                    DecisionLogEntry(
                        mediaId = cursor.getLong(idCol),
                        decision = dec,
                        sizeBytes = cursor.getLong(sizeCol),
                        updatedAtMs = cursor.getLong(tsCol)
                    )
                )
            }
        }
        result
    }

    override suspend fun getTotalCommittedReclaimedBytes(): Long = withContext(Dispatchers.IO) {
        val db = dbHelper.readableDatabase
        db.rawQuery(
            "SELECT COALESCE(SUM(size_bytes), 0) FROM $TABLE_DECISIONS WHERE decision = ?",
            arrayOf(TriageDecision.COMMITTED_TRASH.name)
        ).use { cursor ->
            if (cursor.moveToFirst()) cursor.getLong(0) else 0L
        }
    }

    override suspend fun upsertDecision(
        mediaId: Long,
        decision: TriageDecision,
        sizeBytes: Long,
        timestampMs: Long
    ) {
        upsertDecisions(listOf(Triple(mediaId, decision, sizeBytes)), timestampMs)
    }

    override suspend fun upsertDecisions(
        entries: List<Triple<Long, TriageDecision, Long>>,
        timestampMs: Long
    ) = withContext(Dispatchers.IO) {
        if (entries.isEmpty()) return@withContext
        val db = dbHelper.writableDatabase
        db.beginTransaction()
        try {
            for ((mediaId, decision, sizeBytes) in entries) {
                val existing = db.rawQuery(
                    "SELECT decision FROM $TABLE_DECISIONS WHERE media_id = ?",
                    arrayOf(mediaId.toString())
                ).use { c -> if (c.moveToFirst()) c.getString(0) else null }
                if (existing == decision.name) continue
                val values = ContentValues().apply {
                    put("media_id", mediaId)
                    put("decision", decision.name)
                    put("size_bytes", sizeBytes)
                    put("updated_at_ms", timestampMs)
                }
                db.insertWithOnConflict(TABLE_DECISIONS, null, values, SQLiteDatabase.CONFLICT_REPLACE)
                db.insert(TABLE_DECISION_LOG, null, values)
            }
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
    }

    private fun SQLiteDatabase.deleteLatestLog(mediaId: Long) {
        execSQL(
            "DELETE FROM $TABLE_DECISION_LOG WHERE id = (SELECT MAX(id) FROM $TABLE_DECISION_LOG WHERE media_id = ?)",
            arrayOf(mediaId.toString())
        )
    }

    override suspend fun removeDecision(mediaId: Long) = withContext(Dispatchers.IO) {
        dbHelper.writableDatabase.transaction {
            delete(TABLE_DECISIONS, "media_id = ?", arrayOf(mediaId.toString()))
            deleteLatestLog(mediaId)
        }
    }

    override suspend fun undoDecision(
        mediaId: Long,
        previousDecision: TriageDecision?,
        sizeBytes: Long,
        timestampMs: Long
    ) = withContext(Dispatchers.IO) {
        dbHelper.writableDatabase.transaction {
            val existing = query(
                TABLE_DECISIONS,
                arrayOf("decision"),
                "media_id = ?",
                arrayOf(mediaId.toString()),
                null,
                null,
                null
            ).use { cursor -> if (cursor.moveToFirst()) cursor.getString(0) else null }
            if (previousDecision == null) {
                delete(TABLE_DECISIONS, "media_id = ?", arrayOf(mediaId.toString()))
            } else {
                val values = ContentValues().apply {
                    put("media_id", mediaId)
                    put("decision", previousDecision.name)
                    put("size_bytes", sizeBytes)
                    put("updated_at_ms", timestampMs)
                }
                insertWithOnConflict(TABLE_DECISIONS, null, values, SQLiteDatabase.CONFLICT_REPLACE)
            }
            // Delete the log row only if the undone action actually changed the decision.
            if (existing != previousDecision?.name) {
                deleteLatestLog(mediaId)
            }
        }
    }

    override suspend fun importDecisions(decisions: Map<Long, TriageDecision>) = withContext(Dispatchers.IO) {
        if (decisions.isEmpty()) return@withContext
        val db = dbHelper.writableDatabase
        db.beginTransaction()
        try {
            for ((mediaId, decision) in decisions) {
                val existing = db.rawQuery(
                    "SELECT decision, size_bytes FROM $TABLE_DECISIONS WHERE media_id = ?",
                    arrayOf(mediaId.toString())
                ).use { c -> if (c.moveToFirst()) c.getString(0) to c.getLong(1) else null }
                if (existing?.first == decision.name) continue
                val size = existing?.second ?: 0L
                val values = ContentValues().apply {
                    put("media_id", mediaId)
                    put("decision", decision.name)
                    put("size_bytes", size)
                    put("updated_at_ms", System.currentTimeMillis())
                }
                db.insertWithOnConflict(TABLE_DECISIONS, null, values, SQLiteDatabase.CONFLICT_REPLACE)
            }
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
    }

    override suspend fun getProtectedIds(): Set<Long> = withContext(Dispatchers.IO) {
        val result = HashSet<Long>()
        dbHelper.readableDatabase.rawQuery("SELECT media_id FROM $TABLE_PROTECTED", null).use { cursor ->
            while (cursor.moveToNext()) result.add(cursor.getLong(0))
        }
        result
    }

    override suspend fun setProtected(mediaId: Long, isProtected: Boolean) = withContext(Dispatchers.IO) {
        val db = dbHelper.writableDatabase
        if (isProtected) {
            val values = ContentValues().apply {
                put("media_id", mediaId)
                put("protected_at_ms", System.currentTimeMillis())
            }
            db.insertWithOnConflict(TABLE_PROTECTED, null, values, SQLiteDatabase.CONFLICT_REPLACE)
        } else {
            db.delete(TABLE_PROTECTED, "media_id = ?", arrayOf(mediaId.toString()))
        }
        Unit
    }

    override suspend fun clearNonCommittedDecisions() = withContext(Dispatchers.IO) {
        dbHelper.writableDatabase.transaction {
            delete(
                TABLE_DECISIONS,
                "decision != ?",
                arrayOf(TriageDecision.COMMITTED_TRASH.name)
            )
            delete(
                TABLE_DECISION_LOG,
                "decision != ?",
                arrayOf(TriageDecision.COMMITTED_TRASH.name)
            )
        }
        Unit
    }

    override suspend fun getAllInsights(): Map<Long, MediaInsight> = withContext(Dispatchers.IO) {
        val result = HashMap<Long, MediaInsight>()
        val db = dbHelper.readableDatabase
        db.rawQuery(
            "SELECT media_id, date_modified_sec, dhash, sharpness_score, mean_brightness, is_analyzed, screenshot_category FROM $TABLE_INSIGHTS",
            null
        ).use { cursor ->
            val idCol = cursor.getColumnIndexOrThrow("media_id")
            val modCol = cursor.getColumnIndexOrThrow("date_modified_sec")
            val hashCol = cursor.getColumnIndexOrThrow("dhash")
            val sharpCol = cursor.getColumnIndexOrThrow("sharpness_score")
            val brightCol = cursor.getColumnIndexOrThrow("mean_brightness")
            val analyzedCol = cursor.getColumnIndexOrThrow("is_analyzed")
            val catCol = cursor.getColumnIndex("screenshot_category")
            while (cursor.moveToNext()) {
                val id = cursor.getLong(idCol)
                val category = if (catCol >= 0) {
                    val raw = cursor.getString(catCol)
                    runCatching { ScreenshotCategory.valueOf(raw) }.getOrDefault(ScreenshotCategory.UNKNOWN)
                } else {
                    ScreenshotCategory.UNKNOWN
                }
                result[id] = MediaInsight(
                    mediaId = id,
                    dateModifiedSec = cursor.getLong(modCol),
                    dHash = cursor.getLong(hashCol),
                    sharpnessScore = cursor.getDouble(sharpCol),
                    meanBrightness = cursor.getDouble(brightCol),
                    isAnalyzed = cursor.getInt(analyzedCol) == 1,
                    screenshotCategory = category
                )
            }
        }
        result
    }

    override suspend fun upsertInsights(insights: List<MediaInsight>) = withContext(Dispatchers.IO) {
        if (insights.isEmpty()) return@withContext
        val db = dbHelper.writableDatabase
        db.beginTransaction()
        try {
            for (insight in insights) {
                val values = ContentValues().apply {
                    put("media_id", insight.mediaId)
                    put("date_modified_sec", insight.dateModifiedSec)
                    put("dhash", insight.dHash)
                    put("sharpness_score", insight.sharpnessScore)
                    put("mean_brightness", insight.meanBrightness)
                    put("is_analyzed", if (insight.isAnalyzed) 1 else 0)
                    put("screenshot_category", insight.screenshotCategory.name)
                }
                db.insertWithOnConflict(TABLE_INSIGHTS, null, values, SQLiteDatabase.CONFLICT_REPLACE)
            }
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
    }

    override suspend fun clearInsights() = withContext(Dispatchers.IO) {
        val db = dbHelper.writableDatabase
        db.delete(TABLE_INSIGHTS, null, null)
        Unit
    }
}
