package com.sohail.sift.domain

import com.sohail.sift.data.model.MediaInsight
import com.sohail.sift.data.model.MediaItem
import com.sohail.sift.data.model.ScreenshotCategory
import com.sohail.sift.data.model.TriageDecision
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.File
import java.nio.file.Files

class ExactDuplicateFinderTest {

    private val now = 1_800_000_000_000L
    private val day = 86_400_000L
    private val tempDir: File = Files.createTempDirectory("sift_exact_test").toFile()

    private fun file(name: String, bytes: ByteArray): File {
        val f = File(tempDir, name)
        f.writeBytes(bytes)
        return f
    }

    private fun mediaFromFile(id: Long, f: File, ageDays: Long = 10, bucket: String = "Camera"): MediaItem =
        MediaItem(
            id = id,
            uriString = f.toURI().toString(),
            displayName = f.name,
            mimeType = "image/jpeg",
            sizeBytes = f.length(),
            dateTakenMs = now - ageDays * day,
            dateModifiedSec = 100L,
            width = 4000,
            height = 3000,
            durationMs = 0L,
            bucketName = bucket,
            relativePath = "DCIM/$bucket/",
            isVideo = false
        )

    private fun sourceFor(files: Map<Long, File>): DigestSource =
        StreamDigestSource { item -> files[item.id]?.let { file -> ByteArrayInputStream(file.readBytes()) } }

    @Test
    fun `identical files are grouped and same-size different content is not`() = runTest {
        val contentA = ByteArray(20_000) { (it % 251).toByte() }
        val contentB = contentA.copyOf().also { it[10_000] = (it[10_000] + 1).toByte() }
        val fa1 = file("a1.jpg", contentA)
        val fa2 = file("a2.jpg", contentA)
        val fb = file("b.jpg", contentB)
        val fc = file("c.jpg", ByteArray(19_999) { (it % 251).toByte() })
        val items = listOf(
            mediaFromFile(1L, fa1, ageDays = 30),
            mediaFromFile(2L, fa2, ageDays = 10),
            mediaFromFile(3L, fb, ageDays = 20),
            mediaFromFile(4L, fc, ageDays = 5)
        )
        val files = mapOf(1L to fa1, 2L to fa2, 3L to fb, 4L to fc)
        val computed = ArrayList<ExactDigest>()
        val groups = ExactDuplicateFinder.findGroups(
            items = items,
            cached = emptyMap(),
            source = sourceFor(files),
            onDigests = { chunk -> computed.addAll(chunk) }
        )

        assertEquals(1, groups.size)
        val group = groups.first()
        assertEquals(setOf(1L, 2L), group.items.map { it.id }.toSet())
        assertEquals(listOf(1L, 2L), group.items.map { it.id }) // oldest first
        assertEquals(40_000L, group.totalBytes)
        assertNotNull(computed.firstOrNull { it.mediaId == 1L }?.sha256)
        assertEquals(
            computed.first { it.mediaId == 1L }.sha256,
            computed.first { it.mediaId == 2L }.sha256
        )
        // Same-size different content must get a different full digest.
        assertFalse(
            computed.first { it.mediaId == 1L }.sha256 == computed.first { it.mediaId == 3L }.sha256
        )
    }

    @Test
    fun `prefix and suffix collision still needs the full hash to group`() = runTest {
        // Same head and tail, different middle: probe collides, SHA-256 must separate them.
        val base = ByteArray(16_384) { (it % 97).toByte() }
        val first = base.copyOf()
        val second = base.copyOf().also { it[8_192] = (it[8_192] + 7).toByte() }
        val f1 = file("p1.jpg", first)
        val f2 = file("p2.jpg", second)
        val items = listOf(mediaFromFile(1L, f1), mediaFromFile(2L, f2))
        val source = sourceFor(mapOf(1L to f1, 2L to f2))

        assertEquals(source.probe(items[0]), source.probe(items[1]))
        assertTrue(source.sha256(items[0]) != source.sha256(items[1]))

        val groups = ExactDuplicateFinder.findGroups(items, emptyMap(), source)
        assertTrue(groups.isEmpty())
    }

    @Test
    fun `cached digests are reused without reading bytes again`() = runTest {
        val content = ByteArray(9_000) { (it % 13).toByte() }
        val f1 = file("c1.jpg", content)
        val f2 = file("c2.jpg", content)
        val items = listOf(mediaFromFile(1L, f1), mediaFromFile(2L, f2))
        val files = mapOf(1L to f1, 2L to f2)
        val firstRun = ArrayList<ExactDigest>()
        ExactDuplicateFinder.findGroups(items, emptyMap(), sourceFor(files)) { chunk ->
            firstRun.addAll(chunk)
        }
        assertEquals(2, firstRun.size)
        val cached = firstRun.associateBy { it.mediaId }
        assertTrue(cached.values.all { it.probe.isNotEmpty() })

        val secondRun = ArrayList<ExactDigest>()
        var reads = 0
        val countingSource = object : DigestSource {
            override fun probe(item: MediaItem): String? {
                reads++
                return null
            }

            override fun sha256(item: MediaItem): String? {
                reads++
                return null
            }
        }
        val groups = ExactDuplicateFinder.findGroups(items, cached, countingSource) { chunk ->
            secondRun.addAll(chunk)
        }
        assertEquals(0, reads)
        assertTrue(secondRun.isEmpty())
        assertEquals(1, groups.size)
        assertEquals(setOf(1L, 2L), groups.first().items.map { it.id }.toSet())
    }

    @Test
    fun `digest size cap skips very large files`() = runTest {
        val content = ByteArray(2_000) { 1 }
        val f1 = file("big1.jpg", content)
        val f2 = file("big2.jpg", content)
        val items = listOf(mediaFromFile(1L, f1), mediaFromFile(2L, f2))
        val source = sourceFor(mapOf(1L to f1, 2L to f2))

        assertTrue(ExactDuplicateFinder.candidateSizeGroups(items, maxDigestBytes = 1_000L).isEmpty())
        val groups = ExactDuplicateFinder.findGroups(items, emptyMap(), source, maxDigestBytes = 1_000L)
        assertTrue(groups.isEmpty())
        assertEquals(2, ExactDuplicateFinder.missingDigestCount(items, emptyMap(), maxDigestBytes = 10_000L))
    }

    @Test
    fun `groupsFromDigests ignores stale size or modified time and needs two members`() {
        val a = mediaFromFile(1L, file("g1.jpg", ByteArray(100) { 3 }))
        val b = mediaFromFile(2L, file("g2.jpg", ByteArray(100) { 3 }))
        val c = MediaItem(
            id = 3L, uriString = "content://3", displayName = "solo.jpg", mimeType = "image/jpeg",
            sizeBytes = 100L, dateTakenMs = now, dateModifiedSec = 100L, width = 10, height = 10,
            durationMs = 0L, bucketName = "Camera", relativePath = "", isVideo = false
        )
        val digests = mapOf(
            1L to ExactDigest(1L, 100L, 100L, "same"),
            2L to ExactDigest(2L, 100L, 100L, "same"),
            // Stale modified time: must be ignored.
            3L to ExactDigest(3L, 100L, 99L, "same")
        )
        val groups = ExactDuplicateFinder.groupsFromDigests(listOf(a, b, c), digests)
        assertEquals(1, groups.size)
        assertEquals(setOf(1L, 2L), groups.first().items.map { it.id }.toSet())
    }

    @Test
    fun `planner proposes verified copies keeps the keeper and respects protection and decisions`() {
        val oldest = mediaItem(1L, ageDays = 30)
        val copyA = mediaItem(2L, ageDays = 20)
        val copyB = mediaItem(3L, ageDays = 10)
        val all = listOf(oldest, copyA, copyB)
        val insights = all.associate { item ->
            item.id to MediaInsight(item.id, 100L, 5L, 100.0, 120.0, isAnalyzed = true, screenshotCategory = ScreenshotCategory.NONE)
        }
        val group = ExactDuplicateGroup("sha-abc", 100_000L, all.sortedBy { it.dateTakenMs })

        val plan = CleanupPlanner.build(
            items = all,
            insights = insights,
            decisions = emptyMap(),
            similarClusters = emptyList(),
            protectedIds = emptySet(),
            protectedFolders = emptySet(),
            nowMs = now,
            request = CleanupRequest(0L, CleanupMode.CONSERVATIVE),
            exactDuplicateGroups = listOf(group)
        )
        val selectedIds = plan.selectedItems.map { it.item.id }
        assertEquals(setOf(2L, 3L), selectedIds.toSet())
        assertFalse(oldest.id in selectedIds) // oldest copy is the keeper
        assertTrue(plan.selectedItems.all { it.category == CleanupCategory.VERIFIED_IDENTICAL })
        assertTrue(plan.selectedItems.all { it.risk == 0 })
        assertTrue(plan.selectedItems.all { it.verifiedDigest == "sha-abc" && it.retainedMediaId == 1L })
        assertTrue(plan.categories.any { it.category == CleanupCategory.VERIFIED_IDENTICAL })

        // Protecting one copy removes only that copy from the plan.
        val protectedPlan = CleanupPlanner.build(
            items = all,
            insights = insights,
            decisions = emptyMap(),
            similarClusters = emptyList(),
            protectedIds = setOf(2L),
            protectedFolders = emptySet(),
            nowMs = now,
            request = CleanupRequest(0L, CleanupMode.CONSERVATIVE),
            exactDuplicateGroups = listOf(group)
        )
        assertEquals(listOf(3L), protectedPlan.selectedItems.map { it.item.id })
        assertEquals(1, protectedPlan.protectedExcludedCount)

        // If the user already kept a copy, that copy becomes the keeper.
        val keptPlan = CleanupPlanner.build(
            items = all,
            insights = insights,
            decisions = mapOf(2L to TriageDecision.KEPT),
            similarClusters = emptyList(),
            protectedIds = emptySet(),
            protectedFolders = emptySet(),
            nowMs = now,
            request = CleanupRequest(0L, CleanupMode.CONSERVATIVE),
            exactDuplicateGroups = listOf(group)
        )
        assertEquals(setOf(1L, 3L), keptPlan.selectedItems.map { it.item.id }.toSet())
        assertTrue(keptPlan.selectedItems.all { it.retainedMediaId == 2L })

        // Category can be turned off like any other category.
        val excluded = CleanupPlanner.build(
            items = all,
            insights = insights,
            decisions = emptyMap(),
            similarClusters = emptyList(),
            protectedIds = emptySet(),
            protectedFolders = emptySet(),
            nowMs = now,
            request = CleanupRequest(0L, CleanupMode.CONSERVATIVE, setOf(CleanupCategory.VERIFIED_IDENTICAL)),
            exactDuplicateGroups = listOf(group)
        )
        assertTrue(excluded.selectedItems.none { it.category == CleanupCategory.VERIFIED_IDENTICAL })
    }

    @Test
    fun `filterStillSafe drops a verified copy when its digest no longer matches`() {
        val oldest = mediaItem(1L, ageDays = 30)
        val copy = mediaItem(2L, ageDays = 10)
        val candidate = CleanupCandidate(
            item = copy,
            category = CleanupCategory.VERIFIED_IDENTICAL,
            reason = "Byte-for-byte copy",
            risk = 0,
            verifiedDigest = "sha-old",
            retainedMediaId = oldest.id
        )
        val itemsById = mapOf(oldest.id to oldest, copy.id to copy)
        val goodDigests = mapOf(
            oldest.id to ExactDigest(oldest.id, oldest.sizeBytes, oldest.dateModifiedSec, "sha-old"),
            copy.id to ExactDigest(copy.id, copy.sizeBytes, copy.dateModifiedSec, "sha-old")
        )
        val kept = CleanupPlanner.filterStillSafe(
            candidates = listOf(candidate),
            itemsById = itemsById,
            decisions = emptyMap(),
            protectedIds = emptySet(),
            protectedFolders = emptySet(),
            digests = goodDigests
        )
        assertEquals(1, kept.size)

        val changedDigests = goodDigests + (copy.id to ExactDigest(copy.id, copy.sizeBytes, copy.dateModifiedSec, "sha-new"))
        val dropped = CleanupPlanner.filterStillSafe(
            candidates = listOf(candidate),
            itemsById = itemsById,
            decisions = emptyMap(),
            protectedIds = emptySet(),
            protectedFolders = emptySet(),
            digests = changedDigests
        )
        assertTrue(dropped.isEmpty())

        // Keeper protected is fine (still safe), but a missing keeper drops the candidate.
        val missingKeeper = CleanupPlanner.filterStillSafe(
            candidates = listOf(candidate),
            itemsById = mapOf(copy.id to copy),
            decisions = emptyMap(),
            protectedIds = emptySet(),
            protectedFolders = emptySet()
        )
        assertTrue(missingKeeper.isEmpty())
    }

    @Test
    fun `identical copy of a payment receipt screenshot stays out of plans`() {
        val oldest = mediaItem(1L, ageDays = 30, bucket = "Screenshots", name = "Screenshot_Bill.png")
        val copy = mediaItem(2L, ageDays = 20, bucket = "Screenshots", name = "Screenshot_Bill_copy.png")
        val insights = mapOf(
            1L to MediaInsight(1L, 100L, 1L, 100.0, 120.0, true, ScreenshotCategory.PAYMENT_RECEIPT),
            2L to MediaInsight(2L, 100L, 1L, 100.0, 120.0, true, ScreenshotCategory.PAYMENT_RECEIPT)
        )
        val plan = CleanupPlanner.build(
            items = listOf(oldest, copy),
            insights = insights,
            decisions = emptyMap(),
            similarClusters = emptyList(),
            protectedIds = emptySet(),
            protectedFolders = emptySet(),
            nowMs = now,
            request = CleanupRequest(0L, CleanupMode.THOROUGH),
            exactDuplicateGroups = listOf(ExactDuplicateGroup("sha-receipt", 100_000L, listOf(oldest, copy)))
        )
        assertTrue(plan.selectedItems.none { it.item.id == copy.id || it.item.id == oldest.id })
    }

    private fun mediaItem(
        id: Long,
        ageDays: Long,
        bucket: String = "Camera",
        name: String = "IMG_$id.jpg"
    ) = MediaItem(
        id = id,
        uriString = "content://media/$id",
        displayName = name,
        mimeType = "image/jpeg",
        sizeBytes = 100_000L,
        dateTakenMs = now - ageDays * day,
        dateModifiedSec = 100L,
        width = 4000,
        height = 3000,
        durationMs = 0L,
        bucketName = bucket,
        relativePath = "DCIM/$bucket/",
        isVideo = false
    )
}
