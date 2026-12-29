package com.sohail.sift

import android.database.sqlite.SQLiteDatabase
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.sohail.sift.data.local.PendingTrashBatch
import com.sohail.sift.data.local.PendingTrashMode
import com.sohail.sift.data.local.PendingTrashStore
import com.sohail.sift.data.local.SiftDatabaseHelper
import com.sohail.sift.data.local.SqliteTriageStore
import com.sohail.sift.data.media.PrivacyShareHelper
import com.sohail.sift.data.model.MediaItem
import com.sohail.sift.data.model.ScreenshotCategory
import com.sohail.sift.data.model.TriageDecision
import com.sohail.sift.domain.RemovalOutcome
import com.sohail.sift.domain.RetentionRequirement
import java.io.File
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class SafetyInstrumentedTest {

    private fun mediaItem(id: Long) = MediaItem(
        id = id,
        uriString = "content://media/external/images/media/$id",
        displayName = "synthetic_$id.jpg",
        mimeType = "image/jpeg",
        sizeBytes = 4_096L,
        dateTakenMs = 1_700_000_000_000L,
        dateModifiedSec = 1_700_000_000L,
        width = 100,
        height = 100,
        durationMs = 0L,
        bucketName = "Camera",
        relativePath = "DCIM/Camera/",
        isVideo = false
    )

    @Test
    fun migrationV7ToV8_backfillsOldCommittedTrashAsTrashedAndKeepsDecisions() = runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val dbName = "sift_migration_v7_test.db"
        context.deleteDatabase(dbName)
        val file = context.getDatabasePath(dbName)
        file.parentFile?.mkdirs()
        val legacy = SQLiteDatabase.openOrCreateDatabase(file, null)
        legacy.execSQL(
            "CREATE TABLE triage_decisions (" +
                "media_id INTEGER PRIMARY KEY, decision TEXT NOT NULL, " +
                "size_bytes INTEGER NOT NULL, updated_at_ms INTEGER NOT NULL)"
        )
        legacy.execSQL(
            "INSERT INTO triage_decisions (media_id, decision, size_bytes, updated_at_ms) " +
                "VALUES (103, 'COMMITTED_TRASH', 4500000, 1200)"
        )
        legacy.version = 7
        legacy.close()

        val helper = SiftDatabaseHelper(context, dbName)
        try {
            val store = SqliteTriageStore(helper)
            val decisions = store.getAllDecisions()
            assertEquals(TriageDecision.COMMITTED_TRASH, decisions[103L])
            assertEquals(4_500_000L, store.getTotalCommittedReclaimedBytes())
            val ledger = store.getRemovalLedger()
            assertEquals(1, ledger.size)
            assertEquals(103L, ledger.single().mediaId)
            assertEquals(4_500_000L, ledger.single().sizeBytes)
            assertEquals(RemovalOutcome.TRASHED, ledger.single().outcome)
            assertEquals(1200L, ledger.single().verifiedAtMs)
        } finally {
            helper.close()
            context.deleteDatabase(dbName)
        }
    }

    @Test
    fun migrationV1ToV8_keepsExistingDecisionsAndInsights() = runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val dbName = "sift_migration_v1_test.db"
        context.deleteDatabase(dbName)
        val file = context.getDatabasePath(dbName)
        file.parentFile?.mkdirs()
        val legacy = SQLiteDatabase.openOrCreateDatabase(file, null)
        legacy.execSQL(
            "CREATE TABLE triage_decisions (" +
                "media_id INTEGER PRIMARY KEY, decision TEXT NOT NULL, " +
                "size_bytes INTEGER NOT NULL, updated_at_ms INTEGER NOT NULL)"
        )
        legacy.execSQL(
            "CREATE TABLE media_insights (" +
                "media_id INTEGER PRIMARY KEY, date_modified_sec INTEGER NOT NULL, " +
                "dhash INTEGER NOT NULL, sharpness_score REAL NOT NULL, " +
                "mean_brightness REAL NOT NULL, is_analyzed INTEGER NOT NULL)"
        )
        legacy.execSQL(
            "INSERT INTO triage_decisions (media_id, decision, size_bytes, updated_at_ms) " +
                "VALUES (55, 'KEPT', 1234, 10)"
        )
        legacy.execSQL(
            "INSERT INTO media_insights (media_id, date_modified_sec, dhash, sharpness_score, mean_brightness, is_analyzed) " +
                "VALUES (55, 100, 7, 99.5, 120.0, 1)"
        )
        legacy.version = 1
        legacy.close()

        val helper = SiftDatabaseHelper(context, dbName)
        try {
            val store = SqliteTriageStore(helper)
            assertEquals(TriageDecision.KEPT, store.getAllDecisions()[55L])
            val insight = store.getAllInsights()[55L]
            assertEquals(100L, insight?.dateModifiedSec)
            assertEquals(99.5, insight?.sharpnessScore ?: 0.0, 0.001)
            assertTrue(insight?.isAnalyzed == true)
            assertEquals(ScreenshotCategory.UNKNOWN, insight?.screenshotCategory)
            assertTrue(store.getRemovalLedger().isEmpty())
            assertTrue(store.getSavedPlans().isEmpty())
            assertTrue(store.getGallerySnapshots().isEmpty())
        } finally {
            helper.close()
            context.deleteDatabase(dbName)
        }
    }

    @Test
    fun pendingTrashStore_roundTripsRetentionRulesAndFreeSpaceBaseline() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val store = PendingTrashStore(context)
        store.clear()
        assertNull(store.load())

        val batch = PendingTrashBatch(
            mediaIds = listOf(2L),
            bytesTotal = 10_000L,
            mode = PendingTrashMode.PERMANENT_DELETE,
            items = listOf(mediaItem(2L)),
            retentions = listOf(
                RetentionRequirement(
                    candidateId = 2L,
                    retainedId = 1L,
                    verifiedSha256 = "sha-abc",
                    retainedSizeBytes = 10_000L,
                    retainedModifiedSec = 500L
                )
            ),
            freeSpaceBeforeBytes = 987_654L
        )
        store.save(batch)
        val loaded = store.load()
        assertEquals(batch, loaded)
        store.clear()
        assertNull(store.load())
        Unit
    }

    @Test
    fun shareCacheCleanup_removesTemporaryCleanCopies() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val dir = File(context.cacheDir, "shared").apply { mkdirs() }
        val temp = File(dir, "Sift_Share_test.jpg").apply { writeText("synthetic") }
        assertTrue(temp.exists())
        PrivacyShareHelper.clearShareCache(context)
        assertFalse(temp.exists())
    }
}
