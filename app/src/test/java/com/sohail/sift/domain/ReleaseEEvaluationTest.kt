package com.sohail.sift.domain

import com.sohail.sift.data.model.MediaItem
import com.sohail.sift.data.model.ScreenshotCategory
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Locale

/**
 * Synthetic evaluation fixtures for Release E.
 *
 * These are hand-written fixture texts and digests, not real user data. They check that the
 * classifiers and duplicate grouping behave as designed on known inputs. They do NOT prove
 * real-world accuracy; a real evaluation set is still a device/owner task.
 */
class ReleaseEEvaluationTest {

    private data class TextFixture(
        val name: String,
        val text: String,
        val expected: ScreenshotCategory,
        val width: Int = 1080,
        val height: Int = 2400
    )

    private val textFixtures = listOf(
        TextFixture(
            "otp-login",
            "482913 is your OTP for login. Do not share this code with anyone.",
            ScreenshotCategory.OTP_CODE
        ),
        TextFixture(
            "otp-verify",
            "Your verification code is 7788. It expires in 5 minutes.",
            ScreenshotCategory.OTP_CODE
        ),
        TextFixture(
            "receipt-upi",
            "Payment successful. Paid ₹1,299 to Amazon via UPI.\nUTR 456789012345\nDate 25/12/2026",
            ScreenshotCategory.PAYMENT_RECEIPT
        ),
        TextFixture(
            "receipt-invoice",
            "Tax invoice #INV-204\nTotal payable ₹2,499\nAmount paid by card",
            ScreenshotCategory.PAYMENT_RECEIPT
        ),
        TextFixture(
            "notes-schedule",
            "Class schedule Monday: Physics chapter 4\nTuesday: Maths syllabus revision\nWednesday: lab notes",
            ScreenshotCategory.NOTES_DOC
        ),
        TextFixture(
            "meme-pov",
            "nobody:\nme when the alarm rings",
            ScreenshotCategory.MEME_QUOTE
        )
    )

    @Test
    fun `synthetic screenshot category fixtures score full precision and recall`() {
        val labels = textFixtures.map { it.expected }.distinct()
        val tp = HashMap<ScreenshotCategory, Int>()
        val fp = HashMap<ScreenshotCategory, Int>()
        val fn = HashMap<ScreenshotCategory, Int>()
        var correct = 0

        for (fixture in textFixtures) {
            val actual = ScreenshotTextClassifier.classify(fixture.text, fixture.width, fixture.height)
            if (actual == fixture.expected) correct++
            for (label in labels) {
                val predicted = actual == label
                val truth = fixture.expected == label
                when {
                    predicted && truth -> tp[label] = (tp[label] ?: 0) + 1
                    predicted && !truth -> fp[label] = (fp[label] ?: 0) + 1
                    !predicted && truth -> fn[label] = (fn[label] ?: 0) + 1
                }
            }
        }

        assertEquals("All synthetic fixtures should classify as expected", textFixtures.size, correct)
        for (label in labels) {
            val truePositives = tp[label] ?: 0
            val precision = truePositives.toDouble() / (truePositives + (fp[label] ?: 0)).coerceAtLeast(1)
            val recall = truePositives.toDouble() / (truePositives + (fn[label] ?: 0)).coerceAtLeast(1)
            assertEquals("precision for $label", 1.0, precision, 0.0001)
            assertEquals("recall for $label", 1.0, recall, 0.0001)
        }
        assertEquals(textFixtures.size, tp.values.sum())
        assertTrue(labels.containsAll(listOf(
            ScreenshotCategory.OTP_CODE,
            ScreenshotCategory.PAYMENT_RECEIPT,
            ScreenshotCategory.NOTES_DOC,
            ScreenshotCategory.MEME_QUOTE
        )))
    }

    @Test
    fun `synthetic payment fixture extracts structured facts without raw text`() {
        val india = Locale.Builder().setLanguage("en").setRegion("IN").build()
        val fixture = textFixtures.first { it.name == "receipt-upi" }
        val extraction = ScreenshotExtractor.extract(fixture.text, locale = india)
        val facts = extraction.toFacts()
        assertEquals("Amazon", facts.merchant)
        assertTrue(facts.amounts.contains("₹1299"))
        assertTrue(facts.referenceCodes.contains("456789012345"))
        assertTrue(facts.datesIso.contains("2026-12-25"))
        val encoded = ScreenshotFactsCodec.encode(facts)
        assertTrue(encoded.contains("merchant=Amazon"))
        assertTrue(encoded.contains("otp=1").not())
    }

    @Test
    fun `synthetic digest groups score full duplicate precision and recall`() {
        // Ground truth pairs: 1-2 same file, 5-6-7 same file; 3 and 4 are unique.
        val truePairs = setOf(pair(1, 2), pair(5, 6), pair(5, 7), pair(6, 7))
        val items = (1L..7L).map { id ->
            MediaItem(
                id = id,
                uriString = "content://media/$id",
                displayName = "file_$id.jpg",
                mimeType = "image/jpeg",
                sizeBytes = 1_000L,
                dateTakenMs = 1_700_000_000_000L + id,
                dateModifiedSec = 100L,
                width = 100,
                height = 100,
                durationMs = 0L,
                bucketName = "Camera",
                relativePath = "DCIM/Camera/",
                isVideo = false
            )
        }
        fun digest(id: Long, sha: String) = ExactDigest(id, 1_000L, 100L, sha)
        val digests = mapOf(
            1L to digest(1, "aa"),
            2L to digest(2, "aa"),
            3L to digest(3, "bb"),
            4L to digest(4, "cc"),
            5L to digest(5, "dd"),
            6L to digest(6, "dd"),
            7L to digest(7, "dd")
        )
        val groups = ExactDuplicateFinder.groupsFromDigests(items, digests)
        assertEquals(2, groups.size)
        for (group in groups) {
            assertTrue(group.items.size >= 2)
            // Every member shares the same digest, so no false pair can exist in a group.
            assertTrue(group.items.all { digests[it.id]?.sha256 == group.sha256 })
        }
        val predictedPairs = HashSet<Pair<Long, Long>>()
        for (group in groups) {
            val ids = group.items.map { it.id }
            for (i in ids.indices) {
                for (j in i + 1 until ids.size) predictedPairs.add(pair(ids[i], ids[j]))
            }
        }
        val truePositives = predictedPairs.intersect(truePairs).size
        val precision = truePositives.toDouble() / predictedPairs.size.coerceAtLeast(1)
        val recall = truePositives.toDouble() / truePairs.size.coerceAtLeast(1)
        assertEquals(1.0, precision, 0.0001)
        assertEquals(1.0, recall, 0.0001)
        assertEquals(truePairs, predictedPairs)
    }

    private fun pair(a: Long, b: Long): Pair<Long, Long> = if (a <= b) a to b else b to a
}
