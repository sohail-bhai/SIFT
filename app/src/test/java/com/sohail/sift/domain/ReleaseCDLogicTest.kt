package com.sohail.sift.domain

import com.sohail.sift.data.analysis.MissionClassifier
import com.sohail.sift.data.model.MediaInsight
import com.sohail.sift.data.model.MediaItem
import com.sohail.sift.data.model.MissionType
import com.sohail.sift.data.model.ScreenshotCategory
import com.sohail.sift.data.model.TriageDecision
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneId

class ReleaseCDLogicTest {

    private val utc = ZoneId.of("UTC")
    private val day = 86_400_000L
    private val now = LocalDate.of(2026, 12, 27).atStartOfDay(utc).toInstant().toEpochMilli() + 43_200_000L

    private fun item(
        id: Long,
        name: String = "img_$id.jpg",
        bucket: String = "Camera",
        size: Long = 1_000_000L,
        dateMs: Long = now - 5 * day,
        isVideo: Boolean = false,
        width: Int = 4000,
        height: Int = 3000,
        durationMs: Long = 0L
    ) = MediaItem(
        id = id,
        uriString = "content://media/$id",
        displayName = name,
        mimeType = if (isVideo) "video/mp4" else "image/jpeg",
        sizeBytes = size,
        dateTakenMs = dateMs,
        dateModifiedSec = 100L,
        width = width,
        height = height,
        durationMs = durationMs,
        bucketName = bucket,
        relativePath = "Pictures/$bucket/",
        isVideo = isVideo
    )

    private fun log(
        mediaId: Long,
        decision: TriageDecision,
        atMs: Long = now
    ) = DecisionLogEntry(mediaId, decision, 1_000_000L, atMs)

    // ---------- Preference model ----------

    @Test
    fun `preference profile needs at least five signals and normalizes positive weights`() {
        val items = (1L..6L).associateWith { id -> item(id, bucket = "Chats") } +
            (7L..9L).associateWith { id -> item(id, bucket = "Camera") }
        val tooFew = (1L..4L).map { log(it, TriageDecision.STAGED_BIN) }
        assertTrue(PreferenceModel.compute(tooFew, items, emptyMap(), now).isEmpty)

        val enough = (1L..5L).map { log(it, TriageDecision.STAGED_BIN) } +
            (7L..9L).map { log(it, TriageDecision.KEPT) } +
            listOf(log(6L, TriageDecision.MAYBE))
        val profile = PreferenceModel.compute(enough, items, emptyMap(), now)
        assertFalse(profile.isEmpty)
        assertEquals(1.0, profile.folderWeights["Chats"]!!, 0.0001)
        // Kept-only folder gets no positive weight.
        assertFalse(profile.folderWeights.containsKey("Camera"))
        assertEquals("Chats", profile.topFolders(1).single().first)
        assertTrue(PreferenceModel.summary(profile).contains("Chats"))
        assertTrue(PreferenceModel.summary(PreferenceProfile()).contains("Not enough swipes"))
    }

    @Test
    fun `preference profile decays old signals and ignores unknown items`() {
        val items = (1L..5L).associateWith { id -> item(id, bucket = "Fresh") } +
            (6L..10L).associateWith { id -> item(id, bucket = "Stale") }
        val entries = (1L..5L).map { log(it, TriageDecision.STAGED_BIN, now) } +
            (6L..10L).map { log(it, TriageDecision.STAGED_BIN, now - 60 * day) } +
            listOf(log(999L, TriageDecision.STAGED_BIN, now))
        val profile = PreferenceModel.compute(entries, items, emptyMap(), now)
        assertEquals(1.0, profile.folderWeights["Fresh"]!!, 0.0001)
        val staleWeight = profile.folderWeights["Stale"]!!
        assertTrue(staleWeight > 0.0)
        assertTrue(staleWeight < 0.1)
    }

    @Test
    fun `categories cover video screenshot chat and camera`() {
        assertEquals(
            "Videos",
            PreferenceModel.categoryOf(item(1, name = "clip.mp4", isVideo = true), null)
        )
        val otpInsight = MediaInsight(2L, 100L, 1L, 10.0, 100.0, true, ScreenshotCategory.OTP_CODE)
        assertEquals(
            "OTP screenshots",
            PreferenceModel.categoryOf(item(2, name = "Screenshot_1.png", bucket = "Screenshots"), otpInsight)
        )
        assertEquals(
            "Chat & downloads",
            PreferenceModel.categoryOf(item(3, name = "WA_1.jpg", bucket = "WhatsApp Images"), null)
        )
        assertEquals("Camera photos", PreferenceModel.categoryOf(item(4), null))
    }

    @Test
    fun `sprint bonus is bounded and reorders quick sprint only with a profile`() {
        val older = item(1, name = "old.jpg", bucket = "Old", dateMs = now - 20 * day)
        val newer = item(2, name = "new.jpg", bucket = "New", dateMs = now - 1 * day)
        val mission = com.sohail.sift.data.model.CleanupMission(
            id = "sprint",
            type = MissionType.QUICK_SPRINT,
            title = "Sprint",
            subtitle = "",
            itemCount = 2,
            totalBytes = 2_000_000L
        )
        val baseOrder = MissionClassifier.filterItemsForMission(
            mission = mission,
            items = listOf(older, newer),
            insights = emptyMap(),
            decisions = emptyMap(),
            similarClusters = emptyList(),
            nowMs = now,
            zoneId = utc
        )
        assertEquals(listOf(2L, 1L), baseOrder.map { it.id })

        val profile = PreferenceProfile(folderWeights = mapOf("Old" to 1.0))
        val learnedOrder = MissionClassifier.filterItemsForMission(
            mission = mission,
            items = listOf(older, newer),
            insights = emptyMap(),
            decisions = emptyMap(),
            similarClusters = emptyList(),
            nowMs = now,
            zoneId = utc,
            preferenceProfile = profile
        )
        assertEquals(listOf(1L, 2L), learnedOrder.map { it.id })
        assertEquals(6, PreferenceModel.sprintBonus(older, null, profile))
        assertEquals(0, PreferenceModel.sprintBonus(newer, null, profile))
        assertTrue(PreferenceModel.sprintBonus(item(3, bucket = "Old"), null, profile) <= PreferenceModel.MAX_BONUS)
        assertEquals(0, PreferenceModel.sprintBonus(older, null, null))
    }

    // ---------- Video intelligence ----------

    @Test
    fun `video flags explain screen recordings 4k heavy long old and chat clips`() {
        val old4k = item(
            id = 1,
            name = "Screen_Recording_2025.mp4",
            bucket = "ScreenRecorder",
            size = 150L * 1024 * 1024,
            dateMs = now - 400 * day,
            isVideo = true,
            width = 3840,
            height = 2160,
            durationMs = 70_000L
        )
        val facts = VideoIntelligence.analyze(old4k, now)
        assertTrue(facts.isVideo)
        assertTrue(facts.flags.contains(VideoFlag.SCREEN_RECORDING))
        assertTrue(facts.flags.contains(VideoFlag.RESOLUTION_4K))
        assertTrue(facts.flags.contains(VideoFlag.HEAVY_VIDEO))
        assertTrue(facts.flags.contains(VideoFlag.LONG_VIDEO))
        assertTrue(facts.flags.contains(VideoFlag.OLD_VIDEO))
        assertFalse(facts.flags.contains(VideoFlag.CHAT_VIDEO))
        assertEquals(3, facts.summary.size)

        val chatClip = item(
            id = 2,
            name = "VID_1.mp4",
            bucket = "WhatsApp Video",
            isVideo = true,
            width = 640,
            height = 480,
            durationMs = 2_000L
        )
        val chatFacts = VideoIntelligence.analyze(chatClip, now)
        assertTrue(chatFacts.flags.contains(VideoFlag.CHAT_VIDEO))
        assertTrue(chatFacts.flags.contains(VideoFlag.SHORT_CLIP))
        assertFalse(chatFacts.flags.contains(VideoFlag.HEAVY_VIDEO))

        val photo = VideoIntelligence.analyze(item(3), now)
        assertFalse(photo.isVideo)
        assertTrue(photo.isEmpty)
        assertTrue(photo.summary.isEmpty())
    }

    // ---------- Privacy inspector ----------

    @Test
    fun `privacy risk combines GPS code links payments and chat copies`() {
        val high = PrivacyInspector.inspect(
            PrivacySignals(hasLocationTag = true, cameraModel = "Pixel 8", isScreenshot = true)
        )
        assertEquals(PrivacyRisk.HIGH, high.risk)
        assertTrue(high.findings.any { it.title.contains("GPS") })

        val medium = PrivacyInspector.inspect(
            PrivacySignals(
                isScreenshot = true,
                urlCount = 2,
                amountCount = 1,
                hasMerchant = true,
                isChatOrDownloadCopy = true,
                referenceCodeCount = 1,
                hasExpiry = true,
                exactCopyCount = 2
            )
        )
        assertEquals(PrivacyRisk.MEDIUM, medium.risk)
        assertTrue(medium.findings.any { it.title == "2 links stored" })
        assertTrue(medium.findings.any { it.title == "Payment details stored" })
        assertTrue(medium.findings.any { it.title == "Chat or download copy" })
        assertTrue(medium.findings.any { it.title == "2 identical copies in gallery" })
        assertTrue(medium.summary.contains("privacy item"))

        val otp = PrivacyInspector.inspect(PrivacySignals(containsOtpCode = true))
        assertEquals(PrivacyRisk.HIGH, otp.risk)
        assertTrue(otp.findings.any { it.title.contains("Verification code") })

        val low = PrivacyInspector.inspect(PrivacySignals(cameraModel = "Pixel 8"))
        assertEquals(PrivacyRisk.LOW, low.risk)
        assertTrue(low.findings.isNotEmpty())
        assertTrue(low.summary.contains("low-risk"))

        val video = PrivacyInspector.inspect(PrivacySignals(isVideo = true))
        assertNull(video.risk)
        assertEquals(InspectionCoverage.UNAVAILABLE, video.coverage)
        assertTrue(video.findings.isEmpty())
        assertTrue(video.limitations.any { it.contains("Video metadata was not checked") })
        assertFalse(video.summary.contains("safe"))
        assertTrue(video.summary.contains("unknown"))

        val empty = PrivacyInspector.inspect(PrivacySignals())
        assertEquals(InspectionCoverage.COMPLETE, empty.coverage)
        assertEquals(PrivacyRisk.LOW, empty.risk)
        assertTrue(empty.findings.isEmpty())
        assertTrue(empty.summary.contains("No privacy signals"))
    }

    // ---------- Gallery Time Machine ----------

    @Test
    fun `time machine builds monthly growth and cumulative totals`() {
        val oct = LocalDate.of(2026, 10, 15).atStartOfDay(utc).toInstant().toEpochMilli() + 3_600_000L
        val nov = LocalDate.of(2026, 11, 20).atStartOfDay(utc).toInstant().toEpochMilli() + 3_600_000L
        val dec = LocalDate.of(2026, 12, 1).atStartOfDay(utc).toInstant().toEpochMilli() + 3_600_000L
        val oneMb = 1024L * 1024L
        val items = listOf(
            item(1, dateMs = oct, size = oneMb),
            item(2, dateMs = oct + 1000L, size = 2 * oneMb),
            item(3, dateMs = nov, size = 5 * oneMb),
            item(4, dateMs = dec, size = oneMb),
            item(5, dateMs = nov, size = 9 * oneMb)
        )
        val decisions = mapOf(5L to TriageDecision.COMMITTED_TRASH)
        val report = GalleryTimeMachine.build(items, decisions, emptyList(), utc, now)

        assertEquals(listOf("2026-10", "2026-11", "2026-12"), report.months.map { it.monthKey })
        assertEquals(listOf(2, 1, 1), report.months.map { it.addedCount })
        assertEquals(listOf(3 * oneMb, 5 * oneMb, oneMb), report.months.map { it.addedBytes })
        assertEquals(listOf(3 * oneMb, 2 * oneMb, -4 * oneMb), report.months.map { it.growthBytes })
        assertEquals(listOf(2, 3, 4), report.months.map { it.cumulativeCount })
        assertFalse(report.months[1].isCurrentMonth)
        assertTrue(report.months[2].isCurrentMonth)
        assertEquals("2026-11", report.busiestMonth?.monthKey)
        assertEquals(4, report.totalCount)
        assertEquals(9 * oneMb, report.totalBytes)
        assertEquals(3 * oneMb, report.averageMonthlyBytes)
        assertTrue(report.note.contains("start after you install"))
        assertTrue(report.isEmpty.not())
    }

    @Test
    fun `time machine snapshots merge replace and compare honestly`() {
        val nov = GallerySnapshotRecord("2026-11", 10, 1000L, 5, now)
        val dec = GallerySnapshotRecord("2026-12", 12, 2000L, 4, now)
        val merged = GalleryTimeMachine.mergeSnapshot(listOf(nov), dec)
        assertEquals(listOf("2026-11", "2026-12"), merged.map { it.monthKey })
        val replaced = GalleryTimeMachine.mergeSnapshot(merged, nov.copy(totalCount = 11, recordedAtMs = now + 5))
        assertEquals(2, replaced.size)
        assertEquals(11, replaced.first { it.monthKey == "2026-11" }.totalCount)
        assertTrue(GalleryTimeMachine.hasSameSnapshot(replaced, nov.copy(totalCount = 11, recordedAtMs = now + 99)))
        assertFalse(GalleryTimeMachine.hasSameSnapshot(replaced, nov))
        assertFalse(GalleryTimeMachine.hasSameSnapshot(emptyList(), nov))

        val report = GalleryTimeMachine.build(
            items = listOf(item(1, dateMs = now - day)),
            decisions = emptyMap(),
            snapshots = merged,
            zoneId = utc,
            nowMs = now
        )
        assertEquals(2, report.snapshotCount)
        assertEquals("2026-11", report.firstSnapshotMonthKey)
        assertEquals("2026-12", GalleryTimeMachine.latestMonthKey(report.months))
        assertNotNull(GalleryTimeMachine.parseMonthKey("2026-11"))
        assertNull(GalleryTimeMachine.parseMonthKey("bad"))
        assertTrue(GalleryTimeMachine.build(emptyList(), emptyMap(), emptyList(), utc, now).isEmpty)
    }

    // ---------- SIFT Radar ----------

    @Test
    fun `radar reports only new unsorted items after the baseline`() {
        val baseline = now - 10 * day
        val items = listOf(
            item(1, name = "old.jpg", dateMs = baseline - 1000L), // before baseline
            item(2, name = "Screenshot_new.png", bucket = "Screenshots", dateMs = baseline + 1000L, size = 400_000L),
            item(3, name = "VID_new.mp4", bucket = "WhatsApp Video", dateMs = baseline + 2000L, isVideo = true, size = 2_000_000L),
            item(4, name = "plain.jpg", bucket = "Camera", dateMs = baseline + 3000L, size = 1_000_000L),
            item(5, name = "decided.jpg", bucket = "Camera", dateMs = baseline + 4000L),
            item(6, name = "blur.jpg", bucket = "Camera", dateMs = baseline + 5000L, size = 800_000L),
            item(7, name = "future.jpg", bucket = "Camera", dateMs = now + day)
        )
        val insights = mapOf(
            6L to MediaInsight(6L, 100L, 1L, 1.0, 2.0, true, ScreenshotCategory.NONE)
        )
        val decisions = mapOf(5L to TriageDecision.KEPT)

        assertFalse(ClutterRadar.scan(items, insights, decisions, false, baseline, now).isEnabled)
        val noBaseline = ClutterRadar.scan(items, insights, decisions, true, 0L, now)
        assertTrue(noBaseline.isEnabled)
        assertFalse(noBaseline.isBaselineSet)
        assertEquals(0, noBaseline.newCount)

        val report = ClutterRadar.scan(items, insights, decisions, true, baseline, now)
        assertTrue(report.isBaselineSet)
        // New unsorted items: 2, 3, 4, 6 (old, future and decided items are ignored).
        assertEquals(4, report.newCount)
        assertEquals(400_000L + 2_000_000L + 1_000_000L + 800_000L, report.newBytes)
        // Clutter: screenshot, chat video, blurry photo.
        assertEquals(3, report.clutterCount)
        assertEquals(400_000L + 2_000_000L + 800_000L, report.clutterBytes)
        assertEquals(
            listOf("New screenshots", "Chat & downloads", "Blurry or dark"),
            report.buckets.map { it.label }
        )
        assertEquals(baseline + 5000L, report.newestNewMs)
        assertTrue(report.hasNews)
    }

    // ---------- Gallery Wrapped ----------

    @Test
    fun `wrapped recap uses real year data and leaves protected items out`() {
        val inYear = LocalDate.of(2026, 6, 10).atStartOfDay(utc).toInstant().toEpochMilli() + 3_600_000L
        val items = listOf(
            item(1, bucket = "Camera", dateMs = inYear, size = 2_000_000L),
            item(2, bucket = "Camera", dateMs = inYear + 1000L, size = 3_000_000L),
            item(3, bucket = "Screenshots", dateMs = inYear + 2000L, size = 500_000L),
            item(4, bucket = "Camera", dateMs = inYear + 3000L, size = 1_000_000L),
            item(5, bucket = "Camera", dateMs = inYear + 4000L, size = 1_000_000L), // protected
            item(6, bucket = "Camera", dateMs = inYear + 5000L, size = 1_000_000L), // committed trash
            item(7, bucket = "Camera", dateMs = LocalDate.of(2025, 6, 10).atStartOfDay(utc).toInstant().toEpochMilli())
        )
        val decisions = mapOf(
            1L to TriageDecision.KEPT,
            2L to TriageDecision.FAVORITE,
            3L to TriageDecision.STAGED_BIN,
            6L to TriageDecision.COMMITTED_TRASH
        )
        val weekly = WeeklyActivityStats(streakDays = 3, weekTotalTriaged = 7)
        val recap = GalleryWrapped.build(
            items = items,
            decisions = decisions,
            insights = emptyMap(),
            weeklyStats = weekly,
            protectedIds = setOf(5L),
            year = 2026,
            zoneId = utc
        )
        assertEquals(2026, recap.year)
        assertEquals(4, recap.totalItems)
        assertEquals(3, recap.reviewedCount)
        assertEquals(2, recap.keptCount)
        assertEquals(1, recap.favoriteCount)
        assertEquals(1, recap.binnedCount)
        assertEquals(5_500_000L, recap.sortedBytes)
        assertEquals("Camera", recap.topFolder)
        assertEquals(3, recap.topFolderCount)
        assertEquals("2026-06", recap.busiestMonthKey)
        assertEquals(4, recap.busiestMonthCount)
        assertEquals(7, recap.weeklyTriaged)
        assertEquals(3, recap.streakDays)
        assertTrue(recap.highlights.any { it.title == "Top folder" && it.value == "Camera" })
        assertTrue(recap.highlights.any { it.title == "Right now" })

        val empty = GalleryWrapped.build(emptyList(), emptyMap(), emptyMap(), WeeklyActivityStats(), emptySet(), 2026, utc)
        assertTrue(empty.isEmpty)
        assertTrue(empty.highlights.isEmpty())
    }
}
