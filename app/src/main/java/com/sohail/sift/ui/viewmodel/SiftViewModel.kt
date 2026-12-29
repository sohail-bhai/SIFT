package com.sohail.sift.ui.viewmodel

import android.content.IntentSender
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.sohail.sift.data.analysis.MissionClassifier
import com.sohail.sift.data.analysis.PerceptualHash
import com.sohail.sift.data.analysis.SimilarCluster
import com.sohail.sift.data.local.NoOpWidgetSync
import com.sohail.sift.data.local.PendingTrashBatch
import com.sohail.sift.data.local.PendingTrashMode
import com.sohail.sift.data.local.PendingTrashStore
import com.sohail.sift.data.local.SettingsRepository
import com.sohail.sift.data.local.TriageStore
import com.sohail.sift.data.local.WidgetSnapshot
import com.sohail.sift.data.local.WidgetSync
import com.sohail.sift.data.media.GalleryDataSource
import com.sohail.sift.data.media.MediaAccessLevel
import com.sohail.sift.data.media.MediaAnalyzer
import com.sohail.sift.data.media.MediaExifDetails
import com.sohail.sift.data.media.RestoredMediaTimestamp
import com.sohail.sift.data.media.TrashCommitResult
import com.sohail.sift.data.media.TrashCoordinator
import com.sohail.sift.data.model.AppLockDelay
import com.sohail.sift.data.model.CleanupMission
import com.sohail.sift.data.model.DeckFilter
import com.sohail.sift.data.model.FolderSummary
import com.sohail.sift.data.model.MediaInsight
import com.sohail.sift.data.model.MediaItem
import com.sohail.sift.data.model.MissionType
import com.sohail.sift.data.model.MonthSummary
import com.sohail.sift.data.model.ScreenshotCategory
import com.sohail.sift.data.model.StorageBreakdown
import com.sohail.sift.data.model.ThemePreference
import com.sohail.sift.data.model.ThemeSkin
import com.sohail.sift.data.model.TriageDecision
import com.sohail.sift.data.model.UserSettings
import com.sohail.sift.domain.AlbumSanitizer
import com.sohail.sift.domain.BackupCodec
import com.sohail.sift.domain.CleanupCategory
import com.sohail.sift.domain.CleanupMode
import com.sohail.sift.domain.CleanupPlan
import com.sohail.sift.domain.CleanupPlanner
import com.sohail.sift.domain.CleanupRequest
import com.sohail.sift.domain.CleanupSimulationOption
import com.sohail.sift.domain.CleanupSimulator
import com.sohail.sift.domain.ClutterRadar
import com.sohail.sift.domain.DeletionGuard
import com.sohail.sift.domain.DeletionGuardResult
import com.sohail.sift.domain.DestructiveMode
import com.sohail.sift.domain.InspectionCoverage
import com.sohail.sift.domain.ExactDuplicateFinder
import com.sohail.sift.domain.ExactDigest
import com.sohail.sift.domain.Formatters
import com.sohail.sift.domain.GallerySearchEngine
import com.sohail.sift.domain.GallerySnapshotRecord
import com.sohail.sift.domain.GalleryTimeMachine
import com.sohail.sift.domain.GalleryWrapped
import com.sohail.sift.domain.GalleryWrappedRecap
import com.sohail.sift.domain.PreferenceModel
import com.sohail.sift.domain.PreferenceProfile
import com.sohail.sift.domain.PrivacyInspector
import com.sohail.sift.domain.PrivacyReport
import com.sohail.sift.domain.PrivacySignals
import com.sohail.sift.domain.ProtectionEngine
import com.sohail.sift.domain.RadarReport
import com.sohail.sift.domain.RemovalLedgerEntry
import com.sohail.sift.domain.RemovalOutcome
import com.sohail.sift.domain.RetentionRequirement
import com.sohail.sift.domain.StorageAccountingRules
import com.sohail.sift.domain.StorageAccountingSummary
import com.sohail.sift.domain.SavedCleanupPlan
import com.sohail.sift.domain.SavedCleanupPlans
import com.sohail.sift.domain.ScreenshotFacts
import com.sohail.sift.domain.ScreenshotInboxClassifier
import com.sohail.sift.domain.ScreenshotInboxEntry
import com.sohail.sift.domain.SearchQueryParser
import com.sohail.sift.domain.SmartCollection
import com.sohail.sift.domain.StreakStatsCalculator
import com.sohail.sift.domain.TimeMachineReport
import com.sohail.sift.domain.TriageSessionEngine
import com.sohail.sift.domain.TriageTransition
import com.sohail.sift.domain.WeeklyActivityStats
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.util.Locale
import kotlin.random.Random

enum class SiftTab {
    MISSIONS,
    BIN,
    VAULT
}

private data class AlbumUndoState(
    val previousDecisions: Map<Long, TriageDecision?>,
    val createdIds: Set<Long>,
    val createdUris: List<String>,
    val pushedDeckAction: Boolean,
    val savedAlbumName: String? = null,
    val previousAlbumCover: String? = null
)

private data class BatchUndoState(
    val previousDecisions: Map<Long, TriageDecision?>
)

private const val MISSION_AUTOPILOT_REVIEW = "mission_autopilot_review"
private const val MISSION_SEARCH_RESULTS = "mission_search_results"
private const val MAX_SMART_COLLECTIONS = 25

private data class DerivedGallerySnapshot(
    val cleanupPlan: CleanupPlan,
    val similarClusters: List<SimilarCluster>,
    val activeSimilarClusters: List<SimilarCluster>,
    val missions: List<CleanupMission>,
    val monthSummaries: List<MonthSummary>,
    val folderSummaries: List<FolderSummary>,
    val storageBreakdown: StorageBreakdown,
    val stagedBinItems: List<MediaItem>,
    val stagedBinBytes: Long,
    val favoriteItems: List<MediaItem>,
    val screenshotInbox: List<ScreenshotInboxEntry>,
    val simulatorOptions: List<CleanupSimulationOption>,
    val timeMachine: TimeMachineReport,
    val radarReport: RadarReport,
    val wrappedRecap: GalleryWrappedRecap,
    val totalPhotosCount: Int,
    val totalUnsortedCount: Int,
    val totalKeptCount: Int,
    val totalMaybeCount: Int
)

data class SiftUiState(
    val accessLevel: MediaAccessLevel = MediaAccessLevel.NONE,
    val isLoadingGallery: Boolean = false,
    val isAnalyzing: Boolean = false,
    val analysisProcessed: Int = 0,
    val analysisTotal: Int = 0,
    val allMedia: List<MediaItem> = emptyList(),
    val phoneTrashMedia: List<MediaItem> = emptyList(),
    val decisions: Map<Long, TriageDecision> = emptyMap(),
    val insights: Map<Long, MediaInsight> = emptyMap(),
    val similarClusters: List<SimilarCluster> = emptyList(),
    val activeSimilarClusters: List<SimilarCluster> = emptyList(),
    val missions: List<CleanupMission> = emptyList(),
    val monthSummaries: List<MonthSummary> = emptyList(),
    val folderSummaries: List<FolderSummary> = emptyList(),
    val storageBreakdown: StorageBreakdown = StorageBreakdown(),
    val stagedBinItems: List<MediaItem> = emptyList(),
    val stagedBinBytes: Long = 0L,
    val favoriteItems: List<MediaItem> = emptyList(),
    val totalPhotosCount: Int = 0,
    val totalUnsortedCount: Int = 0,
    val totalKeptCount: Int = 0,
    val totalMaybeCount: Int = 0,
    /** Legacy total kept only for old tests. Not shown as freed space in the UI. */
    val totalCommittedReclaimedBytes: Long = 0L,
    val removalLedger: List<RemovalLedgerEntry> = emptyList(),
    val storageAccounting: StorageAccountingSummary = StorageAccountingSummary(),
    val hasLoadedSettings: Boolean = false,
    val protectedIds: Set<Long> = emptySet(),
    val digests: Map<Long, ExactDigest> = emptyMap(),
    val screenshotFacts: Map<Long, ScreenshotFacts> = emptyMap(),
    val screenshotInbox: List<ScreenshotInboxEntry> = emptyList(),
    val isScreenshotInboxOpen: Boolean = false,
    val isSearchOpen: Boolean = false,
    val searchQueryText: String = "",
    val searchResults: List<MediaItem> = emptyList(),
    val searchChips: List<String> = emptyList(),
    val searchIsCheckingCamera: Boolean = false,
    val smartCollections: List<SmartCollection> = emptyList(),
    val smartCollectionCounts: Map<Long, Int> = emptyMap(),
    val simulatorOptions: List<CleanupSimulationOption> = emptyList(),
    val timeMachine: TimeMachineReport = TimeMachineReport(),
    val radarReport: RadarReport = RadarReport(),
    val wrappedRecap: GalleryWrappedRecap = GalleryWrappedRecap(),
    val preferenceProfile: PreferenceProfile = PreferenceProfile(),
    val preferenceSummary: String = PreferenceModel.summary(PreferenceProfile()),
    val selectedDetailPrivacy: PrivacyReport? = null,
    val pendingSharePrivacy: PrivacyReport? = null,
    val isTimeMachineOpen: Boolean = false,
    val isWrappedOpen: Boolean = false,
    val savedPlans: List<SavedCleanupPlan> = emptyList(),
    val cleanupPlan: CleanupPlan = CleanupPlan(),
    val isAutopilotOpen: Boolean = false,
    val autopilotTargetBytes: Long = SiftViewModel.AUTOPILOT_ONE_GB,
    val autopilotMode: CleanupMode = CleanupMode.BALANCED,
    val autopilotExcluded: Set<CleanupCategory> = emptySet(),
    val activeMission: CleanupMission? = null,
    val deckFilter: DeckFilter = DeckFilter(),
    val isGridModeInDeck: Boolean = false,
    val sessionEngine: TriageSessionEngine = TriageSessionEngine(emptyList()),
    val selectedTab: SiftTab = SiftTab.MISSIONS,
    val isSwipeDeckOpen: Boolean = false,
    val isSimilarCompareOpen: Boolean = false,
    val selectedDetailItem: MediaItem? = null,
    val selectedDetailExif: MediaExifDetails? = null,
    val isSettingsOpen: Boolean = false,
    val settings: UserSettings = UserSettings(),
    val albumPickerTargetItems: List<MediaItem> = emptyList(),
    val isSavingToAlbum: Boolean = false,
    val weeklyStats: WeeklyActivityStats = WeeklyActivityStats(),
    val pendingShareItem: MediaItem? = null,
    val pendingShareExif: MediaExifDetails? = null,
    val pendingTrashBatch: PendingTrashBatch? = null,
    val deckCardResetNonce: Int = 0,
    val bannerMessage: String? = null,
    val bannerActionLabel: String? = null,
    val bannerNonce: Int = 0
)

sealed interface SiftUiEffect {
    data class LaunchIntentSender(val intentSender: IntentSender) : SiftUiEffect
}

class SiftViewModel(
    private val galleryDataSource: GalleryDataSource,
    private val triageStore: TriageStore,
    private val settingsRepository: SettingsRepository,
    private val trashCoordinator: TrashCoordinator,
    private val mediaAnalyzer: MediaAnalyzer,
    private val widgetSync: WidgetSync = NoOpWidgetSync,
    private val pendingTrashStore: PendingTrashStore? = null,
    private val nowProvider: () -> Long = { System.currentTimeMillis() },
    private val zoneId: ZoneId = ZoneId.systemDefault(),
    private val computeDispatcher: CoroutineDispatcher = Dispatchers.Default
) : ViewModel() {

    private val _uiState = MutableStateFlow(SiftUiState())
    val uiState: StateFlow<SiftUiState> = _uiState.asStateFlow()

    private val _effects = MutableSharedFlow<SiftUiEffect>(extraBufferCapacity = 4)
    val effects: SharedFlow<SiftUiEffect> = _effects.asSharedFlow()

    private var analysisJob: Job? = null
    private var refreshJob: Job? = null
    private var refreshGeneration: Int = 0
    private var recomputeJob: Job? = null
    private var recomputeToken: Int = 0
    private var trashOperationInFlight: Boolean = false
    private var pendingRetentionRequirements: Map<Long, RetentionRequirement> = emptyMap()
    private var launchDeckJob: Job? = null
    private var searchJob: Job? = null
    private var searchDeckIds: Set<Long>? = null
    private val cameraNames = HashMap<Long, String>()
    private val cameraCheckedIds = HashSet<Long>()
    private var pendingQuickSprintLaunch: Boolean = false
    private var mediaById: Map<Long, MediaItem> = emptyMap()
    private var autopilotDeckIds: Set<Long>? = null
    @Volatile
    private var protectedIds: Set<Long> = emptySet()
    @Volatile
    private var preferenceProfile: PreferenceProfile = PreferenceProfile()
    @Volatile
    private var gallerySnapshots: List<GallerySnapshotRecord> = emptyList()
    @Volatile
    private var autopilotTargetBytes: Long = AUTOPILOT_ONE_GB
    @Volatile
    private var autopilotMode: CleanupMode = CleanupMode.BALANCED
    @Volatile
    private var autopilotExcluded: Set<CleanupCategory> = emptySet()
    private var lastAlbumUndo: AlbumUndoState? = null
    private var lastBatchUndo: BatchUndoState? = null
    private var lastRefreshRequestMs: Long = 0L

    private fun clearPendingUndo() {
        lastAlbumUndo = null
        lastBatchUndo = null
    }

    init {
        viewModelScope.launch {
            settingsRepository.settingsFlow.collect { settings ->
                val previous = _uiState.value.settings
                val wasLocked = previous.appLockEnabled
                _uiState.update { it.copy(settings = settings, hasLoadedSettings = true) }
                if (wasLocked != settings.appLockEnabled) {
                    publishWidgetUpdate(_uiState.value)
                }
                val preferencesChanged =
                    previous.preferenceLearningEnabled != settings.preferenceLearningEnabled ||
                        previous.preferenceResetAtMs != settings.preferenceResetAtMs
                val radarChanged =
                    previous.radarEnabled != settings.radarEnabled ||
                        previous.radarBaselineAtMs != settings.radarBaselineAtMs
                if (preferencesChanged) {
                    loadPreferenceProfile(_uiState.value)
                }
                if (preferencesChanged || radarChanged) {
                    scheduleBackgroundRecompute()
                }
            }
        }
    }

    fun onAccessLevelUpdated(level: MediaAccessLevel) {
        val previous = _uiState.value.accessLevel
        _uiState.update { it.copy(accessLevel = level) }
        val now = nowProvider()
        // Reload on first grant, access change, and when returning after a pause (external edits).
        val dueForRefresh = level != previous ||
            _uiState.value.allMedia.isEmpty() ||
            now - lastRefreshRequestMs > 1_500L
        if (level != MediaAccessLevel.NONE && dueForRefresh) {
            lastRefreshRequestMs = now
            refreshLibrary()
        }
    }

    fun refreshLibrary() {
        if (_uiState.value.accessLevel == MediaAccessLevel.NONE) return
        val generation = ++refreshGeneration
        refreshJob?.cancel()
        refreshJob = viewModelScope.launch {
            _uiState.update { it.copy(isLoadingGallery = true) }
            try {
                val media = galleryDataSource.loadGalleryMedia()
                if (generation != refreshGeneration) return@launch
                val loadIncomplete = galleryDataSource.lastLoadWasIncomplete()
                val access = _uiState.value.accessLevel
                // Only a complete FULL load can prune caches, clear committed history or record a snapshot.
                val fullReliable = access == MediaAccessLevel.FULL && !loadIncomplete
                cameraNames.clear()
                cameraCheckedIds.clear()
                val rawDecisions = triageStore.getAllDecisions()
                // Only show items Sift itself committed to Phone Trash.
                val phoneTrash = runCatching { galleryDataSource.loadPhoneTrashMedia() }
                    .getOrDefault(emptyList())
                    .filter { rawDecisions[it.id] == TriageDecision.COMMITTED_TRASH }
                // If a previously trashed item is back in the gallery (restored outside Sift),
                // clear its stale COMMITTED_TRASH decision. Only trust this on a complete load.
                val galleryIds = media.mapTo(HashSet(media.size)) { it.id }
                val restoredOutsideIds = if (fullReliable) {
                    rawDecisions.filter { (id, decision) ->
                        decision == TriageDecision.COMMITTED_TRASH && id in galleryIds
                    }.keys
                } else {
                    emptySet()
                }
                if (restoredOutsideIds.isNotEmpty()) {
                    for (id in restoredOutsideIds) {
                        triageStore.removeDecision(id)
                    }
                }
                val storedDecisions = if (restoredOutsideIds.isEmpty()) {
                    rawDecisions
                } else {
                    rawDecisions - restoredOutsideIds
                }
                val pruneStale = fullReliable
                if (pruneStale) {
                    triageStore.pruneInsights(galleryIds)
                    triageStore.pruneDigests(galleryIds)
                    triageStore.pruneScreenshotFacts(galleryIds)
                }
                val mediaMap = withContext(computeDispatcher) { media.associateBy { it.id } }
                // Cached rows must match the current file identity. A reused media id with a new
                // date/size is a different file and must not reuse old insight, digest or facts.
                val rawInsights = triageStore.getAllInsights()
                val storedInsights = rawInsights.filter { (id, insight) ->
                    val item = mediaMap[id]
                    when {
                        item != null -> insight.dateModifiedSec == item.dateModifiedSec
                        pruneStale -> false
                        else -> true
                    }
                }
                val rawDigests = triageStore.getAllDigests()
                val storedDigests = rawDigests.filter { (id, digest) ->
                    val item = mediaMap[id]
                    when {
                        item != null -> digest.matches(item)
                        pruneStale -> false
                        else -> true
                    }
                }
                val rawFacts = triageStore.getScreenshotFacts()
                val storedFacts = rawFacts.filter { (id, _) ->
                    val item = mediaMap[id]
                    when {
                        item != null -> {
                            val insight = storedInsights[id]
                            insight == null || insight.dateModifiedSec == item.dateModifiedSec
                        }
                        pruneStale -> false
                        else -> true
                    }
                }
                val storedSavedPlans = triageStore.getSavedPlans()
                val storedProtectedIds = triageStore.getProtectedIds()
                protectedIds = storedProtectedIds
                val committedBytes = triageStore.getTotalCommittedReclaimedBytes()
                val ledger = runCatching { triageStore.getRemovalLedger() }.getOrDefault(emptyList())
                val weekly = reloadWeeklyStats()
                val storedSnapshots = triageStore.getGallerySnapshots()
                if (fullReliable) {
                    val snapshotNowMs = nowProvider()
                    val activeForSnapshot = media.filter {
                        storedDecisions[it.id] != TriageDecision.COMMITTED_TRASH
                    }
                    val monthRecord = GallerySnapshotRecord(
                        monthKey = Formatters.formatMonthKey(snapshotNowMs, zoneId),
                        totalCount = activeForSnapshot.size,
                        totalBytes = activeForSnapshot.sumOf { it.sizeBytes },
                        unsortedCount = activeForSnapshot.count { storedDecisions[it.id] == null },
                        recordedAtMs = snapshotNowMs
                    )
                    if (!GalleryTimeMachine.hasSameSnapshot(storedSnapshots, monthRecord)) {
                        runCatching { triageStore.upsertGallerySnapshot(monthRecord) }
                    }
                    gallerySnapshots = GalleryTimeMachine.mergeSnapshot(storedSnapshots, monthRecord)
                } else {
                    gallerySnapshots = storedSnapshots
                }

                mediaById = mediaMap
                if (_uiState.value.settings.preferenceLearningEnabled) {
                    loadPreferenceProfile(_uiState.value, storedInsights)
                } else {
                    preferenceProfile = PreferenceProfile()
                    _uiState.update {
                        it.copy(
                            preferenceProfile = PreferenceProfile(),
                            preferenceSummary = PreferenceModel.summary(PreferenceProfile())
                        )
                    }
                }
                val snapshot = withContext(computeDispatcher) {
                    computeDerivedSnapshot(media, storedDecisions, storedInsights, storedDigests, storedFacts, weekly)
                }
                if (generation != refreshGeneration) return@launch

                _uiState.update { state ->
                    applySnapshot(
                        state.copy(
                            isLoadingGallery = false,
                            allMedia = media,
                            phoneTrashMedia = phoneTrash,
                            decisions = storedDecisions,
                            insights = storedInsights,
                            digests = storedDigests,
                            screenshotFacts = storedFacts,
                            savedPlans = storedSavedPlans,
                            protectedIds = storedProtectedIds,
                            weeklyStats = weekly,
                            removalLedger = ledger,
                            totalCommittedReclaimedBytes = committedBytes
                        ),
                        snapshot
                    )
                }
                val loadError = galleryDataSource.consumeLastLoadError()
                if (loadError != null) {
                    showBanner(loadError)
                } else if (loadIncomplete) {
                    showBanner("Only part of the gallery could be read. Nothing was pruned.")
                }
                publishWidgetUpdate(_uiState.value)
                refreshSmartCollectionsState()
                if (_uiState.value.isSearchOpen) runSearch(_uiState.value.searchQueryText)
                consumePendingWidgetQuickSprint()
                startBackgroundAnalysis(media, storedInsights, storedDigests, storedFacts)
            } catch (cancel: kotlinx.coroutines.CancellationException) {
                throw cancel
            } catch (_: Throwable) {
                _uiState.update { it.copy(isLoadingGallery = false) }
                showBanner("Couldn't refresh gallery. Check storage access and try again.")
            }
        }
    }

    fun requestQuickSprintLaunch() {
        pendingQuickSprintLaunch = true
        consumePendingWidgetQuickSprint()
    }

    private fun consumePendingWidgetQuickSprint() {
        if (!pendingQuickSprintLaunch) return
        val state = _uiState.value
        if (state.accessLevel == MediaAccessLevel.NONE || state.isLoadingGallery || state.allMedia.isEmpty()) {
            return
        }
        val target = state.missions.firstOrNull { it.type == MissionType.QUICK_SPRINT && it.itemCount > 0 }
            ?: state.missions.firstOrNull { it.type == MissionType.ALL_UNSORTED && it.itemCount > 0 }
        pendingQuickSprintLaunch = false
        if (target != null) {
            openMission(target)
        }
    }

    private fun startBackgroundAnalysis(
        media: List<MediaItem>,
        cachedInsights: Map<Long, MediaInsight>,
        cachedDigests: Map<Long, ExactDigest>,
        cachedFacts: Map<Long, ScreenshotFacts>
    ) {
        analysisJob?.cancel()
        analysisJob = viewModelScope.launch {
            _uiState.update { it.copy(isAnalyzing = true, analysisProcessed = 0, analysisTotal = 0) }
            var lastRecomputeMs = 0L
            var needsRecomputeAfterAnalysis = false

            mediaAnalyzer.analyzeMissing(media, cachedInsights, cachedDigests, cachedFacts).collect { progress ->
                if (progress.total == 0) {
                    _uiState.update { it.copy(isAnalyzing = false) }
                } else {
                    val isDone = progress.processed >= progress.total
                    val stateSnapshot = _uiState.value
                    val mergedInsights = withContext(computeDispatcher) {
                        if (progress.latestBatch.isEmpty()) {
                            stateSnapshot.insights
                        } else {
                            stateSnapshot.insights + progress.latestBatch
                        }
                    }
                    val mergedDigests = withContext(computeDispatcher) {
                        if (progress.latestDigests.isEmpty()) {
                            stateSnapshot.digests
                        } else {
                            stateSnapshot.digests + progress.latestDigests
                        }
                    }
                    val mergedFacts = withContext(computeDispatcher) {
                        if (progress.latestFacts.isEmpty()) {
                            stateSnapshot.screenshotFacts
                        } else {
                            stateSnapshot.screenshotFacts + progress.latestFacts
                        }
                    }

                    val now = nowProvider()
                    val shouldRecompute = isDone ||
                        (!stateSnapshot.isSwipeDeckOpen && (now - lastRecomputeMs >= 1_500L || lastRecomputeMs == 0L))

                    if (shouldRecompute) {
                        lastRecomputeMs = now
                        val derived = withContext(computeDispatcher) {
                            computeDerivedSnapshot(
                                stateSnapshot.allMedia,
                                stateSnapshot.decisions,
                                mergedInsights,
                                mergedDigests,
                                mergedFacts
                            )
                        }
                        var applied = false
                        _uiState.update { state ->
                            val unchanged = state.allMedia === stateSnapshot.allMedia &&
                                state.decisions === stateSnapshot.decisions
                            if (unchanged) {
                                applied = true
                                applySnapshot(
                                    state.copy(
                                        isAnalyzing = !isDone,
                                        analysisProcessed = progress.processed,
                                        analysisTotal = progress.total,
                                        insights = mergedInsights,
                                        digests = mergedDigests,
                                        screenshotFacts = mergedFacts
                                    ),
                                    derived
                                )
                            } else {
                                state.copy(
                                    isAnalyzing = !isDone,
                                    analysisProcessed = progress.processed,
                                    analysisTotal = progress.total,
                                    insights = mergedInsights,
                                    digests = mergedDigests,
                                    screenshotFacts = mergedFacts
                                )
                            }
                        }
                        if (!applied) needsRecomputeAfterAnalysis = true
                    } else {
                        _uiState.update { state ->
                            state.copy(
                                isAnalyzing = !isDone,
                                analysisProcessed = progress.processed,
                                analysisTotal = progress.total,
                                insights = mergedInsights,
                                digests = mergedDigests,
                                screenshotFacts = mergedFacts
                            )
                        }
                    }
                }
            }
            _uiState.update { it.copy(isAnalyzing = false) }
            if (needsRecomputeAfterAnalysis) scheduleBackgroundRecompute()
        }
    }

    fun selectTab(tab: SiftTab) {
        _uiState.update { it.copy(selectedTab = tab) }
        scheduleBackgroundRecompute()
    }

    fun openMission(mission: CleanupMission) {
        if (mission.itemCount <= 0) {
            showBanner("Nothing left to clean in ${mission.title}!")
            return
        }
        if (mission.type == MissionType.SIMILAR_SHOTS && _uiState.value.activeSimilarClusters.isNotEmpty()) {
            _uiState.update {
                it.copy(
                    activeMission = mission,
                    isSimilarCompareOpen = true,
                    isSwipeDeckOpen = false
                )
            }
            return
        }
        launchSwipeDeckForMission(mission, filter = DeckFilter())
    }

    fun openMonthBucket(summary: MonthSummary) {
        if (summary.remainingCount <= 0) {
            showBanner("${summary.displayLabel} is already 100% sorted!")
            return
        }
        val mission = CleanupMission(
            id = "month_${summary.monthKey}",
            type = MissionType.MONTH_BUCKET,
            title = summary.displayLabel,
            subtitle = "${summary.remainingCount} items remaining",
            itemCount = summary.remainingCount,
            totalBytes = summary.remainingBytes,
            qualifier = summary.monthKey
        )
        launchSwipeDeckForMission(mission, filter = DeckFilter())
    }

    fun openFolderBucket(summary: FolderSummary) {
        val mission = CleanupMission(
            id = "folder_${summary.bucketName}",
            type = MissionType.FOLDER_BUCKET,
            title = summary.bucketName,
            subtitle = "${summary.remainingCount} items remaining",
            itemCount = summary.remainingCount,
            totalBytes = summary.remainingBytes,
            qualifier = summary.bucketName
        )
        launchSwipeDeckForMission(mission, filter = DeckFilter())
    }

    fun switchSimilarToSwipeDeck() {
        val state = _uiState.value
        val mission = state.activeMission ?: state.missions.firstOrNull { it.type == MissionType.SIMILAR_SHOTS }
            ?: return
        launchSwipeDeckForMission(mission, filter = DeckFilter())
    }

    fun updateDeckFilter(filter: DeckFilter) {
        if (_uiState.value.isSavingToAlbum) return
        val mission = _uiState.value.activeMission ?: return
        _uiState.update { it.copy(deckFilter = filter) }
        launchSwipeDeckForMission(mission, filter = filter, notifyEmptyWithoutClosing = true)
    }

    fun toggleDeckGridMode() {
        _uiState.update { it.copy(isGridModeInDeck = !it.isGridModeInDeck) }
    }

    private fun launchSwipeDeckForMission(
        mission: CleanupMission,
        filter: DeckFilter = _uiState.value.deckFilter,
        notifyEmptyWithoutClosing: Boolean = false
    ) {
        clearPendingUndo()
        launchDeckJob?.cancel()
        launchDeckJob = viewModelScope.launch {
            val state = _uiState.value
            val deck = withContext(computeDispatcher) {
                val baseDeck = when (mission.type) {
                    MissionType.AUTOPILOT_PLAN -> {
                        val plannedIds = autopilotDeckIds.orEmpty()
                        state.allMedia.filter { item ->
                            item.id in plannedIds &&
                                state.decisions[item.id] == null &&
                                !ProtectionEngine.isHardProtected(item, protectedIds, state.settings.protectedFolders)
                        }
                    }
                    MissionType.SEARCH_RESULTS -> {
                        val searchIds = searchDeckIds.orEmpty()
                        state.allMedia.filter { item ->
                            item.id in searchIds && state.decisions[item.id] != TriageDecision.COMMITTED_TRASH
                        }
                    }
                    else -> MissionClassifier.filterItemsForMission(
                        mission = mission,
                        items = state.allMedia,
                        insights = state.insights,
                        decisions = state.decisions,
                        similarClusters = state.similarClusters,
                        nowMs = nowProvider(),
                        zoneId = zoneId,
                        preferenceProfile = if (state.settings.preferenceLearningEnabled) preferenceProfile else null,
                        protectedIds = protectedIds,
                        protectedFolders = state.settings.protectedFolders
                    )
                }
                MissionClassifier.applyDeckFilter(baseDeck, filter)
            }
            if (deck.isEmpty()) {
                if (notifyEmptyWithoutClosing) {
                    _uiState.update {
                        it.copy(
                            activeMission = mission,
                            deckFilter = filter,
                            sessionEngine = TriageSessionEngine(
                                deck = emptyList(),
                                currentIndex = 0,
                                decisions = it.decisions,
                                undoStack = emptyList()
                            )
                        )
                    }
                } else {
                    showBanner("All caught up in ${mission.title}!")
                }
                return@launch
            }
            _uiState.update {
                it.copy(
                    activeMission = mission,
                    deckFilter = filter,
                    isGridModeInDeck = false,
                    sessionEngine = TriageSessionEngine(
                        deck = deck,
                        currentIndex = 0,
                        decisions = it.decisions,
                        undoStack = emptyList()
                    ),
                    isSimilarCompareOpen = false,
                    isSwipeDeckOpen = true
                )
            }
        }
    }

    fun closeFocusedStudio() {
        clearPendingUndo()
        autopilotDeckIds = null
        searchDeckIds = null
        _uiState.update {
            it.copy(
                isSwipeDeckOpen = false,
                isSimilarCompareOpen = false,
                isGridModeInDeck = false
            )
        }
        scheduleBackgroundRecompute()
    }

    fun openBinFromDeck() {
        clearPendingUndo()
        autopilotDeckIds = null
        searchDeckIds = null
        _uiState.update {
            it.copy(
                isSwipeDeckOpen = false,
                isSimilarCompareOpen = false,
                isGridModeInDeck = false,
                selectedTab = SiftTab.BIN
            )
        }
        scheduleBackgroundRecompute()
    }

    fun swipeCurrent(decision: TriageDecision) {
        val currentState = _uiState.value
        // Deck input is frozen while an album copy is being written so no swipe races the save result.
        if (currentState.isSavingToAlbum) return
        val activeItem = currentState.sessionEngine.currentItem ?: return
        clearPendingUndo()
        val previousDecision = currentState.decisions[activeItem.id]
        val now = nowProvider()
        val transition = currentState.sessionEngine.swipeCurrent(decision, now)

        _uiState.update { state ->
            applyIncrementalDecisionChange(
                state = state.copy(
                    sessionEngine = transition.nextState,
                    decisions = transition.nextState.decisions
                ),
                item = activeItem,
                previousDecision = previousDecision,
                newDecision = decision
            )
        }

        viewModelScope.launch {
            triageStore.upsertDecision(
                mediaId = activeItem.id,
                decision = decision,
                sizeBytes = activeItem.sizeBytes,
                timestampMs = now
            )
            refreshWeeklyStatsAndWidget()
        }
        val message = when (decision) {
            TriageDecision.STAGED_BIN -> "Moved to Bin"
            TriageDecision.KEPT -> "Kept"
            TriageDecision.FAVORITE -> "Starred"
            TriageDecision.MAYBE -> "Saved for Later"
            TriageDecision.COMMITTED_TRASH -> "Moved to Bin"
        }
        showBanner(message, actionLabel = "Undo")
    }

    fun batchBinFromDeck(selectedIds: Set<Long>) {
        if (selectedIds.isEmpty()) return
        if (_uiState.value.isSavingToAlbum) return
        clearPendingUndo()
        val currentState = _uiState.value
        val now = nowProvider()
        val transition = currentState.sessionEngine.batchSetDecision(
            mediaIds = selectedIds,
            decision = TriageDecision.STAGED_BIN,
            nowMs = now
        )
        if (transition.changedDeltas.isEmpty()) return

        _uiState.update { state ->
            var nextState = state.copy(
                sessionEngine = transition.nextState,
                decisions = transition.nextState.decisions,
                isGridModeInDeck = false
            )
            for (delta in transition.changedDeltas) {
                val item = mediaById[delta.mediaId] ?: nextState.allMedia.firstOrNull { it.id == delta.mediaId }
                if (item != null) {
                    nextState = applyIncrementalDecisionChange(
                        state = nextState,
                        item = item,
                        previousDecision = delta.previousDecision,
                        newDecision = delta.newDecision
                    )
                }
            }
            nextState
        }

        viewModelScope.launch {
            val entries = transition.changedDeltas.map { delta ->
                val size = mediaById[delta.mediaId]?.sizeBytes ?: 0L
                Triple(delta.mediaId, TriageDecision.STAGED_BIN, size)
            }
            triageStore.upsertDecisions(entries, now)
            refreshWeeklyStatsAndWidget()
        }
        showBanner("Moved ${transition.changedDeltas.size} items to Bin", actionLabel = "Undo")
    }

    fun binRemainingFromSameFolder(item: MediaItem) {
        clearPendingUndo()
        val state = _uiState.value
        val matching = state.allMedia.filter {
            it.bucketName == item.bucketName && state.decisions[it.id] == null
        }
        if (matching.isEmpty()) {
            showBanner("No other unsorted items in ${item.bucketName}")
            return
        }
        val matchingIds = matching.mapTo(HashSet(matching.size)) { it.id }
        val now = nowProvider()
        val transition = state.sessionEngine.batchSetDecision(
            mediaIds = matchingIds,
            decision = TriageDecision.STAGED_BIN,
            nowMs = now
        )
        val nextDecisions = transition.nextState.decisions
        _uiState.update { current ->
            var nextState = current.copy(
                sessionEngine = transition.nextState.copy(decisions = nextDecisions),
                decisions = nextDecisions,
                isGridModeInDeck = false
            )
            for (media in matching) {
                nextState = applyIncrementalDecisionChange(
                    state = nextState,
                    item = media,
                    previousDecision = current.decisions[media.id],
                    newDecision = TriageDecision.STAGED_BIN
                )
            }
            nextState
        }
        viewModelScope.launch {
            triageStore.upsertDecisions(
                entries = matching.map { Triple(it.id, TriageDecision.STAGED_BIN, it.sizeBytes) },
                timestampMs = now
            )
            refreshWeeklyStatsAndWidget()
            scheduleBackgroundRecompute()
        }
        lastBatchUndo = BatchUndoState(
            previousDecisions = matching.associate { it.id to state.decisions[it.id] }
        )
        showBanner(
            "Moved ${matching.size} items to Bin",
            actionLabel = "Undo"
        )
    }

    fun undoLastAction() {
        val currentState = _uiState.value
        val albumUndo = lastAlbumUndo
        if (albumUndo != null) {
            lastAlbumUndo = null
            undoAlbumSave(currentState, albumUndo)
            return
        }
        val batchUndo = lastBatchUndo
        if (batchUndo != null) {
            lastBatchUndo = null
            undoBatchAction(currentState, batchUndo)
            return
        }
        undoEngineAction()
    }

    private fun undoBatchAction(currentState: SiftUiState, batchUndo: BatchUndoState) {
        val now = nowProvider()
        val newDecisions = currentState.decisions.toMutableMap()
        for ((id, previous) in batchUndo.previousDecisions) {
            if (previous == null) newDecisions.remove(id) else newDecisions[id] = previous
        }
        viewModelScope.launch {
            for ((id, previous) in batchUndo.previousDecisions) {
                val size = mediaById[id]?.sizeBytes
                    ?: currentState.allMedia.firstOrNull { it.id == id }?.sizeBytes
                    ?: 0L
                triageStore.undoDecision(id, previous, size, now)
            }
            val derived = withContext(computeDispatcher) {
                computeDerivedSnapshot(
                    currentState.allMedia,
                    newDecisions,
                    _uiState.value.insights,
                    _uiState.value.digests,
                    _uiState.value.screenshotFacts
                )
            }
            _uiState.update { state ->
                applySnapshot(
                    state.copy(
                        decisions = newDecisions,
                        sessionEngine = state.sessionEngine.copy(decisions = newDecisions)
                    ),
                    derived
                )
            }
            refreshWeeklyStatsAndWidget()
            showBanner("Undone")
        }
    }

    /** Dedicated deck Undo button action; never consumes an album-save undo. */
    fun undoDeckAction() {
        undoEngineAction()
    }

    private fun undoEngineAction() {
        val currentState = _uiState.value
        if (currentState.isSavingToAlbum) return
        if (currentState.sessionEngine.undoCount == 0) return
        val transition = currentState.sessionEngine.undo()
        val now = nowProvider()

        _uiState.update { state ->
            var nextState = state.copy(
                sessionEngine = transition.nextState,
                decisions = transition.nextState.decisions
            )
            for (delta in transition.changedDeltas) {
                val item = mediaById[delta.mediaId] ?: nextState.allMedia.firstOrNull { it.id == delta.mediaId }
                if (item != null) {
                    nextState = applyIncrementalDecisionChange(
                        state = nextState,
                        item = item,
                        previousDecision = delta.previousDecision,
                        newDecision = delta.newDecision
                    )
                }
            }
            nextState
        }

        viewModelScope.launch {
            for (delta in transition.changedDeltas) {
                val restored = delta.newDecision
                val size = mediaById[delta.mediaId]?.sizeBytes
                    ?: currentState.allMedia.firstOrNull { it.id == delta.mediaId }?.sizeBytes
                    ?: 0L
                triageStore.undoDecision(delta.mediaId, restored, size, now)
            }
            refreshWeeklyStatsAndWidget()
            scheduleBackgroundRecompute()
        }
        showBanner("Undone")
    }

    private fun undoAlbumSave(
        currentState: SiftUiState,
        albumUndo: AlbumUndoState
    ) {
        val now = nowProvider()
        val engine = currentState.sessionEngine
        val transition = if (albumUndo.pushedDeckAction && engine.undoCount > 0) {
            engine.undo()
        } else {
            TriageTransition(engine, emptyList())
        }
        val newDecisions = currentState.decisions.toMutableMap()
        for ((id, previous) in albumUndo.previousDecisions) {
            if (previous == null) newDecisions.remove(id) else newDecisions[id] = previous
        }
        for (id in albumUndo.createdIds) {
            newDecisions.remove(id)
        }
        val nextMedia = currentState.allMedia.filterNot { it.id in albumUndo.createdIds }
        mediaById = nextMedia.associateBy { it.id }

        viewModelScope.launch {
            val deleted = if (albumUndo.createdUris.isNotEmpty()) {
                galleryDataSource.deleteOwnedMedia(albumUndo.createdUris)
            } else {
                0
            }
            val allCopiesDeleted = albumUndo.createdUris.isEmpty() || deleted >= albumUndo.createdUris.size
            if (!allCopiesDeleted) {
                // Copies still exist in the album; keep the saved state and refresh the truth.
                refreshLibrary()
                showBanner("Couldn't remove all saved copies. Gallery refreshed.")
                return@launch
            }
            for ((id, previous) in albumUndo.previousDecisions) {
                val size = nextMedia.firstOrNull { it.id == id }?.sizeBytes
                    ?: currentState.allMedia.firstOrNull { it.id == id }?.sizeBytes
                    ?: 0L
                triageStore.undoDecision(id, previous, size, now)
            }
            albumUndo.createdIds.forEach { triageStore.undoDecision(it, null, 0L, now) }
            if (albumUndo.savedAlbumName != null) {
                settingsRepository.setAlbumCover(albumUndo.savedAlbumName, albumUndo.previousAlbumCover)
            }
            val restoredCovers = currentState.settings.albumLastSavedUris.toMutableMap().apply {
                val album = albumUndo.savedAlbumName
                if (album != null) {
                    val key = album.lowercase(Locale.ROOT)
                    if (albumUndo.previousAlbumCover == null) remove(key)
                    else put(key, albumUndo.previousAlbumCover)
                }
            }
            val snapshot = withContext(computeDispatcher) {
                computeDerivedSnapshot(
                    nextMedia,
                    newDecisions,
                    _uiState.value.insights,
                    _uiState.value.digests,
                    _uiState.value.screenshotFacts
                )
            }
            _uiState.update { state ->
                applySnapshot(
                    state.copy(
                        allMedia = nextMedia,
                        decisions = newDecisions,
                        sessionEngine = transition.nextState.copy(decisions = newDecisions),
                        settings = state.settings.copy(albumLastSavedUris = restoredCovers)
                    ),
                    snapshot
                )
            }
            refreshWeeklyStatsAndWidget()
            showBanner("Undone")
        }
    }

    fun shuffleToRandomCard() {
        if (_uiState.value.isSavingToAlbum) return
        clearPendingUndo()
        val state = _uiState.value
        val engine = state.sessionEngine
        if (engine.deck.isEmpty() || engine.currentIndex >= engine.deck.size) return
        val range = (engine.currentIndex until engine.deck.size).toList()
        if (range.size <= 1) {
            showBanner("Only one card left in this queue")
            return
        }
        val pool = range.filter { it != engine.currentIndex }
        val target = pool[Random.nextInt(pool.size)]
        _uiState.update { it.copy(sessionEngine = it.sessionEngine.jumpToIndex(target)) }
        showBanner("Shuffled to a random photo")
    }

    fun jumpToDeckIndex(index: Int) {
        if (_uiState.value.isSavingToAlbum) return
        clearPendingUndo()
        _uiState.update { state ->
            state.copy(
                sessionEngine = state.sessionEngine.jumpToIndex(index),
                isGridModeInDeck = false
            )
        }
    }

    fun resolveClusterKeepSelected(cluster: SimilarCluster, keepIds: Set<Long>) {
        if (keepIds.isEmpty()) {
            showBanner("Select at least one photo to keep, or swipe them individually.")
            return
        }
        val now = nowProvider()
        clearPendingUndo()
        val currentState = _uiState.value
        val updatedEngine = currentState.sessionEngine.keepBestAndBinClusterRest(
            cluster = cluster,
            keepIds = keepIds,
            nowMs = now
        )
        val mergedDecisions = currentState.decisions.toMutableMap().apply {
            for (item in cluster.items) {
                put(item.id, if (item.id in keepIds) TriageDecision.KEPT else TriageDecision.STAGED_BIN)
            }
        }

        _uiState.update { state ->
            state.copy(
                decisions = mergedDecisions,
                sessionEngine = updatedEngine.copy(decisions = mergedDecisions)
            )
        }
        scheduleBackgroundRecompute()

        viewModelScope.launch {
            val entries = cluster.items.map { item ->
                val dec = if (item.id in keepIds) TriageDecision.KEPT else TriageDecision.STAGED_BIN
                Triple(item.id, dec, item.sizeBytes)
            }
            triageStore.upsertDecisions(entries, now)
            refreshWeeklyStatsAndWidget()
        }

        val binnedCount = cluster.items.count { it.id !in keepIds }
        showBanner("Kept ${keepIds.size} best · staged $binnedCount to Bin", actionLabel = "Undo")
    }

    fun restoreItemFromBin(mediaId: Long) {
        clearPendingUndo()
        val currentState = _uiState.value
        val item = mediaById[mediaId] ?: currentState.allMedia.firstOrNull { it.id == mediaId } ?: return
        val previousDecision = currentState.decisions[mediaId]
        val now = nowProvider()
        val nextDecisions = currentState.decisions.toMutableMap().apply {
            put(mediaId, TriageDecision.KEPT)
        }
        _uiState.update { state ->
            applyIncrementalDecisionChange(
                state = state.copy(
                    decisions = nextDecisions,
                    sessionEngine = state.sessionEngine.restoreFromBin(mediaId).copy(decisions = nextDecisions)
                ),
                item = item,
                previousDecision = previousDecision,
                newDecision = TriageDecision.KEPT
            )
        }
        scheduleBackgroundRecompute()

        viewModelScope.launch {
            triageStore.upsertDecision(mediaId, TriageDecision.KEPT, item.sizeBytes, now)
            refreshWeeklyStatsAndWidget()
        }
        showBanner("Restored ${item.displayName}")
    }

    fun restoreAllFromBin() {
        clearPendingUndo()
        val staged = _uiState.value.stagedBinItems
        if (staged.isEmpty()) return
        val now = nowProvider()
        val nextDecisions = _uiState.value.decisions.toMutableMap()
        staged.forEach { nextDecisions[it.id] = TriageDecision.KEPT }

        _uiState.update { state ->
            state.copy(
                decisions = nextDecisions,
                sessionEngine = state.sessionEngine.restoreAllFromBin().copy(decisions = nextDecisions),
                stagedBinItems = emptyList(),
                stagedBinBytes = 0L,
                totalKeptCount = state.totalKeptCount + staged.size
            )
        }
        scheduleBackgroundRecompute()

        viewModelScope.launch {
            triageStore.upsertDecisions(
                entries = staged.map { Triple(it.id, TriageDecision.KEPT, it.sizeBytes) },
                timestampMs = now
            )
            refreshWeeklyStatsAndWidget()
        }
        lastBatchUndo = BatchUndoState(
            previousDecisions = staged.associate { it.id to TriageDecision.STAGED_BIN }
        )
        showBanner("Restored ${staged.size} items safely", actionLabel = "Undo")
    }

    fun removeFromFavorites(mediaId: Long) {
        clearPendingUndo()
        val item = mediaById[mediaId] ?: _uiState.value.allMedia.firstOrNull { it.id == mediaId } ?: return
        val now = nowProvider()
        val nextDecisions = _uiState.value.decisions.toMutableMap().apply {
            put(mediaId, TriageDecision.KEPT)
        }
        _uiState.update { state ->
            state.copy(
                decisions = nextDecisions,
                sessionEngine = state.sessionEngine.copy(decisions = nextDecisions),
                favoriteItems = state.favoriteItems.filterNot { it.id == mediaId }
            )
        }
        scheduleBackgroundRecompute()

        viewModelScope.launch {
            triageStore.upsertDecision(mediaId, TriageDecision.KEPT, item.sizeBytes, now)
            refreshWeeklyStatsAndWidget()
        }
    }

    fun commitStagedItemsToPhoneTrash(selectedIds: Set<Long>? = null, permanent: Boolean = false) {
        if (trashOperationInFlight) {
            showBanner("Another trash or delete request is still open.")
            return
        }
        val stateSnapshot = _uiState.value
        val staged = stateSnapshot.stagedBinItems
        val targets = if (selectedIds == null) staged else staged.filter { it.id in selectedIds }
        if (targets.isEmpty()) return

        val mode = if (permanent) DestructiveMode.PERMANENT_DELETE else DestructiveMode.MOVE_TO_PHONE_TRASH
        trashOperationInFlight = true
        viewModelScope.launch {
            var batchSaved = false
            try {
                val freshGallery = loadFreshGalleryOrNull()
                val freshDecisions = runCatching { triageStore.getAllDecisions() }.getOrNull()
                val storedProtected = runCatching { triageStore.getProtectedIds() }.getOrNull()
                if (storedProtected == null) {
                    trashOperationInFlight = false
                    showBanner("Could not confirm protection state. Nothing was moved.")
                    return@launch
                }
                val protectedNow = protectedIds + storedProtected
                val foldersNow = _uiState.value.settings.protectedFolders
                val retentions = collectRetentionRequirements(targets, stateSnapshot, freshGallery)
                // Fresh full SHA-256 checks for verified identical copies; never trust cached hashes here.
                val freshDigests = HashMap<Long, String?>()
                for (requirement in retentions) {
                    if (requirement.verifiedSha256 == null) continue
                    targets.firstOrNull { it.id == requirement.candidateId }?.let { candidate ->
                        freshDigests[requirement.candidateId] = galleryDataSource.readExactDigest(candidate)
                    }
                    freshGallery?.firstOrNull { it.id == requirement.retainedId }?.let { keeper ->
                        freshDigests[requirement.retainedId] = galleryDataSource.readExactDigest(keeper)
                    }
                }
                val verdict = withContext(computeDispatcher) {
                    DeletionGuard.validateBeforeRequest(
                        requestedIds = targets.mapTo(HashSet(targets.size)) { it.id },
                        requestedSnapshots = targets,
                        currentGallery = freshGallery,
                        currentDecisions = freshDecisions,
                        protectedIds = protectedNow,
                        protectedFolders = foldersNow,
                        accessLevel = _uiState.value.accessLevel,
                        mode = mode,
                        retentions = retentions,
                        freshDigests = freshDigests,
                        operationInFlight = false
                    )
                }
                if (verdict is DeletionGuardResult.Rejected) {
                    trashOperationInFlight = false
                    showBanner(verdict.reason)
                    return@launch
                }
                val allowed = (verdict as DeletionGuardResult.Allowed).items
                val allowedIds = allowed.mapTo(HashSet(allowed.size)) { it.id }
                val freeBefore = runCatching { galleryDataSource.readAvailableBytes() }.getOrNull()
                val batch = PendingTrashBatch(
                    mediaIds = allowed.map { it.id },
                    bytesTotal = allowed.sumOf { it.sizeBytes },
                    mode = if (permanent) PendingTrashMode.PERMANENT_DELETE else PendingTrashMode.MOVE_TO_PHONE_TRASH,
                    items = allowed,
                    retentions = retentions.filter { it.candidateId in allowedIds },
                    freeSpaceBeforeBytes = freeBefore
                )
                _uiState.update { it.copy(pendingTrashBatch = batch) }
                savePendingBatch(batch)
                batchSaved = true
                val result = if (permanent) {
                    trashCoordinator.requestPermanentDelete(allowed.map { it.uriString })
                } else {
                    trashCoordinator.requestMoveToTrash(allowed.map { it.uriString })
                }
                handleTrashCoordinatorResult(result)
            } catch (cancel: kotlinx.coroutines.CancellationException) {
                trashOperationInFlight = false
                throw cancel
            } catch (_: Throwable) {
                trashOperationInFlight = false
                if (batchSaved) {
                    _uiState.update { it.copy(pendingTrashBatch = null) }
                    clearPendingBatch()
                }
                showBanner("Safety check could not finish. Nothing was moved.")
            }
        }
    }

    fun restoreFromPhoneTrash(items: List<MediaItem>) {
        if (items.isEmpty()) return
        if (trashOperationInFlight) {
            showBanner("Another trash or delete request is still open.")
            return
        }
        trashOperationInFlight = true
        val batch = PendingTrashBatch(
            mediaIds = items.map { it.id },
            bytesTotal = items.sumOf { it.sizeBytes },
            mode = PendingTrashMode.RESTORE_FROM_PHONE_TRASH,
            items = items
        )
        _uiState.update { it.copy(pendingTrashBatch = batch) }
        viewModelScope.launch {
            try {
                savePendingBatch(batch)
                val result = trashCoordinator.requestRestoreFromPhoneTrash(items.map { it.uriString })
                handleTrashCoordinatorResult(result)
            } catch (cancel: kotlinx.coroutines.CancellationException) {
                trashOperationInFlight = false
                throw cancel
            } catch (_: Throwable) {
                trashOperationInFlight = false
                _uiState.update { it.copy(pendingTrashBatch = null) }
                clearPendingBatch()
                showBanner("Could not start the restore request.")
            }
        }
    }

    private suspend fun handleTrashCoordinatorResult(result: TrashCommitResult) {
        when (result) {
            is TrashCommitResult.RequiresConfirmation -> {
                _effects.emit(SiftUiEffect.LaunchIntentSender(result.intentSender))
            }
            is TrashCommitResult.CompletedImmediately -> {
                onTrashSystemConfirmed(confirmed = true)
            }
            is TrashCommitResult.Error -> {
                trashOperationInFlight = false
                val mode = _uiState.value.pendingTrashBatch?.mode
                _uiState.update { it.copy(pendingTrashBatch = null) }
                clearPendingBatch()
                if (mode == PendingTrashMode.RESTORE_FROM_PHONE_TRASH ||
                    mode == PendingTrashMode.RESTORE_TIMESTAMPS ||
                    mode == PendingTrashMode.PERMANENT_DELETE
                ) {
                    refreshLibrary()
                }
                showBanner(result.message)
            }
        }
    }

    private suspend fun loadFreshGalleryOrNull(): List<MediaItem>? {
        val fresh = runCatching { galleryDataSource.loadGalleryMedia() }.getOrNull() ?: return null
        if (galleryDataSource.lastLoadWasIncomplete()) return null
        return fresh
    }

    private suspend fun savePendingBatch(batch: PendingTrashBatch) {
        val store = pendingTrashStore ?: return
        withContext(Dispatchers.IO) { store.save(batch) }
    }

    private suspend fun clearPendingBatch() {
        val store = pendingTrashStore ?: return
        withContext(Dispatchers.IO) { store.clear() }
    }

    private suspend fun loadPendingBatch(): PendingTrashBatch? {
        val store = pendingTrashStore ?: return null
        return withContext(Dispatchers.IO) { store.load() }
    }

    private suspend fun collectRetentionRequirements(
        targets: List<MediaItem>,
        stateSnapshot: SiftUiState,
        freshGallery: List<MediaItem>?
    ): List<RetentionRequirement> {
        val targetIds = targets.mapTo(HashSet(targets.size)) { it.id }
        val byCandidate = LinkedHashMap<Long, RetentionRequirement>()
        for (candidate in stateSnapshot.cleanupPlan.selectedItems) {
            val keeperId = candidate.retainedMediaId ?: continue
            if (candidate.item.id !in targetIds) continue
            byCandidate[candidate.item.id] = RetentionRequirement(
                candidateId = candidate.item.id,
                retainedId = keeperId,
                verifiedSha256 = if (candidate.category == CleanupCategory.VERIFIED_IDENTICAL) {
                    candidate.verifiedDigest
                } else {
                    null
                },
                retainedSizeBytes = candidate.retainedSizeBytes,
                retainedModifiedSec = candidate.retainedModifiedSec
            )
        }
        for (id in targetIds) {
            pendingRetentionRequirements[id]?.let { requirement ->
                if (requirement.candidateId == id) byCandidate.putIfAbsent(id, requirement)
            }
        }
        val freshById = freshGallery?.associateBy { it.id }.orEmpty()
        for (cluster in stateSnapshot.similarClusters) {
            val keeper = cluster.items.firstOrNull { it.id == cluster.sharpestMediaId }
                ?: cluster.items.maxByOrNull { stateSnapshot.insights[it.id]?.sharpnessScore ?: 0.0 }
                ?: continue
            for (item in cluster.items) {
                if (item.id !in targetIds || item.id == keeper.id) continue
                if (item.id in byCandidate) continue
                val keeperLive = freshById[keeper.id] ?: keeper
                byCandidate[item.id] = RetentionRequirement(
                    candidateId = item.id,
                    retainedId = keeper.id,
                    verifiedSha256 = null,
                    retainedSizeBytes = keeperLive.sizeBytes,
                    retainedModifiedSec = keeperLive.dateModifiedSec
                )
            }
        }
        return byCandidate.values.toList()
    }

    private fun buildRemovalBanner(
        batch: PendingTrashBatch,
        entries: List<RemovalLedgerEntry>,
        observedDelta: Long?,
        mode: DestructiveMode
    ): String {
        val trashed = entries.filter { it.outcome == RemovalOutcome.TRASHED }.sumOf { it.sizeBytes }
        val confirmed = entries.filter { it.outcome == RemovalOutcome.REMOVED_CONFIRMED }.sumOf { it.sizeBytes }
        val unknown = entries.filter { it.outcome == RemovalOutcome.UNKNOWN }.sumOf { it.sizeBytes }
        val stillPresent = entries.filter { it.outcome == RemovalOutcome.STILL_PRESENT }.sumOf { it.sizeBytes }
        val base = if (mode == DestructiveMode.MOVE_TO_PHONE_TRASH) {
            "Moved ${batch.mediaIds.size} items to Phone Trash · " +
                "${Formatters.formatBytes(trashed)} recoverable for 30 days (not freed yet)"
        } else when {
            unknown > 0 ->
                "Delete finished for ${batch.mediaIds.size} items · ${Formatters.formatBytes(unknown)} not verified"
            stillPresent > 0 ->
                "Delete finished · ${Formatters.formatBytes(stillPresent)} still in gallery"
            else ->
                "Deleted ${batch.mediaIds.size} items · ${Formatters.formatBytes(confirmed)} removed (confirmed)"
        }
        return if (mode == DestructiveMode.PERMANENT_DELETE && confirmed > 0L && observedDelta != null) {
            val sign = if (observedDelta >= 0L) "+" else "-"
            "$base · device free space $sign${Formatters.formatBytes(kotlin.math.abs(observedDelta))}"
        } else {
            base
        }
    }

    private suspend fun finalizeDestructiveBatch(batch: PendingTrashBatch, now: Long) {
        val mode = if (batch.mode == PendingTrashMode.PERMANENT_DELETE) {
            DestructiveMode.PERMANENT_DELETE
        } else {
            DestructiveMode.MOVE_TO_PHONE_TRASH
        }
        val freshGallery = loadFreshGalleryOrNull()
        val freshTrash = runCatching { galleryDataSource.loadPhoneTrashMediaOrNull() }.getOrNull()
        val freshDecisions = runCatching { triageStore.getAllDecisions() }.getOrNull()
        val storedProtected = runCatching { triageStore.getProtectedIds() }.getOrNull()
        val access = _uiState.value.accessLevel
        val folders = _uiState.value.settings.protectedFolders
        if (storedProtected == null) {
            clearPendingBatch()
            showBanner("Could not confirm protection state. Nothing was recorded.")
            refreshLibrary()
            return
        }
        val verdict = withContext(computeDispatcher) {
            DeletionGuard.validateAfterConfirmation(
                batchItems = batch.items,
                currentGallery = freshGallery,
                phoneTrash = freshTrash,
                currentDecisions = freshDecisions,
                protectedIds = protectedIds + storedProtected,
                protectedFolders = folders,
                accessLevel = access,
                retentions = batch.retentions,
                mode = mode,
                operationInFlight = false
            )
        }
        if (verdict is DeletionGuardResult.Rejected) {
            clearPendingBatch()
            showBanner(verdict.reason)
            // A partial or unreadable refresh right after rejection would replace the
            // honest verification warning with a generic banner. Keep the warning visible.
            if (freshGallery != null) refreshLibrary()
            return
        }
        val entries = StorageAccountingRules.classifyAfterConfirmation(batch.items, mode, freshGallery, now)
        triageStore.upsertRemovalLedger(entries)
        val decisionEntries = batch.items.map { item ->
            Triple(item.id, TriageDecision.COMMITTED_TRASH, item.sizeBytes)
        }
        triageStore.upsertDecisions(decisionEntries, now)
        val committedTotal = triageStore.getTotalCommittedReclaimedBytes()
        val removedSet = batch.mediaIds.toSet()
        val nextMedia = withContext(computeDispatcher) {
            _uiState.value.allMedia.filterNot { it.id in removedSet }
        }
        mediaById = withContext(computeDispatcher) { nextMedia.associateBy { it.id } }
        val nextDecisions = _uiState.value.decisions.toMutableMap().apply {
            removedSet.forEach { put(it, TriageDecision.COMMITTED_TRASH) }
        }
        val observedBefore = batch.freeSpaceBeforeBytes
        val observedAfter = runCatching { galleryDataSource.readAvailableBytes() }.getOrNull()
        val observedDelta = StorageAccountingRules.observedFreeSpaceDelta(observedBefore, observedAfter)
        val snapshot = withContext(computeDispatcher) {
            computeDerivedSnapshot(
                nextMedia,
                nextDecisions,
                _uiState.value.insights,
                _uiState.value.digests,
                _uiState.value.screenshotFacts
            )
        }
        _uiState.update { state ->
            val mergedLedger = StorageAccountingRules.mergeLedger(state.removalLedger, entries)
            applySnapshot(
                state.copy(
                    allMedia = nextMedia,
                    decisions = nextDecisions,
                    removalLedger = mergedLedger,
                    totalCommittedReclaimedBytes = committedTotal,
                    storageAccounting = state.storageAccounting.copy(
                        observedFreeSpaceDeltaBytes = observedDelta
                    )
                ),
                snapshot
            )
        }
        showBanner(buildRemovalBanner(batch, entries, observedDelta, mode))
                                clearPendingBatch()
        refreshLibrary()
    }

    fun onTrashSystemConfirmed(confirmed: Boolean) {
        viewModelScope.launch {
            val batch = _uiState.value.pendingTrashBatch
                ?: loadPendingBatch()
            if (batch == null) {
                trashOperationInFlight = false
                return@launch
            }
            _uiState.update { it.copy(pendingTrashBatch = null) }

            if (!confirmed) {
                trashOperationInFlight = false
                clearPendingBatch()
                if (batch.mode == PendingTrashMode.PERMANENT_DELETE) {
                    // Legacy delete may have partially removed items before cancel.
                    refreshLibrary()
                    showBanner("Delete cancelled — gallery refreshed")
                } else if (batch.mode != PendingTrashMode.RESTORE_TIMESTAMPS) {
                    showBanner("Cancelled — items stay safely in your Bin")
                }
                return@launch
            }

            val now = nowProvider()
            try {
                if (batch.mode == PendingTrashMode.PERMANENT_DELETE) {
                    val finished = trashCoordinator.finishPermanentDelete(batch.items.map { it.uriString })
                    if (finished is TrashCommitResult.RequiresConfirmation) {
                        _uiState.update { it.copy(pendingTrashBatch = batch) }
                        savePendingBatch(batch)
                        _effects.emit(SiftUiEffect.LaunchIntentSender(finished.intentSender))
                        return@launch
                    }
                    if (finished is TrashCommitResult.Error) {
                        trashOperationInFlight = false
                        clearPendingBatch()
                        showBanner(finished.message)
                        refreshLibrary()
                        return@launch
                    }
                }
                when (batch.mode) {
                    PendingTrashMode.MOVE_TO_PHONE_TRASH,
                    PendingTrashMode.PERMANENT_DELETE -> {
                        try {
                            finalizeDestructiveBatch(batch, now)
                        } finally {
                            trashOperationInFlight = false
                        }
                    }
                    PendingTrashMode.RESTORE_FROM_PHONE_TRASH -> {
                        trashOperationInFlight = false
                        val freshMedia = loadFreshGalleryOrNull()
                        if (freshMedia == null) {
                            clearPendingBatch()
                            showBanner("Couldn't verify restored items. Gallery refreshed.")
                            refreshLibrary()
                            return@launch
                        }
                        val timestampItems = batch.items.map { item ->
                            val byUri = freshMedia.firstOrNull { it.uriString == item.uriString }
                            val fallbackMatches = if (byUri == null) {
                                freshMedia.filter {
                                    it.displayName == item.displayName &&
                                        it.sizeBytes == item.sizeBytes &&
                                        it.bucketName == item.bucketName
                                }
                            } else {
                                emptyList()
                            }
                            // Only use a fallback match when it is unique.
                            val fresh = byUri ?: fallbackMatches.singleOrNull()
                            if (fresh != null) {
                                triageStore.upsertDecision(
                                    fresh.id,
                                    TriageDecision.KEPT,
                                    fresh.sizeBytes,
                                    now
                                )
                            }
                            if (fresh != null && fresh.uriString != item.uriString) {
                                item.copy(
                                    id = fresh.id,
                                    uriString = fresh.uriString,
                                    sizeBytes = fresh.sizeBytes,
                                    displayName = fresh.displayName,
                                    bucketName = fresh.bucketName,
                                    relativePath = fresh.relativePath
                                )
                            } else {
                                item
                            }
                        }
                        val timestampEntries = timestampItems.map { item ->
                            RestoredMediaTimestamp(
                                uriString = item.uriString,
                                dateTakenMs = item.dateTakenMs,
                                dateModifiedSec = item.dateModifiedSec
                            )
                        }
                        val timestampResult = trashCoordinator.applyRestoredTimestamps(timestampEntries)
                        if (timestampResult is TrashCommitResult.RequiresConfirmation) {
                            val timestampBatch = PendingTrashBatch(
                                mediaIds = timestampItems.map { it.id },
                                bytesTotal = batch.bytesTotal,
                                mode = PendingTrashMode.RESTORE_TIMESTAMPS,
                                items = timestampItems
                            )
                            _uiState.update { it.copy(pendingTrashBatch = timestampBatch) }
                            savePendingBatch(timestampBatch)
                            _effects.emit(SiftUiEffect.LaunchIntentSender(timestampResult.intentSender))
                        } else {
                            clearPendingBatch()
                        }
                        showBanner("Restored ${batch.mediaIds.size} items to gallery")
                        refreshLibrary()
                    }
                    PendingTrashMode.RESTORE_TIMESTAMPS -> {
                        trashOperationInFlight = false
                        if (batch.items.isNotEmpty()) {
                            val timestampResult = trashCoordinator.applyRestoredTimestamps(
                                batch.items.map { item ->
                                    RestoredMediaTimestamp(
                                        uriString = item.uriString,
                                        dateTakenMs = item.dateTakenMs,
                                        dateModifiedSec = item.dateModifiedSec
                                    )
                                }
                            )
                            if (timestampResult is TrashCommitResult.RequiresConfirmation) {
                                _uiState.update { it.copy(pendingTrashBatch = batch) }
                                savePendingBatch(batch)
                                _effects.emit(SiftUiEffect.LaunchIntentSender(timestampResult.intentSender))
                                return@launch
                            }
                        }
                        clearPendingBatch()
                        refreshLibrary()
                    }
                }
            } catch (cancel: kotlinx.coroutines.CancellationException) {
                trashOperationInFlight = false
                throw cancel
            } catch (_: Throwable) {
                trashOperationInFlight = false
                clearPendingBatch()
                showBanner("Couldn't finish the trash request. Gallery refreshed.")
                refreshLibrary()
            }
        }
    }

    fun openDetailsFor(item: MediaItem) {
        clearPendingUndo()
        val initialState = _uiState.value
        _uiState.update {
            it.copy(
                selectedDetailItem = item,
                selectedDetailExif = null,
                selectedDetailPrivacy = buildPrivacyReport(initialState, item, null, exifChecked = false)
            )
        }
        viewModelScope.launch {
            val exif = galleryDataSource.readExifDetails(item)
            _uiState.update { state ->
                if (state.selectedDetailItem?.id == item.id) {
                    state.copy(
                        selectedDetailExif = exif,
                        selectedDetailPrivacy = buildPrivacyReport(state, item, exif, exifChecked = true)
                    )
                } else {
                    state
                }
            }
        }
    }

    fun closeDetails() {
        _uiState.update {
            it.copy(selectedDetailItem = null, selectedDetailExif = null, selectedDetailPrivacy = null)
        }
    }

    /** Explainable privacy check from stored local signals. Never reads pixels or video tags. */
    private fun buildPrivacyReport(
        state: SiftUiState,
        item: MediaItem,
        exif: MediaExifDetails?,
        exifChecked: Boolean
    ): PrivacyReport {
        val facts = state.screenshotFacts[item.id]
        val isScreenshot = MissionClassifier.isScreenshot(item)
        val metadataCoverage = when {
            item.isVideo -> InspectionCoverage.UNAVAILABLE
            !exifChecked -> InspectionCoverage.PENDING
            exif == null -> InspectionCoverage.FAILED
            else -> InspectionCoverage.COMPLETE
        }
        val screenshotInspected = !isScreenshot || facts != null
        val insight = state.insights[item.id]
        val sha = state.digests[item.id]?.sha256.orEmpty()
        val exactCopies = if (sha.isBlank()) {
            0
        } else {
            state.allMedia.count { other ->
                other.id != item.id && state.digests[other.id]?.sha256 == sha
            }
        }
        return PrivacyInspector.inspect(
            PrivacySignals(
                isVideo = item.isVideo,
                hasLocationTag = exif?.hasLocationTag == true,
                cameraModel = exif?.cameraModel,
                isScreenshot = isScreenshot,
                containsOtpCode = facts?.containsOtpCode == true ||
                    insight?.screenshotCategory == ScreenshotCategory.OTP_CODE,
                urlCount = facts?.urls?.size ?: 0,
                amountCount = facts?.amounts?.size ?: 0,
                hasMerchant = !facts?.merchant.isNullOrBlank(),
                hasExpiry = facts?.expiryIso != null,
                referenceCodeCount = facts?.referenceCodes?.size ?: 0,
                isChatOrDownloadCopy = MissionClassifier.isChatOrDownload(item),
                exactCopyCount = exactCopies,
                isProtected = item.id in state.protectedIds,
                metadataCoverage = metadataCoverage,
                screenshotInspected = screenshotInspected
            )
        )
    }

    fun setSettingsOpen(open: Boolean) {
        if (open) clearPendingUndo()
        _uiState.update { it.copy(isSettingsOpen = open) }
    }

    fun updateSwapLeftRight(enabled: Boolean) {
        viewModelScope.launch { settingsRepository.setSwapLeftRight(enabled) }
    }

    fun updateHapticsEnabled(enabled: Boolean) {
        viewModelScope.launch { settingsRepository.setHapticsEnabled(enabled) }
    }

    fun updateAutoplayVideos(enabled: Boolean) {
        viewModelScope.launch { settingsRepository.setAutoplayVideos(enabled) }
    }

    fun updateShowFilmstrip(enabled: Boolean) {
        viewModelScope.launch { settingsRepository.setShowFilmstrip(enabled) }
    }

    fun updateThemePreference(preference: ThemePreference) {
        viewModelScope.launch { settingsRepository.setThemePreference(preference) }
    }

    fun updateUseDynamicColor(enabled: Boolean) {
        viewModelScope.launch { settingsRepository.setUseDynamicColor(enabled) }
    }

    fun openAlbumPicker(items: List<MediaItem>) {
        if (items.isEmpty()) return
        clearPendingUndo()
        if (_uiState.value.isSavingToAlbum) {
            showBanner("Saving the last album. Try again in a moment.")
            return
        }
        _uiState.update { it.copy(albumPickerTargetItems = items) }
    }

    fun closeAlbumPicker() {
        _uiState.update { it.copy(albumPickerTargetItems = emptyList()) }
    }

    fun updateMoveWhenSavingToAlbum(enabled: Boolean) {
        viewModelScope.launch { settingsRepository.setMoveWhenSavingToAlbum(enabled) }
    }

    fun updateCornerLeftAlbum(album: String?) {
        viewModelScope.launch { settingsRepository.setQuickCornerLeftAlbum(album) }
    }

    fun updateCornerRightAlbum(album: String?) {
        viewModelScope.launch { settingsRepository.setQuickCornerRightAlbum(album) }
    }

    fun updateStripExifOnShare(enabled: Boolean) {
        viewModelScope.launch { settingsRepository.setStripExifOnShare(enabled) }
    }

    fun updateSwipeSoundsEnabled(enabled: Boolean) {
        viewModelScope.launch { settingsRepository.setSwipeSoundsEnabled(enabled) }
    }

    fun updateShakeToShuffleEnabled(enabled: Boolean) {
        viewModelScope.launch { settingsRepository.setShakeToShuffleEnabled(enabled) }
    }

    fun updateVoiceSwipeEnabled(enabled: Boolean) {
        viewModelScope.launch { settingsRepository.setVoiceSwipeEnabled(enabled) }
    }

    fun updateThemeSkin(skin: ThemeSkin) {
        viewModelScope.launch { settingsRepository.setThemeSkin(skin) }
    }

    fun updateAppLockEnabled(enabled: Boolean) {
        viewModelScope.launch { settingsRepository.setAppLockEnabled(enabled) }
    }

    fun updateBlockScreenshots(enabled: Boolean) {
        viewModelScope.launch { settingsRepository.setBlockScreenshots(enabled) }
    }

    fun updateWeeklyGoal(goal: Int) {
        viewModelScope.launch { settingsRepository.setWeeklyGoal(goal) }
    }

    fun updateAppLockDelay(delay: AppLockDelay) {
        viewModelScope.launch { settingsRepository.setAppLockDelay(delay) }
    }

    // ---- Optional learned ordering, SIFT Radar, Time Machine, Wrapped ----

    fun updatePreferenceLearningEnabled(enabled: Boolean) {
        viewModelScope.launch {
            settingsRepository.setPreferenceLearningEnabled(enabled)
            showBanner(
                if (enabled) {
                    "Personalized ordering on. It only reorders suggestions and stays on this phone."
                } else {
                    "Personalized ordering off"
                }
            )
        }
    }

    /** Clears learned ordering preferences. Swipe history and decisions are kept. */
    fun resetLearnedPreferences() {
        viewModelScope.launch {
            settingsRepository.setPreferenceResetAtMs(nowProvider())
            preferenceProfile = PreferenceProfile()
            _uiState.update {
                it.copy(
                    preferenceProfile = PreferenceProfile(),
                    preferenceSummary = PreferenceModel.summary(PreferenceProfile())
                )
            }
            scheduleBackgroundRecompute()
            showBanner("Learned ordering preferences cleared")
        }
    }

    fun updateRadarEnabled(enabled: Boolean) {
        viewModelScope.launch {
            settingsRepository.setRadarEnabled(enabled)
            if (enabled && _uiState.value.settings.radarBaselineAtMs <= 0L) {
                settingsRepository.setRadarBaselineAtMs(nowProvider())
            }
            showBanner(
                if (enabled) "SIFT Radar on. New clutter is reported, never auto-binned." else "SIFT Radar off"
            )
        }
    }

    /** Sets the radar baseline to now, so only items added after this moment are reported next. */
    fun dismissRadarReport() {
        viewModelScope.launch {
            settingsRepository.setRadarBaselineAtMs(nowProvider())
            showBanner("Radar report marked as seen")
        }
    }

    fun setTimeMachineOpen(open: Boolean) {
        _uiState.update { it.copy(isTimeMachineOpen = open) }
        if (open) scheduleBackgroundRecompute()
    }

    fun setWrappedOpen(open: Boolean) {
        _uiState.update { it.copy(isWrappedOpen = open) }
        if (open) scheduleBackgroundRecompute()
    }

    private suspend fun loadPreferenceProfile(
        state: SiftUiState,
        insights: Map<Long, MediaInsight>? = null
    ) {
        val settings = state.settings
        if (!settings.preferenceLearningEnabled) {
            preferenceProfile = PreferenceProfile()
            _uiState.update {
                it.copy(
                    preferenceProfile = PreferenceProfile(),
                    preferenceSummary = PreferenceModel.summary(PreferenceProfile())
                )
            }
            return
        }
        val now = nowProvider()
        val since = maxOf(
            settings.preferenceResetAtMs,
            now - PreferenceModel.LOOKBACK_DAYS * 86_400_000L
        )
        val entries = runCatching { triageStore.getRecentDecisionLog(since) }.getOrDefault(emptyList())
            .filter { settings.preferenceResetAtMs <= 0L || it.updatedAtMs > settings.preferenceResetAtMs }
        val itemsById = mediaById
        val insightMap = insights ?: state.insights
        val profile = withContext(computeDispatcher) {
            PreferenceModel.compute(
                entries = entries,
                itemsById = itemsById,
                insights = insightMap,
                nowMs = now
            )
        }
        preferenceProfile = profile
        _uiState.update {
            it.copy(
                preferenceProfile = profile,
                preferenceSummary = PreferenceModel.summary(profile)
            )
        }
    }

    fun setAutopilotOpen(open: Boolean) {
        _uiState.update { it.copy(isAutopilotOpen = open) }
        if (open) scheduleBackgroundRecompute()
    }

    fun updateAutopilotTarget(targetBytes: Long) {
        val clean = targetBytes.coerceAtLeast(0L)
        autopilotTargetBytes = clean
        _uiState.update { it.copy(autopilotTargetBytes = clean) }
        scheduleBackgroundRecompute()
    }

    fun updateAutopilotMode(mode: CleanupMode) {
        autopilotMode = mode
        _uiState.update { it.copy(autopilotMode = mode) }
        scheduleBackgroundRecompute()
    }

    fun toggleAutopilotCategory(category: CleanupCategory) {
        val next = _uiState.value.autopilotExcluded.toMutableSet()
        if (!next.add(category)) next.remove(category)
        val frozen = next.toSet()
        autopilotExcluded = frozen
        _uiState.update { it.copy(autopilotExcluded = frozen) }
        scheduleBackgroundRecompute()
    }

    fun toggleProtectedFolder(folder: String) {
        val clean = folder.trim()
        if (clean.isEmpty()) return
        val current = _uiState.value.settings.protectedFolders
        val next = if (current.any { it.equals(clean, ignoreCase = true) }) {
            current.filterNot { it.equals(clean, ignoreCase = true) }.toSet()
        } else {
            current + clean
        }
        _uiState.update { it.copy(settings = it.settings.copy(protectedFolders = next)) }
        viewModelScope.launch {
            settingsRepository.setProtectedFolders(next)
            scheduleBackgroundRecompute()
        }
    }

    fun setMediaProtected(mediaId: Long, protect: Boolean) {
        val next = if (protect) protectedIds + mediaId else protectedIds - mediaId
        protectedIds = next
        _uiState.update { it.copy(protectedIds = next) }
        viewModelScope.launch {
            triageStore.setProtected(mediaId, protect)
            scheduleBackgroundRecompute()
            showBanner(if (protect) "Protected. Cleanup plans will skip it." else "Protection removed")
        }
    }

    /**
     * Opens a review deck with the current plan's selected items. Nothing is binned automatically.
     * Protection and decisions are re-checked first. Verified identical copies get a fresh SHA-256
     * check right before review, so a changed file can never enter the deck as "verified".
     */
    fun startAutopilotReview() {
        val state = _uiState.value
        val plan = state.cleanupPlan
        if (plan.selectedItems.isEmpty()) {
            showBanner("No safe items to review in this plan")
            return
        }
        val itemsById = mediaById
        viewModelScope.launch {
            val stillSafe = withContext(computeDispatcher) {
                CleanupPlanner.filterStillSafe(
                    candidates = plan.selectedItems,
                    itemsById = itemsById,
                    decisions = state.decisions,
                    protectedIds = protectedIds,
                    protectedFolders = state.settings.protectedFolders,
                    digests = state.digests
                )
            }
            val verifiedCandidates = stillSafe.filter { candidate ->
                if (candidate.category != CleanupCategory.VERIFIED_IDENTICAL) return@filter true
                val expected = candidate.verifiedDigest ?: return@filter false
                val keeper = candidate.retainedMediaId?.let { itemsById[it] } ?: return@filter false
                val candidateSha = galleryDataSource.readExactDigest(candidate.item)
                val keeperSha = galleryDataSource.readExactDigest(keeper)
                candidateSha != null && candidateSha == expected && keeperSha == expected
            }
            if (verifiedCandidates.isEmpty()) {
                showBanner("These items are already handled or protected")
            } else {
                openReviewDeck(
                    items = verifiedCandidates.map { it.item },
                    title = "Autopilot review",
                    candidates = verifiedCandidates
                )
            }
        }
    }

    private fun openReviewDeck(
        items: List<MediaItem>,
        title: String,
        candidates: List<com.sohail.sift.domain.CleanupCandidate> = emptyList()
    ) {
        pendingRetentionRequirements = candidates.mapNotNull { candidate ->
            val keeperId = candidate.retainedMediaId ?: return@mapNotNull null
            candidate.item.id to RetentionRequirement(
                candidateId = candidate.item.id,
                retainedId = keeperId,
                verifiedSha256 = if (candidate.category == CleanupCategory.VERIFIED_IDENTICAL) {
                    candidate.verifiedDigest
                } else {
                    null
                },
                retainedSizeBytes = candidate.retainedSizeBytes,
                retainedModifiedSec = candidate.retainedModifiedSec
            )
        }.toMap()
        autopilotDeckIds = items.mapTo(HashSet(items.size)) { it.id }
        val mission = CleanupMission(
            id = MISSION_AUTOPILOT_REVIEW,
            type = MissionType.AUTOPILOT_PLAN,
            title = title,
            subtitle = "${items.size} items · ${Formatters.formatBytes(items.sumOf { it.sizeBytes })}",
            itemCount = items.size,
            totalBytes = items.sumOf { it.sizeBytes }
        )
        _uiState.update { it.copy(isAutopilotOpen = false) }
        launchSwipeDeckForMission(mission, filter = DeckFilter())
    }

    /** Saves the current plan request and candidate IDs for later review. */
    fun saveCurrentPlan() {
        val state = _uiState.value
        val plan = state.cleanupPlan
        if (plan.selectedItems.isEmpty()) {
            showBanner("No items to save in this plan")
            return
        }
        viewModelScope.launch {
            val now = nowProvider()
            val saved = SavedCleanupPlan(
                id = 0L,
                name = "${state.autopilotMode.name.lowercase(Locale.ROOT)} · ${Formatters.formatBytes(plan.selectedBytes)}",
                targetBytes = plan.requestedBytes,
                mode = state.autopilotMode,
                excludedCategories = state.autopilotExcluded,
                candidateIds = plan.selectedItems.map { it.item.id },
                savedBytes = plan.selectedBytes,
                createdAtMs = now
            )
            triageStore.savePlan(saved)
            val plans = triageStore.getSavedPlans()
            _uiState.update { it.copy(savedPlans = plans) }
            showBanner("Plan saved · ${plan.reviewCount} items")
        }
    }

    /** Loads a saved plan, revalidates it against current gallery state and opens its review deck. */
    fun loadSavedPlan(saved: SavedCleanupPlan) {
        viewModelScope.launch {
            val state = _uiState.value
            autopilotTargetBytes = saved.targetBytes.coerceAtLeast(0L)
            autopilotMode = saved.mode
            autopilotExcluded = saved.excludedCategories
            _uiState.update {
                it.copy(
                    autopilotTargetBytes = saved.targetBytes.coerceAtLeast(0L),
                    autopilotMode = saved.mode,
                    autopilotExcluded = saved.excludedCategories
                )
            }
            val activeMedia = withContext(computeDispatcher) {
                state.allMedia.filter { state.decisions[it.id] != TriageDecision.COMMITTED_TRASH }
            }
            val rebuilt = withContext(computeDispatcher) {
                val clusters = PerceptualHash.clusterSimilarItems(activeMedia, state.insights)
                val exactGroups = ExactDuplicateFinder.groupsFromDigests(activeMedia, state.digests)
                SavedCleanupPlans.revalidate(
                    saved = saved,
                    items = activeMedia,
                    insights = state.insights,
                    decisions = state.decisions,
                    similarClusters = clusters,
                    exactDuplicateGroups = exactGroups,
                    protectedIds = protectedIds,
                    protectedFolders = state.settings.protectedFolders,
                    nowMs = nowProvider()
                )
            }
            val itemsById = activeMedia.associateBy { it.id }
            val stillSafe = CleanupPlanner.filterStillSafe(
                candidates = rebuilt.selectedItems,
                itemsById = itemsById,
                decisions = state.decisions,
                protectedIds = protectedIds,
                protectedFolders = state.settings.protectedFolders,
                digests = state.digests
            )
            val verifiedCandidates = stillSafe.filter { candidate ->
                if (candidate.category != CleanupCategory.VERIFIED_IDENTICAL) return@filter true
                val expected = candidate.verifiedDigest ?: return@filter false
                val keeper = candidate.retainedMediaId?.let { itemsById[it] } ?: return@filter false
                val candidateSha = galleryDataSource.readExactDigest(candidate.item)
                val keeperSha = galleryDataSource.readExactDigest(keeper)
                candidateSha != null && candidateSha == expected && keeperSha == expected
            }
            if (verifiedCandidates.isEmpty()) {
                showBanner("Saved plan is no longer valid. Rebuild it in Autopilot.")
                scheduleBackgroundRecompute()
            } else {
                openReviewDeck(
                    items = verifiedCandidates.map { it.item },
                    title = "Saved plan · ${saved.name}",
                    candidates = verifiedCandidates
                )
            }
        }
    }

    fun deleteSavedPlan(saved: SavedCleanupPlan) {
        viewModelScope.launch {
            triageStore.deletePlan(saved.id)
            val plans = triageStore.getSavedPlans()
            _uiState.update { it.copy(savedPlans = plans) }
            showBanner("Saved plan removed")
        }
    }

    fun updateScreenshotIndexEnabled(enabled: Boolean) {
        viewModelScope.launch {
            settingsRepository.setScreenshotIndexEnabled(enabled)
            if (enabled) refreshLibrary()
            showBanner(
                if (enabled) "Screenshot index on. Facts stay on this phone." else "Screenshot index off"
            )
        }
    }

    fun clearScreenshotIndex() {
        viewModelScope.launch {
            triageStore.clearScreenshotFacts()
            _uiState.update { it.copy(screenshotFacts = emptyMap(), screenshotInbox = emptyList()) }
            showBanner("Screenshot index cleared")
        }
    }

    fun setScreenshotInboxOpen(open: Boolean) {
        _uiState.update { it.copy(isScreenshotInboxOpen = open) }
        if (open) scheduleBackgroundRecompute()
    }

    // ---- Offline search and saved smart collections ----

    fun setSearchOpen(open: Boolean) {
        if (open) clearPendingUndo()
        _uiState.update { it.copy(isSearchOpen = open) }
        if (open) {
            viewModelScope.launch {
                refreshSmartCollectionsState()
                runSearch(_uiState.value.searchQueryText)
            }
        } else {
            searchJob?.cancel()
            _uiState.update { it.copy(searchIsCheckingCamera = false) }
        }
    }

    fun updateSearchQuery(text: String) {
        val clean = text.take(SearchQueryParser.MAX_QUERY_LENGTH)
        _uiState.update { it.copy(searchQueryText = clean) }
        runSearch(clean)
    }

    fun openSmartCollection(collection: SmartCollection) {
        val clean = collection.query.trim().take(SearchQueryParser.MAX_QUERY_LENGTH)
        _uiState.update { it.copy(isSearchOpen = true, searchQueryText = clean) }
        viewModelScope.launch {
            refreshSmartCollectionsState()
            runSearch(clean)
        }
    }

    /** Saves the current query as a smart collection. Relative dates like "last month" re-evaluate on open. */
    fun saveCurrentSearchAsCollection(name: String?) {
        val raw = _uiState.value.searchQueryText.trim().take(SearchQueryParser.MAX_QUERY_LENGTH)
        if (raw.isEmpty()) {
            showBanner("Type a search first")
            return
        }
        val parsed = SearchQueryParser.parse(raw, todayLocal())
        if (parsed.isEmpty) {
            showBanner("Add a word or filter to save this search")
            return
        }
        val cleanName = smartCollectionName(name, raw)
        viewModelScope.launch {
            val existing = triageStore.getSmartCollections()
            if (existing.any { it.query.equals(raw, ignoreCase = true) }) {
                showBanner("This search is already saved")
                return@launch
            }
            if (existing.size >= MAX_SMART_COLLECTIONS) {
                showBanner("Smart collections are full ($MAX_SMART_COLLECTIONS). Remove one first.")
                return@launch
            }
            val saved = triageStore.saveSmartCollection(cleanName, raw, nowProvider())
            if (saved == null) {
                showBanner("Couldn't save this collection")
                return@launch
            }
            refreshSmartCollectionsState()
            showBanner("Smart collection saved · $cleanName")
        }
    }

    fun deleteSmartCollection(id: Long) {
        viewModelScope.launch {
            triageStore.deleteSmartCollection(id)
            refreshSmartCollectionsState()
            showBanner("Smart collection removed")
        }
    }

    /** Opens the current search results in the swipe deck. Nothing is binned automatically. */
    fun openSearchResultsInDeck() {
        val state = _uiState.value
        val items = state.searchResults
        if (items.isEmpty()) {
            showBanner("No search results to review")
            return
        }
        searchJob?.cancel()
        searchDeckIds = items.mapTo(HashSet(items.size)) { it.id }
        val mission = CleanupMission(
            id = MISSION_SEARCH_RESULTS,
            type = MissionType.SEARCH_RESULTS,
            title = "Search · ${state.searchQueryText.trim()}",
            subtitle = "${items.size} items · ${Formatters.formatBytes(items.sumOf { it.sizeBytes })}",
            itemCount = items.size,
            totalBytes = items.sumOf { it.sizeBytes }
        )
        _uiState.update { it.copy(isSearchOpen = false, searchIsCheckingCamera = false) }
        launchSwipeDeckForMission(mission, filter = DeckFilter())
    }

    private fun todayLocal(): LocalDate = Instant.ofEpochMilli(nowProvider()).atZone(zoneId).toLocalDate()

    private fun activeSearchMedia(state: SiftUiState): List<MediaItem> =
        state.allMedia.filter { state.decisions[it.id] != TriageDecision.COMMITTED_TRASH }

    private fun smartCollectionName(input: String?, query: String): String {
        val cleaned = (input ?: "")
            .replace(Regex("[\\p{Cntrl}]"), " ")
            .replace(Regex("\\s+"), " ")
            .trim()
            .take(60)
        if (cleaned.isNotEmpty()) return cleaned
        return query.replace(Regex("\\s+"), " ").trim().take(48).ifEmpty { "Saved search" }
    }

    private fun searchGroups(media: List<MediaItem>, state: SiftUiState) =
        ExactDuplicateFinder.groupsFromDigests(media, state.digests)

    /**
     * Runs the deterministic search on the current in-memory index. Camera queries read EXIF names
     * on demand only for items that already match all other filters; results arrive when done.
     */
    private fun runSearch(raw: String) {
        searchJob?.cancel()
        val text = raw.trim().take(SearchQueryParser.MAX_QUERY_LENGTH)
        val state = _uiState.value
        val query = SearchQueryParser.parse(text, todayLocal())
        if (text.isEmpty() || query.isEmpty) {
            _uiState.update {
                it.copy(searchResults = emptyList(), searchChips = emptyList(), searchIsCheckingCamera = false)
            }
            return
        }
        val chips = SearchQueryParser.describe(query)
        val media = activeSearchMedia(state)
        // Camera names come from EXIF on demand, so first collect all items that match the other filters.
        val preQuery = if (query.camera != null) query.copy(camera = null) else query
        val candidates = if (preQuery.isEmpty) {
            // Camera-only query: every active item is a candidate until EXIF says otherwise.
            media
        } else {
            GallerySearchEngine.search(
                items = media,
                insights = state.insights,
                decisions = state.decisions,
                similarClusters = state.similarClusters,
                exactGroups = searchGroups(media, state),
                factsByMediaId = state.screenshotFacts,
                cameraByMediaId = cameraNames,
                query = preQuery,
                nowMs = nowProvider(),
                zoneId = zoneId
            )
        }
        if (query.camera == null) {
            _uiState.update {
                it.copy(searchResults = candidates, searchChips = chips, searchIsCheckingCamera = false)
            }
            return
        }
        val needingCamera = candidates.filter { !it.isVideo && it.id !in cameraCheckedIds }
        val knownCameraResults = GallerySearchEngine.search(
            items = media,
            insights = state.insights,
            decisions = state.decisions,
            similarClusters = state.similarClusters,
            exactGroups = searchGroups(media, state),
            factsByMediaId = state.screenshotFacts,
            cameraByMediaId = cameraNames,
            query = query,
            nowMs = nowProvider(),
            zoneId = zoneId
        )
        if (needingCamera.isEmpty()) {
            _uiState.update {
                it.copy(searchResults = knownCameraResults, searchChips = chips, searchIsCheckingCamera = false)
            }
            return
        }
        _uiState.update {
            it.copy(searchResults = knownCameraResults, searchChips = chips, searchIsCheckingCamera = true)
        }
        val requestText = _uiState.value.searchQueryText.trim()
        searchJob = viewModelScope.launch {
            for (item in needingCamera) {
                ensureActive()
                val model = runCatching { galleryDataSource.readExifDetails(item)?.cameraModel }.getOrNull()
                cameraCheckedIds.add(item.id)
                if (!model.isNullOrBlank()) cameraNames[item.id] = model
            }
            ensureActive()
            val latest = _uiState.value
            if (!latest.isSearchOpen || latest.searchQueryText.trim() != requestText) return@launch
            val finalQuery = SearchQueryParser.parse(requestText, todayLocal())
            val latestMedia = activeSearchMedia(latest)
            val finalResults = withContext(computeDispatcher) {
                GallerySearchEngine.search(
                    items = latestMedia,
                    insights = latest.insights,
                    decisions = latest.decisions,
                    similarClusters = latest.similarClusters,
                    exactGroups = searchGroups(latestMedia, latest),
                    factsByMediaId = latest.screenshotFacts,
                    cameraByMediaId = cameraNames,
                    query = finalQuery,
                    nowMs = nowProvider(),
                    zoneId = zoneId
                )
            }
            _uiState.update {
                if (it.searchQueryText.trim() != requestText) {
                    it
                } else {
                    it.copy(
                        searchResults = finalResults,
                        searchChips = SearchQueryParser.describe(finalQuery),
                        searchIsCheckingCamera = false
                    )
                }
            }
        }
    }

    /** Loads saved smart collections and recomputes their current match counts. */
    private suspend fun refreshSmartCollectionsState() {
        val state = _uiState.value
        val collections = triageStore.getSmartCollections()
        val media = activeSearchMedia(state)
        val groups = searchGroups(media, state)
        val today = todayLocal()
        val now = nowProvider()
        val counts = withContext(computeDispatcher) {
            collections.associate { collection ->
                val query = SearchQueryParser.parse(collection.query, today)
                val count = if (query.isEmpty) {
                    0
                } else {
                    GallerySearchEngine.search(
                        items = media,
                        insights = state.insights,
                        decisions = state.decisions,
                        similarClusters = state.similarClusters,
                        exactGroups = groups,
                        factsByMediaId = state.screenshotFacts,
                        cameraByMediaId = cameraNames,
                        query = query,
                        nowMs = now,
                        zoneId = zoneId
                    ).size
                }
                collection.id to count
            }
        }
        _uiState.update { it.copy(smartCollections = collections, smartCollectionCounts = counts) }
    }

    fun buildBackupJson(): String {
        val state = _uiState.value
        return BackupCodec.encode(
            decisions = state.decisions,
            settings = state.settings,
            protectedIds = state.protectedIds,
            smartCollections = state.smartCollections
        )
    }

    fun importBackup(json: String) {
        val backup = BackupCodec.decode(json)
        if (backup == null) {
            showBanner("This backup file is not valid")
            return
        }
        viewModelScope.launch {
            // Protection is additive in both directions: import never removes current
            // protected folders, even if the backup file has an older folder list.
            val existingProtectedFolders = _uiState.value.settings.protectedFolders
            settingsRepository.replaceAllSettings(backup.settings)
            val mergedProtectedFolders = existingProtectedFolders + backup.settings.protectedFolders
            if (mergedProtectedFolders != backup.settings.protectedFolders) {
                settingsRepository.setProtectedFolders(mergedProtectedFolders)
            }
            triageStore.importDecisions(backup.decisions)
            for (id in backup.protectedIds) {
                triageStore.setProtected(id, true)
            }
            refreshLibrary()
            if (backup.smartCollections.isNotEmpty()) {
                val existing = triageStore.getSmartCollections()
                val knownQueries = existing.map { it.query.lowercase(Locale.ROOT) }.toMutableSet()
                var total = existing.size
                for (collection in backup.smartCollections) {
                    if (total >= MAX_SMART_COLLECTIONS) break
                    val key = collection.query.lowercase(Locale.ROOT)
                    if (!knownQueries.add(key)) continue
                    val saved = triageStore.saveSmartCollection(
                        collection.name,
                        collection.query,
                        if (collection.createdAtMs > 0L) collection.createdAtMs else nowProvider()
                    )
                    if (saved != null) total++
                }
                refreshSmartCollectionsState()
            }
            showBanner("Backup imported · ${backup.decisions.size} decisions")
        }
    }

    fun openShareOptions(item: MediaItem) {
        // Always show the share options sheet so privacy choices stay visible.
        clearPendingUndo()
        val initialState = _uiState.value
        _uiState.update {
            it.copy(
                pendingShareItem = item,
                pendingShareExif = null,
                pendingSharePrivacy = buildPrivacyReport(initialState, item, null, exifChecked = false)
            )
        }
        if (item.isVideo) return
        viewModelScope.launch {
            val exif = galleryDataSource.readExifDetails(item)
            _uiState.update { state ->
                if (state.pendingShareItem?.id == item.id) {
                    state.copy(
                        pendingShareExif = exif,
                        pendingSharePrivacy = buildPrivacyReport(state, item, exif, exifChecked = true)
                    )
                } else {
                    state
                }
            }
        }
    }

    fun closeShareOptions() {
        _uiState.update {
            it.copy(pendingShareItem = null, pendingShareExif = null, pendingSharePrivacy = null)
        }
    }

    fun saveSingleItemDirectToAlbum(item: MediaItem, rawAlbumName: String) {
        val currentState = _uiState.value
        if (currentState.isSavingToAlbum) {
            _uiState.update { it.copy(deckCardResetNonce = it.deckCardResetNonce + 1) }
            showBanner("Still saving the last album. Try again in a moment.")
            return
        }
        val (cleanName, updatedPresets) = AlbumSanitizer.promoteAlbumPreset(
            existing = currentState.settings.savedAlbums,
            rawAlbum = rawAlbumName
        )
        if (cleanName == null) {
            showBanner("Enter a valid folder name (e.g. Memes)")
            _uiState.update { it.copy(deckCardResetNonce = it.deckCardResetNonce + 1) }
            return
        }

        executeSaveToAlbum(
            targets = listOf(item),
            cleanAlbum = cleanName,
            updatedPresets = updatedPresets,
            moveToBinAfterCopy = currentState.settings.moveWhenSavingToAlbum
        )
    }

    fun saveTargetsToAlbum(rawAlbumName: String, moveToBinAfterCopy: Boolean) {
        val currentState = _uiState.value
        val targets = currentState.albumPickerTargetItems
        if (targets.isEmpty() || currentState.isSavingToAlbum) return

        val (cleanName, updatedPresets) = AlbumSanitizer.promoteAlbumPreset(
            existing = currentState.settings.savedAlbums,
            rawAlbum = rawAlbumName
        )
        if (cleanName == null) {
            showBanner("Enter a valid folder name (e.g. Memes)")
            return
        }

        executeSaveToAlbum(
            targets = targets,
            cleanAlbum = cleanName,
            updatedPresets = updatedPresets,
            moveToBinAfterCopy = moveToBinAfterCopy
        )
    }

    private fun executeSaveToAlbum(
        targets: List<MediaItem>,
        cleanAlbum: String,
        updatedPresets: List<String>,
        moveToBinAfterCopy: Boolean
    ) {
        _uiState.update {
            it.copy(
                albumPickerTargetItems = emptyList(),
                isSavingToAlbum = true,
                isGridModeInDeck = false
            )
        }

        val now = nowProvider()
        viewModelScope.launch {
            try {
                settingsRepository.setSavedAlbums(updatedPresets)
                settingsRepository.setMoveWhenSavingToAlbum(moveToBinAfterCopy)

                val result = galleryDataSource.saveItemsToAlbum(targets, cleanAlbum)
                val latest = _uiState.value
                val albumKey = cleanAlbum.lowercase(Locale.ROOT)
                val previousCover = latest.settings.albumLastSavedUris[albumKey]
                val sourceDecision = if (moveToBinAfterCopy) TriageDecision.STAGED_BIN else TriageDecision.KEPT
                // Items already in the album are handled too, so a flicked card always advances.
                val handledIds = result.succeededSourceIds + result.skippedSourceIds

                val transition = latest.sessionEngine.batchSetDecision(
                    mediaIds = handledIds,
                    decision = sourceDecision,
                    nowMs = now
                )

                val newDecisions = latest.decisions.toMutableMap().apply {
                    for (delta in transition.changedDeltas) {
                        val newDecision = delta.newDecision
                        if (newDecision == null) remove(delta.mediaId) else put(delta.mediaId, newDecision)
                    }
                    for (created in result.savedItems) {
                        put(created.id, TriageDecision.KEPT)
                    }
                }
                val savedCoverUri = result.savedItems.lastOrNull()?.uriString ?: previousCover
                if (result.savedItems.isNotEmpty() && savedCoverUri != null) {
                    settingsRepository.setAlbumCover(cleanAlbum, savedCoverUri)
                }
                val updatedCovers = latest.settings.albumLastSavedUris.toMutableMap().apply {
                    if (result.savedItems.isNotEmpty() && savedCoverUri != null) {
                        put(albumKey, savedCoverUri)
                    }
                }

                val existingIds = latest.allMedia.mapTo(HashSet(latest.allMedia.size)) { it.id }
                val freshCopies = result.savedItems.filterNot { it.id in existingIds }
                val mergedMedia = if (freshCopies.isEmpty()) {
                    latest.allMedia
                } else {
                    freshCopies + latest.allMedia
                }
                mediaById = withContext(computeDispatcher) { mergedMedia.associateBy { it.id } }

                val snapshot = withContext(computeDispatcher) {
                    computeDerivedSnapshot(
                        mergedMedia,
                        newDecisions,
                        latest.insights,
                        latest.digests,
                        latest.screenshotFacts
                    )
                }

                _uiState.update { state ->
                    applySnapshot(
                        state.copy(
                            allMedia = mergedMedia,
                            decisions = newDecisions,
                            sessionEngine = transition.nextState.copy(decisions = newDecisions),
                            settings = state.settings.copy(
                                savedAlbums = updatedPresets,
                                moveWhenSavingToAlbum = moveToBinAfterCopy,
                                albumLastSavedUris = updatedCovers
                            ),
                            deckCardResetNonce = if (result.failedCount > 0) {
                                state.deckCardResetNonce + 1
                            } else {
                                state.deckCardResetNonce
                            }
                        ),
                        snapshot
                    )
                }

                val persistEntries = buildList {
                    for (delta in transition.changedDeltas) {
                        add(Triple(delta.mediaId, sourceDecision, mediaById[delta.mediaId]?.sizeBytes ?: 0L))
                    }
                    for (created in result.savedItems) {
                        add(Triple(created.id, TriageDecision.KEPT, created.sizeBytes))
                    }
                }
                if (persistEntries.isNotEmpty()) {
                    triageStore.upsertDecisions(persistEntries, now)
                    refreshWeeklyStatsAndWidget()
                }

                val canUndo = transition.changedDeltas.isNotEmpty() || result.savedItems.isNotEmpty()
                if (canUndo) {
                    lastAlbumUndo = AlbumUndoState(
                        previousDecisions = transition.changedDeltas.associate { it.mediaId to it.previousDecision },
                        createdIds = result.savedItems.mapTo(HashSet(result.savedItems.size)) { it.id },
                        createdUris = result.savedItems.map { it.uriString },
                        pushedDeckAction = transition.changedDeltas.isNotEmpty(),
                        savedAlbumName = if (result.savedItems.isNotEmpty()) cleanAlbum else null,
                        previousAlbumCover = previousCover
                    )
                }

                val failureNote = if (result.failedCount > 0) " · ${result.failedCount} failed" else ""
                val msg = when {
                    result.savedItems.isEmpty() && result.skippedCount > 0 && result.failedCount == 0 ->
                        "Already organized inside $cleanAlbum"
                    result.savedItems.isEmpty() ->
                        (if (result.failedCount > 0) "Couldn't save ${result.failedCount} item(s) to $cleanAlbum" else "Couldn't save to $cleanAlbum")
                    moveToBinAfterCopy ->
                        "Moved to Bin · Saved ${result.savedItems.size} to $cleanAlbum$failureNote"
                    else ->
                        "Saved ${result.savedItems.size} to $cleanAlbum$failureNote"
                }
                showBanner(msg, actionLabel = if (canUndo) "Undo" else null)
            } catch (error: kotlinx.coroutines.CancellationException) {
                throw error
            } catch (_: Throwable) {
                _uiState.update { it.copy(deckCardResetNonce = it.deckCardResetNonce + 1) }
                showBanner("Couldn't save to $cleanAlbum")
            } finally {
                _uiState.update { it.copy(isSavingToAlbum = false) }
            }
        }
    }

    fun resetSortingHistory() {
        clearPendingUndo()
        viewModelScope.launch {
            triageStore.clearNonCommittedDecisions()
            val refreshed = triageStore.getAllDecisions()
            val stateSnapshot = _uiState.value
            val derived = withContext(computeDispatcher) {
                computeDerivedSnapshot(
                    stateSnapshot.allMedia,
                    refreshed,
                    stateSnapshot.insights,
                    stateSnapshot.digests,
                    stateSnapshot.screenshotFacts
                )
            }
            _uiState.update { state ->
                applySnapshot(
                    state.copy(
                        decisions = refreshed,
                        sessionEngine = stateSnapshot.sessionEngine.copy(
                            currentIndex = 0,
                            decisions = refreshed,
                            undoStack = emptyList()
                        ),
                        isSettingsOpen = false
                    ),
                    derived
                )
            }
            refreshWeeklyStatsAndWidget()
            showBanner("Sorting queue reset — all gallery photos ready to triage again")
        }
    }

    fun dismissBanner() {
        clearPendingUndo()
        _uiState.update { it.copy(bannerMessage = null, bannerActionLabel = null) }
    }

    private fun showBanner(message: String, actionLabel: String? = null) {
        _uiState.update {
            it.copy(
                bannerMessage = message,
                bannerActionLabel = actionLabel,
                bannerNonce = it.bannerNonce + 1
            )
        }
    }

    private suspend fun reloadWeeklyStats(): WeeklyActivityStats {
        val sinceMs = nowProvider() - 35L * 86_400_000L
        val entries = triageStore.getRecentDecisionLog(sinceMs)
        return withContext(computeDispatcher) {
            StreakStatsCalculator.computeWeeklyStats(
                entries = entries,
                nowMs = nowProvider(),
                zoneId = zoneId
            )
        }
    }

    private fun refreshWeeklyStatsAndWidget() {
        viewModelScope.launch {
            val weekly = reloadWeeklyStats()
            val updated = _uiState.updateAndGetCompat { it.copy(weeklyStats = weekly) }
            publishWidgetUpdate(updated)
        }
    }

    private fun publishWidgetUpdate(state: SiftUiState) {
        viewModelScope.launch {
            widgetSync.publish(
                WidgetSnapshot(
                    unsortedCount = state.totalUnsortedCount,
                    totalCount = state.totalPhotosCount,
                    videoBytes = state.storageBreakdown.videoBytes,
                    reclaimedBytes = 0L,
                    streakDays = state.weeklyStats.streakDays,
                    isLocked = state.settings.appLockEnabled,
                    trashedBytes = state.storageAccounting.trashedBytes,
                    confirmedRemovedBytes = state.storageAccounting.confirmedRemovedBytes
                )
            )
        }
    }

    private inline fun MutableStateFlow<SiftUiState>.updateAndGetCompat(
        transform: (SiftUiState) -> SiftUiState
    ): SiftUiState {
        var latest = value
        update { prev ->
            latest = transform(prev)
            latest
        }
        return latest
    }

    private fun scheduleBackgroundRecompute() {
        val token = ++recomputeToken
        recomputeJob?.cancel()
        recomputeJob = viewModelScope.launch {
            // Loop instead of re-launching from inside this job. The old code cancelled
            // itself when a newer state arrived while computing.
            while (kotlinx.coroutines.currentCoroutineContext().isActiveCompat()) {
                val state = _uiState.value
                val protectedIdsSnapshot = protectedIds
                val foldersSnapshot = state.settings.protectedFolders
                val derived = withContext(computeDispatcher) {
                    computeDerivedSnapshot(
                        state.allMedia,
                        state.decisions,
                        state.insights,
                        state.digests,
                        state.screenshotFacts,
                        protectedIdsOverride = protectedIdsSnapshot,
                        protectedFoldersOverride = foldersSnapshot
                    )
                }
                val weekly = reloadWeeklyStats()
                var stale = false
                _uiState.update { latest ->
                    val stillCurrent = token == recomputeToken &&
                        latest.allMedia === state.allMedia &&
                        latest.decisions === state.decisions &&
                        latest.insights === state.insights &&
                        latest.digests === state.digests &&
                        latest.screenshotFacts === state.screenshotFacts &&
                        latest.protectedIds == protectedIdsSnapshot &&
                        latest.settings.protectedFolders == foldersSnapshot &&
                        latest.autopilotTargetBytes == state.autopilotTargetBytes &&
                        latest.autopilotMode == state.autopilotMode &&
                        latest.autopilotExcluded == state.autopilotExcluded &&
                        latest.settings.preferenceLearningEnabled == state.settings.preferenceLearningEnabled &&
                        latest.settings.radarEnabled == state.settings.radarEnabled &&
                        latest.settings.radarBaselineAtMs == state.settings.radarBaselineAtMs
                    if (stillCurrent) {
                        applySnapshot(latest.copy(weeklyStats = weekly), derived)
                    } else {
                        stale = true
                        latest
                    }
                }
                publishWidgetUpdate(_uiState.value)
                if (!stale) break
            }
        }
    }

    private fun kotlin.coroutines.CoroutineContext.isActiveCompat(): Boolean =
        this[kotlinx.coroutines.Job]?.isActive != false

    private fun applyIncrementalDecisionChange(
        state: SiftUiState,
        item: MediaItem,
        previousDecision: TriageDecision?,
        newDecision: TriageDecision?
    ): SiftUiState {
        if (previousDecision == newDecision) return state

        var nextBinItems = state.stagedBinItems
        var nextBinBytes = state.stagedBinBytes
        if (previousDecision == TriageDecision.STAGED_BIN && newDecision != TriageDecision.STAGED_BIN) {
            nextBinItems = nextBinItems.filterNot { it.id == item.id }
            nextBinBytes = (nextBinBytes - item.sizeBytes).coerceAtLeast(0L)
        } else if (previousDecision != TriageDecision.STAGED_BIN && newDecision == TriageDecision.STAGED_BIN) {
            nextBinItems = nextBinItems + item
            nextBinBytes += item.sizeBytes
        }

        var nextFavItems = state.favoriteItems
        if (previousDecision == TriageDecision.FAVORITE && newDecision != TriageDecision.FAVORITE) {
            nextFavItems = nextFavItems.filterNot { it.id == item.id }
        } else if (previousDecision != TriageDecision.FAVORITE && newDecision == TriageDecision.FAVORITE) {
            nextFavItems = nextFavItems + item
        }

        val unsortedDelta = (if (newDecision == null) 1 else 0) - (if (previousDecision == null) 1 else 0)
        val wasKept = previousDecision == TriageDecision.KEPT || previousDecision == TriageDecision.FAVORITE
        val isKept = newDecision == TriageDecision.KEPT || newDecision == TriageDecision.FAVORITE
        val keptDelta = (if (isKept) 1 else 0) - (if (wasKept) 1 else 0)
        val maybeDelta = (if (newDecision == TriageDecision.MAYBE) 1 else 0) -
            (if (previousDecision == TriageDecision.MAYBE) 1 else 0)

        return state.copy(
            stagedBinItems = nextBinItems,
            stagedBinBytes = nextBinBytes,
            favoriteItems = nextFavItems,
            totalUnsortedCount = (state.totalUnsortedCount + unsortedDelta).coerceAtLeast(0),
            totalKeptCount = (state.totalKeptCount + keptDelta).coerceAtLeast(0),
            totalMaybeCount = (state.totalMaybeCount + maybeDelta).coerceAtLeast(0)
        )
    }

    private fun computeDerivedSnapshot(
        allMedia: List<MediaItem>,
        decisions: Map<Long, TriageDecision>,
        insights: Map<Long, MediaInsight>,
        digests: Map<Long, ExactDigest>,
        screenshotFacts: Map<Long, ScreenshotFacts>,
        weeklyStats: WeeklyActivityStats? = null,
        protectedIdsOverride: Set<Long>? = null,
        protectedFoldersOverride: Set<String>? = null
    ): DerivedGallerySnapshot {
        val activeMedia = ArrayList<MediaItem>(allMedia.size)
        val stagedBin = mutableListOf<MediaItem>()
        val favorites = mutableListOf<MediaItem>()
        val unsortedIds = HashSet<Long>(allMedia.size)

        var stagedBytes = 0L
        var unsortedCount = 0
        var keptCount = 0
        var maybeCount = 0

        for (item in allMedia) {
            val dec = decisions[item.id]
            if (dec == TriageDecision.COMMITTED_TRASH) continue
            activeMedia.add(item)
            when (dec) {
                null -> {
                    unsortedIds.add(item.id)
                    unsortedCount++
                }
                TriageDecision.KEPT -> keptCount++
                TriageDecision.FAVORITE -> {
                    keptCount++
                    favorites.add(item)
                }
                TriageDecision.STAGED_BIN -> {
                    stagedBin.add(item)
                    stagedBytes += item.sizeBytes
                }
                TriageDecision.MAYBE -> maybeCount++
                TriageDecision.COMMITTED_TRASH -> Unit
            }
        }

        val clusters = PerceptualHash.clusterSimilarItems(activeMedia, insights)
        val activeClusters = clusters.filter { cluster ->
            var count = 0
            for (cItem in cluster.items) {
                if (cItem.id in unsortedIds) {
                    count++
                    if (count >= 2) break
                }
            }
            count >= 2
        }

        val now = nowProvider()
        val settingsSnapshot = _uiState.value.settings
        val protectedIdsSnapshot = protectedIdsOverride ?: protectedIds
        val protectedFolders = protectedFoldersOverride ?: settingsSnapshot.protectedFolders
        val activePreferenceProfile = if (settingsSnapshot.preferenceLearningEnabled) {
            preferenceProfile
        } else {
            null
        }
        val missions = MissionClassifier.buildMissions(
            items = activeMedia,
            insights = insights,
            decisions = decisions,
            similarClusters = clusters,
            nowMs = now,
            zoneId = zoneId,
            preferenceProfile = activePreferenceProfile,
            protectedIds = protectedIdsSnapshot,
            protectedFolders = protectedFolders
        )
        val months = MissionClassifier.buildMonthSummaries(
            items = activeMedia,
            decisions = decisions,
            zoneId = zoneId
        )
        val folders = MissionClassifier.buildFolderSummaries(
            items = activeMedia,
            decisions = decisions
        )
        val breakdown = MissionClassifier.computeStorageBreakdown(
            items = activeMedia,
            decisions = decisions
        )
        val exactGroups = ExactDuplicateFinder.groupsFromDigests(activeMedia, digests)
        val plan = CleanupPlanner.build(
            items = activeMedia,
            insights = insights,
            decisions = decisions,
            similarClusters = clusters,
            protectedIds = protectedIdsSnapshot,
            protectedFolders = protectedFolders,
            nowMs = now,
            request = CleanupRequest(
                targetBytes = autopilotTargetBytes,
                mode = autopilotMode,
                excludedCategories = autopilotExcluded
            ),
            exactDuplicateGroups = exactGroups
        )
        val simulatorOptions = CleanupSimulator.compare(
            items = activeMedia,
            insights = insights,
            decisions = decisions,
            similarClusters = clusters,
            exactDuplicateGroups = exactGroups,
            protectedIds = protectedIdsSnapshot,
            protectedFolders = protectedFolders,
            nowMs = now
        )
        val today = Instant.ofEpochMilli(now).atZone(zoneId).toLocalDate()
        val screenshotInbox = ScreenshotInboxClassifier.buildInbox(
            items = activeMedia,
            insights = insights,
            factsByMediaId = screenshotFacts,
            now = today
        )
        val timeMachine = GalleryTimeMachine.build(
            items = activeMedia,
            decisions = decisions,
            snapshots = gallerySnapshots,
            zoneId = zoneId,
            nowMs = now
        )
        val radarReport = ClutterRadar.scan(
            items = activeMedia,
            insights = insights,
            decisions = decisions,
            isEnabled = settingsSnapshot.radarEnabled,
            baselineAtMs = settingsSnapshot.radarBaselineAtMs,
            nowMs = now,
            protectedIds = protectedIdsSnapshot,
            protectedFolders = protectedFolders
        )
        val wrappedRecap = GalleryWrapped.build(
            items = activeMedia,
            decisions = decisions,
            insights = insights,
            weeklyStats = weeklyStats ?: _uiState.value.weeklyStats,
            protectedIds = protectedIdsSnapshot,
            year = today.year,
            zoneId = zoneId,
            protectedFolders = protectedFolders
        )

        return DerivedGallerySnapshot(
            cleanupPlan = plan,
            similarClusters = clusters,
            activeSimilarClusters = activeClusters,
            missions = missions,
            monthSummaries = months,
            folderSummaries = folders,
            storageBreakdown = breakdown,
            stagedBinItems = stagedBin,
            stagedBinBytes = stagedBytes,
            favoriteItems = favorites,
            screenshotInbox = screenshotInbox,
            simulatorOptions = simulatorOptions,
            timeMachine = timeMachine,
            radarReport = radarReport,
            wrappedRecap = wrappedRecap,
            totalPhotosCount = activeMedia.size,
            totalUnsortedCount = unsortedCount,
            totalKeptCount = keptCount,
            totalMaybeCount = maybeCount
        )
    }

    private fun applySnapshot(
        state: SiftUiState,
        snapshot: DerivedGallerySnapshot
    ): SiftUiState {
        val updated = state.copy(
            cleanupPlan = snapshot.cleanupPlan,
            similarClusters = snapshot.similarClusters,
            activeSimilarClusters = snapshot.activeSimilarClusters,
            missions = snapshot.missions,
            monthSummaries = snapshot.monthSummaries,
            folderSummaries = snapshot.folderSummaries,
            storageBreakdown = snapshot.storageBreakdown,
            stagedBinItems = snapshot.stagedBinItems,
            stagedBinBytes = snapshot.stagedBinBytes,
            favoriteItems = snapshot.favoriteItems,
            screenshotInbox = snapshot.screenshotInbox,
            simulatorOptions = snapshot.simulatorOptions,
            timeMachine = snapshot.timeMachine,
            radarReport = snapshot.radarReport,
            wrappedRecap = snapshot.wrappedRecap,
            totalPhotosCount = snapshot.totalPhotosCount,
            totalUnsortedCount = snapshot.totalUnsortedCount,
            totalKeptCount = snapshot.totalKeptCount,
            totalMaybeCount = snapshot.totalMaybeCount
        )
        return updated.copy(
            storageAccounting = StorageAccountingRules.summarize(
                ledger = updated.removalLedger,
                potentialSavingsBytes = snapshot.cleanupPlan.potentialBytes,
                selectedBytes = snapshot.cleanupPlan.selectedBytes,
                stagedBytes = snapshot.stagedBinBytes,
                observedFreeSpaceDeltaBytes = updated.storageAccounting.observedFreeSpaceDeltaBytes
            )
        )
    }

    companion object {
        const val AUTOPILOT_ONE_GB: Long = 1L shl 30
    }

    class Factory(
        private val galleryDataSource: GalleryDataSource,
        private val triageStore: TriageStore,
        private val settingsRepository: SettingsRepository,
        private val trashCoordinator: TrashCoordinator,
        private val mediaAnalyzer: MediaAnalyzer,
        private val widgetSync: WidgetSync = NoOpWidgetSync,
        private val pendingTrashStore: PendingTrashStore? = null
    ) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T {
            return SiftViewModel(
                galleryDataSource = galleryDataSource,
                triageStore = triageStore,
                settingsRepository = settingsRepository,
                trashCoordinator = trashCoordinator,
                mediaAnalyzer = mediaAnalyzer,
                widgetSync = widgetSync,
                pendingTrashStore = pendingTrashStore
            ) as T
        }
    }
}
