package com.sohail.sift.domain

import com.sohail.sift.data.analysis.MissionClassifier
import com.sohail.sift.data.analysis.PerceptualHash
import com.sohail.sift.data.analysis.SimilarCluster
import com.sohail.sift.data.media.MediaAccessLevel
import com.sohail.sift.data.model.MediaInsight
import com.sohail.sift.data.model.MediaItem
import com.sohail.sift.data.model.MissionType
import com.sohail.sift.data.model.ScreenshotCategory
import com.sohail.sift.data.model.TriageDecision
import java.time.LocalDate
import java.time.ZoneId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ReleaseB1SafetyTest {

    private val now = 1_800_000_000_000L
    private val day = 86_400_000L
    private val utc = ZoneId.of("UTC")

    private fun item(
        id: Long,
        bucket: String = "Camera",
        name: String = "IMG_$id.jpg",
        size: Long = 1_000_000L,
        ageDays: Long = 30,
        dateModifiedSec: Long = 100L,
        isVideo: Boolean = false
    ) = MediaItem(
        id = id,
        uriString = "content://media/$id",
        displayName = name,
        mimeType = if (isVideo) "video/mp4" else "image/jpeg",
        sizeBytes = size,
        dateTakenMs = now - ageDays * day,
        dateModifiedSec = dateModifiedSec,
        width = 4000,
        height = 3000,
        durationMs = if (isVideo) 2_000L else 0L,
        bucketName = bucket,
        relativePath = "DCIM/$bucket/",
        isVideo = isVideo
    )

    private fun staged(item: MediaItem) = mapOf(item.id to TriageDecision.STAGED_BIN)

    private fun preRequest(
        items: List<MediaItem>,
        decisions: Map<Long, TriageDecision>? = staged(items.single()),
        gallery: List<MediaItem>? = items,
        access: MediaAccessLevel = MediaAccessLevel.FULL,
        protectedIds: Set<Long> = emptySet(),
        protectedFolders: Set<String> = emptySet(),
        mode: DestructiveMode = DestructiveMode.MOVE_TO_PHONE_TRASH,
        retentions: List<RetentionRequirement> = emptyList(),
        freshDigests: Map<Long, String?> = emptyMap(),
        inFlight: Boolean = false
    ): DeletionGuardResult = DeletionGuard.validateBeforeRequest(
        requestedIds = items.mapTo(HashSet()) { it.id },
        requestedSnapshots = items,
        currentGallery = gallery,
        currentDecisions = decisions,
        protectedIds = protectedIds,
        protectedFolders = protectedFolders,
        accessLevel = access,
        mode = mode,
        retentions = retentions,
        freshDigests = freshDigests,
        operationInFlight = inFlight
    )

    // ---------- DeletionGuard: before request ----------

    @Test
    fun `deletion guard allows a current protected-free staged item`() {
        val target = item(1)
        val result = preRequest(listOf(target))
        assertTrue(result is DeletionGuardResult.Allowed)
        assertEquals(listOf(1L), (result as DeletionGuardResult.Allowed).items.map { it.id })
    }

    @Test
    fun `deletion guard fails closed on missing facts and blocked states`() {
        val target = item(1)
        assertTrue(preRequest(listOf(target), gallery = null) is DeletionGuardResult.Rejected)
        assertTrue(preRequest(listOf(target), decisions = null) is DeletionGuardResult.Rejected)
        assertTrue(preRequest(listOf(target), access = MediaAccessLevel.NONE) is DeletionGuardResult.Rejected)
        assertTrue(preRequest(listOf(target), inFlight = true) is DeletionGuardResult.Rejected)
        assertTrue(preRequest(listOf(target), decisions = emptyMap()) is DeletionGuardResult.Rejected)
        assertTrue(preRequest(listOf(target), protectedIds = setOf(1L)) is DeletionGuardResult.Rejected)
        assertTrue(preRequest(listOf(target), protectedFolders = setOf("camera")) is DeletionGuardResult.Rejected)
    }

    @Test
    fun `deletion guard rejects changed identity and missing gallery item`() {
        val target = item(1)
        val changed = target.copy(sizeBytes = target.sizeBytes + 1L)
        val changedResult = preRequest(listOf(target), gallery = listOf(changed))
        assertTrue(changedResult is DeletionGuardResult.Rejected)
        assertTrue((changedResult as DeletionGuardResult.Rejected).reason.contains("changed"))

        val missingResult = preRequest(listOf(target), gallery = emptyList())
        assertTrue(missingResult is DeletionGuardResult.Rejected)
        assertTrue((missingResult as DeletionGuardResult.Rejected).reason.contains("no longer in the gallery"))
    }

    @Test
    fun `deletion guard enforces retained copy existence identity and fresh digests`() {
        val copy = item(2, dateModifiedSec = 200L)
        val keeper = item(1, dateModifiedSec = 100L)
        val requirement = RetentionRequirement(
            candidateId = copy.id,
            retainedId = keeper.id,
            verifiedSha256 = "sha-1",
            retainedSizeBytes = keeper.sizeBytes,
            retainedModifiedSec = keeper.dateModifiedSec
        )
        val goodDigests = mapOf(copy.id to "sha-1", keeper.id to "sha-1")
        assertTrue(
            preRequest(
                listOf(copy),
                gallery = listOf(copy, keeper),
                retentions = listOf(requirement),
                freshDigests = goodDigests
            ) is DeletionGuardResult.Allowed
        )

        // Missing retained copy.
        assertTrue(
            preRequest(
                listOf(copy),
                gallery = listOf(copy),
                retentions = listOf(requirement),
                freshDigests = mapOf(copy.id to "sha-1")
            ) is DeletionGuardResult.Rejected
        )
        // Modified retained copy.
        val modifiedKeeper = keeper.copy(dateModifiedSec = keeper.dateModifiedSec + 1L)
        assertTrue(
            preRequest(
                listOf(copy),
                gallery = listOf(copy, modifiedKeeper),
                retentions = listOf(requirement),
                freshDigests = goodDigests
            ) is DeletionGuardResult.Rejected
        )
        // Retained copy itself staged for deletion.
        assertTrue(
            preRequest(
                listOf(copy, keeper),
                decisions = mapOf(copy.id to TriageDecision.STAGED_BIN, keeper.id to TriageDecision.STAGED_BIN),
                gallery = listOf(copy, keeper),
                retentions = listOf(requirement),
                freshDigests = goodDigests
            ) is DeletionGuardResult.Rejected
        )
        // Fresh digest changed or unreadable.
        assertTrue(
            preRequest(
                listOf(copy),
                gallery = listOf(copy, keeper),
                retentions = listOf(requirement),
                freshDigests = mapOf(copy.id to "sha-2", keeper.id to "sha-1")
            ) is DeletionGuardResult.Rejected
        )
        assertTrue(
            preRequest(
                listOf(copy),
                gallery = listOf(copy, keeper),
                retentions = listOf(requirement),
                freshDigests = mapOf(copy.id to "sha-1")
            ) is DeletionGuardResult.Rejected
        )
        // Successor marked as already trashed on disk.
        assertTrue(
            preRequest(
                listOf(copy),
                decisions = mapOf(copy.id to TriageDecision.STAGED_BIN, keeper.id to TriageDecision.COMMITTED_TRASH),
                gallery = listOf(copy, keeper),
                retentions = listOf(requirement),
                freshDigests = goodDigests
            ) is DeletionGuardResult.Rejected
        )
    }

    @Test
    fun `deletion guard post confirmation rejects still present protected or unverifiable items`() {
        val target = item(1)
        val decision = staged(target)
        val allowed = DeletionGuard.validateAfterConfirmation(
            batchItems = listOf(target),
            currentGallery = emptyList(),
            phoneTrash = emptyList(),
            currentDecisions = decision,
            protectedIds = emptySet(),
            protectedFolders = emptySet(),
            accessLevel = MediaAccessLevel.FULL,
            mode = DestructiveMode.MOVE_TO_PHONE_TRASH
        )
        assertTrue(allowed is DeletionGuardResult.Allowed)

        // Query failed: null gallery is fail-closed.
        assertTrue(
            DeletionGuard.validateAfterConfirmation(
                listOf(target), null, emptyList(), decision, emptySet(), emptySet(),
                MediaAccessLevel.FULL, mode = DestructiveMode.MOVE_TO_PHONE_TRASH
            ) is DeletionGuardResult.Rejected
        )
        // Item still listed in active gallery.
        assertTrue(
            DeletionGuard.validateAfterConfirmation(
                listOf(target), listOf(target), emptyList(), decision, emptySet(), emptySet(),
                MediaAccessLevel.FULL, mode = DestructiveMode.MOVE_TO_PHONE_TRASH
            ) is DeletionGuardResult.Rejected
        )
        // Decision changed while the system dialog was open.
        assertTrue(
            DeletionGuard.validateAfterConfirmation(
                listOf(target), emptyList(), emptyList(), mapOf(target.id to TriageDecision.KEPT),
                emptySet(), emptySet(), MediaAccessLevel.FULL, mode = DestructiveMode.MOVE_TO_PHONE_TRASH
            ) is DeletionGuardResult.Rejected
        )
        // Protected after the dialog opened.
        assertTrue(
            DeletionGuard.validateAfterConfirmation(
                listOf(target), emptyList(), emptyList(), decision, setOf(target.id), emptySet(),
                MediaAccessLevel.FULL, mode = DestructiveMode.MOVE_TO_PHONE_TRASH
            ) is DeletionGuardResult.Rejected
        )
        // Missing retained sibling.
        assertTrue(
            DeletionGuard.validateAfterConfirmation(
                listOf(target), emptyList(), emptyList(), decision, emptySet(), emptySet(),
                MediaAccessLevel.FULL,
                retentions = listOf(RetentionRequirement(target.id, 99L)),
                mode = DestructiveMode.MOVE_TO_PHONE_TRASH
            ) is DeletionGuardResult.Rejected
        )
        // Permanent delete still lists the item in Phone Trash.
        val trashCopy = target
        assertTrue(
            DeletionGuard.validateAfterConfirmation(
                listOf(target), emptyList(), listOf(trashCopy), decision, emptySet(), emptySet(),
                MediaAccessLevel.FULL, mode = DestructiveMode.PERMANENT_DELETE
            ) is DeletionGuardResult.Rejected
        )
    }

    // ---------- CleanupPlanner: global retention ----------

    @Test
    fun `similar cluster keeper never enters any cleanup category`() {
        val keeper = item(1, bucket = "Screenshots", name = "Screenshot_OTP_1.png", ageDays = 200)
        val extra1 = item(2, bucket = "Screenshots", name = "Screenshot_OTP_2.png", ageDays = 200)
        val extra2 = item(3, bucket = "Screenshots", name = "Screenshot_OTP_3.png", ageDays = 200)
        val insights = mapOf(
            keeper.id to MediaInsight(keeper.id, 100L, 0b1010L, 500.0, 120.0, true, ScreenshotCategory.OTP_CODE),
            extra1.id to MediaInsight(extra1.id, 100L, 0b1011L, 100.0, 120.0, true, ScreenshotCategory.OTP_CODE),
            extra2.id to MediaInsight(extra2.id, 100L, 0b1010L, 100.0, 120.0, true, ScreenshotCategory.OTP_CODE)
        )
        val cluster = SimilarCluster(
            clusterId = "c1",
            items = listOf(keeper, extra1, extra2),
            sharpestMediaId = keeper.id,
            totalBytes = keeper.sizeBytes + extra1.sizeBytes + extra2.sizeBytes
        )
        val plan = CleanupPlanner.build(
            items = listOf(keeper, extra1, extra2),
            insights = insights,
            decisions = emptyMap(),
            similarClusters = listOf(cluster),
            protectedIds = emptySet(),
            protectedFolders = emptySet(),
            nowMs = now,
            request = CleanupRequest(0L, CleanupMode.THOROUGH)
        )
        assertTrue(plan.selectedItems.none { it.item.id == keeper.id })
        assertTrue(plan.selectedItems.any { it.item.id == extra1.id })
        assertTrue(plan.selectedItems.any { it.item.id == extra2.id })
        val similar = plan.selectedItems.first { it.item.id == extra1.id }
        assertEquals(keeper.id, similar.retainedMediaId)
        assertEquals(keeper.sizeBytes, similar.retainedSizeBytes)
        assertEquals(keeper.dateModifiedSec, similar.retainedModifiedSec)
    }

    @Test
    fun `keeper already staged holds back its whole duplicate group`() {
        val keeper = item(1, bucket = "Download", name = "copy_1.jpg", ageDays = 20)
        val copy = item(2, bucket = "Download", name = "copy_2.jpg", ageDays = 10)
        val plan = CleanupPlanner.build(
            items = listOf(keeper, copy),
            insights = emptyMap(),
            decisions = mapOf(keeper.id to TriageDecision.STAGED_BIN),
            similarClusters = emptyList(),
            protectedIds = emptySet(),
            protectedFolders = emptySet(),
            nowMs = now,
            request = CleanupRequest(0L, CleanupMode.THOROUGH),
            exactDuplicateGroups = listOf(ExactDuplicateGroup("sha", keeper.sizeBytes, listOf(keeper, copy)))
        )
        assertTrue(plan.selectedItems.none { it.item.id == copy.id || it.item.id == keeper.id })
    }

    @Test
    fun `filterStillSafe validates changed candidate and retained copy facts`() {
        val keeper = item(1)
        val copy = item(2)
        val candidate = CleanupCandidate(
            item = copy,
            category = CleanupCategory.SIMILAR_COPY,
            reason = "Similar",
            risk = 2,
            retainedMediaId = keeper.id,
            retainedSizeBytes = keeper.sizeBytes,
            retainedModifiedSec = keeper.dateModifiedSec
        )
        val baseItems = mapOf(keeper.id to keeper, copy.id to copy)
        assertEquals(
            1,
            CleanupPlanner.filterStillSafe(
                listOf(candidate), baseItems, emptyMap(), emptySet(), emptySet()
            ).size
        )
        // Retained copy changed on disk.
        assertTrue(
            CleanupPlanner.filterStillSafe(
                listOf(candidate),
                baseItems + (keeper.id to keeper.copy(dateModifiedSec = 999L)),
                emptyMap(),
                emptySet(),
                emptySet()
            ).isEmpty()
        )
        // Retained copy missing.
        assertTrue(
            CleanupPlanner.filterStillSafe(
                listOf(candidate),
                mapOf(copy.id to copy),
                emptyMap(),
                emptySet(),
                emptySet()
            ).isEmpty()
        )
        // Retained copy also in the delete list.
        val keeperAsCandidate = CleanupCandidate(
            item = keeper,
            category = CleanupCategory.SIMILAR_COPY,
            reason = "extra",
            risk = 2,
            retainedMediaId = 999L
        )
        assertTrue(
            CleanupPlanner.filterStillSafe(
                listOf(candidate, keeperAsCandidate),
                baseItems,
                emptyMap(),
                emptySet(),
                emptySet()
            ).isEmpty()
        )
        // Candidate file changed after planning (same id, new size).
        assertTrue(
            CleanupPlanner.filterStillSafe(
                listOf(candidate),
                mapOf(keeper.id to keeper, copy.id to copy.copy(sizeBytes = copy.sizeBytes + 1L)),
                emptyMap(),
                emptySet(),
                emptySet()
            ).isEmpty()
        )
        // Retained copy staged in Bin.
        assertTrue(
            CleanupPlanner.filterStillSafe(
                listOf(candidate),
                baseItems,
                mapOf(keeper.id to TriageDecision.STAGED_BIN),
                emptySet(),
                emptySet()
            ).isEmpty()
        )
        // Verified copy with missing cached digest when digests map is present.
        val verified = candidate.copy(
            category = CleanupCategory.VERIFIED_IDENTICAL,
            verifiedDigest = "sha"
        )
        assertTrue(
            CleanupPlanner.filterStillSafe(
                listOf(verified),
                baseItems,
                emptyMap(),
                emptySet(),
                emptySet(),
                mapOf(keeper.id to ExactDigest(keeper.id, keeper.sizeBytes, keeper.dateModifiedSec, "sha"))
            ).isEmpty()
        )
    }

    // ---------- Storage accounting ----------

    @Test
    fun `storage accounting never treats failed verification as confirmed removal`() {
        val a = item(1, size = 500_000L)
        val b = item(2, size = 700_000L)
        val stillThere = item(3, size = 200_000L)

        val trashEntries = StorageAccountingRules.classifyAfterConfirmation(
            listOf(a, b), DestructiveMode.MOVE_TO_PHONE_TRASH, emptyList(), 100L
        )
        assertTrue(trashEntries.all { it.outcome == RemovalOutcome.TRASHED })
        assertEquals(1_200_000L, trashEntries.sumOf { it.sizeBytes })

        val unknown = StorageAccountingRules.classifyAfterConfirmation(
            listOf(a, b), DestructiveMode.PERMANENT_DELETE, null, 100L
        )
        assertTrue(unknown.all { it.outcome == RemovalOutcome.UNKNOWN })
        val unknownSummary = StorageAccountingRules.summarize(
            ledger = unknown,
            potentialSavingsBytes = 2_000_000L,
            selectedBytes = 1_200_000L,
            stagedBytes = 1_200_000L,
            observedFreeSpaceDeltaBytes = null
        )
        assertEquals(0L, unknownSummary.confirmedRemovedBytes)
        assertEquals(0L, unknownSummary.trashedBytes)
        assertEquals(1_200_000L, unknownSummary.unknownVerificationBytes)
        assertEquals(2_000_000L, unknownSummary.potentialSavingsBytes)
        assertEquals(1_200_000L, unknownSummary.selectedBytes)
        assertEquals(1_200_000L, unknownSummary.stagedBytes)
        assertNull(unknownSummary.observedFreeSpaceDeltaBytes)

        val mixed = StorageAccountingRules.classifyAfterConfirmation(
            listOf(a, stillThere), DestructiveMode.PERMANENT_DELETE, listOf(stillThere), 100L
        )
        assertEquals(RemovalOutcome.REMOVED_CONFIRMED, mixed.first { it.mediaId == a.id }.outcome)
        assertEquals(RemovalOutcome.STILL_PRESENT, mixed.first { it.mediaId == stillThere.id }.outcome)
        val mixedSummary = StorageAccountingRules.summarize(mixed, 0, 0, 0, null)
        assertEquals(500_000L, mixedSummary.confirmedRemovedBytes)
        assertEquals(200_000L, mixedSummary.stillPresentBytes)

        val trashSummary = StorageAccountingRules.summarize(trashEntries, 0, 0, 0, null)
        assertEquals(1_200_000L, trashSummary.trashedBytes)
        assertEquals(0L, trashSummary.confirmedRemovedBytes)
    }

    @Test
    fun `storage accounting merges ledger by media id and reports observed delta honestly`() {
        val first = RemovalLedgerEntry(1L, 100L, RemovalOutcome.TRASHED, 1L)
        val retry = RemovalLedgerEntry(1L, 100L, RemovalOutcome.REMOVED_CONFIRMED, 2L)
        val other = RemovalLedgerEntry(2L, 50L, RemovalOutcome.UNKNOWN, 3L)
        val merged = StorageAccountingRules.mergeLedger(listOf(first), listOf(retry, other))
        assertEquals(2, merged.size)
        assertEquals(RemovalOutcome.REMOVED_CONFIRMED, merged.first { it.mediaId == 1L }.outcome)
        assertNull(StorageAccountingRules.observedFreeSpaceDelta(100L, null))
        assertNull(StorageAccountingRules.observedFreeSpaceDelta(null, 100L))
        assertEquals(-25L, StorageAccountingRules.observedFreeSpaceDelta(100L, 75L))
    }

    // ---------- Privacy coverage ----------

    @Test
    fun `privacy coverage keeps uninspected media unknown`() {
        val video = PrivacyInspector.inspect(PrivacySignals(isVideo = true))
        assertNull(video.risk)
        assertEquals(InspectionCoverage.UNAVAILABLE, video.coverage)
        assertTrue(video.findings.isEmpty())
        assertTrue(video.limitations.any { it.contains("Video metadata was not checked") })
        assertFalse(video.summary.contains("safe"))

        val failed = PrivacyInspector.inspect(PrivacySignals(metadataCoverage = InspectionCoverage.FAILED))
        assertNull(failed.risk)
        assertEquals(InspectionCoverage.FAILED, failed.coverage)
        assertTrue(failed.summary.contains("could not be read"))

        val pending = PrivacyInspector.inspect(PrivacySignals(metadataCoverage = InspectionCoverage.PENDING))
        assertNull(pending.risk)
        assertEquals(InspectionCoverage.PENDING, pending.coverage)
        assertTrue(pending.summary.contains("still running"))

        val partial = PrivacyInspector.inspect(
            PrivacySignals(isScreenshot = true, screenshotInspected = false)
        )
        assertNull(partial.risk)
        assertEquals(InspectionCoverage.PARTIAL, partial.coverage)
        assertTrue(partial.limitations.any { it.contains("not indexed") })
        assertTrue(partial.summary.contains("part of the privacy check"))

        val partialHigh = PrivacyInspector.inspect(
            PrivacySignals(
                isScreenshot = true,
                screenshotInspected = false,
                hasLocationTag = true,
                isProtected = true
            )
        )
        assertEquals(InspectionCoverage.PARTIAL, partialHigh.coverage)
        assertEquals(PrivacyRisk.HIGH, partialHigh.risk)
        assertTrue(partialHigh.summary.contains("Coverage is partial"))
        assertTrue(partialHigh.isProtected)
    }

    // ---------- Universal protection consistency ----------

    @Test
    fun `wrapped excludes protected folders and ids while browsing keeps them visible`() {
        val dateMs = LocalDate.of(2026, 6, 10).atStartOfDay(utc).toInstant().toEpochMilli() + 3_600_000L
        val camera = item(1, bucket = "Camera").copy(dateTakenMs = dateMs)
        val screenshot = item(2, bucket = "Screenshots").copy(dateTakenMs = dateMs + 1_000L)
        val kept = item(3, bucket = "Download").copy(dateTakenMs = dateMs + 2_000L)
        val recap = GalleryWrapped.build(
            items = listOf(camera, screenshot, kept),
            decisions = mapOf(kept.id to TriageDecision.KEPT),
            insights = emptyMap(),
            weeklyStats = WeeklyActivityStats(),
            protectedIds = setOf(screenshot.id),
            year = 2026,
            zoneId = utc,
            protectedFolders = setOf("Camera")
        )
        assertEquals(1, recap.totalItems)
        assertEquals(1, recap.keptCount)
        assertEquals("Download", recap.topFolder)
        assertFalse(recap.highlights.any { it.value == "Camera" || it.value == "Screenshots" })

        // Browsing queues keep protected media visible.
        val missions = MissionClassifier.buildMissions(
            items = listOf(camera, screenshot, kept),
            insights = emptyMap(),
            decisions = emptyMap(),
            similarClusters = emptyList(),
            nowMs = now,
            zoneId = utc,
            protectedIds = setOf(screenshot.id),
            protectedFolders = setOf("Camera")
        )
        assertEquals(3, missions.first { it.type == MissionType.ALL_UNSORTED }.itemCount)
        assertEquals(0, missions.first { it.type == MissionType.SCREENSHOTS }.itemCount)
        val allVisible = MissionClassifier.filterItemsForMission(
            mission = missions.first { it.type == MissionType.ALL_UNSORTED },
            items = listOf(camera, screenshot, kept),
            insights = emptyMap(),
            decisions = emptyMap(),
            similarClusters = emptyList(),
            nowMs = now,
            zoneId = utc,
            protectedIds = setOf(screenshot.id),
            protectedFolders = setOf("Camera")
        )
        assertEquals(3, allVisible.size)
        val screenshotMission = MissionClassifier.filterItemsForMission(
            mission = missions.first { it.type == MissionType.SCREENSHOTS },
            items = listOf(camera, screenshot, kept),
            insights = emptyMap(),
            decisions = emptyMap(),
            similarClusters = emptyList(),
            nowMs = now,
            zoneId = utc,
            protectedIds = setOf(screenshot.id),
            protectedFolders = setOf("Camera")
        )
        assertTrue(screenshotMission.isEmpty())
    }

    @Test
    fun `radar skips protected items and protected folders`() {
        val baseline = now - 10 * day
        val protectedShot = item(1, bucket = "Screenshots", name = "Screenshot_new.png")
            .copy(dateTakenMs = baseline + 1_000L)
        val protectedFolderPhoto = item(2, bucket = "Camera", name = "secret.jpg")
            .copy(dateTakenMs = baseline + 2_000L)
        val chat = item(3, bucket = "WhatsApp Images", name = "WA_new.jpg")
            .copy(dateTakenMs = baseline + 3_000L)
        val report = ClutterRadar.scan(
            items = listOf(protectedShot, protectedFolderPhoto, chat),
            insights = emptyMap(),
            decisions = emptyMap(),
            isEnabled = true,
            baselineAtMs = baseline,
            nowMs = now,
            protectedIds = setOf(protectedShot.id),
            protectedFolders = setOf("Camera")
        )
        assertEquals(1, report.newCount)
        assertEquals(1, report.clutterCount)
        assertEquals(listOf("Chat & downloads"), report.buckets.map { it.label })
    }
}
