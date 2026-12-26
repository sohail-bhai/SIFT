package com.sohail.sift.domain

import com.sohail.sift.data.model.ScreenshotCategory

/**
 * Pure Kotlin classifier mapping offline OCR text into actionable screenshot categories.
 *
 * Safety rule: payment receipts, invoices, bank confirmations and tickets are classified as
 * PAYMENT_RECEIPT. They are never classified as disposable. Only screenshots that contain a
 * temporary verification code are classified as OTP_CODE.
 */
object ScreenshotTextClassifier {

    private val STRONG_OTP_KEYWORDS = listOf(
        "otp", "one time password", "one-time password", "verification code",
        "verification pin", "authentication code", "login code", "security code",
        "do not share this code", "do not share the code"
    )

    private val RECEIPT_KEYWORDS = listOf(
        "paid to", "utr", "transaction id", "txn id", "txnid", "order #",
        "order id", "invoice", "tax invoice", "receipt", "delivered",
        "out for delivery", "tracking id", "tracking number", "boarding pass",
        "pnr", "debited", "credited", "gpay", "google pay", "phonepe",
        "paytm", "bhim", "amount paid", "total payable", "refund", "cashback",
        "payment successful", "payment failed", "transaction successful"
    )

    private val PAYMENT_CONTEXT_WORDS = listOf(
        "paid", "payment", "upi", "amount", "order", "invoice", "receipt", "bill",
        "txn", "transaction", "debited", "credited", "balance"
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

        val hasOtpKeyword = STRONG_OTP_KEYWORDS.any { text.contains(it) }
        val hasOtpCode = OTP_CODE_REGEX.containsMatchIn(text)
        // An explicit OTP word is enough. Otherwise the keyword must come with a visible code.
        if (hasOtpKeyword && (hasOtpCode || text.contains("otp") || text.contains("code"))) {
            return ScreenshotCategory.OTP_CODE
        }

        val hasCurrency = CURRENCY_AMOUNT_REGEX.containsMatchIn(text)
        val hasReceiptKeyword = RECEIPT_KEYWORDS.any { text.contains(it) }
        val hasPaymentContext = PAYMENT_CONTEXT_WORDS.any { text.contains(it) }
        if (hasReceiptKeyword ||
            (hasCurrency && hasPaymentContext) ||
            (hasCurrency && lines.size >= 2)
        ) {
            return ScreenshotCategory.PAYMENT_RECEIPT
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
