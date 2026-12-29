package com.sohail.sift.data.local

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import androidx.core.database.sqlite.transaction
import com.sohail.sift.data.model.MediaInsight
import com.sohail.sift.data.model.ScreenshotCategory
import com.sohail.sift.data.model.TriageDecision
import com.sohail.sift.domain.CleanupCategory
import com.sohail.sift.domain.CleanupMode
import com.sohail.sift.domain.DecisionLogEntry
import com.sohail.sift.domain.ExactDigest
import com.sohail.sift.domain.GallerySnapshotRecord
import com.sohail.sift.domain.RemovalLedgerEntry
import com.sohail.sift.domain.RemovalOutcome
import com.sohail.sift.domain.SavedCleanupPlan
import com.sohail.sift.domain.ScreenshotFacts
import com.sohail.sift.domain.ScreenshotFactsCodec
import com.sohail.sift.domain.SmartCollection
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Contract for persistent triage decisions and cached on-device image insights.
 * Abstracted behind an interface so ViewModels and workflows can be unit tested cleanly.
 *
 * Methods added after the first release have default implementations so existing test doubles
 * and older callers keep working.
 */
interface TriageStore {
    suspend fun getAllDecisions(): Map<Long, TriageDecision>

    /** Media IDs the user explicitly protected. */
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

    /** Cached exact-content digests (see [ExactDigest]). */
    suspend fun getAllDigests(): Map<Long, ExactDigest> = emptyMap()
    suspend fun upsertDigests(digests: List<ExactDigest>) {}

    /** Opt-in derived screenshot facts. Never contains raw OCR text or OTP digits. */
    suspend fun getScreenshotFacts(): Map<Long, ScreenshotFacts> = emptyMap()
    suspend fun upsertScreenshotFacts(facts: List<Pair<Long, ScreenshotFacts>>) {}
    suspend fun clearScreenshotFacts() {}

    /** Saved Autopilot plans. */
    suspend fun getSavedPlans(): List<SavedCleanupPlan> = emptyList()
    /** Inserts a plan and returns its row ID (or the same ID if it already exists). */
    suspend fun savePlan(plan: SavedCleanupPlan): Long = plan.id
    suspend fun deletePlan(planId: Long) {}

    /** Saved offline smart collections (name + raw query text). */
    suspend fun getSmartCollections(): List<SmartCollection> = emptyList()
    suspend fun saveSmartCollection(name: String, query: String, timestampMs: Long): SmartCollection? = null
    suspend fun deleteSmartCollection(id: Long) {}

    /** Local monthly gallery snapshots recorded from install onward (Time Machine). */
    suspend fun getGallerySnapshots(): List<GallerySnapshotRecord> = emptyList()
    suspend fun upsertGallerySnapshot(record: GallerySnapshotRecord) {}

    /** Drops cached rows for media IDs that are no longer in the gallery. */
    suspend fun pruneInsights(validIds: Set<Long>) {}
    suspend fun pruneDigests(validIds: Set<Long>) {}
    suspend fun pruneScreenshotFacts(validIds: Set<Long>) {}

    /** Verified removal outcomes. Phone Trash rows are not confirmed freed space. */
    suspend fun getRemovalLedger(): List<RemovalLedgerEntry> = emptyList()
    suspend fun upsertRemovalLedger(entries: List<RemovalLedgerEntry>) {}
}

private const val DB_NAME = "sift_triage.db"
private const val DB_VERSION = 8

private const val TABLE_DECISIONS = "triage_decisions"
private const val TABLE_INSIGHTS = "media_insights"
private const val TABLE_DECISION_LOG = "decision_log"
private const val TABLE_PROTECTED = "protected_media"
private const val TABLE_DIGESTS = "exact_digests"
private const val TABLE_SCREENSHOT_FACTS = "screenshot_facts"
private const val TABLE_SAVED_PLANS = "saved_cleanup_plans"
private const val TABLE_SMART_COLLECTIONS = "smart_collections"
private const val TABLE_GALLERY_SNAPSHOTS = "gallery_snapshots"
private const val TABLE_REMOVAL_LEDGER = "removal_ledger"

class SiftDatabaseHelper(
    context: Context,
    dbName: String = DB_NAME
) : SQLiteOpenHelper(context, dbName, null, DB_VERSION) {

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
                screenshot_category TEXT NOT NULL DEFAULT 'UNKNOWN',
                highlight_clipping REAL NOT NULL DEFAULT 0,
                shadow_clipping REAL NOT NULL DEFAULT 0,
                analysis_version INTEGER NOT NULL DEFAULT ${MediaInsight.CURRENT_ANALYSIS_VERSION}
            )
            """.trimIndent()
        )
        createDecisionLogTable(db)
        createProtectedTable(db)
        createDigestsTable(db)
        createScreenshotFactsTable(db)
        createSavedPlansTable(db)
        createSmartCollectionsTable(db)
        createGallerySnapshotsTable(db)
        createRemovalLedgerTable(db)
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
        if (oldVersion < 5) {
            db.execSQL("ALTER TABLE $TABLE_INSIGHTS ADD COLUMN highlight_clipping REAL NOT NULL DEFAULT 0")
            db.execSQL("ALTER TABLE $TABLE_INSIGHTS ADD COLUMN shadow_clipping REAL NOT NULL DEFAULT 0")
            db.execSQL(
                "ALTER TABLE $TABLE_INSIGHTS ADD COLUMN analysis_version INTEGER NOT NULL DEFAULT 1"
            )
            createDigestsTable(db)
            createScreenshotFactsTable(db)
            createSavedPlansTable(db)
        }
        if (oldVersion < 6) {
            createSmartCollectionsTable(db)
        }
        if (oldVersion < 7) {
            createGallerySnapshotsTable(db)
        }
        if (oldVersion < 8) {
            createRemovalLedgerTable(db)
            // Older builds stored COMMITTED_TRASH as if bytes were reclaimed. Backfill those
            // rows as TRASHED: moved to Phone Trash, not confirmed physically removed.
            db.execSQL(
                "INSERT OR REPLACE INTO $TABLE_REMOVAL_LEDGER (media_id, size_bytes, outcome, verified_at_ms) " +
                    "SELECT media_id, size_bytes, ?, updated_at_ms FROM $TABLE_DECISIONS WHERE decision = ?",
                arrayOf(RemovalOutcome.TRASHED.name, TriageDecision.COMMITTED_TRASH.name)
            )
        }
    }

    private fun createRemovalLedgerTable(db: SQLiteDatabase) {
        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS $TABLE_REMOVAL_LEDGER (
                media_id INTEGER PRIMARY KEY,
                size_bytes INTEGER NOT NULL,
                outcome TEXT NOT NULL,
                verified_at_ms INTEGER NOT NULL
            )
            """.trimIndent()
        )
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

    private fun createDigestsTable(db: SQLiteDatabase) {
        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS $TABLE_DIGESTS (
                media_id INTEGER PRIMARY KEY,
                size_bytes INTEGER NOT NULL,
                date_modified_sec INTEGER NOT NULL,
                sha256 TEXT NOT NULL,
                probe TEXT NOT NULL DEFAULT ''
            )
            """.trimIndent()
        )
    }

    private fun createScreenshotFactsTable(db: SQLiteDatabase) {
        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS $TABLE_SCREENSHOT_FACTS (
                media_id INTEGER PRIMARY KEY,
                facts TEXT NOT NULL,
                indexed_at_ms INTEGER NOT NULL
            )
            """.trimIndent()
        )
    }

    private fun createSavedPlansTable(db: SQLiteDatabase) {
        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS $TABLE_SAVED_PLANS (
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                name TEXT NOT NULL,
                target_bytes INTEGER NOT NULL,
                mode TEXT NOT NULL,
                excluded_categories TEXT NOT NULL,
                candidate_ids TEXT NOT NULL,
                saved_bytes INTEGER NOT NULL,
                created_at_ms INTEGER NOT NULL
            )
            """.trimIndent()
        )
    }

    private fun createSmartCollectionsTable(db: SQLiteDatabase) {
        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS $TABLE_SMART_COLLECTIONS (
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                name TEXT NOT NULL,
                query TEXT NOT NULL,
                created_at_ms INTEGER NOT NULL
            )
            """.trimIndent()
        )
    }

    private fun createGallerySnapshotsTable(db: SQLiteDatabase) {
        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS $TABLE_GALLERY_SNAPSHOTS (
                month_key TEXT PRIMARY KEY,
                total_count INTEGER NOT NULL,
                total_bytes INTEGER NOT NULL,
                unsorted_count INTEGER NOT NULL,
                recorded_at_ms INTEGER NOT NULL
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
            "SELECT media_id, date_modified_sec, dhash, sharpness_score, mean_brightness, is_analyzed, " +
                "screenshot_category, highlight_clipping, shadow_clipping, analysis_version FROM $TABLE_INSIGHTS",
            null
        ).use { cursor ->
            val idCol = cursor.getColumnIndexOrThrow("media_id")
            val modCol = cursor.getColumnIndexOrThrow("date_modified_sec")
            val hashCol = cursor.getColumnIndexOrThrow("dhash")
            val sharpCol = cursor.getColumnIndexOrThrow("sharpness_score")
            val brightCol = cursor.getColumnIndexOrThrow("mean_brightness")
            val analyzedCol = cursor.getColumnIndexOrThrow("is_analyzed")
            val catCol = cursor.getColumnIndex("screenshot_category")
            val highlightCol = cursor.getColumnIndex("highlight_clipping")
            val shadowCol = cursor.getColumnIndex("shadow_clipping")
            val versionCol = cursor.getColumnIndex("analysis_version")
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
                    screenshotCategory = category,
                    highlightClippingRatio = if (highlightCol >= 0) cursor.getDouble(highlightCol) else 0.0,
                    shadowClippingRatio = if (shadowCol >= 0) cursor.getDouble(shadowCol) else 0.0,
                    analysisVersion = if (versionCol >= 0) cursor.getInt(versionCol) else 1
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
                    put("highlight_clipping", insight.highlightClippingRatio)
                    put("shadow_clipping", insight.shadowClippingRatio)
                    put("analysis_version", insight.analysisVersion)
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

    override suspend fun getAllDigests(): Map<Long, ExactDigest> = withContext(Dispatchers.IO) {
        val result = HashMap<Long, ExactDigest>()
        dbHelper.readableDatabase.rawQuery(
            "SELECT media_id, size_bytes, date_modified_sec, sha256, probe FROM $TABLE_DIGESTS",
            null
        ).use { cursor ->
            while (cursor.moveToNext()) {
                val id = cursor.getLong(0)
                result[id] = ExactDigest(
                    mediaId = id,
                    sizeBytes = cursor.getLong(1),
                    dateModifiedSec = cursor.getLong(2),
                    sha256 = cursor.getString(3).orEmpty(),
                    probe = cursor.getString(4).orEmpty()
                )
            }
        }
        result
    }

    override suspend fun upsertDigests(digests: List<ExactDigest>) = withContext(Dispatchers.IO) {
        if (digests.isEmpty()) return@withContext
        val db = dbHelper.writableDatabase
        db.beginTransaction()
        try {
            for (digest in digests) {
                val values = ContentValues().apply {
                    put("media_id", digest.mediaId)
                    put("size_bytes", digest.sizeBytes)
                    put("date_modified_sec", digest.dateModifiedSec)
                    put("sha256", digest.sha256)
                    put("probe", digest.probe)
                }
                db.insertWithOnConflict(TABLE_DIGESTS, null, values, SQLiteDatabase.CONFLICT_REPLACE)
            }
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
    }

    override suspend fun getScreenshotFacts(): Map<Long, ScreenshotFacts> = withContext(Dispatchers.IO) {
        val result = HashMap<Long, ScreenshotFacts>()
        dbHelper.readableDatabase.rawQuery(
            "SELECT media_id, facts FROM $TABLE_SCREENSHOT_FACTS",
            null
        ).use { cursor ->
            while (cursor.moveToNext()) {
                result[cursor.getLong(0)] = ScreenshotFactsCodec.decode(cursor.getString(1).orEmpty())
            }
        }
        result
    }

    override suspend fun upsertScreenshotFacts(facts: List<Pair<Long, ScreenshotFacts>>) = withContext(Dispatchers.IO) {
        if (facts.isEmpty()) return@withContext
        val db = dbHelper.writableDatabase
        val now = System.currentTimeMillis()
        db.beginTransaction()
        try {
            for ((mediaId, entry) in facts) {
                val values = ContentValues().apply {
                    put("media_id", mediaId)
                    put("facts", ScreenshotFactsCodec.encode(entry))
                    put("indexed_at_ms", now)
                }
                db.insertWithOnConflict(TABLE_SCREENSHOT_FACTS, null, values, SQLiteDatabase.CONFLICT_REPLACE)
            }
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
    }

    override suspend fun clearScreenshotFacts() = withContext(Dispatchers.IO) {
        dbHelper.writableDatabase.delete(TABLE_SCREENSHOT_FACTS, null, null)
        Unit
    }

    override suspend fun getSavedPlans(): List<SavedCleanupPlan> = withContext(Dispatchers.IO) {
        val result = ArrayList<SavedCleanupPlan>()
        dbHelper.readableDatabase.rawQuery(
            "SELECT id, name, target_bytes, mode, excluded_categories, candidate_ids, saved_bytes, created_at_ms " +
                "FROM $TABLE_SAVED_PLANS ORDER BY created_at_ms DESC",
            null
        ).use { cursor ->
            while (cursor.moveToNext()) {
                val mode = runCatching { CleanupMode.valueOf(cursor.getString(3)) }
                    .getOrDefault(CleanupMode.BALANCED)
                val excluded = cursor.getString(4).orEmpty()
                    .split(',')
                    .mapNotNull { name -> name.trim().takeIf { it.isNotEmpty() } }
                    .mapNotNull { name -> runCatching { CleanupCategory.valueOf(name) }.getOrNull() }
                    .toSet()
                val ids = cursor.getString(5).orEmpty()
                    .split(',')
                    .mapNotNull { it.trim().toLongOrNull() }
                result.add(
                    SavedCleanupPlan(
                        id = cursor.getLong(0),
                        name = cursor.getString(1).orEmpty(),
                        targetBytes = cursor.getLong(2),
                        mode = mode,
                        excludedCategories = excluded,
                        candidateIds = ids,
                        savedBytes = cursor.getLong(6),
                        createdAtMs = cursor.getLong(7)
                    )
                )
            }
        }
        result
    }

    override suspend fun savePlan(plan: SavedCleanupPlan): Long = withContext(Dispatchers.IO) {
        val db = dbHelper.writableDatabase
        val values = ContentValues().apply {
            put("name", plan.name)
            put("target_bytes", plan.targetBytes)
            put("mode", plan.mode.name)
            put("excluded_categories", plan.excludedCategories.joinToString(",") { it.name })
            put("candidate_ids", plan.candidateIds.joinToString(","))
            put("saved_bytes", plan.savedBytes)
            put("created_at_ms", plan.createdAtMs)
        }
        if (plan.id > 0L) {
            values.put("id", plan.id)
            db.insertWithOnConflict(TABLE_SAVED_PLANS, null, values, SQLiteDatabase.CONFLICT_REPLACE)
            plan.id
        } else {
            db.insert(TABLE_SAVED_PLANS, null, values)
        }
    }

    override suspend fun deletePlan(planId: Long) = withContext(Dispatchers.IO) {
        dbHelper.writableDatabase.delete(TABLE_SAVED_PLANS, "id = ?", arrayOf(planId.toString()))
        Unit
    }

    override suspend fun getSmartCollections(): List<SmartCollection> = withContext(Dispatchers.IO) {
        val result = ArrayList<SmartCollection>()
        dbHelper.readableDatabase.rawQuery(
            "SELECT id, name, query, created_at_ms FROM $TABLE_SMART_COLLECTIONS " +
                "ORDER BY created_at_ms DESC, id DESC",
            null
        ).use { cursor ->
            while (cursor.moveToNext()) {
                result.add(
                    SmartCollection(
                        id = cursor.getLong(0),
                        name = cursor.getString(1).orEmpty(),
                        query = cursor.getString(2).orEmpty(),
                        createdAtMs = cursor.getLong(3)
                    )
                )
            }
        }
        result
    }

    override suspend fun saveSmartCollection(
        name: String,
        query: String,
        timestampMs: Long
    ): SmartCollection? = withContext(Dispatchers.IO) {
        val values = ContentValues().apply {
            put("name", name)
            put("query", query)
            put("created_at_ms", timestampMs)
        }
        val id = dbHelper.writableDatabase.insert(TABLE_SMART_COLLECTIONS, null, values)
        if (id <= 0L) null else SmartCollection(id = id, name = name, query = query, createdAtMs = timestampMs)
    }

    override suspend fun deleteSmartCollection(id: Long) = withContext(Dispatchers.IO) {
        dbHelper.writableDatabase.delete(TABLE_SMART_COLLECTIONS, "id = ?", arrayOf(id.toString()))
        Unit
    }

    override suspend fun getGallerySnapshots(): List<GallerySnapshotRecord> = withContext(Dispatchers.IO) {
        val result = ArrayList<GallerySnapshotRecord>()
        dbHelper.readableDatabase.rawQuery(
            "SELECT month_key, total_count, total_bytes, unsorted_count, recorded_at_ms " +
                "FROM $TABLE_GALLERY_SNAPSHOTS ORDER BY month_key ASC",
            null
        ).use { cursor ->
            while (cursor.moveToNext()) {
                result.add(
                    GallerySnapshotRecord(
                        monthKey = cursor.getString(0).orEmpty(),
                        totalCount = cursor.getInt(1),
                        totalBytes = cursor.getLong(2),
                        unsortedCount = cursor.getInt(3),
                        recordedAtMs = cursor.getLong(4)
                    )
                )
            }
        }
        result
    }

    override suspend fun upsertGallerySnapshot(record: GallerySnapshotRecord) = withContext(Dispatchers.IO) {
        val values = ContentValues().apply {
            put("month_key", record.monthKey)
            put("total_count", record.totalCount)
            put("total_bytes", record.totalBytes)
            put("unsorted_count", record.unsortedCount)
            put("recorded_at_ms", record.recordedAtMs)
        }
        dbHelper.writableDatabase.insertWithOnConflict(
            TABLE_GALLERY_SNAPSHOTS,
            null,
            values,
            SQLiteDatabase.CONFLICT_REPLACE
        )
        Unit
    }

    override suspend fun pruneInsights(validIds: Set<Long>) = withContext(Dispatchers.IO) {
        pruneTable(TABLE_INSIGHTS, validIds)
    }

    override suspend fun pruneDigests(validIds: Set<Long>) = withContext(Dispatchers.IO) {
        pruneTable(TABLE_DIGESTS, validIds)
    }

    override suspend fun pruneScreenshotFacts(validIds: Set<Long>) = withContext(Dispatchers.IO) {
        pruneTable(TABLE_SCREENSHOT_FACTS, validIds)
    }

    override suspend fun getRemovalLedger(): List<RemovalLedgerEntry> = withContext(Dispatchers.IO) {
        val result = ArrayList<RemovalLedgerEntry>()
        dbHelper.readableDatabase.rawQuery(
            "SELECT media_id, size_bytes, outcome, verified_at_ms FROM $TABLE_REMOVAL_LEDGER",
            null
        ).use { cursor ->
            while (cursor.moveToNext()) {
                val outcome = runCatching { RemovalOutcome.valueOf(cursor.getString(2)) }
                    .getOrDefault(RemovalOutcome.UNKNOWN)
                result.add(
                    RemovalLedgerEntry(
                        mediaId = cursor.getLong(0),
                        sizeBytes = cursor.getLong(1),
                        outcome = outcome,
                        verifiedAtMs = cursor.getLong(3)
                    )
                )
            }
        }
        result
    }

    override suspend fun upsertRemovalLedger(entries: List<RemovalLedgerEntry>) = withContext(Dispatchers.IO) {
        if (entries.isEmpty()) return@withContext
        val db = dbHelper.writableDatabase
        db.beginTransaction()
        try {
            for (entry in entries) {
                val values = ContentValues().apply {
                    put("media_id", entry.mediaId)
                    put("size_bytes", entry.sizeBytes)
                    put("outcome", entry.outcome.name)
                    put("verified_at_ms", entry.verifiedAtMs)
                }
                db.insertWithOnConflict(TABLE_REMOVAL_LEDGER, null, values, SQLiteDatabase.CONFLICT_REPLACE)
            }
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
    }

    /** Deletes rows whose media_id is not in [validIds], in chunks to respect SQLite bind limits. */
    private fun pruneTable(table: String, validIds: Set<Long>) {
        val db = dbHelper.writableDatabase
        val existing = ArrayList<Long>()
        db.rawQuery("SELECT media_id FROM $table", null).use { cursor ->
            while (cursor.moveToNext()) existing.add(cursor.getLong(0))
        }
        val stale = existing.filter { it !in validIds }
        if (stale.isEmpty()) return
        db.transaction {
            for (chunk in stale.chunked(500)) {
                val placeholders = chunk.joinToString(",") { "?" }
                delete(table, "media_id IN ($placeholders)", chunk.map { it.toString() }.toTypedArray())
            }
        }
    }
}
