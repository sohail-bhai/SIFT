package com.sohail.sift.domain

import com.sohail.sift.data.model.ScreenshotCategory

/**
 * Pure Kotlin classifier mapping offline OCR text into actionable screenshot categories.
 */
object ScreenshotTextClassifier {

    private val RECEIPT_KEYWORDS = listOf(
        "otp", "one time password", "one-time password", "verification code",
        "security code", "upi", "utr", "paid to", "payment successful",
        "payment failed", "transaction id", "txn id", "txnid", "order #",
        "order id", "invoice", "tax invoice", "receipt", "delivered",
        "out for delivery", "tracking id", "tracking number", "boarding pass",
        "pnr", "debited", "credited", "gpay", "google pay", "phonepe",
        "paytm", "bhim", "inr", "rs.", "amount paid", "total payable",
        "expires in", "valid for"
    )

    private val CURRENCY_AMOUNT_REGEX = Regex("(?:₹|inr|rs\\.?)\\s?\\d[\\d,]*(?:\\.\\d{1,2})?")
    private val OTP_CODE_REGEX = Regex("\\b\\d{4,8}\\b")

    private val NOTES_KEYWORDS = listOf(
        "schedule", "timetable", "syllabus", "chapter", "agenda", "meeting",
        "monday", "tuesday", "wednesday", "thursday", "friday", "saturday",
        "http://", "https://", "notes", "assignment", "lecture", "formula"
    )

    private val MEME_KEYWORDS = listOf(
        "nobody:", "me when", "pov:", "bro really", "bro thought",
        "meanwhile", "when you", "when u", "when the", "expectation",
        "reality", "plot twist", "repost", "reply"
    )

    fun classify(rawText: String, width: Int = 0, height: Int = 0): ScreenshotCategory {
        val text = rawText.trim().lowercase(java.util.Locale.ROOT)
        if (text.length < 4) return ScreenshotCategory.NONE

        val lines = text.lines().map { it.trim() }.filter { it.isNotEmpty() }

        val hasReceiptKeyword = RECEIPT_KEYWORDS.any { text.contains(it) }
        val hasCurrency = CURRENCY_AMOUNT_REGEX.containsMatchIn(text)
        val hasOtpContext = OTP_CODE_REGEX.containsMatchIn(text) &&
            (text.contains("code") || text.contains("verify") || text.contains("login") || text.contains("otp"))

        if (hasReceiptKeyword || hasOtpContext || (hasCurrency && lines.size >= 2)) {
            return ScreenshotCategory.RECEIPT_OTP
        }

        val hasNotesKeyword = NOTES_KEYWORDS.any { text.contains(it) }
        if (hasNotesKeyword || lines.size >= 11 || text.length >= 280) {
            return ScreenshotCategory.NOTES_DOC
        }

        val hasMemeSignal = MEME_KEYWORDS.any { text.contains(it) }
        val isCompactText = lines.size in 1..8 && text.length in 8..220
        val looksPortraitMeme = height <= 0 || width <= 0 || (height.toFloat() / width.toFloat()) <= 2.4f
        if (hasMemeSignal || (isCompactText && looksPortraitMeme)) {
            return ScreenshotCategory.MEME_QUOTE
        }

        return ScreenshotCategory.NONE
    }
}
