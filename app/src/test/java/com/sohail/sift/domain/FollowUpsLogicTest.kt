package com.sohail.sift.domain

import com.sohail.sift.data.analysis.PerceptualHash
import com.sohail.sift.data.model.AppLockDelay
import com.sohail.sift.data.model.MediaInsight
import com.sohail.sift.data.model.MediaItem
import com.sohail.sift.data.model.ThemeSkin
import com.sohail.sift.data.model.TriageDecision
import com.sohail.sift.data.model.UserSettings
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayOutputStream

class FollowUpsLogicTest {

    // ---------- MetadataStripper ----------

    private fun jpegWithMetadata(trailing: String = "MOTIONVIDEO"): ByteArray {
        val out = ByteArrayOutputStream()
        fun be16(v: Int) { out.write((v shr 8) and 0xFF); out.write(v and 0xFF) }
        fun segment(marker: Int, payload: ByteArray) {
            out.write(0xFF); out.write(marker); be16(payload.size + 2); out.write(payload)
        }
        out.write(0xFF); out.write(0xD8)
        segment(0xE1, "http://ns.adobe.com/xap/1.0/\u0000<x/>".toByteArray(Charsets.US_ASCII))
        segment(0xE1, byteArrayOf('E'.code.toByte(), 'x'.code.toByte(), 'i'.code.toByte(), 'f'.code.toByte(), 0, 0, 1, 2))
        segment(0xFE, "secret comment".toByteArray(Charsets.US_ASCII))
        // SOS header with 6 payload bytes, then entropy data with a stuffed 0xFF00.
        segment(0xDA, byteArrayOf(0x01, 0x01, 0x00, 0x00, 0x3F, 0x00))
        out.write(byteArrayOf(0x12, 0xFF.toByte(), 0x00, 0x34, 0xFF.toByte(), 0xD9.toByte()))
        out.write(trailing.toByteArray(Charsets.US_ASCII))
        return out.toByteArray()
    }

    private fun pngChunk(type: String, data: ByteArray): ByteArray {
        val out = ByteArrayOutputStream()
        val len = data.size
        out.write(byteArrayOf((len ushr 24).toByte(), (len ushr 16).toByte(), (len ushr 8).toByte(), len.toByte()))
        out.write(type.toByteArray(Charsets.US_ASCII))
        out.write(data)
        out.write(byteArrayOf(0, 0, 0, 0))
        return out.toByteArray()
    }

    @Test
    fun `stripJpeg drops XMP comments and trailing motion video but keeps Exif and scans`() {
        val cleaned = MetadataStripper.stripJpeg(jpegWithMetadata())
        assertNotNull(cleaned)
        val text = String(cleaned!!, Charsets.ISO_8859_1)
        assertFalse(text.contains("xap/1.0"))
        assertFalse(text.contains("secret comment"))
        assertFalse(text.contains("MOTIONVIDEO"))
        assertTrue(text.contains("Exif"))
        assertTrue(text.contains("\u0012\u00FF\u0000\u0034"))
        assertEquals(0xD9, cleaned[cleaned.size - 1].toInt() and 0xFF)
    }

    @Test
    fun `stripPng removes text chunks but keeps APNG animation chunks`() {
        val out = ByteArrayOutputStream()
        out.write(byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A))
        out.write(pngChunk("IHDR", ByteArray(13)))
        out.write(pngChunk("tEXt", "Author\u0000Sohail".toByteArray(Charsets.US_ASCII)))
        out.write(pngChunk("acTL", ByteArray(8)))
        out.write(pngChunk("IDAT", ByteArray(4)))
        out.write(pngChunk("IEND", ByteArray(0)))
        val cleaned = MetadataStripper.stripPng(out.toByteArray())
        assertNotNull(cleaned)
        val text = String(cleaned!!, Charsets.ISO_8859_1)
        assertFalse(text.contains("tEXt"))
        assertFalse(text.contains("Sohail"))
        assertTrue(text.contains("acTL"))
        assertTrue(text.contains("IDAT"))
        assertNull(MetadataStripper.stripPng(ByteArray(20)))
    }

    @Test
    fun `stripGif drops comments and XMP but keeps loop and frame blocks`() {
        val out = ByteArrayOutputStream()
        out.write("GIF89a".toByteArray(Charsets.US_ASCII))
        out.write(byteArrayOf(1, 0, 1, 0, 0, 0, 0)) // logical screen descriptor, no global table
        out.write(byteArrayOf(0x21, 0xFE.toByte(), 0x05)); out.write("hello".toByteArray()); out.write(0)
        out.write(byteArrayOf(0x21, 0xFF.toByte(), 0x0B)); out.write("NETSCAPE2.0".toByteArray())
        out.write(byteArrayOf(0x03, 0x01, 0x00, 0x00, 0x00))
        out.write(byteArrayOf(0x21, 0xFF.toByte(), 0x0B)); out.write("XMP DataXMP".toByteArray()); out.write(0)
        out.write(byteArrayOf(0x2C)); out.write(ByteArray(9))
        out.write(byteArrayOf(0x02, 0x02, 0x4C, 0x01, 0x00))
        out.write(0x3B)
        val cleaned = MetadataStripper.stripGif(out.toByteArray())
        assertNotNull(cleaned)
        val text = String(cleaned!!, Charsets.ISO_8859_1)
        assertFalse(text.contains("hello"))
        assertFalse(text.contains("XMP DataXMP"))
        assertTrue(text.contains("NETSCAPE2.0"))
        assertEquals(0x3B, cleaned[cleaned.size - 1].toInt() and 0xFF)
    }

    @Test
    fun `stripWebp removes EXIF and XMP chunks and fixes RIFF size`() {
        fun chunk(fourcc: String, data: ByteArray): ByteArray {
            val out = ByteArrayOutputStream()
            out.write(fourcc.toByteArray(Charsets.US_ASCII))
            val size = data.size
            out.write(byteArrayOf(size.toByte(), (size shr 8).toByte(), (size shr 16).toByte(), (size shr 24).toByte()))
            out.write(data)
            if (size % 2 == 1) out.write(0)
            return out.toByteArray()
        }
        val body = ByteArrayOutputStream()
        body.write("WEBP".toByteArray(Charsets.US_ASCII))
        body.write(chunk("VP8X", ByteArray(10)))
        body.write(chunk("EXIF", ByteArray(6)))
        body.write(chunk("XMP ", ByteArray(5)))
        body.write(chunk("ANIM", ByteArray(6)))
        val payload = body.toByteArray()
        val out = ByteArrayOutputStream()
        out.write("RIFF".toByteArray(Charsets.US_ASCII))
        val riffSize = payload.size
        out.write(byteArrayOf(riffSize.toByte(), (riffSize shr 8).toByte(), (riffSize shr 16).toByte(), (riffSize shr 24).toByte()))
        out.write(payload)
        val cleaned = MetadataStripper.stripWebp(out.toByteArray())!!
        val text = String(cleaned, Charsets.ISO_8859_1)
        assertFalse(text.contains("EXIF"))
        assertFalse(text.contains("XMP "))
        assertTrue(text.contains("ANIM"))
        assertTrue(text.contains("VP8X"))
        val riff = (cleaned[4].toInt() and 0xFF) or ((cleaned[5].toInt() and 0xFF) shl 8) or
            ((cleaned[6].toInt() and 0xFF) shl 16) or ((cleaned[7].toInt() and 0xFF) shl 24)
        assertEquals(cleaned.size - 8, riff)
    }

    // ---------- BackupCodec ----------

    @Test
    fun `backup codec round trips decisions and settings`() {
        val settings = UserSettings(
            swapLeftRight = true,
            themeSkin = ThemeSkin.PAPER_STUDIO,
            useDynamicColor = true,
            savedAlbums = listOf("Memes", "Trips"),
            quickCornerLeftAlbum = null,
            quickCornerRightAlbum = "Trips",
            weeklyGoal = 100,
            appLockEnabled = true,
            appLockDelay = AppLockDelay.FIVE_MINUTES,
            albumLastSavedUris = mapOf("memes" to "content://media/1"),
            protectedFolders = setOf("Camera", "Receipts"),
            screenshotIndexEnabled = true,
            preferenceLearningEnabled = true,
            preferenceResetAtMs = 1234L,
            radarEnabled = true,
            radarBaselineAtMs = 5678L
        )
        val decisions = mapOf(5L to TriageDecision.KEPT, 9L to TriageDecision.STAGED_BIN)
        val protectedIds = setOf(11L, 22L, 33L)
        val collections = listOf(
            SmartCollection(1L, "Beach trips", "beach folder:Camera", 1000L),
            SmartCollection(2L, "Old photos", "photos before 2025", 2000L)
        )
        val json = BackupCodec.encode(decisions, settings, protectedIds, collections)
        assertTrue(json.contains("\"version\": 3"))
        assertTrue(json.contains("smartCollections"))
        val decoded = BackupCodec.decode(json)
        assertNotNull(decoded)
        assertEquals(decisions, decoded!!.decisions)
        assertEquals(settings, decoded.settings)
        assertEquals(protectedIds, decoded.protectedIds)
        assertEquals(2, decoded.smartCollections.size)
        assertEquals("Beach trips", decoded.smartCollections[0].name)
        assertEquals("beach folder:Camera", decoded.smartCollections[0].query)
        assertEquals(2000L, decoded.smartCollections[1].createdAtMs)
    }

    @Test
    fun `backup codec still decodes version 1 files without protection fields`() {
        val v1 = """
            {
              "format": "sift-backup",
              "version": 1,
              "decisions": { "5": "KEPT" },
              "settings": { "weeklyGoal": 75, "savedAlbums": ["Memes"] }
            }
        """.trimIndent()
        val decoded = BackupCodec.decode(v1)
        assertNotNull(decoded)
        assertEquals(mapOf(5L to TriageDecision.KEPT), decoded!!.decisions)
        assertEquals(75, decoded.settings.weeklyGoal)
        assertEquals(listOf("Memes"), decoded.settings.savedAlbums)
        assertTrue(decoded.protectedIds.isEmpty())
        assertTrue(decoded.settings.protectedFolders.isEmpty())
        assertFalse(decoded.settings.screenshotIndexEnabled)
    }

    @Test
    fun `backup codec rejects invalid and foreign files`() {
        assertNull(BackupCodec.decode("not json"))
        assertNull(BackupCodec.decode("{\"format\":\"other\",\"version\":1}"))
        assertNull(BackupCodec.decode(BackupCodec.encode(emptyMap(), UserSettings()).replace("\"format\": \"sift-backup\"", "\"format\": \"unknown\"")))
    }

    // ---------- PerceptualHash (no slice caps) ----------

    private fun item(
        id: Long,
        width: Int,
        height: Int,
        bucket: String,
        dateMs: Long,
        size: Long = 1_000L
    ) = MediaItem(
        id = id,
        uriString = "content://media/$id",
        displayName = "img_$id.jpg",
        mimeType = "image/jpeg",
        sizeBytes = size,
        dateTakenMs = dateMs,
        dateModifiedSec = dateMs / 1000L,
        width = width,
        height = height,
        durationMs = 0L,
        bucketName = bucket,
        relativePath = "",
        isVideo = false
    )

    @Test
    fun `cross folder clone detection finds matches beyond old slice limit`() {
        val items = mutableListOf<MediaItem>()
        val insights = HashMap<Long, MediaInsight>()
        val base = 1_700_000_000_000L
        val total = 200
        for (i in 0 until total - 1) {
            val id = i + 1L
            items.add(item(id, 1080, 1920, "Screenshots", base + i * 3_600_000L, 500L + i))
            insights[id] = MediaInsight(id, 1L, dHash = spreadHash(i), sharpnessScore = 10.0, meanBrightness = 100.0, isAnalyzed = true)
        }
        val twin = total.toLong()
        items.add(item(twin, 1080, 1920, "Screenshots", base + (total + 10) * 3_600_000L, 999_000L))
        insights[twin] = insights[1L]!!.copy(mediaId = twin, dHash = insights[1L]!!.dHash xor 1L)

        val clusters = PerceptualHash.clusterSimilarItems(items, insights)
        val twinCluster = clusters.firstOrNull { cluster -> cluster.items.any { it.id == twin } }
        assertNotNull(twinCluster)
        assertTrue(twinCluster!!.items.any { it.id == 1L })
    }

    @Test
    fun `resized forward detection finds matches beyond old forward cap`() {
        val items = mutableListOf<MediaItem>()
        val insights = HashMap<Long, MediaInsight>()
        val base = 1_700_000_000_000L
        val forwardCount = 260
        for (i in 0 until forwardCount) {
            val id = i + 1L
            items.add(item(id, 1600, 1200, "WhatsApp Images", base + i * 3_600_000L, 800L + i))
            insights[id] = MediaInsight(id, 1L, dHash = spreadHash(i), sharpnessScore = 10.0, meanBrightness = 100.0, isAnalyzed = true)
        }
        val originalId = 10_000L
        items.add(item(originalId, 4096, 3072, "Camera", base, 8_000_000L))
        val targetHash = spreadHash(255)
        insights[originalId] = MediaInsight(originalId, 2L, dHash = targetHash, sharpnessScore = 80.0, meanBrightness = 100.0, isAnalyzed = true)

        val clusters = PerceptualHash.clusterSimilarItems(items, insights)
        val forwardCluster = clusters.firstOrNull { cluster -> cluster.items.any { it.id == originalId } }
        assertNotNull(forwardCluster)
        assertTrue(forwardCluster!!.items.any { it.id == 256L })
    }

    private fun spreadHash(seed: Int): Long {
        // Deterministic values far apart in Hamming space (>= 8 bits between any two seeds here).
        var x = (seed + 1).toLong() * 0x9E3779B97F4A7C15uL.toLong()
        x = x xor (x ushr 30)
        x *= 0xBF58476D1CE4E5B9uL.toLong()
        x = x xor (x ushr 27)
        x *= 0x94D049BB133111EBuL.toLong()
        return x xor (x ushr 31)
    }
}
