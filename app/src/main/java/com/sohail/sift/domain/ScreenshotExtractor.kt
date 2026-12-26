package com.sohail.sift.domain

import java.time.LocalDate
import java.util.Locale

/** One money amount found in screenshot text. */
data class MoneyAmount(val value: Double, val currency: String) {
    fun label(): String {
        val formatted = if (value == value.toLong().toDouble()) {
            value.toLong().toString()
        } else {
            String.format(Locale.US, "%.2f", value)
        }
        return if (currency == "INR") "₹$formatted" else "$currency $formatted"
    }
}

/** Derived facts from one screenshot. Raw OTP values are never stored in this object. */
data class ScreenshotFacts(
    val datesIso: List<String> = emptyList(),
    val expiryIso: String? = null,
    val amounts: List<String> = emptyList(),
    val merchant: String? = null,
    val urls: List<String> = emptyList(),
    val referenceCodes: List<String> = emptyList(),
    val containsOtpCode: Boolean = false
)

data class ScreenshotExtraction(
    val dates: List<LocalDate>,
    val expiryDate: LocalDate?,
    val amounts: List<MoneyAmount>,
    val merchant: String?,
    val urls: List<String>,
    val referenceCodes: List<String>,
    val containsOtpCode: Boolean
) {
    /** Converts to storable facts. OTP digits are reduced to a boolean flag. */
    fun toFacts(): ScreenshotFacts = ScreenshotFacts(
        datesIso = dates.map { it.toString() }.distinct(),
        expiryIso = expiryDate?.toString(),
        amounts = amounts.map { it.label() }.distinct(),
        merchant = merchant,
        urls = urls.distinct(),
        referenceCodes = referenceCodes.distinct(),
        containsOtpCode = containsOtpCode
    )
}

/** Sections of the Screenshot Intelligence inbox. */
enum class ScreenshotInboxSection(val title: String) {
    LIKELY_EXPIRED("Likely expired"),
    UPCOMING("Upcoming dates"),
    FINANCIAL_RECORDS("Financial records"),
    STUDY_MATERIAL("Study material"),
    NEEDS_REVIEW("Needs review")
}

/** One inbox entry with its section and a short text summary. */
data class ScreenshotInboxEntry(
    val item: com.sohail.sift.data.model.MediaItem,
    val category: com.sohail.sift.data.model.ScreenshotCategory,
    val facts: ScreenshotFacts,
    val section: ScreenshotInboxSection,
    val summary: String
)

/**
 * Pure offline extractor for structured screenshot information: dates, expiry dates,
 * money amounts, merchant names, URLs and reference codes (PNR, UTR, order and tracking IDs).
 *
 * Privacy rule: raw OTP codes are never kept. Only a boolean "containsOtpCode" flag is stored.
 */
object ScreenshotExtractor {

    private val ISO_DATE = Regex("\\b(20\\d{2})[-/.](\\d{1,2})[-/.](\\d{1,2})\\b")
    private val NUMERIC_DATE = Regex("\\b(\\d{1,2})[-/.](\\d{1,2})[-/.](\\d{2,4})\\b")
    private val DMY_MONTH_NAME = Regex(
        "\\b(\\d{1,2})\\s*(?:st|nd|rd|th)?\\s+(jan|feb|mar|apr|may|jun|jul|aug|sep|sept|oct|nov|dec)[a-z]*\\.?,?\\s+(20\\d{2})\\b",
        RegexOption.IGNORE_CASE
    )
    private val MDY_MONTH_NAME = Regex(
        "\\b(jan|feb|mar|apr|may|jun|jul|aug|sep|sept|oct|nov|dec)[a-z]*\\.?\\s+(\\d{1,2})\\s*(?:st|nd|rd|th)?,?\\s+(20\\d{2})\\b",
        RegexOption.IGNORE_CASE
    )
    private val CURRENCY_AMOUNT = Regex(
        "(₹|rs\\.?|inr|\\$|usd|€|eur|£|gbp)\\s?(\\d[\\d,]*(?:\\.\\d{1,2})?)",
        RegexOption.IGNORE_CASE
    )
    private val AMOUNT_WITH_SUFFIX = Regex(
        "(\\d[\\d,]*(?:\\.\\d{1,2})?)\\s?(?:inr|rs\\.?|rupees)\\b",
        RegexOption.IGNORE_CASE
    )
    private val URL_PATTERN = Regex("https?://[^\\s<>\"']+", RegexOption.IGNORE_CASE)
    private val REFERENCE_PATTERN = Regex(
        "\\b(?:utr|pnr|ref(?:erence)?(?:\\s*(?:no|number|#|id))?|order\\s*(?:no|number|#|id)?|txn\\s*(?:id|no)?|transaction\\s*(?:id|no)?|tracking\\s*(?:id|no)?|booking\\s*(?:id|no)?)\\s*[:#-]?\\s*([a-z0-9]{4,20})\\b",
        RegexOption.IGNORE_CASE
    )
    private val MERCHANT_PATTERN = Regex(
        "\\b(?:(?:paid|payment|sent|transferred|credited|debited)\\b[^.\\n]{0,24}?\\bto|paid at|purchase at|merchant)\\s*[:\\-]?\\s*([A-Za-z][A-Za-z0-9&.'\\-]*(?:\\s+[A-Za-z0-9&.'\\-]+){0,4})",
        RegexOption.IGNORE_CASE
    )
    private val EXPIRY_KEYWORDS = listOf(
        "expiry", "expires", "expire", "expired", "valid till", "valid until", "valid thru",
        "valid through", "use before", "best before", "last date", "due date", "valid up to",
        "departure", "travel date", "journey date", "appointment", "deadline", "exam date"
    )
    private val MERCHANT_STOP_WORDS = setOf(
        "via", "using", "on", "at", "for", "from", "with", "by", "and", "the", "ref", "utr",
        "order", "payment", "amount", "date", "upi", "card", "bank", "rs", "inr"
    )
    private val MONTHS = mapOf(
        "jan" to 1, "feb" to 2, "mar" to 3, "apr" to 4, "may" to 5, "jun" to 6,
        "jul" to 7, "aug" to 8, "sep" to 9, "sept" to 9, "oct" to 10, "nov" to 11, "dec" to 12
    )

    fun extract(
        rawText: String,
        locale: Locale = Locale.getDefault(),
        categoryHint: com.sohail.sift.data.model.ScreenshotCategory? = null
    ): ScreenshotExtraction {
        val text = rawText.trim()
        val dates = LinkedHashSet<LocalDate>()
        val dateSpans = ArrayList<Pair<Int, LocalDate>>()

        for (match in ISO_DATE.findAll(text)) {
            val year = match.groupValues[1].toIntOrNull() ?: continue
            val month = match.groupValues[2].toIntOrNull() ?: continue
            val day = match.groupValues[3].toIntOrNull() ?: continue
            parseDate(year, month, day)?.let {
                dates.add(it)
                dateSpans.add(match.range.first to it)
            }
        }
        for (match in DMY_MONTH_NAME.findAll(text)) {
            val day = match.groupValues[1].toIntOrNull() ?: continue
            val month = MONTHS[match.groupValues[2].lowercase(Locale.ROOT)] ?: continue
            val year = match.groupValues[3].toIntOrNull() ?: continue
            parseDate(year, month, day)?.let {
                dates.add(it)
                dateSpans.add(match.range.first to it)
            }
        }
        for (match in MDY_MONTH_NAME.findAll(text)) {
            val month = MONTHS[match.groupValues[1].lowercase(Locale.ROOT)] ?: continue
            val day = match.groupValues[2].toIntOrNull() ?: continue
            val year = match.groupValues[3].toIntOrNull() ?: continue
            parseDate(year, month, day)?.let {
                dates.add(it)
                dateSpans.add(match.range.first to it)
            }
        }
        val monthFirst = locale.country.equals("US", ignoreCase = true) || locale.country.equals("CA", ignoreCase = true)
        for (match in NUMERIC_DATE.findAll(text)) {
            if (dateOverlaps(match.range, dateSpans)) continue
            val first = match.groupValues[1].toIntOrNull() ?: continue
            val second = match.groupValues[2].toIntOrNull() ?: continue
            val rawYear = match.groupValues[3].toIntOrNull() ?: continue
            val year = when (rawYear) {
                in 0..99 -> if (rawYear >= 70) 1900 + rawYear else 2000 + rawYear
                else -> rawYear
            }
            if (year !in 2000..2099) continue
            val day: Int
            val month: Int
            if (first > 12 && second <= 12) {
                day = first
                month = second
            } else if (second > 12 && first <= 12) {
                month = first
                day = second
            } else if (monthFirst) {
                month = first
                day = second
            } else {
                day = first
                month = second
            }
            parseDate(year, month, day)?.let {
                dates.add(it)
                dateSpans.add(match.range.first to it)
            }
        }

        val expiry = findExpiryDate(text, dateSpans)

        val amounts = LinkedHashMap<String, MoneyAmount>()
        for (match in CURRENCY_AMOUNT.findAll(text)) {
            val currency = normalizeCurrency(match.groupValues[1]) ?: continue
            val value = match.groupValues[2].replace(",", "").toDoubleOrNull() ?: continue
            amounts.putIfAbsent("$currency$value", MoneyAmount(value, currency))
        }
        for (match in AMOUNT_WITH_SUFFIX.findAll(text)) {
            val value = match.groupValues[1].replace(",", "").toDoubleOrNull() ?: continue
            amounts.putIfAbsent("INR$value", MoneyAmount(value, "INR"))
        }

        val urls = URL_PATTERN.findAll(text)
            .map { it.value.trimEnd('.', ',', ')', ']', ';', ':') }
            .filter { it.length > 8 }
            .toList()

        val refs = REFERENCE_PATTERN.findAll(text)
            .map { it.groupValues[1].uppercase(Locale.ROOT) }
            .filter { ref -> ref.any { it.isDigit() } }
            .toList()

        val merchant = extractMerchant(text)
        val isOtp = categoryHint?.let { it == com.sohail.sift.data.model.ScreenshotCategory.OTP_CODE }
            ?: (ScreenshotTextClassifier.classify(rawText) == com.sohail.sift.data.model.ScreenshotCategory.OTP_CODE)

        return ScreenshotExtraction(
            dates = dates.toList().sorted(),
            expiryDate = expiry,
            amounts = amounts.values.toList(),
            merchant = merchant,
            urls = urls,
            referenceCodes = refs,
            containsOtpCode = isOtp
        )
    }

    private fun findExpiryDate(text: String, dateSpans: List<Pair<Int, LocalDate>>): LocalDate? {
        if (dateSpans.isEmpty()) return null
        val lower = text.lowercase(Locale.ROOT)
        var bestDate: LocalDate? = null
        var bestSpan = Int.MAX_VALUE
        for (keyword in EXPIRY_KEYWORDS) {
            var index = lower.indexOf(keyword)
            while (index >= 0) {
                val window = index until (index + keyword.length + 60)
                val candidate = dateSpans
                    .filter { (pos, _) -> pos in window }
                    .minByOrNull { (pos, _) -> kotlin.math.abs(pos - index) }
                if (candidate != null && candidate.first < bestSpan) {
                    bestSpan = candidate.first
                    bestDate = candidate.second
                }
                index = lower.indexOf(keyword, index + keyword.length)
            }
        }
        return bestDate
    }

    private fun extractMerchant(text: String): String? {
        for (match in MERCHANT_PATTERN.findAll(text)) {
            val raw = match.groupValues[1]
            val words = raw.split(Regex("\\s+")).filter { it.isNotEmpty() }
            val kept = ArrayList<String>()
            for (word in words) {
                val clean = word.trim('.', ',', ';', ':', '!', '?', '-')
                if (clean.isEmpty()) break
                if (clean.lowercase(Locale.ROOT) in MERCHANT_STOP_WORDS) break
                kept.add(clean)
                if (kept.size >= 4) break
            }
            val merchant = kept.joinToString(" ").trim()
            if (merchant.length >= 2) return merchant
        }
        // "Merchant: Name" style lines.
        val lineMatch = Regex("(?im)^\\s*merchant\\s*[:\\-]\\s*(.{2,40})$").find(text)
        lineMatch?.groupValues?.get(1)?.trim()?.takeIf { it.isNotEmpty() }?.let { return it }
        return null
    }

    private fun normalizeCurrency(raw: String): String? = when (raw.lowercase(Locale.ROOT)) {
        "₹", "rs", "rs.", "inr" -> "INR"
        "$", "usd" -> "USD"
        "€", "eur" -> "EUR"
        "£", "gbp" -> "GBP"
        else -> null
    }

    private fun parseDate(year: Int, month: Int, day: Int): LocalDate? =
        runCatching { LocalDate.of(year, month, day) }.getOrNull()

    private fun dateOverlaps(range: IntRange, spans: List<Pair<Int, LocalDate>>): Boolean =
        spans.any { (pos, _) -> pos in range }
}

/** Section and summary builder for the Screenshot Intelligence inbox. */
object ScreenshotInboxClassifier {

    fun sectionFor(
        category: com.sohail.sift.data.model.ScreenshotCategory,
        facts: ScreenshotFacts,
        now: LocalDate
    ): ScreenshotInboxSection {
        val expiry = facts.expiryIso?.let { runCatching { LocalDate.parse(it) }.getOrNull() }
        if (expiry != null) {
            return if (expiry.isBefore(now)) ScreenshotInboxSection.LIKELY_EXPIRED else ScreenshotInboxSection.UPCOMING
        }
        if (category == com.sohail.sift.data.model.ScreenshotCategory.PAYMENT_RECEIPT || facts.amounts.isNotEmpty()) {
            return ScreenshotInboxSection.FINANCIAL_RECORDS
        }
        if (category == com.sohail.sift.data.model.ScreenshotCategory.NOTES_DOC) {
            return ScreenshotInboxSection.STUDY_MATERIAL
        }
        return ScreenshotInboxSection.NEEDS_REVIEW
    }

    fun summaryFor(facts: ScreenshotFacts): String = buildList {
        facts.amounts.take(2).forEach { add(it) }
        facts.merchant?.let { add(it) }
        facts.expiryIso?.let { add("Expires $it") }
        facts.referenceCodes.take(2).forEach { add("Ref $it") }
        if (facts.urls.isNotEmpty()) add("${facts.urls.size} link${if (facts.urls.size > 1) "s" else ""}")
        facts.datesIso.firstOrNull()?.takeIf { facts.expiryIso == null }?.let { add(it) }
        if (facts.containsOtpCode) add("Contains a code (not stored)")
    }.joinToString(" · ").ifBlank { "No text details found" }

    fun buildInbox(
        items: List<com.sohail.sift.data.model.MediaItem>,
        insights: Map<Long, com.sohail.sift.data.model.MediaInsight>,
        factsByMediaId: Map<Long, ScreenshotFacts>,
        now: LocalDate
    ): List<ScreenshotInboxEntry> {
        if (factsByMediaId.isEmpty()) return emptyList()
        val entries = ArrayList<ScreenshotInboxEntry>()
        for (item in items) {
            if (item.isVideo) continue
            if (!com.sohail.sift.data.analysis.MissionClassifier.isScreenshot(item)) continue
            val facts = factsByMediaId[item.id] ?: continue
            val category = insights[item.id]?.screenshotCategory
                ?: com.sohail.sift.data.model.ScreenshotCategory.UNKNOWN
            val section = sectionFor(category, facts, now)
            entries.add(
                ScreenshotInboxEntry(
                    item = item,
                    category = category,
                    facts = facts,
                    section = section,
                    summary = summaryFor(facts)
                )
            )
        }
        return entries.sortedWith(
            compareBy<ScreenshotInboxEntry> { it.section.ordinal }
                .thenByDescending { it.item.dateTakenMs }
        )
    }
}

/** Compact text codec for stored screenshot facts. No raw OCR text and no OTP digits. */
object ScreenshotFactsCodec {
    private const val SEP = "\u001F"

    fun encode(facts: ScreenshotFacts): String {
        val lines = ArrayList<String>()
        facts.datesIso.forEach { lines.add("date=$it") }
        facts.expiryIso?.let { lines.add("expiry=$it") }
        facts.amounts.forEach { lines.add("amount=$it") }
        facts.merchant?.let { lines.add("merchant=${sanitize(it)}") }
        facts.urls.forEach { lines.add("url=${sanitize(it)}") }
        facts.referenceCodes.forEach { lines.add("ref=${sanitize(it)}") }
        if (facts.containsOtpCode) lines.add("otp=1")
        return lines.joinToString("\n")
    }

    fun decode(raw: String): ScreenshotFacts {
        val dates = ArrayList<String>()
        var expiry: String? = null
        val amounts = ArrayList<String>()
        var merchant: String? = null
        val urls = ArrayList<String>()
        val refs = ArrayList<String>()
        var otp = false
        for (line in raw.split('\n')) {
            val idx = line.indexOf('=')
            if (idx <= 0) continue
            val key = line.substring(0, idx)
            val value = line.substring(idx + 1).trim()
            if (value.isEmpty()) continue
            when (key) {
                "date" -> dates.add(value)
                "expiry" -> expiry = value
                "amount" -> amounts.add(value)
                "merchant" -> merchant = value
                "url" -> urls.add(value)
                "ref" -> refs.add(value)
                "otp" -> otp = value == "1"
            }
        }
        return ScreenshotFacts(dates, expiry, amounts, merchant, urls, refs, otp)
    }

    private fun sanitize(value: String): String =
        value.replace('\n', ' ').replace('\r', ' ').replace('\t', ' ').replace(SEP, " ").trim()
}
