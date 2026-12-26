package com.sohail.sift.domain

import com.sohail.sift.data.model.MediaInsight
import com.sohail.sift.data.model.MediaItem
import com.sohail.sift.data.model.ScreenshotCategory
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.util.Locale

class ScreenshotExtractorTest {

    private val now = LocalDate.of(2026, 12, 26)
    private val india = Locale.Builder().setLanguage("en").setRegion("IN").build()
    private val us = Locale.US

    @Test
    fun `extracts indian date amount merchant and utr from a payment screen`() {
        val text = "Payment successful. Paid ₹1,299 to Amazon via UPI.\nUTR 456789012345\nDate 25/12/2026"
        val result = ScreenshotExtractor.extract(text, locale = india)

        assertTrue(LocalDate.of(2026, 12, 25) in result.dates)
        assertEquals(listOf("INR"), result.amounts.map { it.currency })
        assertEquals(1299.0, result.amounts.first().value, 0.001)
        assertEquals("Amazon", result.merchant)
        assertTrue("456789012345" in result.referenceCodes)
        assertFalse(result.containsOtpCode)
    }

    @Test
    fun `numeric date order follows locale and month names parse both ways`() {
        val indian = ScreenshotExtractor.extract("Bill date 03/04/2026", locale = india)
        assertTrue(LocalDate.of(2026, 4, 3) in indian.dates)

        val american = ScreenshotExtractor.extract("Bill date 03/04/2026", locale = us)
        assertTrue(LocalDate.of(2026, 3, 4) in american.dates)

        val dmyName = ScreenshotExtractor.extract("Due on 5 Jan 2027", locale = india)
        assertTrue(LocalDate.of(2027, 1, 5) in dmyName.dates)

        val mdyName = ScreenshotExtractor.extract("January 7, 2027 meeting", locale = us)
        assertTrue(LocalDate.of(2027, 1, 7) in mdyName.dates)

        val iso = ScreenshotExtractor.extract("Created 2026-11-30", locale = india)
        assertTrue(LocalDate.of(2026, 11, 30) in iso.dates)
    }

    @Test
    fun `expiry date is detected and classifies expired and upcoming sections`() {
        val expired = ScreenshotExtractor.extract(
            "Coupon code SAVE20. Valid till 01/12/2026",
            locale = india
        )
        assertEquals(LocalDate.of(2026, 12, 1), expired.expiryDate)
        val expiredFacts = expired.toFacts()
        assertEquals(
            ScreenshotInboxSection.LIKELY_EXPIRED,
            ScreenshotInboxClassifier.sectionFor(ScreenshotCategory.NONE, expiredFacts, now)
        )

        val upcoming = ScreenshotExtractor.extract(
            "Boarding pass PNR AB12CD. Departure 05 Jan 2027",
            locale = india
        )
        assertEquals(LocalDate.of(2027, 1, 5), upcoming.expiryDate)
        assertEquals(
            ScreenshotInboxSection.UPCOMING,
            ScreenshotInboxClassifier.sectionFor(ScreenshotCategory.NONE, upcoming.toFacts(), now)
        )
        assertTrue("AB12CD" in upcoming.referenceCodes)
    }

    @Test
    fun `otp digits are never stored only a boolean flag`() {
        val result = ScreenshotExtractor.extract(
            "482913 is your OTP for login. Do not share it with anyone. Expires in 10 minutes.",
            locale = india
        )
        assertTrue(result.containsOtpCode)
        val facts = result.toFacts()
        val encoded = ScreenshotFactsCodec.encode(facts)
        assertFalse(encoded.contains("482913"))
        val decoded = ScreenshotFactsCodec.decode(encoded)
        assertEquals(facts, decoded)
        assertTrue(decoded.containsOtpCode)
    }

    @Test
    fun `urls are extracted and trailing punctuation is removed`() {
        val result = ScreenshotExtractor.extract(
            "Track here: https://example.com/order/123?ref=abc, or visit http://help.example.org.",
            locale = india
        )
        assertEquals(listOf("https://example.com/order/123?ref=abc", "http://help.example.org"), result.urls)
    }

    @Test
    fun `facts codec round trips every field`() {
        val facts = ScreenshotFacts(
            datesIso = listOf("2026-12-25"),
            expiryIso = "2027-01-05",
            amounts = listOf("₹1,299", "USD 5.00"),
            merchant = "Amazon",
            urls = listOf("https://example.com"),
            referenceCodes = listOf("UTR1234567890"),
            containsOtpCode = false
        )
        assertEquals(facts, ScreenshotFactsCodec.decode(ScreenshotFactsCodec.encode(facts)))
        assertNull(ScreenshotExtractor.extract("nothing useful here", india).expiryDate)
    }

    @Test
    fun `inbox groups screenshots into sections and skips videos and non screenshots`() {
        val expiredShot = item(1L, "Screenshot_Coupon.png", "Screenshots", ageDays = 10)
        val receiptShot = item(2L, "Screenshot_Bill.png", "Screenshots", ageDays = 5)
        val studyShot = item(3L, "Screenshot_Notes.png", "Screenshots", ageDays = 3)
        val plainShot = item(4L, "Screenshot_Plain.png", "Screenshots", ageDays = 2)
        val videoShot = item(5L, "Screenshot_Rec.mp4", "Screenshots", ageDays = 1, isVideo = true)
        val camera = item(6L, "IMG_1.jpg", "Camera", ageDays = 1)
        val insights = mapOf(
            1L to MediaInsight(1L, 100L, 1L, 10.0, 100.0, true, ScreenshotCategory.NONE),
            2L to MediaInsight(2L, 100L, 2L, 10.0, 100.0, true, ScreenshotCategory.PAYMENT_RECEIPT),
            3L to MediaInsight(3L, 100L, 3L, 10.0, 100.0, true, ScreenshotCategory.NOTES_DOC),
            4L to MediaInsight(4L, 100L, 4L, 10.0, 100.0, true, ScreenshotCategory.MEME_QUOTE),
            6L to MediaInsight(6L, 100L, 6L, 10.0, 100.0, true, ScreenshotCategory.NONE)
        )
        val facts = mapOf(
            1L to ScreenshotFacts(expiryIso = "2026-12-01"),
            2L to ScreenshotFacts(amounts = listOf("₹1,299"), merchant = "Amazon"),
            3L to ScreenshotFacts(datesIso = listOf("2027-01-05")),
            4L to ScreenshotFacts(),
            5L to ScreenshotFacts(amounts = listOf("₹10")),
            6L to ScreenshotFacts(amounts = listOf("₹10"))
        )
        val inbox = ScreenshotInboxClassifier.buildInbox(
            items = listOf(expiredShot, receiptShot, studyShot, plainShot, videoShot, camera),
            insights = insights,
            factsByMediaId = facts,
            now = now
        )
        assertEquals(listOf(1L, 2L, 3L, 4L), inbox.map { it.item.id })
        assertEquals(ScreenshotInboxSection.LIKELY_EXPIRED, inbox[0].section)
        assertEquals(ScreenshotInboxSection.FINANCIAL_RECORDS, inbox[1].section)
        assertEquals(ScreenshotInboxSection.STUDY_MATERIAL, inbox[2].section)
        assertEquals(ScreenshotInboxSection.NEEDS_REVIEW, inbox[3].section)
        assertTrue(inbox[1].summary.contains("Amazon"))
        assertTrue(inbox[1].summary.contains("₹1,299"))
    }

    private val day = 86_400_000L
    private val baseNow = 1_800_000_000_000L

    private fun item(
        id: Long,
        name: String,
        bucket: String,
        ageDays: Long,
        isVideo: Boolean = false
    ) = MediaItem(
        id = id,
        uriString = "content://media/$id",
        displayName = name,
        mimeType = if (isVideo) "video/mp4" else "image/png",
        sizeBytes = 100_000L,
        dateTakenMs = baseNow - ageDays * day,
        dateModifiedSec = 100L,
        width = 1080,
        height = 2400,
        durationMs = if (isVideo) 10_000L else 0L,
        bucketName = bucket,
        relativePath = "Pictures/$bucket/",
        isVideo = isVideo
    )
}
