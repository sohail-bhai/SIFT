package com.sohail.sift.data.analysis

import com.sohail.sift.data.model.CleanupMission
import com.sohail.sift.data.model.DeckFilter
import com.sohail.sift.data.model.DeckSortOrder
import com.sohail.sift.data.model.FolderSummary
import com.sohail.sift.data.model.MediaFilterKind
import com.sohail.sift.data.model.MediaInsight
import com.sohail.sift.data.model.MediaItem
import com.sohail.sift.data.model.MissionType
import com.sohail.sift.data.model.MonthSummary
import com.sohail.sift.data.model.ScreenshotCategory
import com.sohail.sift.data.model.StorageBreakdown
import com.sohail.sift.data.model.TriageDecision
import com.sohail.sift.domain.Formatters
import com.sohail.sift.domain.PreferenceModel
import com.sohail.sift.domain.PreferenceProfile
import com.sohail.sift.domain.ProtectionEngine
import java.time.Instant
import java.time.ZoneId
import java.util.PriorityQueue

/**
 * Classifies media into actionable cleanup missions, storage breakdowns, chronological buckets, and folder queues.
 * Designed for O(N) single-pass throughput on galleries with 20,000+ items.
 */
object MissionClassifier {

    const val HEAVY_FILE_THRESHOLD_BYTES = 5L * 1024L * 1024L
    const val QUICK_SPRINT_LIMIT = 25
    const val ROULETTE_AGE_MS = 180L * 86_400_000L
    private const val PREVIEW_LIMIT = 3

    /** Missions that recommend cleanup. Browsing queues keep protected media visible. */
    private val CLEANUP_MISSION_TYPES = setOf(
        MissionType.QUICK_SPRINT,
        MissionType.OTP_CODES,
        MissionType.SENT_AND_FORWARDS,
        MissionType.SCREENSHOTS,
        MissionType.CHAT_AND_DOWNLOADS,
        MissionType.SIMILAR_SHOTS,
        MissionType.BLURRY_OR_DARK,
        MissionType.HEAVY_FILES
    )

    private val chatOrDownloadKeywords = arrayOf(
        "whatsapp",
        "telegram",
        "download",
        "signal",
        "snapchat",
        "instagram",
        "messenger",
        "reddit",
        "discord",
        "twitter"
    )

    fun isScreenshot(item: MediaItem): Boolean {
        val bucket = item.bucketName
        val path = item.relativePath
        val name = item.displayName
        return bucket.contains("screenshot", ignoreCase = true) ||
            bucket.contains("screen_recording", ignoreCase = true) ||
            bucket.contains("screen recording", ignoreCase = true) ||
            path.contains("screenshots", ignoreCase = true) ||
            path.contains("screenrecordings", ignoreCase = true) ||
            name.startsWith("screenshot", ignoreCase = true) ||
            name.startsWith("screen_recording", ignoreCase = true)
    }

    fun isChatOrDownload(item: MediaItem): Boolean {
        val bucket = item.bucketName
        val path = item.relativePath
        for (keyword in chatOrDownloadKeywords) {
            if (bucket.contains(keyword, ignoreCase = true) || path.contains(keyword, ignoreCase = true)) {
                return true
            }
        }
        // X (Twitter) saves live in a folder literally named "x", not any path containing "x/".
        return isXFolder(bucket) || isXFolder(path)
    }

    private fun isXFolder(value: String): Boolean {
        if (value.isBlank()) return false
        return value.split('/', '\\').any { segment ->
            val trimmed = segment.trim()
            trimmed.equals("x", ignoreCase = true)
        }
    }

    fun isHeavyFile(item: MediaItem): Boolean {
        return item.sizeBytes >= HEAVY_FILE_THRESHOLD_BYTES
    }

    /**
     * Only temporary verification-code screenshots are disposable. Payment receipts,
     * invoices, tickets and documents are never included, because they can be important.
     */
    fun isDisposableOtp(item: MediaItem, insight: MediaInsight?): Boolean {
        return isScreenshot(item) &&
            !item.isVideo &&
            insight?.screenshotCategory == ScreenshotCategory.OTP_CODE
    }

    fun isSentOrForward(item: MediaItem, forwardDuplicateIds: Set<Long>): Boolean {
        if (item.id in forwardDuplicateIds) return true
        val path = item.relativePath
        return path.contains("/sent", ignoreCase = true) ||
            path.contains("\\sent", ignoreCase = true) ||
            item.bucketName.equals("Sent", ignoreCase = true)
    }

    fun isOnThisDay(
        item: MediaItem,
        nowMs: Long,
        zoneId: ZoneId = ZoneId.systemDefault()
    ): Boolean {
        if (item.dateTakenMs <= 0L) return false
        val today = Instant.ofEpochMilli(nowMs).atZone(zoneId).toLocalDate()
        return isOnThisDayCoords(item.dateTakenMs, today.monthValue, today.dayOfMonth, today.year, zoneId)
    }

    private fun isForgottenOld(item: MediaItem, nowMs: Long): Boolean {
        return item.dateTakenMs > 0L && nowMs - item.dateTakenMs >= ROULETTE_AGE_MS
    }

    private fun isOnThisDayCoords(
        dateTakenMs: Long,
        todayMonth: Int,
        todayDay: Int,
        todayYear: Int,
        zoneId: ZoneId
    ): Boolean {
        if (dateTakenMs <= 0L) return false
        val itemDate = Instant.ofEpochMilli(dateTakenMs).atZone(zoneId).toLocalDate()
        return itemDate.monthValue == todayMonth &&
            itemDate.dayOfMonth == todayDay &&
            itemDate.year < todayYear
    }

    fun isBlurryOrDark(item: MediaItem, insight: MediaInsight?): Boolean {
        if (item.isVideo || insight == null || !insight.isAnalyzed) return false
        return ImageQualityAnalyzer.isLikelyBlurryOrBlank(
            metrics = QualityMetrics(
                sharpnessScore = insight.sharpnessScore,
                meanBrightness = insight.meanBrightness
            ),
            isScreenshot = isScreenshot(item)
        )
    }

    fun computeStorageBreakdown(
        items: List<MediaItem>,
        decisions: Map<Long, TriageDecision>
    ): StorageBreakdown {
        var total = 0L
        var videos = 0L
        var screenshots = 0L
        var chats = 0L
        var camera = 0L

        for (item in items) {
            if (decisions[item.id] == TriageDecision.COMMITTED_TRASH) continue
            total += item.sizeBytes
            when {
                item.isVideo -> videos += item.sizeBytes
                isScreenshot(item) -> screenshots += item.sizeBytes
                isChatOrDownload(item) -> chats += item.sizeBytes
                else -> camera += item.sizeBytes
            }
        }
        return StorageBreakdown(
            totalBytes = total,
            videoBytes = videos,
            screenshotBytes = screenshots,
            chatAndDownloadBytes = chats,
            cameraPhotoBytes = camera
        )
    }

    fun applyDeckFilter(
        deck: List<MediaItem>,
        filter: DeckFilter
    ): List<MediaItem> {
        val kindFiltered = when (filter.mediaKind) {
            MediaFilterKind.ALL -> deck
            MediaFilterKind.PHOTOS_ONLY -> deck.filter { !it.isVideo }
            MediaFilterKind.VIDEOS_ONLY -> deck.filter { it.isVideo }
        }
        return when (filter.sortOrder) {
            DeckSortOrder.DEFAULT -> kindFiltered
            DeckSortOrder.NEWEST_FIRST -> kindFiltered.sortedByDescending { it.dateTakenMs }
            DeckSortOrder.OLDEST_FIRST -> kindFiltered.sortedBy { it.dateTakenMs }
            DeckSortOrder.LARGEST_FIRST -> kindFiltered.sortedByDescending { it.sizeBytes }
        }
    }

    fun buildMissions(
        items: List<MediaItem>,
        insights: Map<Long, MediaInsight>,
        decisions: Map<Long, TriageDecision>,
        similarClusters: List<SimilarCluster>,
        nowMs: Long,
        zoneId: ZoneId = ZoneId.systemDefault(),
        preferenceProfile: PreferenceProfile? = null,
        protectedIds: Set<Long> = emptySet(),
        protectedFolders: Set<String> = emptySet()
    ): List<CleanupMission> {
        val today = Instant.ofEpochMilli(nowMs).atZone(zoneId).toLocalDate()
        val todayMonth = today.monthValue
        val todayDay = today.dayOfMonth
        val todayYear = today.year

        var unsortedCount = 0
        var unsortedBytes = 0L
        val unsortedPreviews = ArrayList<String>(PREVIEW_LIMIT)

        var maybeCount = 0
        var maybeBytes = 0L
        val maybePreviews = ArrayList<String>(PREVIEW_LIMIT)

        var screenshotCount = 0
        var screenshotBytes = 0L
        val screenshotPreviews = ArrayList<String>(PREVIEW_LIMIT)

        var chatCount = 0
        var chatBytes = 0L
        val chatPreviews = ArrayList<String>(PREVIEW_LIMIT)

        var blurryCount = 0
        var blurryBytes = 0L
        val blurryPreviews = ArrayList<String>(PREVIEW_LIMIT)

        var receiptsCount = 0
        var receiptsBytes = 0L
        val receiptsPreviews = ArrayList<String>(PREVIEW_LIMIT)

        var sentCount = 0
        var sentBytes = 0L
        val sentPreviews = ArrayList<String>(PREVIEW_LIMIT)

        var heavyCount = 0
        var heavyBytes = 0L
        val heavyPreviews = ArrayList<String>(PREVIEW_LIMIT)

        var onThisDayCount = 0
        var onThisDayBytes = 0L
        val onThisDayPreviews = ArrayList<String>(PREVIEW_LIMIT)

        var rouletteCount = 0
        var rouletteBytes = 0L
        val roulettePreviews = ArrayList<String>(PREVIEW_LIMIT)

        val forwardDupIds = PerceptualHash.collectForwardDuplicateIds(similarClusters)
        val unsortedIds = HashSet<Long>(items.size)
        val sprintQueue = PriorityQueue<ScoredItem>(QUICK_SPRINT_LIMIT + 1, worstFirstComparator)

        for (item in items) {
            val dec = decisions[item.id]
            if (dec == TriageDecision.MAYBE) {
                maybeCount++
                maybeBytes += item.sizeBytes
                if (maybePreviews.size < PREVIEW_LIMIT) maybePreviews.add(item.uriString)
                continue
            }
            if (dec != null) continue

            unsortedIds.add(item.id)
            unsortedCount++
            unsortedBytes += item.sizeBytes
            if (unsortedPreviews.size < PREVIEW_LIMIT) unsortedPreviews.add(item.uriString)

            val insight = insights[item.id]
            val screenshot = isScreenshot(item)
            val chat = isChatOrDownload(item)
            val heavy = isHeavyFile(item)
            val cleanupAllowed = !ProtectionEngine.isHardProtected(item, protectedIds, protectedFolders)
            val blurry = if (!item.isVideo && insight != null && insight.isAnalyzed) {
                ImageQualityAnalyzer.isLikelyBlurryOrBlank(
                    metrics = QualityMetrics(insight.sharpnessScore, insight.meanBrightness),
                    isScreenshot = screenshot
                )
            } else {
                false
            }

            if (screenshot && cleanupAllowed) {
                screenshotCount++
                screenshotBytes += item.sizeBytes
                if (screenshotPreviews.size < PREVIEW_LIMIT) screenshotPreviews.add(item.uriString)
            }
            if (chat && cleanupAllowed) {
                chatCount++
                chatBytes += item.sizeBytes
                if (chatPreviews.size < PREVIEW_LIMIT) chatPreviews.add(item.uriString)
            }
            if (blurry && cleanupAllowed) {
                blurryCount++
                blurryBytes += item.sizeBytes
                if (blurryPreviews.size < PREVIEW_LIMIT) blurryPreviews.add(item.uriString)
            }
            val receipt = isDisposableOtp(item, insight)
            if (receipt && cleanupAllowed) {
                receiptsCount++
                receiptsBytes += item.sizeBytes
                if (receiptsPreviews.size < PREVIEW_LIMIT) receiptsPreviews.add(item.uriString)
            }
            val sentOrFwd = isSentOrForward(item, forwardDupIds)
            if (sentOrFwd && cleanupAllowed) {
                sentCount++
                sentBytes += item.sizeBytes
                if (sentPreviews.size < PREVIEW_LIMIT) sentPreviews.add(item.uriString)
            }
            if (heavy && cleanupAllowed) {
                heavyCount++
                heavyBytes += item.sizeBytes
                if (heavyPreviews.size < PREVIEW_LIMIT) heavyPreviews.add(item.uriString)
            }
            if (isOnThisDayCoords(item.dateTakenMs, todayMonth, todayDay, todayYear, zoneId)) {
                onThisDayCount++
                onThisDayBytes += item.sizeBytes
                if (onThisDayPreviews.size < PREVIEW_LIMIT) onThisDayPreviews.add(item.uriString)
            }
            if (isForgottenOld(item, nowMs)) {
                rouletteCount++
                rouletteBytes += item.sizeBytes
                if (roulettePreviews.size < PREVIEW_LIMIT) roulettePreviews.add(item.uriString)
            }

            if (cleanupAllowed) {
                val prefBonus = PreferenceModel.sprintBonus(item, insight, preferenceProfile)
                offerSprintCandidate(sprintQueue, ScoredItem(item, sprintScore(blurry, receipt, screenshot, sentOrFwd, chat, heavy) + prefBonus))
            }
        }

        val quickSprintItems = drainSprintQueue(sprintQueue)
        val activeSimilarIds = HashSet<Long>()
        val similarPreviews = ArrayList<String>(PREVIEW_LIMIT)
        var activeSimilarBytes = 0L
        for (cluster in similarClusters) {
            val clusterCleanupItems = cluster.items.filter {
                it.id in unsortedIds &&
                    !ProtectionEngine.isHardProtected(it, protectedIds, protectedFolders)
            }
            if (clusterCleanupItems.size >= 2) {
                for (cItem in clusterCleanupItems) {
                    if (activeSimilarIds.add(cItem.id)) {
                        activeSimilarBytes += cItem.sizeBytes
                        if (similarPreviews.size < PREVIEW_LIMIT) similarPreviews.add(cItem.uriString)
                    }
                }
            }
        }

        return listOf(
            CleanupMission(
                id = "mission_quick_sprint",
                type = MissionType.QUICK_SPRINT,
                title = "Quick 25 Sprint",
                subtitle = "Likely clutter first",
                itemCount = quickSprintItems.size,
                totalBytes = quickSprintItems.sumOf { it.sizeBytes },
                previewUris = quickSprintItems.take(PREVIEW_LIMIT).map { it.uriString }
            ),
            CleanupMission(
                id = "mission_screenshots",
                type = MissionType.SCREENSHOTS,
                title = "Screenshots",
                subtitle = "Captures, chats & documents",
                itemCount = screenshotCount,
                totalBytes = screenshotBytes,
                previewUris = screenshotPreviews
            ),
            CleanupMission(
                id = "mission_otp_codes",
                type = MissionType.OTP_CODES,
                title = "Old OTP Codes",
                subtitle = "Temporary codes only · receipts stay safe",
                itemCount = receiptsCount,
                totalBytes = receiptsBytes,
                previewUris = receiptsPreviews
            ),
            CleanupMission(
                id = "mission_sent_forwards",
                type = MissionType.SENT_AND_FORWARDS,
                title = "Sent & Forwards",
                subtitle = "WhatsApp Sent & re-saved copies",
                itemCount = sentCount,
                totalBytes = sentBytes,
                previewUris = sentPreviews
            ),
            CleanupMission(
                id = "mission_chats",
                type = MissionType.CHAT_AND_DOWNLOADS,
                title = "Chats & Saved",
                subtitle = "WhatsApp, Telegram & downloads",
                itemCount = chatCount,
                totalBytes = chatBytes,
                previewUris = chatPreviews
            ),
            CleanupMission(
                id = "mission_similar",
                type = MissionType.SIMILAR_SHOTS,
                title = "Similar & Clones",
                subtitle = "Bursts & duplicate saves",
                itemCount = activeSimilarIds.size,
                totalBytes = activeSimilarBytes,
                previewUris = similarPreviews
            ),
            CleanupMission(
                id = "mission_blurry",
                type = MissionType.BLURRY_OR_DARK,
                title = "Blurry & Pocket",
                subtitle = "Out-of-focus & black frames",
                itemCount = blurryCount,
                totalBytes = blurryBytes,
                previewUris = blurryPreviews
            ),
            CleanupMission(
                id = "mission_heavy",
                type = MissionType.HEAVY_FILES,
                title = "Space Hogs",
                subtitle = "5 MB+ videos & large shots",
                itemCount = heavyCount,
                totalBytes = heavyBytes,
                previewUris = heavyPreviews
            ),
            CleanupMission(
                id = "mission_on_this_day",
                type = MissionType.ON_THIS_DAY,
                title = "On This Day",
                subtitle = "Same date, previous years",
                itemCount = onThisDayCount,
                totalBytes = onThisDayBytes,
                previewUris = onThisDayPreviews
            ),
            CleanupMission(
                id = "mission_roulette",
                type = MissionType.PHOTO_ROULETTE,
                title = "Photo Roulette",
                subtitle = "Forgotten old shots, shuffled",
                itemCount = rouletteCount,
                totalBytes = rouletteBytes,
                previewUris = roulettePreviews
            ),
            CleanupMission(
                id = "mission_maybe",
                type = MissionType.MAYBE_LATER,
                title = "Decide Later",
                subtitle = "Saved for a second look",
                itemCount = maybeCount,
                totalBytes = maybeBytes,
                previewUris = maybePreviews
            ),
            CleanupMission(
                id = "mission_all",
                type = MissionType.ALL_UNSORTED,
                title = "All Unsorted",
                subtitle = "Full camera roll",
                itemCount = unsortedCount,
                totalBytes = unsortedBytes,
                previewUris = unsortedPreviews
            )
        )
    }

    fun filterItemsForMission(
        mission: CleanupMission,
        items: List<MediaItem>,
        insights: Map<Long, MediaInsight>,
        decisions: Map<Long, TriageDecision>,
        similarClusters: List<SimilarCluster>,
        nowMs: Long,
        zoneId: ZoneId = ZoneId.systemDefault(),
        preferenceProfile: PreferenceProfile? = null,
        protectedIds: Set<Long> = emptySet(),
        protectedFolders: Set<String> = emptySet()
    ): List<MediaItem> {
        if (mission.type == MissionType.MAYBE_LATER) {
            return items.filter { decisions[it.id] == TriageDecision.MAYBE }
        }

        val unsorted = items.filter { decisions[it.id] == null }
        // Cleanup recommendations skip hard-protected media. Browsing missions
        // (months, folders, all unsorted, on this day) keep protected media visible.
        val cleanupMission = mission.type in CLEANUP_MISSION_TYPES
        val eligibleUnsorted = if (cleanupMission) {
            unsorted.filter { !ProtectionEngine.isHardProtected(it, protectedIds, protectedFolders) }
        } else {
            unsorted
        }
        return when (mission.type) {
            MissionType.QUICK_SPRINT -> selectQuickSprint(eligibleUnsorted, insights, similarClusters, preferenceProfile)
            MissionType.OTP_CODES -> eligibleUnsorted.filter { isDisposableOtp(it, insights[it.id]) }
            MissionType.SENT_AND_FORWARDS -> {
                val forwardDupIds = PerceptualHash.collectForwardDuplicateIds(similarClusters)
                eligibleUnsorted.filter { isSentOrForward(it, forwardDupIds) }
            }
            MissionType.SCREENSHOTS -> eligibleUnsorted.filter(::isScreenshot)
            MissionType.CHAT_AND_DOWNLOADS -> eligibleUnsorted.filter(::isChatOrDownload)
            MissionType.SIMILAR_SHOTS -> {
                val unsortedIds = eligibleUnsorted.asSequence().map { it.id }.toHashSet()
                similarClusters
                    .filter { cluster -> cluster.items.count { it.id in unsortedIds } >= 2 }
                    .flatMap { cluster -> cluster.items.filter { it.id in unsortedIds } }
                    .distinctBy { it.id }
            }
            MissionType.BLURRY_OR_DARK -> eligibleUnsorted.filter { isBlurryOrDark(it, insights[it.id]) }
            MissionType.HEAVY_FILES -> eligibleUnsorted.filter(::isHeavyFile).sortedByDescending { it.sizeBytes }
            MissionType.ON_THIS_DAY -> {
                val today = Instant.ofEpochMilli(nowMs).atZone(zoneId).toLocalDate()
                unsorted.filter {
                    isOnThisDayCoords(it.dateTakenMs, today.monthValue, today.dayOfMonth, today.year, zoneId)
                }
            }
            MissionType.PHOTO_ROULETTE -> unsorted
                .filter { isForgottenOld(it, nowMs) }
                .shuffled()
            MissionType.MAYBE_LATER -> emptyList()
            MissionType.ALL_UNSORTED, MissionType.AUTOPILOT_PLAN, MissionType.SEARCH_RESULTS -> unsorted
            MissionType.MONTH_BUCKET -> {
                val dayCache = HashMap<Long, String>()
                unsorted.filter { monthKeyCached(it.dateTakenMs, zoneId, dayCache) == mission.qualifier }
            }
            MissionType.FOLDER_BUCKET -> unsorted.filter { it.bucketName == mission.qualifier }
        }
    }

    fun buildMonthSummaries(
        items: List<MediaItem>,
        decisions: Map<Long, TriageDecision>,
        zoneId: ZoneId = ZoneId.systemDefault()
    ): List<MonthSummary> {
        class MutableMonthAcc(val monthKey: String) {
            var total = 0
            var remaining = 0
            var remainingBytes = 0L
            var coverUri: String? = null
        }

        val accMap = HashMap<String, MutableMonthAcc>()
        val dayCache = HashMap<Long, String>()

        for (item in items) {
            val dec = decisions[item.id]
            if (dec == TriageDecision.COMMITTED_TRASH) continue
            val key = monthKeyCached(item.dateTakenMs, zoneId, dayCache)
            val acc = accMap.getOrPut(key) { MutableMonthAcc(key) }
            acc.total++
            if (acc.coverUri == null) acc.coverUri = item.uriString
            if (dec == null) {
                acc.remaining++
                acc.remainingBytes += item.sizeBytes
                acc.coverUri = acc.coverUri ?: item.uriString
            }
        }

        return accMap.values
            .sortedByDescending { it.monthKey }
            .map { acc ->
                MonthSummary(
                    monthKey = acc.monthKey,
                    displayLabel = Formatters.formatMonthDisplay(acc.monthKey),
                    totalCount = acc.total,
                    reviewedCount = acc.total - acc.remaining,
                    remainingCount = acc.remaining,
                    remainingBytes = acc.remainingBytes,
                    coverUri = acc.coverUri
                )
            }
    }

    fun buildFolderSummaries(
        items: List<MediaItem>,
        decisions: Map<Long, TriageDecision>
    ): List<FolderSummary> {
        class MutableFolderAcc(val bucketName: String) {
            var total = 0
            var remaining = 0
            var remainingBytes = 0L
            var coverUri: String? = null
        }

        val accMap = HashMap<String, MutableFolderAcc>()
        for (item in items) {
            val dec = decisions[item.id]
            if (dec == TriageDecision.COMMITTED_TRASH) continue
            val bucket = item.bucketName.ifBlank { "Other" }
            val acc = accMap.getOrPut(bucket) { MutableFolderAcc(bucket) }
            acc.total++
            if (dec == null) {
                acc.remaining++
                acc.remainingBytes += item.sizeBytes
                if (acc.coverUri == null) acc.coverUri = item.uriString
            }
        }

        return accMap.values
            .filter { it.remaining > 0 }
            .sortedByDescending { it.remaining }
            .map { acc ->
                FolderSummary(
                    bucketName = acc.bucketName,
                    totalCount = acc.total,
                    remainingCount = acc.remaining,
                    remainingBytes = acc.remainingBytes,
                    coverUri = acc.coverUri
                )
            }
    }

    private fun monthKeyCached(
        timestampMs: Long,
        zoneId: ZoneId,
        dayCache: MutableMap<Long, String>
    ): String {
        val dayKey = Math.floorDiv(timestampMs, 86_400_000L)
        return dayCache.getOrPut(dayKey) {
            Formatters.formatMonthKey(timestampMs, zoneId)
        }
    }

    private data class ScoredItem(val item: MediaItem, val score: Int)

    private val worstFirstComparator = Comparator<ScoredItem> { a, b ->
        val scoreCmp = a.score.compareTo(b.score)
        if (scoreCmp != 0) scoreCmp else a.item.dateTakenMs.compareTo(b.item.dateTakenMs)
    }

    private fun offerSprintCandidate(queue: PriorityQueue<ScoredItem>, candidate: ScoredItem) {
        if (queue.size < QUICK_SPRINT_LIMIT) {
            queue.add(candidate)
        } else {
            val worst = queue.peek() ?: return
            if (worstFirstComparator.compare(candidate, worst) > 0) {
                queue.poll()
                queue.add(candidate)
            }
        }
    }

    private fun drainSprintQueue(queue: PriorityQueue<ScoredItem>): List<MediaItem> {
        val list = ArrayList<ScoredItem>(queue.size)
        while (queue.isNotEmpty()) {
            list.add(queue.poll()!!)
        }
        list.sortWith(
            Comparator { a, b ->
                val scoreCmp = b.score.compareTo(a.score)
                if (scoreCmp != 0) scoreCmp else b.item.dateTakenMs.compareTo(a.item.dateTakenMs)
            }
        )
        return list.map { it.item }
    }

    private fun sprintScore(
        blurry: Boolean,
        receipt: Boolean,
        screenshot: Boolean,
        sentOrFwd: Boolean,
        chat: Boolean,
        heavy: Boolean
    ): Int {
        var score = 0
        if (blurry) score += 50
        if (receipt) score += 45
        if (screenshot) score += 40
        if (sentOrFwd) score += 35
        if (chat) score += 30
        if (heavy) score += 20
        return score
    }

    private fun selectQuickSprint(
        unsorted: List<MediaItem>,
        insights: Map<Long, MediaInsight>,
        similarClusters: List<SimilarCluster>,
        preferenceProfile: PreferenceProfile? = null
    ): List<MediaItem> {
        val queue = PriorityQueue<ScoredItem>(QUICK_SPRINT_LIMIT + 1, worstFirstComparator)
        val forwardDupIds = PerceptualHash.collectForwardDuplicateIds(similarClusters)
        for (item in unsorted) {
            val insight = insights[item.id]
            val screenshot = isScreenshot(item)
            val chat = isChatOrDownload(item)
            val heavy = isHeavyFile(item)
            val blurry = if (!item.isVideo && insight != null && insight.isAnalyzed) {
                ImageQualityAnalyzer.isLikelyBlurryOrBlank(
                    metrics = QualityMetrics(insight.sharpnessScore, insight.meanBrightness),
                    isScreenshot = screenshot
                )
            } else {
                false
            }
            val receipt = isDisposableOtp(item, insight)
            val sentOrFwd = isSentOrForward(item, forwardDupIds)
            val score = sprintScore(blurry, receipt, screenshot, sentOrFwd, chat, heavy) +
                PreferenceModel.sprintBonus(item, insight, preferenceProfile)
            offerSprintCandidate(queue, ScoredItem(item, score))
        }
        return drainSprintQueue(queue)
    }
}
