package com.sohail.sift.data.analysis

import com.sohail.sift.data.model.CleanupMission
import com.sohail.sift.data.model.MediaInsight
import com.sohail.sift.data.model.MediaItem
import com.sohail.sift.data.model.MissionType
import com.sohail.sift.data.model.TriageDecision
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.ZoneId
import java.time.ZonedDateTime

class MissionClassifierTest {

    @Test
    fun `isScreenshot detects folder paths and filenames reliably`() {
        val screenshotByFolder = item(1L, "Screenshot_2026.png", "Screenshots", "Pictures/Screenshots/", 400_000L)
        val screenshotByName = item(2L, "Screenshot_12345.jpg", "Pictures", "Pictures/", 350_000L)
        val cameraPhoto = item(3L, "IMG_20261215.jpg", "Camera", "DCIM/Camera/", 3_500_000L)

        assertTrue(MissionClassifier.isScreenshot(screenshotByFolder))
        assertTrue(MissionClassifier.isScreenshot(screenshotByName))
        assertFalse(MissionClassifier.isScreenshot(cameraPhoto))
    }

    @Test
    fun `isChatOrDownload catches WhatsApp Telegram Downloads and social media dumps`() {
        assertTrue(MissionClassifier.isChatOrDownload(item(1L, "IMG-WA001.jpg", "WhatsApp Images", "Android/media/com.whatsapp/WhatsApp/Media/WhatsApp Images/", 200_000L)))
        assertTrue(MissionClassifier.isChatOrDownload(item(2L, "meme.webp", "Download", "Download/", 150_000L)))
        assertTrue(MissionClassifier.isChatOrDownload(item(3L, "story.mp4", "Telegram Video", "Movies/Telegram/", 12_000_000L, isVideo = true)))
        assertFalse(MissionClassifier.isChatOrDownload(item(4L, "PXL_1001.jpg", "Camera", "DCIM/Camera/", 4_200_000L)))
    }

    @Test
    fun `x folder detection does not false positive on paths containing x slash`() {
        assertFalse(MissionClassifier.isChatOrDownload(item(1L, "pic.jpg", "Box", "Pictures/Box/", 100_000L)))
        assertFalse(MissionClassifier.isChatOrDownload(item(2L, "pic.jpg", "Index", "Pictures/Index/", 100_000L)))
        assertTrue(MissionClassifier.isChatOrDownload(item(3L, "pic.jpg", "X", "Pictures/X/", 100_000L)))
    }

    @Test
    fun `photo roulette only surfaces forgotten old unsorted photos`() {
        val zone = ZoneId.of("UTC")
        val nowMs = 1_765_800_000_000L
        val old = nowMs - 200L * 86_400_000L
        val items = listOf(
            item(1L, "old_a.jpg", "Camera", "DCIM/Camera/", 1_000_000L, dateTakenMs = old),
            item(2L, "old_b.jpg", "Camera", "DCIM/Camera/", 2_000_000L, dateTakenMs = old - 1_000L),
            item(3L, "recent.jpg", "Camera", "DCIM/Camera/", 3_000_000L, dateTakenMs = nowMs - 10L * 86_400_000L),
            item(4L, "old_kept.jpg", "Camera", "DCIM/Camera/", 4_000_000L, dateTakenMs = old - 2_000L)
        )
        val decisions = mapOf(4L to TriageDecision.KEPT)
        val missions = MissionClassifier.buildMissions(items, emptyMap(), decisions, emptyList(), nowMs, zone)
        val roulette = missions.first { it.type == MissionType.PHOTO_ROULETTE }
        assertEquals(2, roulette.itemCount)
        val filtered = MissionClassifier.filterItemsForMission(
            roulette, items, emptyMap(), decisions, emptyList(), nowMs, zone
        )
        assertEquals(setOf(1L, 2L), filtered.map { it.id }.toSet())
    }

    @Test
    fun `buildMissions and filterItemsForMission handle all mission categories months and folders`() {
        val zone = ZoneId.of("UTC")
        val nowMs = ZonedDateTime.of(2026, 12, 15, 12, 0, 0, 0, zone).toInstant().toEpochMilli()
        val lastYearSameDay = ZonedDateTime.of(2025, 12, 15, 9, 0, 0, 0, zone).toInstant().toEpochMilli()

        val items = listOf(
            item(1L, "Screenshot_1.png", "Screenshots", "Pictures/Screenshots/", 1_200_000L, dateTakenMs = nowMs - 10_000),
            item(2L, "WA_meme.jpg", "WhatsApp Images", "Pictures/WhatsApp Images/", 500_000L, dateTakenMs = nowMs - 20_000),
            item(3L, "big_clip.mp4", "Camera", "DCIM/Camera/", 80_000_000L, dateTakenMs = nowMs - 30_000, isVideo = true),
            item(4L, "pocket.jpg", "Camera", "DCIM/Camera/", 2_000_000L, dateTakenMs = lastYearSameDay),
            item(5L, "kept_shot.jpg", "Camera", "DCIM/Camera/", 3_000_000L, dateTakenMs = nowMs - 40_000),
            item(6L, "blurry_unsorted.jpg", "Camera", "DCIM/Camera/", 1_800_000L, dateTakenMs = lastYearSameDay - 1_000)
        )

        val insights = mapOf(
            6L to MediaInsight(6L, 100L, dHash = 123L, sharpnessScore = 6.0, meanBrightness = 5.0, isAnalyzed = true)
        )
        val decisions = mapOf(
            5L to TriageDecision.KEPT,
            4L to TriageDecision.MAYBE
        )

        val missions = MissionClassifier.buildMissions(
            items = items,
            insights = insights,
            decisions = decisions,
            similarClusters = emptyList(),
            nowMs = nowMs,
            zoneId = zone
        )

        val screenshots = missions.first { it.type == MissionType.SCREENSHOTS }
        assertEquals(1, screenshots.itemCount)

        val chat = missions.first { it.type == MissionType.CHAT_AND_DOWNLOADS }
        assertEquals(1, chat.itemCount)

        val heavy = missions.first { it.type == MissionType.HEAVY_FILES }
        assertEquals(1, heavy.itemCount)
        assertEquals(80_000_000L, heavy.totalBytes)

        val blurry = missions.first { it.type == MissionType.BLURRY_OR_DARK }
        assertEquals(1, blurry.itemCount)

        val onThisDay = missions.first { it.type == MissionType.ON_THIS_DAY }
        assertEquals(1, onThisDay.itemCount)

        val maybe = missions.first { it.type == MissionType.MAYBE_LATER }
        assertEquals(1, maybe.itemCount)

        val allUnsorted = missions.first { it.type == MissionType.ALL_UNSORTED }
        assertEquals(4, allUnsorted.itemCount)

        assertEquals(listOf(1L), MissionClassifier.filterItemsForMission(screenshots, items, insights, decisions, emptyList(), nowMs, zone).map { it.id })
        assertEquals(listOf(2L), MissionClassifier.filterItemsForMission(chat, items, insights, decisions, emptyList(), nowMs, zone).map { it.id })
        assertEquals(listOf(3L), MissionClassifier.filterItemsForMission(heavy, items, insights, decisions, emptyList(), nowMs, zone).map { it.id })
        assertEquals(listOf(6L), MissionClassifier.filterItemsForMission(blurry, items, insights, decisions, emptyList(), nowMs, zone).map { it.id })
        assertEquals(listOf(6L), MissionClassifier.filterItemsForMission(onThisDay, items, insights, decisions, emptyList(), nowMs, zone).map { it.id })
        assertEquals(listOf(4L), MissionClassifier.filterItemsForMission(maybe, items, insights, decisions, emptyList(), nowMs, zone).map { it.id })
        assertEquals(listOf(6L, 1L, 2L, 3L), MissionClassifier.filterItemsForMission(missions.first { it.type == MissionType.QUICK_SPRINT }, items, insights, decisions, emptyList(), nowMs, zone).map { it.id })

        val monthFilter = CleanupMission("m", MissionType.MONTH_BUCKET, "Dec 2026", "", 3, 0L, qualifier = "2026-12")
        assertEquals(listOf(1L, 2L, 3L), MissionClassifier.filterItemsForMission(monthFilter, items, insights, decisions, emptyList(), nowMs, zone).map { it.id })

        val folderFilter = CleanupMission("f", MissionType.FOLDER_BUCKET, "Screenshots", "", 1, 0L, qualifier = "Screenshots")
        assertEquals(listOf(1L), MissionClassifier.filterItemsForMission(folderFilter, items, insights, decisions, emptyList(), nowMs, zone).map { it.id })

        val months = MissionClassifier.buildMonthSummaries(items, decisions, zone)
        assertEquals(listOf("2026-12", "2025-12"), months.map { it.monthKey })
        assertEquals(1, months.first { it.monthKey == "2026-12" }.reviewedCount)

        val folders = MissionClassifier.buildFolderSummaries(items, decisions)
        assertTrue(folders.any { it.bucketName == "Camera" && it.remainingCount == 2 })
    }

    @Test
    fun `large 20000 item gallery classifies missions months and folders under 1 second`() {
        val zone = ZoneId.of("UTC")
        val nowMs = 1_765_800_000_000L
        val largeGallery = (1L..20_000L).map { id ->
            val bucket = when ((id % 4).toInt()) {
                0 -> "Screenshots"
                1 -> "WhatsApp Images"
                2 -> "Camera"
                else -> "Download"
            }
            item(
                id = id,
                name = if (bucket == "Screenshots") "Screenshot_$id.png" else "IMG_$id.jpg",
                bucket = bucket,
                path = "Pictures/$bucket/",
                size = if (id % 50L == 0L) 12_000_000L else 1_500_000L,
                dateTakenMs = nowMs - id * 60_000L
            )
        }

        val startNs = System.nanoTime()
        val missions = MissionClassifier.buildMissions(
            items = largeGallery,
            insights = emptyMap(),
            decisions = emptyMap(),
            similarClusters = emptyList(),
            nowMs = nowMs,
            zoneId = zone
        )
        val months = MissionClassifier.buildMonthSummaries(largeGallery, emptyMap(), zone)
        val folders = MissionClassifier.buildFolderSummaries(largeGallery, emptyMap())
        val sprint = MissionClassifier.filterItemsForMission(
            mission = missions.first { it.type == MissionType.QUICK_SPRINT },
            items = largeGallery,
            insights = emptyMap(),
            decisions = emptyMap(),
            similarClusters = emptyList(),
            nowMs = nowMs,
            zoneId = zone
        )
        val elapsedMs = (System.nanoTime() - startNs) / 1_000_000L

        assertEquals(25, sprint.size)
        assertEquals(4, folders.size)
        assertTrue(months.isNotEmpty())
        assertTrue("Expected < 1500ms for 20k items, took ${elapsedMs}ms", elapsedMs < 1500L)
    }

    @Test
    fun `storage breakdown previewUris and deck filter work accurately`() {
        val items = listOf(
            item(1L, "Screenshot_1.png", "Screenshots", "Pictures/Screenshots/", 1_000_000L, dateTakenMs = 1000L),
            item(2L, "WA_meme.jpg", "WhatsApp Images", "Pictures/WhatsApp Images/", 2_000_000L, dateTakenMs = 3000L),
            item(3L, "clip.mp4", "Camera", "DCIM/Camera/", 50_000_000L, dateTakenMs = 2000L, isVideo = true),
            item(4L, "photo.jpg", "Camera", "DCIM/Camera/", 4_000_000L, dateTakenMs = 4000L)
        )
        val breakdown = MissionClassifier.computeStorageBreakdown(items, emptyMap())
        assertEquals(57_000_000L, breakdown.totalBytes)
        assertEquals(50_000_000L, breakdown.videoBytes)
        assertEquals(1_000_000L, breakdown.screenshotBytes)
        assertEquals(2_000_000L, breakdown.chatAndDownloadBytes)
        assertEquals(4_000_000L, breakdown.cameraPhotoBytes)

        val missions = MissionClassifier.buildMissions(items, emptyMap(), emptyMap(), emptyList(), 5000L)
        val sprint = missions.first { it.type == MissionType.QUICK_SPRINT }
        assertEquals(3, sprint.previewUris.size)

        val videosLargest = MissionClassifier.applyDeckFilter(
            items,
            com.sohail.sift.data.model.DeckFilter(
                mediaKind = com.sohail.sift.data.model.MediaFilterKind.VIDEOS_ONLY,
                sortOrder = com.sohail.sift.data.model.DeckSortOrder.LARGEST_FIRST
            )
        )
        assertEquals(listOf(3L), videosLargest.map { it.id })

        val photosLargest = MissionClassifier.applyDeckFilter(
            items,
            com.sohail.sift.data.model.DeckFilter(
                mediaKind = com.sohail.sift.data.model.MediaFilterKind.PHOTOS_ONLY,
                sortOrder = com.sohail.sift.data.model.DeckSortOrder.LARGEST_FIRST
            )
        )
        assertEquals(listOf(4L, 2L, 1L), photosLargest.map { it.id })
    }

    private fun item(
        id: Long,
        name: String,
        bucket: String,
        path: String,
        size: Long,
        dateTakenMs: Long = 1_700_000_000_000L,
        isVideo: Boolean = false
    ) = MediaItem(
        id = id,
        uriString = "content://media/external/$id",
        displayName = name,
        mimeType = if (isVideo) "video/mp4" else "image/jpeg",
        sizeBytes = size,
        dateTakenMs = dateTakenMs,
        dateModifiedSec = dateTakenMs / 1000L,
        width = 1080,
        height = 1920,
        durationMs = if (isVideo) 25_000L else 0L,
        bucketName = bucket,
        relativePath = path,
        isVideo = isVideo
    )
}
