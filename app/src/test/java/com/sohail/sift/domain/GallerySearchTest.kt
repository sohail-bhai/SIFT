package com.sohail.sift.domain

import com.sohail.sift.data.analysis.SimilarCluster
import com.sohail.sift.data.model.MediaInsight
import com.sohail.sift.data.model.MediaItem
import com.sohail.sift.data.model.ScreenshotCategory
import com.sohail.sift.data.model.TriageDecision
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.ZoneId
import java.time.temporal.TemporalAdjusters

class GallerySearchTest {

    private val zone = ZoneId.of("UTC")
    private val today: LocalDate = LocalDate.of(2026, 12, 26)
    private val nowMs: Long = today.atStartOfDay(zone).toInstant().toEpochMilli() + 12 * 3_600_000L
    private val mb = 1024L * 1024L

    // ---- Parser tests ----

    @Test
    fun `parser handles relative dates sizes kinds and descriptions`() {
        val q = SearchQueryParser.parse("blurry photos over 5 mb last month", today)
        assertTrue(q.blurryOrDark)
        assertEquals(SearchMediaKind.PHOTO, q.kind)
        assertEquals(5L * mb, q.minSizeBytes)
        assertEquals(LocalDate.of(2026, 11, 1), q.fromDate)
        assertEquals(LocalDate.of(2026, 11, 30), q.toDate)
        assertTrue(q.textTerms.isEmpty())
        assertEquals(
            listOf("2026-11-01 to 2026-11-30", "Photos", "Over 5 MB", "Blurry or dark"),
            SearchQueryParser.describe(q)
        )

        val monday = today.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY))
        val lastWeek = SearchQueryParser.parse("last week", today)
        assertEquals(monday.minusWeeks(1), lastWeek.fromDate)
        assertEquals(monday.minusDays(1), lastWeek.toDate)

        val thisWeek = SearchQueryParser.parse("in this week", today)
        assertEquals(monday, thisWeek.fromDate)
        assertEquals(today, thisWeek.toDate)

        val lastSeven = SearchQueryParser.parse("in last 7 days", today)
        assertEquals(today.minusDays(7), lastSeven.fromDate)
        assertEquals(today, lastSeven.toDate)

        val thisMonth = SearchQueryParser.parse("this month", today)
        assertEquals(LocalDate.of(2026, 12, 1), thisMonth.fromDate)
        assertEquals(today, thisMonth.toDate)

        val todayOnly = SearchQueryParser.parse("on today", today)
        assertEquals(today, todayOnly.fromDate)
        assertEquals(today, todayOnly.toDate)

        val yesterday = SearchQueryParser.parse("yesterday", today)
        assertEquals(today.minusDays(1), yesterday.fromDate)
        assertEquals(today.minusDays(1), yesterday.toDate)

        val lastYear = SearchQueryParser.parse("last year", today)
        assertEquals(LocalDate.of(2025, 1, 1), lastYear.fromDate)
        assertEquals(LocalDate.of(2025, 12, 31), lastYear.toDate)

        val longVideo = SearchQueryParser.parse("videos longer than 1 min", today)
        assertEquals(SearchMediaKind.VIDEO, longVideo.kind)
        assertEquals(60_000L, longVideo.minDurationMs)

        val shortClip = SearchQueryParser.parse("clips under 30 seconds", today)
        assertEquals(SearchMediaKind.VIDEO, shortClip.kind)
        assertEquals(30_000L, shortClip.maxDurationMs)

        val tinyPhotos = SearchQueryParser.parse("photos smaller than 1 mb", today)
        assertEquals(SearchMediaKind.PHOTO, tinyPhotos.kind)
        assertEquals(1L * mb, tinyPhotos.maxSizeBytes)

        val bigVideos = SearchQueryParser.parse("videos above 1.5 gb", today)
        assertEquals((1.5 * 1024 * mb).toLong(), bigVideos.minSizeBytes)
    }

    @Test
    fun `parser handles absolute dates boundaries and keywords`() {
        val before = SearchQueryParser.parse("before dec 2024", today)
        assertNull(before.fromDate)
        assertEquals(LocalDate.of(2024, 11, 30), before.toDate)

        val year = SearchQueryParser.parse("in 2025", today)
        assertEquals(LocalDate.of(2025, 1, 1), year.fromDate)
        assertEquals(LocalDate.of(2025, 12, 31), year.toDate)

        val after = SearchQueryParser.parse("after 2024", today)
        assertEquals(LocalDate.of(2025, 1, 1), after.fromDate)
        assertNull(after.toDate)

        val since = SearchQueryParser.parse("since dec 2024", today)
        assertEquals(LocalDate.of(2024, 12, 1), since.fromDate)
        assertNull(since.toDate)

        val iso = SearchQueryParser.parse("on 2025-03-01", today)
        assertEquals(LocalDate.of(2025, 3, 1), iso.fromDate)
        assertEquals(LocalDate.of(2025, 3, 1), iso.toDate)

        val dayMonth = SearchQueryParser.parse("before 5 dec 2024", today)
        assertEquals(LocalDate.of(2024, 12, 4), dayMonth.toDate)

        val combined = SearchQueryParser.parse("photos in 2025 before dec 2025", today)
        assertEquals(SearchMediaKind.PHOTO, combined.kind)
        assertEquals(LocalDate.of(2025, 1, 1), combined.fromDate)
        assertEquals(LocalDate.of(2025, 11, 30), combined.toDate)

        assertTrue(SearchQueryParser.parse("on this day", today).onThisDay)
        assertTrue(SearchQueryParser.parse("screenshots otp", today).let {
            it.kind == SearchMediaKind.SCREENSHOT && ScreenshotCategory.OTP_CODE in it.screenshotCategories
        })
        val receipt = SearchQueryParser.parse("screenshots payment receipt in 2025", today)
        assertEquals(SearchMediaKind.SCREENSHOT, receipt.kind)
        assertEquals(setOf(ScreenshotCategory.PAYMENT_RECEIPT), receipt.screenshotCategories)
        assertEquals(LocalDate.of(2025, 1, 1), receipt.fromDate)
        assertEquals(setOf(ScreenshotCategory.MEME_QUOTE), SearchQueryParser.parse("memes", today).screenshotCategories)
        assertEquals(setOf(ScreenshotCategory.NOTES_DOC), SearchQueryParser.parse("notes", today).screenshotCategories)

        assertTrue(SearchQueryParser.parse("duplicates", today).verifiedDuplicate)
        assertTrue(SearchQueryParser.parse("verified copies", today).verifiedDuplicate)
        assertTrue(SearchQueryParser.parse("exact duplicates", today).verifiedDuplicate)
        assertTrue(SearchQueryParser.parse("similar", today).similarCopy)
        assertTrue(SearchQueryParser.parse("space hogs", today).heavy)
        assertTrue(SearchQueryParser.parse("heavy", today).heavy)
        assertTrue(SearchQueryParser.parse("unsorted", today).unsortedOnly)
        assertTrue(SearchQueryParser.parse("kept", today).keptOnly)
        assertTrue(SearchQueryParser.parse("favorites", today).favoriteOnly)
        assertTrue(SearchQueryParser.parse("binned", today).binnedOnly)
    }

    @Test
    fun `parser keeps folder camera quoted phrases sort and ordinary words`() {
        val q = SearchQueryParser.parse(
            "folder:\"WhatsApp Images\" camera:\"Google Pixel\" largest first \"beach trip\" may be fun",
            today
        )
        assertEquals(listOf("whatsapp images"), q.folders)
        assertEquals("google pixel", q.camera)
        assertEquals(SearchSort.LARGEST, q.sort)
        assertTrue(q.textTerms.contains("beach trip"))
        assertTrue(q.textTerms.contains("may"))
        assertTrue(q.textTerms.contains("fun"))
        assertNull(q.fromDate)

        val album = SearchQueryParser.parse("in folder Camera", today)
        assertEquals(listOf("camera"), album.folders)

        val oldest = SearchQueryParser.parse("oldest first", today)
        assertEquals(SearchSort.OLDEST, oldest.sort)

        assertEquals(SearchSort.NEWEST, SearchQueryParser.parse("newest first", today).sort)

        val empty = SearchQueryParser.parse("   ", today)
        assertTrue(empty.isEmpty)
        assertFalse(SearchQueryParser.parse("beach", today).isEmpty)
        assertTrue(SearchQueryParser.describe(SearchQueryParser.parse("beach", today)).contains("Text: beach"))
    }

    // ---- Engine test data ----

    private val items: List<MediaItem> = listOf(
        item(1, "beach.jpg", "Camera", 3L * mb, "2026-12-05"),
        item(2, "party.jpg", "Camera", 8L * mb, "2026-12-10"),
        item(3, "clip.mp4", "Camera", 200L * mb, "2025-06-01", isVideo = true, durationMs = 120_000L),
        item(4, "Screenshot_1.png", "Screenshots", 1L * mb, "2025-03-01"),
        item(5, "Screenshot_2.png", "Screenshots", 1L * mb, "2025-03-02"),
        item(6, "beach_copy.jpg", "Camera", 3L * mb, "2026-12-06"),
        item(7, "kept_sunset.jpg", "Camera", 2L * mb, "2026-01-01"),
        item(8, "old.jpg", "Downloads", 1L * mb, "2024-01-15"),
        item(9, "anniversary.jpg", "Camera", 1L * mb, "2025-12-26"),
        item(10, "today.jpg", "Camera", 1L * mb, "2026-12-26"),
        item(11, "notes.png", "Screenshots", 1L * mb, "2025-03-03")
    )

    private val insights: Map<Long, MediaInsight> = mapOf(
        1L to MediaInsight(1L, 1000L, 1L, 150.0, 120.0, isAnalyzed = true),
        2L to MediaInsight(2L, 1000L, 2L, 2.0, 120.0, isAnalyzed = true),
        4L to MediaInsight(4L, 1000L, 4L, 150.0, 120.0, isAnalyzed = true, screenshotCategory = ScreenshotCategory.OTP_CODE),
        5L to MediaInsight(5L, 1000L, 5L, 150.0, 120.0, isAnalyzed = true, screenshotCategory = ScreenshotCategory.PAYMENT_RECEIPT),
        6L to MediaInsight(6L, 1000L, 6L, 150.0, 120.0, isAnalyzed = true),
        7L to MediaInsight(7L, 1000L, 7L, 150.0, 120.0, isAnalyzed = true),
        9L to MediaInsight(9L, 1000L, 8L, 150.0, 120.0, isAnalyzed = true),
        10L to MediaInsight(10L, 1000L, 9L, 150.0, 120.0, isAnalyzed = true),
        11L to MediaInsight(11L, 1000L, 10L, 150.0, 120.0, isAnalyzed = true, screenshotCategory = ScreenshotCategory.NOTES_DOC)
    )

    private val decisions: Map<Long, TriageDecision> = mapOf(
        7L to TriageDecision.KEPT,
        8L to TriageDecision.STAGED_BIN,
        9L to TriageDecision.FAVORITE
    )

    private val facts: Map<Long, ScreenshotFacts> = mapOf(
        4L to ScreenshotFacts(
            datesIso = listOf("2025-03-01"),
            merchant = "Swiggy",
            amounts = listOf("₹500"),
            urls = listOf("https://example.com/pay", "https://swiggy.example/order"),
            referenceCodes = listOf("UTR123456"),
            containsOtpCode = true
        ),
        5L to ScreenshotFacts(
            datesIso = listOf("2025-03-02"),
            amounts = listOf("₹500"),
            merchant = "Swiggy"
        )
    )

    private val digests: Map<Long, ExactDigest> = mapOf(
        1L to ExactDigest(1L, 3L * mb, 1000L, "a".repeat(64)),
        6L to ExactDigest(6L, 3L * mb, 1000L, "a".repeat(64))
    )
    private val exactGroups: List<ExactDuplicateGroup> = ExactDuplicateFinder.groupsFromDigests(items, digests)
    private val clusters: List<SimilarCluster> = listOf(
        SimilarCluster("c1", listOf(items[0], items[1]), sharpestMediaId = 1L, totalBytes = 11L * mb)
    )

    private fun search(
        raw: String,
        camera: Map<Long, String> = emptyMap(),
        decisionMap: Map<Long, TriageDecision> = decisions,
        sourceItems: List<MediaItem> = items
    ): List<MediaItem> {
        val query = SearchQueryParser.parse(raw, today)
        val groups = ExactDuplicateFinder.groupsFromDigests(sourceItems, digests)
        return GallerySearchEngine.search(
            items = sourceItems,
            insights = insights,
            decisions = decisionMap,
            similarClusters = clusters,
            exactGroups = groups,
            factsByMediaId = facts,
            cameraByMediaId = camera,
            query = query,
            nowMs = nowMs,
            zoneId = zone
        )
    }

    @Test
    fun `search matches file names folders and derived screenshot facts only`() {
        assertEquals(setOf(4L, 5L), search("swiggy").map { it.id }.toSet())
        assertEquals(setOf(4L), search("example.com/pay").map { it.id }.toSet())
        assertEquals(setOf(4L), search("utr123456").map { it.id }.toSet())
        assertEquals(setOf(1L, 6L), search("beach").map { it.id }.toSet())
        assertEquals(setOf(4L, 5L, 11L), search("screenshots").map { it.id }.toSet())
        assertEquals(setOf(1L, 2L, 3L, 6L, 7L, 9L, 10L), search("folder:camera").map { it.id }.toSet())
        assertTrue(search("nonexistentword").isEmpty())
        assertTrue(search("").isEmpty())
    }

    @Test
    fun `search filters kind size duration date and on-this-day`() {
        assertEquals(setOf(2L), search("photos over 5 mb").map { it.id }.toSet())
        assertEquals(setOf(3L), search("videos longer than 1 min").map { it.id }.toSet())
        assertTrue(search("videos under 30 s").isEmpty())
        assertEquals(setOf(8L), search("before dec 2024").map { it.id }.toSet())
        assertEquals(setOf(3L, 4L, 5L, 9L, 11L), search("in 2025").map { it.id }.toSet())
        assertEquals(setOf(9L), search("on this day").map { it.id }.toSet())
        assertEquals(setOf(2L, 3L), search("heavy").map { it.id }.toSet())
        assertEquals(setOf(1L, 6L, 10L), search("photos under 5 mb in dec 2026").map { it.id }.toSet())
    }

    @Test
    fun `search filters screenshot categories quality duplicates similar decisions and camera`() {
        assertEquals(setOf(5L), search("screenshots payment receipt").map { it.id }.toSet())
        assertEquals(setOf(4L), search("screenshots otp").map { it.id }.toSet())
        assertEquals(setOf(11L), search("screenshots notes").map { it.id }.toSet())
        assertEquals(setOf(2L), search("blurry").map { it.id }.toSet())
        assertEquals(setOf(1L, 6L), search("duplicates").map { it.id }.toSet())
        assertEquals(setOf(1L, 2L), search("similar").map { it.id }.toSet())
        assertEquals(setOf(7L, 9L), search("kept").map { it.id }.toSet())
        assertEquals(setOf(9L), search("favorites").map { it.id }.toSet())
        assertEquals(setOf(8L), search("binned").map { it.id }.toSet())
        assertEquals(8, search("unsorted").size)

        val cameras = mapOf(1L to "Google Pixel 8", 2L to "Samsung SM-S918B")
        assertEquals(setOf(1L), search("camera:pixel", camera = cameras).map { it.id }.toSet())
        assertEquals(setOf(2L), search("camera:samsung", camera = cameras).map { it.id }.toSet())
        assertTrue(search("camera:iphone", camera = cameras).isEmpty())
        assertTrue(search("camera:pixel").isEmpty())
    }

    @Test
    fun `search combines filters with and sorts results and hides trashed items`() {
        assertEquals(setOf(2L), search("photos over 5 mb blurry").map { it.id }.toSet())
        assertEquals(setOf(1L, 6L), search("beach photos over 1 mb").map { it.id }.toSet())
        assertEquals(setOf(4L, 5L), search("screenshots in 2025 swiggy").map { it.id }.toSet())

        // Default sort: newest first.
        val newest = search("photos")
        assertEquals(listOf(10L, 2L, 6L, 1L), newest.take(4).map { it.id })

        // Largest first: 200 MB video, then 8 MB photo, then two 3 MB copies (newer copy first).
        val largest = search("largest first")
        assertEquals(listOf(3L, 2L, 6L, 1L), largest.take(4).map { it.id })

        val oldest = search("oldest first")
        assertEquals(8L, oldest.first().id)

        // Committed trash is never returned.
        val trashed = decisions + (1L to TriageDecision.COMMITTED_TRASH)
        assertEquals(setOf(6L), search("beach", decisionMap = trashed).map { it.id }.toSet())
        assertEquals(9, search("photos", decisionMap = trashed).size)
    }

    @Test
    fun `empty query returns nothing and default sort chip is not shown`() {
        val empty = SearchQueryParser.parse("", today)
        assertTrue(empty.isEmpty)
        assertTrue(SearchQueryParser.describe(empty).isEmpty())
        val query = SearchQueryParser.parse("photos", today)
        assertNotNull(query.kind)
        assertTrue(GallerySearchEngine.search(
            items = items,
            insights = insights,
            decisions = decisions,
            similarClusters = clusters,
            exactGroups = exactGroups,
            factsByMediaId = facts,
            cameraByMediaId = emptyMap(),
            query = empty,
            nowMs = nowMs,
            zoneId = zone
        ).isEmpty())
        assertEquals(listOf("Photos"), SearchQueryParser.describe(query))
        assertTrue(SearchQueryParser.parse("verified duplicates", today).verifiedDuplicate)
    }

    private fun item(
        id: Long,
        name: String,
        bucket: String,
        size: Long,
        date: String,
        isVideo: Boolean = false,
        durationMs: Long = 0L
    ) = MediaItem(
        id = id,
        uriString = "content://media/$id",
        displayName = name,
        mimeType = if (isVideo) "video/mp4" else "image/jpeg",
        sizeBytes = size,
        dateTakenMs = LocalDate.parse(date).atStartOfDay(zone).toInstant().toEpochMilli() + 12 * 3_600_000L,
        dateModifiedSec = 1000L,
        width = 4000,
        height = 3000,
        durationMs = durationMs,
        bucketName = bucket,
        relativePath = "Pictures/$bucket/",
        isVideo = isVideo
    )
}
