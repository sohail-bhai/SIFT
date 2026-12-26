package com.sohail.sift.domain

import com.sohail.sift.data.analysis.MissionClassifier
import com.sohail.sift.data.analysis.SimilarCluster
import com.sohail.sift.data.model.MediaInsight
import com.sohail.sift.data.model.MediaItem
import com.sohail.sift.data.model.ScreenshotCategory
import com.sohail.sift.data.model.TriageDecision
import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneId
import java.time.temporal.TemporalAdjusters
import java.util.Locale

/** Media kind filter for gallery search. */
enum class SearchMediaKind { PHOTO, VIDEO, SCREENSHOT }

/** Result ordering for gallery search. */
enum class SearchSort { NEWEST, OLDEST, LARGEST }

/** A saved offline smart collection: a name plus the raw query text it runs. */
data class SmartCollection(
    val id: Long,
    val name: String,
    val query: String,
    val createdAtMs: Long
)

/**
 * Deterministic, structured search query. Produced only by [SearchQueryParser].
 *
 * Semantics:
 * - [minSizeBytes] / [minDurationMs] are exclusive lower limits ("over 5 MB").
 * - [maxSizeBytes] / [maxDurationMs] are exclusive upper limits ("under 1 MB").
 * - [fromDate] and [toDate] are inclusive calendar dates in the local zone.
 * - All filters combine with AND; every text term must appear in the searchable metadata.
 */
data class SearchQuery(
    val textTerms: List<String> = emptyList(),
    val fromDate: LocalDate? = null,
    val toDate: LocalDate? = null,
    val onThisDay: Boolean = false,
    val kind: SearchMediaKind? = null,
    val minSizeBytes: Long? = null,
    val maxSizeBytes: Long? = null,
    val minDurationMs: Long? = null,
    val maxDurationMs: Long? = null,
    val folders: List<String> = emptyList(),
    val screenshotCategories: Set<ScreenshotCategory> = emptySet(),
    val blurryOrDark: Boolean = false,
    val verifiedDuplicate: Boolean = false,
    val similarCopy: Boolean = false,
    val heavy: Boolean = false,
    val unsortedOnly: Boolean = false,
    val keptOnly: Boolean = false,
    val favoriteOnly: Boolean = false,
    val binnedOnly: Boolean = false,
    val camera: String? = null,
    val sort: SearchSort = SearchSort.NEWEST
) {
    val hasFilters: Boolean
        get() = fromDate != null || toDate != null || onThisDay || kind != null ||
            minSizeBytes != null || maxSizeBytes != null || minDurationMs != null || maxDurationMs != null ||
            folders.isNotEmpty() || screenshotCategories.isNotEmpty() || blurryOrDark || verifiedDuplicate ||
            similarCopy || heavy || unsortedOnly || keptOnly || favoriteOnly || binnedOnly || camera != null

    val isEmpty: Boolean
        get() = textTerms.isEmpty() && !hasFilters && sort == SearchSort.NEWEST
}

/**
 * Pure, deterministic parser for natural gallery queries. No network, no model, no I/O.
 *
 * Examples:
 * - "photos over 5 mb last month"
 * - "videos longer than 1 min before dec 2024"
 * - "screenshots payment receipt in 2025"
 * - "blurry camera photos folder:Camera"
 * - "duplicates unsorted"
 * - "camera:pixel on this day"
 */
object SearchQueryParser {

    const val MAX_QUERY_LENGTH = 200
    private const val MAX_FOLDER_LENGTH = 60
    private const val MAX_CAMERA_LENGTH = 40

    private const val MONTH_REGEX =
        "(jan(?:uary)?|feb(?:ruary)?|mar(?:ch)?|apr(?:il)?|may|jun(?:e)?|jul(?:y)?|aug(?:ust)?|sep(?:t(?:ember)?)?|oct(?:ober)?|nov(?:ember)?|dec(?:ember)?)"

    private val FOLDER_TOKEN = Regex("""(?:\b(?:folder|album|bucket)\s*:\s*|\bin\s+folder\s+)(?:"([^"]+)"|(\S+))""")
    private val CAMERA_TOKEN = Regex("""\bcamera\s*:\s*("[^"]+"|\S+)""")
    private val QUOTED = Regex("""\"([^\"]+)\"""")
    private val ON_THIS_DAY = Regex("""\bon\s+this\s+day\b""")
    private val SORT_LARGEST = Regex("""\blargest\s+first\b""")
    private val SORT_OLDEST = Regex("""\boldest\s+first\b""")
    private val SORT_NEWEST = Regex("""\bnewest\s+first\b""")
    private val EXACT_PHRASE = Regex("""\b(?:verified|exact)\s+(?:copies|copy|duplicates?)\b""")
    private val SIMILAR_PHRASE = Regex("""\bsimilar\s+(?:copies|copy|photos?|shots?)\b""")
    private val HEAVY_PHRASE = Regex("""\bspace\s+hogs?\b""")
    private val DAY_MONTH_YEAR = Regex("""\b(?:(on|before|after|since)\s+)?(\d{1,2})\s+$MONTH_REGEX\s+(\d{4})\b""")
    private val MONTH_YEAR = Regex("""\b(?:(before|after|since|in|during|on|from)\s+)?$MONTH_REGEX(?:\s+(\d{4}))?\b""")
    private val LAST_N = Regex("""\b(?:in\s+|during\s+|from\s+)?last\s+(\d{1,4})\s+(day|days|week|weeks|month|months|year|years)\b""")
    private val RELATIVE_PERIOD = Regex("""\b(?:in\s+|during\s+)?(last|this)\s+(week|month|year)\b""")
    private val RELATIVE_DAY = Regex("""\b(?:(on|since|from|after)\s+)?(today|yesterday)\b""")
    private val ISO_DATE = Regex("""\b(?:(on|before|after|since)\s+)?(\d{4})-(\d{2})-(\d{2})\b""")
    private val YEAR = Regex("""\b(?:(before|after|since|in|during|from)\s+)?(19\d{2}|20\d{2})\b""")
    private val SIZE_OVER = Regex("""\b(?:over|above|more\s+than|larger\s+than|bigger\s+than|greater\s+than)\s+(\d+(?:\.\d+)?)\s*(kb|mb|gb)\b""")
    private val SIZE_UNDER = Regex("""\b(?:under|below|less\s+than|smaller\s+than)\s+(\d+(?:\.\d+)?)\s*(kb|mb|gb)\b""")
    private val DURATION_OVER = Regex("""\b(?:over|above|more\s+than|longer\s+than)\s+(\d+)\s*(s|secs?|seconds?|mins?|minutes?|hrs?|hours?)\b""")
    private val DURATION_UNDER = Regex("""\b(?:under|below|less\s+than|shorter\s+than)\s+(\d+)\s*(s|secs?|seconds?|mins?|minutes?|hrs?|hours?)\b""")

    private val MONTH_NUMBERS = mapOf(
        "jan" to 1, "feb" to 2, "mar" to 3, "apr" to 4, "may" to 5, "jun" to 6,
        "jul" to 7, "aug" to 8, "sep" to 9, "oct" to 10, "nov" to 11, "dec" to 12
    )

    private val STOP_WORDS = setOf(
        "in", "on", "of", "the", "and", "with", "that", "are", "is", "a", "an", "to", "for", "my",
        "please", "show", "find", "me", "all", "items", "item", "files", "media", "from", "at", "by",
        "as", "or", "it"
    )

    private val KB = 1024L
    private val MB = KB * 1024L
    private val GB = MB * 1024L

    fun parse(raw: String, today: LocalDate): SearchQuery {
        var work = raw.take(MAX_QUERY_LENGTH).lowercase(Locale.ROOT).replace(Regex("\\s+"), " ").trim()

        var from: LocalDate? = null
        var to: LocalDate? = null
        fun addRange(newFrom: LocalDate?, newTo: LocalDate?) {
            if (newFrom != null) from = if (from == null) newFrom else maxOf(from!!, newFrom)
            if (newTo != null) to = if (to == null) newTo else minOf(to!!, newTo)
        }
        fun applyBoundary(prefix: String?, start: LocalDate, end: LocalDate) {
            when (prefix) {
                "before" -> addRange(null, start.minusDays(1))
                "after" -> addRange(end.plusDays(1), null)
                "since", "from" -> addRange(start, null)
                else -> addRange(start, end)
            }
        }

        fun take(regex: Regex, handler: (MatchResult) -> Boolean) {
            val spans = ArrayList<IntRange>()
            for (match in regex.findAll(work)) {
                if (handler(match)) spans.add(match.range)
            }
            if (spans.isEmpty()) return
            val chars = work.toCharArray()
            for (span in spans) for (i in span) chars[i] = ' '
            work = String(chars)
        }

        var onThisDay = false
        var kind: SearchMediaKind? = null
        var minSize: Long? = null
        var maxSize: Long? = null
        var minDuration: Long? = null
        var maxDuration: Long? = null
        val folders = ArrayList<String>()
        val categories = LinkedHashSet<ScreenshotCategory>()
        var blurry = false
        var duplicate = false
        var similar = false
        var heavy = false
        var unsorted = false
        var kept = false
        var favorite = false
        var binned = false
        var camera: String? = null
        var sort = SearchSort.NEWEST
        val textTerms = ArrayList<String>()

        // 1. Key/value tokens that may contain spaces in quotes.
        take(FOLDER_TOKEN) { m ->
            val value = m.groupValues[1].ifBlank { m.groupValues[2] }
                .trim().trim('.', ',', ';', '!', '?', '"', '\'').lowercase(Locale.ROOT)
            if (value.isEmpty() || value.length > MAX_FOLDER_LENGTH) return@take false
            folders.add(value)
            true
        }
        take(CAMERA_TOKEN) { m ->
            val value = m.groupValues[1].trim('"', '.', ',', ';', '!', '?', '\'', ' ').lowercase(Locale.ROOT)
            if (value.isEmpty() || value.length > MAX_CAMERA_LENGTH) return@take false
            camera = value
            true
        }
        take(QUOTED) { m ->
            val term = m.groupValues[1].trim().lowercase(Locale.ROOT)
            if (term.isNotEmpty()) textTerms.add(term)
            true
        }

        // 2. Fixed phrases.
        take(SORT_LARGEST) { sort = SearchSort.LARGEST; true }
        take(SORT_OLDEST) { sort = SearchSort.OLDEST; true }
        take(SORT_NEWEST) { sort = SearchSort.NEWEST; true }
        take(EXACT_PHRASE) { duplicate = true; true }
        take(SIMILAR_PHRASE) { similar = true; true }
        take(HEAVY_PHRASE) { heavy = true; true }
        take(ON_THIS_DAY) { onThisDay = true; true }

        // 3. Dates (most specific first).
        take(DAY_MONTH_YEAR) { m ->
            val prefix = m.groupValues[1].ifBlank { null }
            val day = m.groupValues[2].toIntOrNull() ?: return@take false
            val month = monthNumber(m.groupValues[3]) ?: return@take false
            val year = m.groupValues[4].toIntOrNull() ?: return@take false
            if (year !in 1900..2100) return@take false
            val date = runCatching { LocalDate.of(year, month, day) }.getOrNull() ?: return@take false
            applyBoundary(prefix, date, date)
            true
        }
        take(MONTH_YEAR) { m ->
            val prefix = m.groupValues[1].ifBlank { null }
            val month = monthNumber(m.groupValues[2]) ?: return@take false
            val rawYear = m.groupValues[3]
            // "may" is a common ordinary word; only treat it as a month with a year or a date prefix.
            if (month == 5 && rawYear.isEmpty() && prefix == null) return@take false
            val year = if (rawYear.isEmpty()) today.year else (rawYear.toIntOrNull() ?: return@take false)
            if (year !in 1900..2100) return@take false
            val ym = YearMonth.of(year, month)
            applyBoundary(prefix, ym.atDay(1), ym.atEndOfMonth())
            true
        }
        take(ISO_DATE) { m ->
            val prefix = m.groupValues[1].ifBlank { null }
            val year = m.groupValues[2].toIntOrNull() ?: return@take false
            val month = m.groupValues[3].toIntOrNull() ?: return@take false
            val day = m.groupValues[4].toIntOrNull() ?: return@take false
            val date = runCatching { LocalDate.of(year, month, day) }.getOrNull() ?: return@take false
            applyBoundary(prefix, date, date)
            true
        }
        take(LAST_N) { m ->
            val n = m.groupValues[1].toIntOrNull()?.coerceIn(1, 3650) ?: return@take false
            val unit = m.groupValues[2]
            val start = when {
                unit.startsWith("day") -> today.minusDays(n.toLong())
                unit.startsWith("week") -> today.minusWeeks(n.toLong())
                unit.startsWith("month") -> today.minusMonths(n.toLong())
                else -> today.minusYears(n.toLong())
            }
            addRange(start, today)
            true
        }
        take(RELATIVE_PERIOD) { m ->
            val which = m.groupValues[1]
            val range = when (m.groupValues[2]) {
                "week" -> {
                    val monday = today.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY))
                    if (which == "this") monday to today else monday.minusWeeks(1) to monday.minusDays(1)
                }
                "month" -> {
                    val ym = YearMonth.from(today)
                    val prev = ym.minusMonths(1)
                    if (which == "this") ym.atDay(1) to today else prev.atDay(1) to prev.atEndOfMonth()
                }
                else -> {
                    val year = if (which == "this") today.year else today.year - 1
                    LocalDate.of(year, 1, 1) to (if (which == "this") today else LocalDate.of(year, 12, 31))
                }
            }
            addRange(range.first, range.second)
            true
        }
        take(RELATIVE_DAY) { m ->
            val prefix = m.groupValues[1].ifBlank { null }
            val day = if (m.groupValues[2] == "today") today else today.minusDays(1)
            if (prefix == "since" || prefix == "from" || prefix == "after") addRange(day, null) else addRange(day, day)
            true
        }
        take(YEAR) { m ->
            val prefix = m.groupValues[1].ifBlank { null }
            val year = m.groupValues[2].toIntOrNull() ?: return@take false
            applyBoundary(prefix, LocalDate.of(year, 1, 1), LocalDate.of(year, 12, 31))
            true
        }

        // 4. Size and duration limits.
        take(SIZE_OVER) { m ->
            val bytes = toBytes(m.groupValues[1], m.groupValues[2]) ?: return@take false
            minSize = if (minSize == null) bytes else maxOf(minSize!!, bytes)
            true
        }
        take(SIZE_UNDER) { m ->
            val bytes = toBytes(m.groupValues[1], m.groupValues[2]) ?: return@take false
            maxSize = if (maxSize == null) bytes else minOf(maxSize!!, bytes)
            true
        }
        take(DURATION_OVER) { m ->
            val ms = toDurationMs(m.groupValues[1], m.groupValues[2]) ?: return@take false
            minDuration = if (minDuration == null) ms else maxOf(minDuration!!, ms)
            true
        }
        take(DURATION_UNDER) { m ->
            val ms = toDurationMs(m.groupValues[1], m.groupValues[2]) ?: return@take false
            maxDuration = if (maxDuration == null) ms else minOf(maxDuration!!, ms)
            true
        }

        // 5. Single keywords.
        val tokens = work.split(Regex("\\s+"))
            .map { it.trim('.', ',', '!', '?', ';', ':', '(', ')', '[', ']', '"', '\'') }
            .filter { it.isNotEmpty() }
        for (token in tokens) {
            when (token) {
                "photo", "photos", "image", "images", "picture", "pictures" ->
                    if (kind == null) kind = SearchMediaKind.PHOTO
                "video", "videos", "clip", "clips", "movie", "movies" ->
                    if (kind == null) kind = SearchMediaKind.VIDEO
                "screenshot", "screenshots", "capture", "captures", "screenrecord", "screenrecording" ->
                    if (kind == null) kind = SearchMediaKind.SCREENSHOT
                "otp" -> categories.add(ScreenshotCategory.OTP_CODE)
                "receipt", "receipts", "payment", "payments", "invoice", "invoices", "bill", "bills" ->
                    categories.add(ScreenshotCategory.PAYMENT_RECEIPT)
                "meme", "memes" -> categories.add(ScreenshotCategory.MEME_QUOTE)
                "note", "notes", "doc", "docs", "document", "documents" ->
                    categories.add(ScreenshotCategory.NOTES_DOC)
                "blurry", "blur", "blurred", "dark" -> blurry = true
                "duplicate", "duplicates", "identical", "exact" -> duplicate = true
                "similar", "clone", "clones" -> similar = true
                "heavy", "huge" -> heavy = true
                "unsorted" -> unsorted = true
                "kept" -> kept = true
                "favorite", "favorites", "favourite", "favourites", "starred" -> favorite = true
                "binned" -> binned = true
                else -> if (token !in STOP_WORDS) textTerms.add(token)
            }
        }

        return SearchQuery(
            textTerms = textTerms.distinct(),
            fromDate = from,
            toDate = to,
            onThisDay = onThisDay,
            kind = kind,
            minSizeBytes = minSize,
            maxSizeBytes = maxSize,
            minDurationMs = minDuration,
            maxDurationMs = maxDuration,
            folders = folders.distinct(),
            screenshotCategories = categories,
            blurryOrDark = blurry,
            verifiedDuplicate = duplicate,
            similarCopy = similar,
            heavy = heavy,
            unsortedOnly = unsorted,
            keptOnly = kept,
            favoriteOnly = favorite,
            binnedOnly = binned,
            camera = camera,
            sort = sort
        )
    }

    /** Short human labels for the parsed filters, shown as chips in the search sheet. */
    fun describe(query: SearchQuery): List<String> {
        val chips = ArrayList<String>()
        if (query.onThisDay) chips.add("On this day")
        val from = query.fromDate
        val to = query.toDate
        when {
            from != null && to != null && from == to -> chips.add(from.toString())
            from != null && to != null -> chips.add("$from to $to")
            from != null -> chips.add("Since $from")
            to != null -> chips.add("Until $to")
        }
        query.kind?.let {
            chips.add(
                when (it) {
                    SearchMediaKind.PHOTO -> "Photos"
                    SearchMediaKind.VIDEO -> "Videos"
                    SearchMediaKind.SCREENSHOT -> "Screenshots"
                }
            )
        }
        query.minSizeBytes?.let { chips.add("Over ${formatSizeLimit(it)}") }
        query.maxSizeBytes?.let { chips.add("Under ${formatSizeLimit(it)}") }
        query.minDurationMs?.let { chips.add("Longer than ${formatDurationLimit(it)}") }
        query.maxDurationMs?.let { chips.add("Shorter than ${formatDurationLimit(it)}") }
        query.folders.forEach { chips.add("Folder: $it") }
        query.camera?.let { chips.add("Camera: $it") }
        for (category in query.screenshotCategories) {
            chips.add(
                when (category) {
                    ScreenshotCategory.OTP_CODE -> "OTP code screenshots"
                    ScreenshotCategory.PAYMENT_RECEIPT -> "Payment receipts"
                    ScreenshotCategory.MEME_QUOTE -> "Memes & quotes"
                    ScreenshotCategory.NOTES_DOC -> "Notes & documents"
                    else -> "Screenshot: ${category.name.lowercase(Locale.ROOT)}"
                }
            )
        }
        if (query.blurryOrDark) chips.add("Blurry or dark")
        if (query.verifiedDuplicate) chips.add("Exact duplicates")
        if (query.similarCopy) chips.add("Similar copies")
        if (query.heavy) chips.add("Heavy files")
        if (query.unsortedOnly) chips.add("Unsorted")
        if (query.keptOnly) chips.add("Kept")
        if (query.favoriteOnly) chips.add("Favorites")
        if (query.binnedOnly) chips.add("In bin")
        for (term in query.textTerms) chips.add("Text: $term")
        when (query.sort) {
            SearchSort.OLDEST -> chips.add("Oldest first")
            SearchSort.LARGEST -> chips.add("Largest first")
            SearchSort.NEWEST -> Unit
        }
        return chips
    }

    private fun monthNumber(raw: String): Int? = MONTH_NUMBERS[raw.take(3)]

    private fun toBytes(valueRaw: String, unitRaw: String): Long? {
        val value = valueRaw.toDoubleOrNull() ?: return null
        if (value <= 0.0) return null
        val multiplier = when (unitRaw) {
            "kb" -> KB
            "mb" -> MB
            "gb" -> GB
            else -> return null
        }
        return (value * multiplier).toLong().coerceAtLeast(1L)
    }

    private fun toDurationMs(valueRaw: String, unitRaw: String): Long? {
        val value = valueRaw.toLongOrNull() ?: return null
        if (value <= 0L) return null
        val msPerUnit = when {
            unitRaw.startsWith("s") -> 1000L
            unitRaw.startsWith("m") -> 60_000L
            else -> 3_600_000L
        }
        return value * msPerUnit
    }

    private fun formatSizeLimit(bytes: Long): String = when {
        bytes >= GB && bytes % GB == 0L -> "${bytes / GB} GB"
        bytes >= MB && bytes % MB == 0L -> "${bytes / MB} MB"
        bytes >= KB && bytes % KB == 0L -> "${bytes / KB} KB"
        else -> Formatters.formatBytes(bytes)
    }

    private fun formatDurationLimit(ms: Long): String {
        val seconds = ms / 1000L
        return when {
            seconds > 0L && seconds % 3600L == 0L -> "${seconds / 3600L}h"
            seconds > 0L && seconds % 60L == 0L -> "${seconds / 60L}m"
            else -> "${seconds}s"
        }
    }
}

/**
 * Pure offline search over already-loaded gallery metadata. Never reads files, never calls OCR,
 * and never uses raw OCR text. Searchable text comes from file names, folders, MIME type,
 * screenshot category, and stored screenshot facts (merchant, links, reference codes, amounts, dates).
 */
object GallerySearchEngine {

    fun search(
        items: List<MediaItem>,
        insights: Map<Long, MediaInsight>,
        decisions: Map<Long, TriageDecision>,
        similarClusters: List<SimilarCluster>,
        exactGroups: List<ExactDuplicateGroup>,
        factsByMediaId: Map<Long, ScreenshotFacts>,
        cameraByMediaId: Map<Long, String>,
        query: SearchQuery,
        nowMs: Long,
        zoneId: ZoneId = ZoneId.systemDefault()
    ): List<MediaItem> {
        if (query.isEmpty) return emptyList()

        val similarIds: Set<Long> = if (query.similarCopy) {
            val ids = HashSet<Long>()
            for (cluster in similarClusters) {
                if (cluster.items.size >= 2) {
                    for (member in cluster.items) ids.add(member.id)
                }
            }
            ids
        } else {
            emptySet()
        }
        val duplicateIds: Set<Long> = if (query.verifiedDuplicate) {
            val ids = HashSet<Long>()
            for (group in exactGroups) {
                if (group.items.size >= 2) {
                    for (member in group.items) ids.add(member.id)
                }
            }
            ids
        } else {
            emptySet()
        }
        val cameraNeedle = query.camera?.lowercase(Locale.ROOT)

        val results = ArrayList<MediaItem>()
        for (item in items) {
            val dec = decisions[item.id]
            if (dec == TriageDecision.COMMITTED_TRASH) continue

            if (query.kind != null) {
                val kindOk = when (query.kind) {
                    SearchMediaKind.PHOTO -> !item.isVideo
                    SearchMediaKind.VIDEO -> item.isVideo
                    SearchMediaKind.SCREENSHOT -> MissionClassifier.isScreenshot(item)
                }
                if (!kindOk) continue
            }
            if (query.unsortedOnly && dec != null) continue
            if (query.keptOnly && dec != TriageDecision.KEPT && dec != TriageDecision.FAVORITE) continue
            if (query.favoriteOnly && dec != TriageDecision.FAVORITE) continue
            if (query.binnedOnly && dec != TriageDecision.STAGED_BIN) continue

            if (query.fromDate != null || query.toDate != null) {
                val date = Instant.ofEpochMilli(effectiveDateMs(item)).atZone(zoneId).toLocalDate()
                if (query.fromDate != null && date.isBefore(query.fromDate)) continue
                if (query.toDate != null && date.isAfter(query.toDate)) continue
            }
            if (query.onThisDay && !MissionClassifier.isOnThisDay(item, nowMs, zoneId)) continue

            if (query.minSizeBytes != null && item.sizeBytes <= query.minSizeBytes) continue
            if (query.maxSizeBytes != null && item.sizeBytes >= query.maxSizeBytes) continue
            if (query.minDurationMs != null && item.durationMs <= query.minDurationMs) continue
            if (query.maxDurationMs != null && item.durationMs >= query.maxDurationMs) continue

            if (query.heavy && !MissionClassifier.isHeavyFile(item)) continue
            if (query.blurryOrDark && !MissionClassifier.isBlurryOrDark(item, insights[item.id])) continue
            if (query.similarCopy && item.id !in similarIds) continue
            if (query.verifiedDuplicate && item.id !in duplicateIds) continue

            if (query.screenshotCategories.isNotEmpty()) {
                val category = insights[item.id]?.screenshotCategory ?: ScreenshotCategory.UNKNOWN
                if (category !in query.screenshotCategories) continue
            }
            if (query.folders.isNotEmpty()) {
                val allFoldersMatch = query.folders.all { folder ->
                    item.bucketName.contains(folder, ignoreCase = true) ||
                        item.relativePath.contains(folder, ignoreCase = true)
                }
                if (!allFoldersMatch) continue
            }
            if (cameraNeedle != null) {
                val model = cameraByMediaId[item.id]?.lowercase(Locale.ROOT) ?: continue
                if (!model.contains(cameraNeedle)) continue
            }
            if (query.textTerms.isNotEmpty()) {
                val haystack = haystackFor(item, insights[item.id], factsByMediaId[item.id])
                if (!query.textTerms.all { haystack.contains(it) }) continue
            }
            results.add(item)
        }

        return when (query.sort) {
            SearchSort.NEWEST -> results.sortedWith(
                compareByDescending<MediaItem> { effectiveDateMs(it) }.thenByDescending { it.id }
            )
            SearchSort.OLDEST -> results.sortedWith(
                compareBy<MediaItem> { effectiveDateMs(it) }.thenBy { it.id }
            )
            SearchSort.LARGEST -> results.sortedWith(
                compareByDescending<MediaItem> { it.sizeBytes }
                    .thenByDescending { effectiveDateMs(it) }
                    .thenBy { it.id }
            )
        }
    }

    /** Gallery date: capture time when known, otherwise file modified time. */
    fun effectiveDateMs(item: MediaItem): Long =
        if (item.dateTakenMs > 0L) item.dateTakenMs else item.dateModifiedSec * 1000L

    private fun haystackFor(item: MediaItem, insight: MediaInsight?, facts: ScreenshotFacts?): String {
        val sb = StringBuilder(128)
        sb.append(item.displayName).append(' ')
        sb.append(item.bucketName).append(' ')
        sb.append(item.relativePath).append(' ')
        sb.append(item.mimeType)
        if (insight != null &&
            insight.screenshotCategory != ScreenshotCategory.UNKNOWN &&
            insight.screenshotCategory != ScreenshotCategory.NONE
        ) {
            sb.append(' ').append(insight.screenshotCategory.name.replace('_', ' '))
        }
        if (facts != null) {
            facts.merchant?.let { sb.append(' ').append(it) }
            for (url in facts.urls) sb.append(' ').append(url)
            for (code in facts.referenceCodes) sb.append(' ').append(code)
            for (amount in facts.amounts) sb.append(' ').append(amount)
            for (date in facts.datesIso) sb.append(' ').append(date)
            facts.expiryIso?.let { sb.append(' ').append(it) }
        }
        return sb.toString().lowercase(Locale.ROOT)
    }
}
