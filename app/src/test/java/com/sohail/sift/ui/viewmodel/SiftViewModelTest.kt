package com.sohail.sift.ui.viewmodel

import com.sohail.sift.data.analysis.AnalysisProgress
import com.sohail.sift.data.local.SettingsRepository
import com.sohail.sift.data.local.TriageStore
import com.sohail.sift.data.local.WidgetSnapshot
import com.sohail.sift.data.local.WidgetSync
import com.sohail.sift.data.media.AlbumSaveResult
import com.sohail.sift.data.media.GalleryDataSource
import com.sohail.sift.data.media.MediaAccessLevel
import com.sohail.sift.data.media.MediaAnalyzer
import com.sohail.sift.data.media.MediaExifDetails
import com.sohail.sift.data.media.TrashCommitResult
import com.sohail.sift.data.media.TrashCoordinator
import com.sohail.sift.data.model.MediaInsight
import com.sohail.sift.data.model.MediaItem
import com.sohail.sift.data.model.MissionType
import com.sohail.sift.data.model.ScreenshotCategory
import com.sohail.sift.data.model.ThemePreference
import com.sohail.sift.data.model.ThemeSkin
import com.sohail.sift.data.model.TriageDecision
import com.sohail.sift.data.model.UserSettings
import com.sohail.sift.domain.BackupCodec
import com.sohail.sift.domain.CleanupCategory
import com.sohail.sift.domain.DecisionLogEntry
import com.sohail.sift.domain.ExactDigest
import com.sohail.sift.domain.GallerySnapshotRecord
import com.sohail.sift.domain.InspectionCoverage
import com.sohail.sift.domain.PrivacyRisk
import com.sohail.sift.domain.RemovalLedgerEntry
import com.sohail.sift.domain.RemovalOutcome
import com.sohail.sift.domain.SavedCleanupPlan
import com.sohail.sift.domain.ScreenshotFacts
import com.sohail.sift.domain.ScreenshotInboxSection
import com.sohail.sift.domain.SmartCollection
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.time.ZoneId

@OptIn(ExperimentalCoroutinesApi::class)
class SiftViewModelTest {

    private val testDispatcher = StandardTestDispatcher()

    @Before
    fun setup() {
        Dispatchers.setMain(testDispatcher)
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    @Test
    fun `full workflow loads gallery swipes undo restores and commits trash cleanly`() = runTest {
        val sampleItems = mutableListOf(
            media(1L, "Screenshot_01.png", "Screenshots", 1_500_000L),
            media(2L, "WA_meme.jpg", "WhatsApp Images", 800_000L),
            media(3L, "blurry.jpg", "Camera", 2_200_000L)
        )
        val fakeGallery = FakeGalleryDataSource(sampleItems)
        val fakeStore = FakeTriageStore()
        val fakeSettings = FakeSettingsRepository()
        val fakeTrash = FakeTrashCoordinator(fakeGallery)
        val fakeAnalyzer = FakeMediaAnalyzer(
            mapOf(
                3L to MediaInsight(3L, 100L, dHash = 11L, sharpnessScore = 8.0, meanBrightness = 100.0, isAnalyzed = true)
            )
        )

        val viewModel = SiftViewModel(
            galleryDataSource = fakeGallery,
            triageStore = fakeStore,
            settingsRepository = fakeSettings,
            trashCoordinator = fakeTrash,
            mediaAnalyzer = fakeAnalyzer,
            nowProvider = { 1_765_800_000_000L },
            zoneId = ZoneId.of("UTC"),
            computeDispatcher = testDispatcher
        )

        viewModel.onAccessLevelUpdated(MediaAccessLevel.FULL)
        advanceUntilIdle()

        val initial = viewModel.uiState.value
        assertEquals(3, initial.totalPhotosCount)
        assertEquals(1, initial.missions.first { it.type == MissionType.BLURRY_OR_DARK }.itemCount)

        // Open Screenshots mission and swipe left (STAGED_BIN)
        val screenshotsMission = initial.missions.first { it.type == MissionType.SCREENSHOTS }
        viewModel.openMission(screenshotsMission)
        advanceUntilIdle()
        assertTrue(viewModel.uiState.value.isSwipeDeckOpen)

        viewModel.swipeCurrent(TriageDecision.STAGED_BIN)
        advanceUntilIdle()
        assertEquals(1, viewModel.uiState.value.stagedBinItems.size)
        assertEquals(1_500_000L, viewModel.uiState.value.stagedBinBytes)

        // Undo reverts staged bin and store persistence
        viewModel.undoLastAction()
        advanceUntilIdle()
        assertEquals(0, viewModel.uiState.value.stagedBinItems.size)
        assertNull(fakeStore.decisions[1L])

        // Re-swipe to bin and commit to phone trash. The fake coordinator removes the item
        // during the Android request, before Sift runs its post-confirmation check.
        viewModel.swipeCurrent(TriageDecision.STAGED_BIN)
        advanceUntilIdle()
        viewModel.commitStagedItemsToPhoneTrash()
        advanceUntilIdle()

        // Trash coordinator returned CompletedImmediately -> verify stats and store update
        assertEquals(1_500_000L, viewModel.uiState.value.totalCommittedReclaimedBytes)
        assertEquals(TriageDecision.COMMITTED_TRASH, fakeStore.decisions[1L])
        assertEquals(0, viewModel.uiState.value.stagedBinItems.size)
        assertFalse(viewModel.uiState.value.allMedia.any { it.id == 1L })
    }

    @Test
    fun `resolving similar cluster keeps best and stages rest then reset restores non-committed queue`() = runTest {
        val baseTime = 1_700_000_000_000L
        val items = mutableListOf(
            media(10L, "burst_1.jpg", "Camera", 3_000_000L, dateTakenMs = baseTime),
            media(11L, "burst_2.jpg", "Camera", 3_200_000L, dateTakenMs = baseTime + 2_000L),
            media(12L, "burst_3.jpg", "Camera", 2_800_000L, dateTakenMs = baseTime + 4_000L)
        )
        val insights = mapOf(
            10L to MediaInsight(10L, 100L, dHash = 0b1010L, sharpnessScore = 120.0, meanBrightness = 110.0, isAnalyzed = true),
            11L to MediaInsight(11L, 100L, dHash = 0b1011L, sharpnessScore = 450.0, meanBrightness = 115.0, isAnalyzed = true),
            12L to MediaInsight(12L, 100L, dHash = 0b1010L, sharpnessScore = 90.0, meanBrightness = 112.0, isAnalyzed = true)
        )
        val fakeStore = FakeTriageStore()
        val viewModel = SiftViewModel(
            galleryDataSource = FakeGalleryDataSource(items),
            triageStore = fakeStore,
            settingsRepository = FakeSettingsRepository(),
            trashCoordinator = FakeTrashCoordinator(),
            mediaAnalyzer = FakeMediaAnalyzer(insights),
            nowProvider = { baseTime + 100_000L },
            zoneId = ZoneId.of("UTC"),
            computeDispatcher = testDispatcher
        )

        viewModel.onAccessLevelUpdated(MediaAccessLevel.FULL)
        advanceUntilIdle()

        val similarMission = viewModel.uiState.value.missions.first { it.type == MissionType.SIMILAR_SHOTS }
        viewModel.openMission(similarMission)
        assertTrue(viewModel.uiState.value.isSimilarCompareOpen)

        val cluster = viewModel.uiState.value.activeSimilarClusters.first()
        assertEquals(11L, cluster.sharpestMediaId)
        viewModel.resolveClusterKeepSelected(cluster, setOf(11L))
        advanceUntilIdle()

        assertEquals(2, viewModel.uiState.value.stagedBinItems.size)
        assertEquals(5_800_000L, viewModel.uiState.value.stagedBinBytes)

        // Restore all from bin
        viewModel.restoreAllFromBin()
        advanceUntilIdle()
        assertEquals(0, viewModel.uiState.value.stagedBinItems.size)

        // Reset sorting history clears non-committed decisions
        viewModel.resetSortingHistory()
        advanceUntilIdle()
        assertEquals(3, viewModel.uiState.value.totalUnsortedCount)
    }

    @Test
    fun `canceling trash confirmation preserves bin and month folder details settings work`() = runTest {
        val items = mutableListOf(
            media(20L, "pic1.jpg", "Camera", 1_000_000L, dateTakenMs = 1_765_800_000_000L),
            media(21L, "pic2.jpg", "Download", 2_000_000L, dateTakenMs = 1_765_800_000_000L)
        )
        val trashCoordinator = ConfirmRequiredTrashCoordinator()
        val viewModel = SiftViewModel(
            galleryDataSource = FakeGalleryDataSource(items),
            triageStore = FakeTriageStore(),
            settingsRepository = FakeSettingsRepository(),
            trashCoordinator = trashCoordinator,
            mediaAnalyzer = FakeMediaAnalyzer(emptyMap()),
            nowProvider = { 1_765_800_000_000L },
            zoneId = ZoneId.of("UTC"),
            computeDispatcher = testDispatcher
        )

        viewModel.onAccessLevelUpdated(MediaAccessLevel.FULL)
        advanceUntilIdle()

        // Settings updates
        viewModel.updateSwapLeftRight(true)
        viewModel.updateHapticsEnabled(false)
        viewModel.updateAutoplayVideos(false)
        viewModel.updateShowFilmstrip(false)
        viewModel.updateThemePreference(ThemePreference.LIGHT)
        advanceUntilIdle()
        assertTrue(viewModel.uiState.value.settings.swapLeftRight)
        assertFalse(viewModel.uiState.value.settings.hapticsEnabled)
        assertEquals(ThemePreference.LIGHT, viewModel.uiState.value.settings.themePreference)

        // Open by folder and favorite item 21, then unstar
        val downloadFolder = viewModel.uiState.value.folderSummaries.first { it.bucketName == "Download" }
        viewModel.openFolderBucket(downloadFolder)
        advanceUntilIdle()
        assertTrue(viewModel.uiState.value.isSwipeDeckOpen)
        viewModel.swipeCurrent(TriageDecision.FAVORITE)
        advanceUntilIdle()
        assertEquals(1, viewModel.uiState.value.favoriteItems.size)
        viewModel.removeFromFavorites(21L)
        advanceUntilIdle()
        assertEquals(0, viewModel.uiState.value.favoriteItems.size)
        viewModel.closeFocusedStudio()

        // Open by month, swipe to bin, test cancel confirmation preserves item in Bin
        val month = viewModel.uiState.value.monthSummaries.first()
        viewModel.openMonthBucket(month)
        advanceUntilIdle()
        viewModel.swipeCurrent(TriageDecision.STAGED_BIN)
        advanceUntilIdle()
        assertEquals(1, viewModel.uiState.value.stagedBinItems.size)

        viewModel.commitStagedItemsToPhoneTrash(permanent = false)
        advanceUntilIdle()
        assertEquals(1, viewModel.uiState.value.stagedBinItems.size)
        assertEquals("Requires confirmation", viewModel.uiState.value.bannerMessage)
        viewModel.dismissBanner()
        assertNull(viewModel.uiState.value.bannerMessage)

        // Inspect details & restore single item
        viewModel.openDetailsFor(items[0])
        advanceUntilIdle()
        assertEquals(items[0].id, viewModel.uiState.value.selectedDetailItem?.id)
        viewModel.closeDetails()
        viewModel.restoreItemFromBin(20L)
        advanceUntilIdle()
        assertEquals(0, viewModel.uiState.value.stagedBinItems.size)
    }

    @Test
    fun `grid batch bin and deck filter update active deck cleanly with undo`() = runTest {
        val items = mutableListOf(
            media(30L, "small.jpg", "Download", 400_000L, dateTakenMs = 1000L),
            media(31L, "huge.jpg", "Download", 9_000_000L, dateTakenMs = 2000L),
            media(32L, "mid.jpg", "Camera", 2_000_000L, dateTakenMs = 3000L)
        )
        val viewModel = SiftViewModel(
            galleryDataSource = FakeGalleryDataSource(items),
            triageStore = FakeTriageStore(),
            settingsRepository = FakeSettingsRepository(),
            trashCoordinator = FakeTrashCoordinator(),
            mediaAnalyzer = FakeMediaAnalyzer(emptyMap()),
            nowProvider = { 10_000L },
            zoneId = ZoneId.of("UTC"),
            computeDispatcher = testDispatcher
        )

        viewModel.onAccessLevelUpdated(MediaAccessLevel.FULL)
        advanceUntilIdle()

        val allMission = viewModel.uiState.value.missions.first { it.type == MissionType.ALL_UNSORTED }
        viewModel.openMission(allMission)
        advanceUntilIdle()

        viewModel.updateDeckFilter(
            com.sohail.sift.data.model.DeckFilter(
                sortOrder = com.sohail.sift.data.model.DeckSortOrder.LARGEST_FIRST
            )
        )
        advanceUntilIdle()
        assertEquals(31L, viewModel.uiState.value.sessionEngine.currentItem?.id)

        // Batch bin two items from grid mode and undo
        viewModel.toggleDeckGridMode()
        assertTrue(viewModel.uiState.value.isGridModeInDeck)
        viewModel.batchBinFromDeck(setOf(30L, 31L))
        advanceUntilIdle()
        assertFalse(viewModel.uiState.value.isGridModeInDeck)
        assertEquals(2, viewModel.uiState.value.stagedBinItems.size)
        assertEquals(1, viewModel.uiState.value.totalUnsortedCount)

        viewModel.undoLastAction()
        advanceUntilIdle()
        assertEquals(0, viewModel.uiState.value.stagedBinItems.size)
        assertEquals(3, viewModel.uiState.value.totalUnsortedCount)
    }

    @Test
    fun `saving to custom album copies or moves originals safely and promotes preset`() = runTest {
        val meme1 = media(101L, "meme_01.jpg", "WhatsApp Images", 1_000_000L)
        val meme2 = media(102L, "meme_02.jpg", "Download", 2_000_000L)
        val fakeGallery = FakeGalleryDataSource(mutableListOf(meme1, meme2))
        val fakeSettings = FakeSettingsRepository()

        val viewModel = SiftViewModel(
            galleryDataSource = fakeGallery,
            triageStore = FakeTriageStore(),
            settingsRepository = fakeSettings,
            trashCoordinator = FakeTrashCoordinator(),
            mediaAnalyzer = FakeMediaAnalyzer(emptyMap()),
            nowProvider = { 50_000L },
            zoneId = ZoneId.of("UTC"),
            computeDispatcher = testDispatcher
        )

        viewModel.onAccessLevelUpdated(MediaAccessLevel.FULL)
        advanceUntilIdle()

        // 1. Copy meme1 to custom album "Dank Memes" -> source kept, copy added under "Dank Memes"
        viewModel.openAlbumPicker(listOf(meme1))
        assertEquals(1, viewModel.uiState.value.albumPickerTargetItems.size)
        viewModel.saveTargetsToAlbum("Dank Memes", moveToBinAfterCopy = false)
        advanceUntilIdle()

        val afterCopy = viewModel.uiState.value
        assertTrue(afterCopy.albumPickerTargetItems.isEmpty())
        assertEquals("Dank Memes", afterCopy.settings.savedAlbums.first())
        assertEquals(TriageDecision.KEPT, afterCopy.decisions[meme1.id])
        val copiedMeme = afterCopy.allMedia.firstOrNull { it.bucketName == "Dank Memes" }
        assertTrue(copiedMeme != null)
        assertEquals(TriageDecision.KEPT, afterCopy.decisions[copiedMeme!!.id])
        assertTrue(afterCopy.stagedBinItems.isEmpty())

        // 2. Move meme2 to "Memes" -> copy saved & kept, original meme2 moved to Staging Bin
        viewModel.openAlbumPicker(listOf(meme2))
        viewModel.saveTargetsToAlbum("Memes", moveToBinAfterCopy = true)
        advanceUntilIdle()

        val afterMove = viewModel.uiState.value
        assertEquals(TriageDecision.STAGED_BIN, afterMove.decisions[meme2.id])
        assertEquals(listOf(meme2), afterMove.stagedBinItems)
        assertTrue(afterMove.allMedia.any { it.bucketName == "Memes" })
        assertEquals("Memes", afterMove.settings.savedAlbums.first())
    }

    @Test
    fun `partial to full access refreshes and items restored outside app leave committed trash`() = runTest {
        val items = mutableListOf(media(301L, "visible.jpg", "Camera", 1_000_000L))
        val gallery = FakeGalleryDataSource(items)
        val store = FakeTriageStore()
        val viewModel = SiftViewModel(
            galleryDataSource = gallery,
            triageStore = store,
            settingsRepository = FakeSettingsRepository(),
            trashCoordinator = FakeTrashCoordinator(),
            mediaAnalyzer = FakeMediaAnalyzer(emptyMap()),
            nowProvider = { 10_000L },
            zoneId = ZoneId.of("UTC"),
            computeDispatcher = testDispatcher
        )

        viewModel.onAccessLevelUpdated(MediaAccessLevel.PARTIAL)
        advanceUntilIdle()
        assertEquals(1, viewModel.uiState.value.allMedia.size)

        gallery.items.add(media(302L, "new.jpg", "Camera", 2_000_000L))
        viewModel.onAccessLevelUpdated(MediaAccessLevel.FULL)
        advanceUntilIdle()
        assertEquals(2, viewModel.uiState.value.allMedia.size)

        store.upsertDecision(301L, TriageDecision.COMMITTED_TRASH, 1_000_000L, 1_000L)
        viewModel.refreshLibrary()
        advanceUntilIdle()
        assertTrue(viewModel.uiState.value.allMedia.any { it.id == 301L })
        assertNull(viewModel.uiState.value.decisions[301L])
        assertNull(store.decisions[301L])
    }

    @Test
    fun `bin remaining same folder uses full library when deck is closed`() = runTest {
        val items = mutableListOf(
            media(401L, "a.jpg", "Camera", 1_000_000L),
            media(402L, "b.jpg", "Camera", 2_000_000L),
            media(403L, "c.jpg", "Download", 3_000_000L)
        )
        val viewModel = SiftViewModel(
            galleryDataSource = FakeGalleryDataSource(items),
            triageStore = FakeTriageStore(),
            settingsRepository = FakeSettingsRepository(),
            trashCoordinator = FakeTrashCoordinator(),
            mediaAnalyzer = FakeMediaAnalyzer(emptyMap()),
            nowProvider = { 10_000L },
            zoneId = ZoneId.of("UTC"),
            computeDispatcher = testDispatcher
        )

        viewModel.onAccessLevelUpdated(MediaAccessLevel.FULL)
        advanceUntilIdle()
        viewModel.binRemainingFromSameFolder(items[0])
        advanceUntilIdle()

        val state = viewModel.uiState.value
        assertEquals(TriageDecision.STAGED_BIN, state.decisions[401L])
        assertEquals(TriageDecision.STAGED_BIN, state.decisions[402L])
        assertNull(state.decisions[403L])
        assertEquals(2, state.stagedBinItems.size)
    }

    @Test
    fun `album save skip advances deck and save failure resets card and saving flag`() = runTest {
        val items = mutableListOf(
            media(501L, "a.jpg", "Camera", 1_000_000L),
            media(502L, "b.jpg", "Camera", 2_000_000L)
        )
        val gallery = FakeGalleryDataSource(items)
        val viewModel = SiftViewModel(
            galleryDataSource = gallery,
            triageStore = FakeTriageStore(),
            settingsRepository = FakeSettingsRepository(),
            trashCoordinator = FakeTrashCoordinator(),
            mediaAnalyzer = FakeMediaAnalyzer(emptyMap()),
            nowProvider = { 10_000L },
            zoneId = ZoneId.of("UTC"),
            computeDispatcher = testDispatcher
        )

        viewModel.onAccessLevelUpdated(MediaAccessLevel.FULL)
        advanceUntilIdle()
        val allMission = viewModel.uiState.value.missions.first { it.type == MissionType.ALL_UNSORTED }
        viewModel.openMission(allMission)
        advanceUntilIdle()
        assertEquals(501L, viewModel.uiState.value.sessionEngine.currentItem?.id)

        gallery.skippedIds.add(501L)
        viewModel.saveSingleItemDirectToAlbum(items[0], "Memes")
        advanceUntilIdle()
        assertEquals(TriageDecision.KEPT, viewModel.uiState.value.decisions[501L])
        assertEquals(502L, viewModel.uiState.value.sessionEngine.currentItem?.id)

        val beforeNonce = viewModel.uiState.value.deckCardResetNonce
        gallery.failAllSaves = true
        viewModel.openAlbumPicker(listOf(items[1]))
        viewModel.saveTargetsToAlbum("Memes", moveToBinAfterCopy = false)
        advanceUntilIdle()
        val after = viewModel.uiState.value
        assertFalse(after.isSavingToAlbum)
        assertEquals(beforeNonce + 1, after.deckCardResetNonce)
        assertEquals(502L, after.sessionEngine.currentItem?.id)

        gallery.failAllSaves = false
        gallery.throwOnSave = true
        viewModel.openAlbumPicker(listOf(items[1]))
        viewModel.saveTargetsToAlbum("Memes", moveToBinAfterCopy = false)
        advanceUntilIdle()
        assertFalse(viewModel.uiState.value.isSavingToAlbum)
        assertEquals(beforeNonce + 2, viewModel.uiState.value.deckCardResetNonce)
    }

    @Test
    fun `swipe shows undo banner and album save undo restores decisions and removes copies`() = runTest {
        val item = media(601L, "shot.jpg", "Camera", 1_000_000L)
        val gallery = FakeGalleryDataSource(mutableListOf(item))
        val store = FakeTriageStore()
        val viewModel = SiftViewModel(
            galleryDataSource = gallery,
            triageStore = store,
            settingsRepository = FakeSettingsRepository(),
            trashCoordinator = FakeTrashCoordinator(),
            mediaAnalyzer = FakeMediaAnalyzer(emptyMap()),
            nowProvider = { 50_000L },
            zoneId = ZoneId.of("UTC"),
            computeDispatcher = testDispatcher
        )

        viewModel.onAccessLevelUpdated(MediaAccessLevel.FULL)
        advanceUntilIdle()
        val allMission = viewModel.uiState.value.missions.first { it.type == MissionType.ALL_UNSORTED }
        viewModel.openMission(allMission)
        advanceUntilIdle()

        viewModel.swipeCurrent(TriageDecision.STAGED_BIN)
        advanceUntilIdle()
        assertEquals("Moved to Bin", viewModel.uiState.value.bannerMessage)
        assertEquals("Undo", viewModel.uiState.value.bannerActionLabel)

        viewModel.undoLastAction()
        advanceUntilIdle()
        assertNull(viewModel.uiState.value.decisions[601L])

        viewModel.saveSingleItemDirectToAlbum(item, "Memes")
        advanceUntilIdle()
        assertTrue(viewModel.uiState.value.allMedia.any { it.bucketName == "Memes" })
        assertEquals("Undo", viewModel.uiState.value.bannerActionLabel)

        viewModel.undoLastAction()
        advanceUntilIdle()
        val afterUndo = viewModel.uiState.value
        assertFalse(afterUndo.allMedia.any { it.bucketName == "Memes" })
        assertNull(afterUndo.decisions[601L])
        assertTrue(gallery.deletedUris.isNotEmpty())

        // Shake-to-shuffle jumps away from the current card
        viewModel.undoLastAction()
        val two = mutableListOf(
            media(611L, "a.jpg", "Camera", 1_000_000L, dateTakenMs = 3_000L),
            media(612L, "b.jpg", "Camera", 1_000_000L, dateTakenMs = 2_000L),
            media(613L, "c.jpg", "Camera", 1_000_000L, dateTakenMs = 1_000L)
        )
        val shuffleVm = SiftViewModel(
            galleryDataSource = FakeGalleryDataSource(two),
            triageStore = FakeTriageStore(),
            settingsRepository = FakeSettingsRepository(),
            trashCoordinator = FakeTrashCoordinator(),
            mediaAnalyzer = FakeMediaAnalyzer(emptyMap()),
            nowProvider = { 50_000L },
            zoneId = ZoneId.of("UTC"),
            computeDispatcher = testDispatcher
        )
        shuffleVm.onAccessLevelUpdated(MediaAccessLevel.FULL)
        advanceUntilIdle()
        shuffleVm.openMission(shuffleVm.uiState.value.missions.first { it.type == MissionType.ALL_UNSORTED })
        advanceUntilIdle()
        assertEquals(0, shuffleVm.uiState.value.sessionEngine.currentIndex)
        shuffleVm.shuffleToRandomCard()
        assertTrue(shuffleVm.uiState.value.sessionEngine.currentIndex in 1..2)
    }

    @Test
    fun `new sensory theme and security settings update state`() = runTest {
        val viewModel = SiftViewModel(
            galleryDataSource = FakeGalleryDataSource(mutableListOf(media(701L, "x.jpg", "Camera", 1_000_000L))),
            triageStore = FakeTriageStore(),
            settingsRepository = FakeSettingsRepository(),
            trashCoordinator = FakeTrashCoordinator(),
            mediaAnalyzer = FakeMediaAnalyzer(emptyMap()),
            nowProvider = { 50_000L },
            zoneId = ZoneId.of("UTC"),
            computeDispatcher = testDispatcher
        )
        viewModel.onAccessLevelUpdated(MediaAccessLevel.FULL)
        advanceUntilIdle()
        viewModel.updateThemeSkin(ThemeSkin.NEON_ARCADE)
        viewModel.updateSwipeSoundsEnabled(false)
        viewModel.updateShakeToShuffleEnabled(false)
        viewModel.updateVoiceSwipeEnabled(true)
        viewModel.updateAppLockEnabled(true)
        viewModel.updateBlockScreenshots(false)
        advanceUntilIdle()
        val settings = viewModel.uiState.value.settings
        assertEquals(ThemeSkin.NEON_ARCADE, settings.themeSkin)
        assertFalse(settings.swipeSoundsEnabled)
        assertFalse(settings.shakeToShuffleEnabled)
        assertTrue(settings.voiceSwipeEnabled)
        assertTrue(settings.appLockEnabled)
        assertFalse(settings.blockScreenshots)
    }

    @Test
    fun `ocr receipt mission, corner flick save, widget sprint launch, and streak sync work together`() = runTest {
        val receipt = media(201L, "Screenshot_UPI.png", "Screenshots", 900_000L)
        val meme = media(202L, "Screenshot_Meme.png", "Screenshots", 750_000L)
        val fakeGallery = FakeGalleryDataSource(mutableListOf(receipt, meme))
        val fakeStore = FakeTriageStore()
        val fakeSettings = FakeSettingsRepository()
        val fakeWidget = FakeWidgetSync()

        val viewModel = SiftViewModel(
            galleryDataSource = fakeGallery,
            triageStore = fakeStore,
            settingsRepository = fakeSettings,
            trashCoordinator = FakeTrashCoordinator(),
            mediaAnalyzer = FakeMediaAnalyzer(
                mapOf(
                    receipt.id to MediaInsight(
                        receipt.id, 100L, 10L, 20.0, 180.0,
                        isAnalyzed = true,
                        screenshotCategory = ScreenshotCategory.OTP_CODE
                    ),
                    meme.id to MediaInsight(
                        meme.id, 100L, 200L, 20.0, 120.0,
                        isAnalyzed = true,
                        screenshotCategory = ScreenshotCategory.MEME_QUOTE
                    )
                )
            ),
            widgetSync = fakeWidget,
            nowProvider = { 1_765_800_000_000L },
            zoneId = ZoneId.of("UTC"),
            computeDispatcher = testDispatcher
        )

        // Simulate widget "Clear 25 now" deep link arriving before library finishes loading
        viewModel.requestQuickSprintLaunch()
        viewModel.onAccessLevelUpdated(MediaAccessLevel.FULL)
        advanceUntilIdle()

        val loaded = viewModel.uiState.value
        assertTrue(loaded.isSwipeDeckOpen)
        assertEquals(MissionType.QUICK_SPRINT, loaded.activeMission?.type)
        assertEquals(1, loaded.missions.first { it.type == MissionType.OTP_CODES }.itemCount)
        assertTrue(fakeWidget.published.isNotEmpty())
        assertEquals(2, fakeWidget.published.last().unsortedCount)

        // Flick meme directly to Top-Left corner pocket ("Memes") -> copies & updates weekly streak
        viewModel.saveSingleItemDirectToAlbum(meme, "Memes")
        advanceUntilIdle()

        val updated = viewModel.uiState.value
        assertEquals(TriageDecision.KEPT, updated.decisions[meme.id])
        assertTrue(updated.allMedia.any { it.bucketName == "Memes" })
        assertTrue(updated.weeklyStats.todayTriagedCount >= 1)
        assertTrue(updated.weeklyStats.streakDays >= 1)
    }

    @Test
    fun `same folder bin and undo restores every collected decision`() = runTest {
        val items = mutableListOf(
            media(801L, "a.jpg", "Camera", 1_000_000L),
            media(802L, "b.jpg", "Camera", 2_000_000L),
            media(803L, "c.jpg", "Download", 3_000_000L)
        )
        val store = FakeTriageStore()
        val viewModel = SiftViewModel(
            galleryDataSource = FakeGalleryDataSource(items),
            triageStore = store,
            settingsRepository = FakeSettingsRepository(),
            trashCoordinator = FakeTrashCoordinator(),
            mediaAnalyzer = FakeMediaAnalyzer(emptyMap()),
            nowProvider = { 10_000L },
            zoneId = ZoneId.of("UTC"),
            computeDispatcher = testDispatcher
        )
        viewModel.onAccessLevelUpdated(MediaAccessLevel.FULL)
        advanceUntilIdle()
        viewModel.binRemainingFromSameFolder(items[0])
        advanceUntilIdle()
        assertEquals(TriageDecision.STAGED_BIN, viewModel.uiState.value.decisions[802L])
        assertEquals(TriageDecision.STAGED_BIN, store.decisions[802L])

        viewModel.undoLastAction()
        advanceUntilIdle()
        assertNull(viewModel.uiState.value.decisions[801L])
        assertNull(viewModel.uiState.value.decisions[802L])
        assertNull(store.decisions[801L])
        assertNull(store.decisions[802L])
        assertTrue(viewModel.uiState.value.stagedBinItems.isEmpty())
    }

    @Test
    fun `album save undo restores cover and failure keeps saved copies`() = runTest {
        val items = mutableListOf(media(811L, "shot.jpg", "Camera", 1_000_000L))
        val gallery = FakeGalleryDataSource(items)
        val store = FakeTriageStore()
        val settings = FakeSettingsRepository()
        val viewModel = SiftViewModel(
            galleryDataSource = gallery,
            triageStore = store,
            settingsRepository = settings,
            trashCoordinator = FakeTrashCoordinator(),
            mediaAnalyzer = FakeMediaAnalyzer(emptyMap()),
            nowProvider = { 50_000L },
            zoneId = ZoneId.of("UTC"),
            computeDispatcher = testDispatcher
        )
        viewModel.onAccessLevelUpdated(MediaAccessLevel.FULL)
        advanceUntilIdle()

        // Defaults and weekly goal setting
        assertFalse(viewModel.uiState.value.settings.blockScreenshots)
        assertEquals(50, viewModel.uiState.value.settings.weeklyGoal)
        viewModel.updateWeeklyGoal(100)
        advanceUntilIdle()
        assertEquals(100, viewModel.uiState.value.settings.weeklyGoal)

        viewModel.saveSingleItemDirectToAlbum(items[0], "Memes")
        advanceUntilIdle()
        val copy = gallery.items.first { it.bucketName == "Memes" }
        assertEquals(copy.uriString, viewModel.uiState.value.settings.albumLastSavedUris["memes"])
        assertEquals(copy.uriString, settings.settingsFlow.first().albumLastSavedUris["memes"])

        // Failed copy deletion must keep the saved state and show an error
        gallery.deleteReturnsZero = true
        viewModel.undoLastAction()
        advanceUntilIdle()
        val failed = viewModel.uiState.value
        assertTrue(failed.bannerMessage.orEmpty().contains("Couldn't remove all saved copies"))
        assertTrue(failed.allMedia.any { it.id == copy.id })
        assertEquals(TriageDecision.KEPT, failed.decisions[811L])
        assertEquals(copy.uriString, failed.settings.albumLastSavedUris["memes"])

        // A clean save then undo restores the previous cover and stores Undone only on success
        gallery.deleteReturnsZero = false
        viewModel.saveSingleItemDirectToAlbum(items[0], "Memes")
        advanceUntilIdle()
        val secondCopy = gallery.items.first { it.bucketName == "Memes" && it.id != copy.id }
        assertEquals(secondCopy.uriString, viewModel.uiState.value.settings.albumLastSavedUris["memes"])
        viewModel.undoLastAction()
        advanceUntilIdle()
        val undone = viewModel.uiState.value
        assertEquals("Undone", undone.bannerMessage)
        assertEquals(copy.uriString, undone.settings.albumLastSavedUris["memes"])
        assertFalse(undone.allMedia.any { it.id == secondCopy.id })
        assertEquals(TriageDecision.KEPT, undone.decisions[811L])
    }

    @Test
    fun `share options always open sheet even when strip setting is off`() = runTest {
        val item = media(821L, "pic.jpg", "Camera", 1_000L)
        val viewModel = SiftViewModel(
            galleryDataSource = FakeGalleryDataSource(mutableListOf(item)),
            triageStore = FakeTriageStore(),
            settingsRepository = FakeSettingsRepository(),
            trashCoordinator = FakeTrashCoordinator(),
            mediaAnalyzer = FakeMediaAnalyzer(emptyMap()),
            nowProvider = { 50_000L },
            zoneId = ZoneId.of("UTC"),
            computeDispatcher = testDispatcher
        )
        viewModel.openShareOptions(item)
        assertEquals(item.id, viewModel.uiState.value.pendingShareItem?.id)
    }

    @Test
    fun `protected media and protected folders are rejected at final execution`() = runTest {
        val item = media(2001L, "secret.jpg", "Camera", 1_000_000L)
        val gallery = FakeGalleryDataSource(mutableListOf(item))
        val store = FakeTriageStore()
        val trash = FakeTrashCoordinator(gallery)
        val viewModel = SiftViewModel(
            galleryDataSource = gallery,
            triageStore = store,
            settingsRepository = FakeSettingsRepository(),
            trashCoordinator = trash,
            mediaAnalyzer = FakeMediaAnalyzer(emptyMap()),
            nowProvider = { 50_000L },
            zoneId = ZoneId.of("UTC"),
            computeDispatcher = testDispatcher
        )
        viewModel.onAccessLevelUpdated(MediaAccessLevel.FULL)
        advanceUntilIdle()
        viewModel.openMission(viewModel.uiState.value.missions.first { it.type == MissionType.ALL_UNSORTED })
        advanceUntilIdle()
        viewModel.swipeCurrent(TriageDecision.STAGED_BIN)
        advanceUntilIdle()

        viewModel.setMediaProtected(item.id, true)
        advanceUntilIdle()
        viewModel.commitStagedItemsToPhoneTrash()
        advanceUntilIdle()
        assertEquals(0, trash.moveCalls)
        assertEquals(TriageDecision.STAGED_BIN, store.decisions[item.id])
        assertTrue(gallery.items.any { it.id == item.id })
        assertTrue(viewModel.uiState.value.bannerMessage.orEmpty().contains("protected"))

        viewModel.setMediaProtected(item.id, false)
        viewModel.toggleProtectedFolder("Camera")
        advanceUntilIdle()
        viewModel.commitStagedItemsToPhoneTrash(permanent = true)
        advanceUntilIdle()
        assertEquals(0, trash.moveCalls)
        assertEquals(0, trash.deleteCalls)
        assertEquals(TriageDecision.STAGED_BIN, store.decisions[item.id])
        assertTrue(gallery.items.any { it.id == item.id })
        assertTrue(viewModel.uiState.value.bannerMessage.orEmpty().contains("protected"))
    }

    @Test
    fun `stale decision or changed file identity rejects the staged batch`() = runTest {
        val item = media(2011L, "staged.jpg", "Camera", 1_000_000L)
        val gallery = FakeGalleryDataSource(mutableListOf(item))
        val store = FakeTriageStore()
        val trash = FakeTrashCoordinator(gallery)
        val viewModel = SiftViewModel(
            galleryDataSource = gallery,
            triageStore = store,
            settingsRepository = FakeSettingsRepository(),
            trashCoordinator = trash,
            mediaAnalyzer = FakeMediaAnalyzer(emptyMap()),
            nowProvider = { 50_000L },
            zoneId = ZoneId.of("UTC"),
            computeDispatcher = testDispatcher
        )
        viewModel.onAccessLevelUpdated(MediaAccessLevel.FULL)
        advanceUntilIdle()
        viewModel.openMission(viewModel.uiState.value.missions.first { it.type == MissionType.ALL_UNSORTED })
        advanceUntilIdle()
        viewModel.swipeCurrent(TriageDecision.STAGED_BIN)
        advanceUntilIdle()

        // Change the file facts while the media id stays the same.
        gallery.items[0] = item.copy(sizeBytes = item.sizeBytes + 1L, dateModifiedSec = 777L)
        viewModel.commitStagedItemsToPhoneTrash()
        advanceUntilIdle()
        assertEquals(0, trash.moveCalls)
        assertEquals(TriageDecision.STAGED_BIN, store.decisions[item.id])
        assertTrue(viewModel.uiState.value.bannerMessage.orEmpty().contains("changed"))

        // Restore the snapshot identity, but change the Bin decision on disk.
        gallery.items[0] = item
        store.upsertDecision(item.id, TriageDecision.KEPT, item.sizeBytes, 123L)
        viewModel.commitStagedItemsToPhoneTrash()
        advanceUntilIdle()
        assertEquals(0, trash.moveCalls)
        assertEquals(TriageDecision.KEPT, store.decisions[item.id])
        assertTrue(gallery.items.any { it.id == item.id })
    }

    @Test
    fun `missing retained copy blocks commit of a verified duplicate`() = runTest {
        val now = 1_800_000_000_000L
        val original = media(2101L, "dup_original.jpg", "Camera", 2_000_000L, now - 30 * 86_400_000L)
        val copy = media(2102L, "dup_copy.jpg", "Download", 2_000_000L, now - 10 * 86_400_000L)
        val sha = "c".repeat(64)
        val digests = mapOf(
            original.id to ExactDigest(original.id, original.sizeBytes, original.dateModifiedSec, sha),
            copy.id to ExactDigest(copy.id, copy.sizeBytes, copy.dateModifiedSec, sha)
        )
        val gallery = FakeGalleryDataSource(mutableListOf(original, copy))
        gallery.exactShaById[original.id] = sha
        gallery.exactShaById[copy.id] = sha
        val store = FakeTriageStore()
        val trash = FakeTrashCoordinator(gallery)
        val viewModel = SiftViewModel(
            galleryDataSource = gallery,
            triageStore = store,
            settingsRepository = FakeSettingsRepository(),
            trashCoordinator = trash,
            mediaAnalyzer = FakeMediaAnalyzer(
                mapOf(
                    original.id to MediaInsight(original.id, 100L, 1L, 100.0, 120.0, true, ScreenshotCategory.NONE),
                    copy.id to MediaInsight(copy.id, 100L, 2L, 100.0, 120.0, true, ScreenshotCategory.NONE)
                ),
                digests = digests
            ),
            nowProvider = { now },
            zoneId = ZoneId.of("UTC"),
            computeDispatcher = testDispatcher
        )
        viewModel.onAccessLevelUpdated(MediaAccessLevel.FULL)
        advanceUntilIdle()
        assertTrue(viewModel.uiState.value.cleanupPlan.selectedItems.any { it.item.id == copy.id })
        viewModel.startAutopilotReview()
        advanceUntilIdle()
        viewModel.swipeCurrent(TriageDecision.STAGED_BIN)
        advanceUntilIdle()
        assertEquals(1, viewModel.uiState.value.stagedBinItems.size)

        // The retained original disappears after the plan was made.
        gallery.items.removeAll { it.id == original.id }
        viewModel.commitStagedItemsToPhoneTrash()
        advanceUntilIdle()
        assertEquals(0, trash.moveCalls)
        assertEquals(TriageDecision.STAGED_BIN, store.decisions[copy.id])
        assertTrue(viewModel.uiState.value.bannerMessage.orEmpty().contains("retained copy"))
    }

    @Test
    fun `phone trash is recorded as trashed and never shown as freed space`() = runTest {
        val item = media(2201L, "trash.jpg", "Camera", 1_500_000L)
        val gallery = FakeGalleryDataSource(mutableListOf(item))
        val store = FakeTriageStore()
        val trash = FakeTrashCoordinator(gallery)
        val viewModel = SiftViewModel(
            galleryDataSource = gallery,
            triageStore = store,
            settingsRepository = FakeSettingsRepository(),
            trashCoordinator = trash,
            mediaAnalyzer = FakeMediaAnalyzer(emptyMap()),
            nowProvider = { 50_000L },
            zoneId = ZoneId.of("UTC"),
            computeDispatcher = testDispatcher
        )
        viewModel.onAccessLevelUpdated(MediaAccessLevel.FULL)
        advanceUntilIdle()
        viewModel.openMission(viewModel.uiState.value.missions.first { it.type == MissionType.ALL_UNSORTED })
        advanceUntilIdle()
        viewModel.swipeCurrent(TriageDecision.STAGED_BIN)
        advanceUntilIdle()
        viewModel.commitStagedItemsToPhoneTrash()
        advanceUntilIdle()

        val entry = store.removalLedger[item.id]
        assertEquals(RemovalOutcome.TRASHED, entry?.outcome)
        val accounting = viewModel.uiState.value.storageAccounting
        assertEquals(1_500_000L, accounting.trashedBytes)
        assertEquals(0L, accounting.confirmedRemovedBytes)
        val banner = viewModel.uiState.value.bannerMessage.orEmpty()
        assertTrue(banner.contains("not freed yet"))
        assertFalse(banner.contains("Space freed"))
    }

    @Test
    fun `incomplete deletion verification records nothing and keeps the staged decision`() = runTest {
        val item = media(2211L, "unknown.jpg", "Camera", 900_000L)
        val gallery = FakeGalleryDataSource(mutableListOf(item))
        val store = FakeTriageStore()
        val trash = FakeTrashCoordinator(gallery).apply {
            duringRequest = { gallery.loadIncomplete = true }
        }
        val viewModel = SiftViewModel(
            galleryDataSource = gallery,
            triageStore = store,
            settingsRepository = FakeSettingsRepository(),
            trashCoordinator = trash,
            mediaAnalyzer = FakeMediaAnalyzer(emptyMap()),
            nowProvider = { 50_000L },
            zoneId = ZoneId.of("UTC"),
            computeDispatcher = testDispatcher
        )
        viewModel.onAccessLevelUpdated(MediaAccessLevel.FULL)
        advanceUntilIdle()
        viewModel.openMission(viewModel.uiState.value.missions.first { it.type == MissionType.ALL_UNSORTED })
        advanceUntilIdle()
        viewModel.swipeCurrent(TriageDecision.STAGED_BIN)
        advanceUntilIdle()
        viewModel.commitStagedItemsToPhoneTrash(permanent = true)
        advanceUntilIdle()

        assertTrue(trash.deleteCalls > 0)
        assertEquals(TriageDecision.STAGED_BIN, store.decisions[item.id])
        assertTrue(store.removalLedger.isEmpty())
        assertEquals(0L, viewModel.uiState.value.storageAccounting.confirmedRemovedBytes)
        assertTrue(viewModel.uiState.value.bannerMessage.orEmpty().contains("Could not verify"))
        assertFalse(viewModel.uiState.value.bannerMessage.orEmpty().contains("confirmed"))
    }

    @Test
    fun `partial gallery load skips cache pruning and snapshot writes`() = runTest {
        val item = media(2301L, "visible.jpg", "Camera", 1_000_000L)
        val gallery = FakeGalleryDataSource(mutableListOf(item))
        val store = FakeTriageStore()
        val viewModel = SiftViewModel(
            galleryDataSource = gallery,
            triageStore = store,
            settingsRepository = FakeSettingsRepository(),
            trashCoordinator = FakeTrashCoordinator(gallery),
            mediaAnalyzer = FakeMediaAnalyzer(emptyMap()),
            nowProvider = { 50_000L },
            zoneId = ZoneId.of("UTC"),
            computeDispatcher = testDispatcher
        )
        viewModel.onAccessLevelUpdated(MediaAccessLevel.FULL)
        advanceUntilIdle()
        val snapshotsBefore = store.snapshotUpsertCount
        store.pruneCalls = 0
        store.digests[9999L] = ExactDigest(9999L, 1L, 1L, "stale")
        gallery.loadIncomplete = true
        viewModel.refreshLibrary()
        advanceUntilIdle()

        assertEquals(0, store.pruneCalls)
        assertEquals(snapshotsBefore, store.snapshotUpsertCount)
        assertTrue(store.digests.containsKey(9999L))
        assertEquals(1, viewModel.uiState.value.allMedia.size)
    }

    @Test
    fun `backup import merges protected folders and ids additively`() = runTest {
        val item = media(2401L, "keep.jpg", "Camera", 1_000_000L)
        val store = FakeTriageStore()
        val viewModel = SiftViewModel(
            galleryDataSource = FakeGalleryDataSource(mutableListOf(item)),
            triageStore = store,
            settingsRepository = FakeSettingsRepository(),
            trashCoordinator = FakeTrashCoordinator(),
            mediaAnalyzer = FakeMediaAnalyzer(emptyMap()),
            nowProvider = { 50_000L },
            zoneId = ZoneId.of("UTC"),
            computeDispatcher = testDispatcher
        )
        viewModel.onAccessLevelUpdated(MediaAccessLevel.FULL)
        advanceUntilIdle()
        viewModel.setMediaProtected(item.id, true)
        viewModel.toggleProtectedFolder("Camera")
        advanceUntilIdle()

        val backupJson = BackupCodec.encode(
            decisions = mapOf(item.id to TriageDecision.KEPT),
            settings = UserSettings(protectedFolders = setOf("Receipts"))
        )
        viewModel.importBackup(backupJson)
        advanceUntilIdle()

        val folders = viewModel.uiState.value.settings.protectedFolders
        assertTrue("Camera" in folders)
        assertTrue("Receipts" in folders)
        assertTrue(item.id in viewModel.uiState.value.protectedIds)
        assertTrue(item.id in store.protectedIds)
    }

    @Test
    fun `privacy report keeps video unknown and failed exif unchecked`() = runTest {
        val now = 50_000L
        val video = media(2501L, "clip.mp4", "Camera", 2_000_000L, now).copy(
            isVideo = true,
            mimeType = "video/mp4",
            durationMs = 2_000L
        )
        val uncheckedPhoto = media(2502L, "no_exif.jpg", "Camera", 1_000_000L, now)
        val gallery = FakeGalleryDataSource(mutableListOf(video, uncheckedPhoto))
        val viewModel = SiftViewModel(
            galleryDataSource = gallery,
            triageStore = FakeTriageStore(),
            settingsRepository = FakeSettingsRepository(),
            trashCoordinator = FakeTrashCoordinator(gallery),
            mediaAnalyzer = FakeMediaAnalyzer(emptyMap()),
            nowProvider = { now },
            zoneId = ZoneId.of("UTC"),
            computeDispatcher = testDispatcher
        )
        viewModel.onAccessLevelUpdated(MediaAccessLevel.FULL)
        advanceUntilIdle()

        viewModel.openDetailsFor(video)
        advanceUntilIdle()
        val videoReport = viewModel.uiState.value.selectedDetailPrivacy
        assertNull(videoReport?.risk)
        assertEquals(InspectionCoverage.UNAVAILABLE, videoReport?.coverage)
        assertTrue(videoReport!!.limitations.any { it.contains("Video metadata was not checked") })
        viewModel.closeDetails()

        viewModel.openDetailsFor(uncheckedPhoto)
        advanceUntilIdle()
        val photoReport = viewModel.uiState.value.selectedDetailPrivacy
        assertNull(photoReport?.risk)
        assertEquals(InspectionCoverage.FAILED, photoReport?.coverage)
        assertTrue(photoReport!!.limitations.any { it.contains("EXIF metadata could not be read") })
        viewModel.closeDetails()

        viewModel.setMediaProtected(uncheckedPhoto.id, true)
        advanceUntilIdle()
        viewModel.openShareOptions(uncheckedPhoto)
        advanceUntilIdle()
        assertTrue(viewModel.uiState.value.pendingSharePrivacy?.isProtected == true)
    }

    private class ConfirmRequiredTrashCoordinator : TrashCoordinator {
        override suspend fun requestMoveToTrash(uriStrings: List<String>): TrashCommitResult =
            TrashCommitResult.Error("Requires confirmation")

        override suspend fun requestRestoreFromPhoneTrash(uriStrings: List<String>): TrashCommitResult =
            TrashCommitResult.CompletedImmediately(uriStrings.size)

        override suspend fun requestPermanentDelete(uriStrings: List<String>): TrashCommitResult =
            TrashCommitResult.CompletedImmediately(uriStrings.size)
    }

    @Test
    fun `autopilot plan respects protection and opens review deck without deleting`() = runTest {
        val now = 1_800_000_000_000L
        val day = 86_400_000L
        val otp = media(901L, "Screenshot_OTP.png", "Screenshots", 500_000L, now - 2 * day)
        val receipt = media(902L, "Screenshot_Receipt.png", "Screenshots", 700_000L, now - 120 * day)
        val blurry = media(903L, "blurry.jpg", "Camera", 2_000_000L, now - 5 * day)
        val fakeGallery = FakeGalleryDataSource(mutableListOf(otp, receipt, blurry))
        val fakeStore = FakeTriageStore()
        val viewModel = SiftViewModel(
            galleryDataSource = fakeGallery,
            triageStore = fakeStore,
            settingsRepository = FakeSettingsRepository(),
            trashCoordinator = FakeTrashCoordinator(),
            mediaAnalyzer = FakeMediaAnalyzer(
                mapOf(
                    otp.id to MediaInsight(otp.id, 100L, 1L, 100.0, 120.0, true, ScreenshotCategory.OTP_CODE),
                    receipt.id to MediaInsight(receipt.id, 100L, 0x00FF00FF00FF00FFL, 100.0, 120.0, true, ScreenshotCategory.PAYMENT_RECEIPT),
                    blurry.id to MediaInsight(blurry.id, 100L, 0x0F0F0F0F0F0F0F0FL, 5.0, 100.0, true, ScreenshotCategory.NONE)
                )
            ),
            nowProvider = { now },
            zoneId = ZoneId.of("UTC"),
            computeDispatcher = testDispatcher
        )
        viewModel.onAccessLevelUpdated(MediaAccessLevel.FULL)
        advanceUntilIdle()
        viewModel.setAutopilotOpen(true)
        advanceUntilIdle()

        val plan = viewModel.uiState.value.cleanupPlan
        assertTrue(plan.selectedItems.any { it.item.id == otp.id })
        assertTrue(plan.selectedItems.any { it.item.id == blurry.id })
        assertTrue(plan.selectedItems.none { it.item.id == receipt.id })
        assertEquals(1, plan.softExcludedCount)
        assertTrue(plan.shortfallBytes > 0L)
        assertEquals(0, plan.protectedExcludedCount)
        assertEquals(0, viewModel.uiState.value.decisions.size)

        // Folder protection removes every photo in that folder from the plan.
        viewModel.toggleProtectedFolder("Camera")
        advanceUntilIdle()
        assertTrue(viewModel.uiState.value.cleanupPlan.selectedItems.none { it.item.id == blurry.id })
        assertTrue(viewModel.uiState.value.cleanupPlan.protectedExcludedCount >= 1)

        // Individual protection removes the OTP item too.
        viewModel.setMediaProtected(otp.id, true)
        advanceUntilIdle()
        assertTrue(viewModel.uiState.value.cleanupPlan.selectedItems.none { it.item.id == otp.id })
        assertTrue(otp.id in viewModel.uiState.value.protectedIds)

        // Unprotect both so a review deck can open, then check the deck contents.
        viewModel.toggleProtectedFolder("Camera")
        viewModel.setMediaProtected(otp.id, false)
        advanceUntilIdle()
        viewModel.startAutopilotReview()
        advanceUntilIdle()
        val deck = viewModel.uiState.value.sessionEngine.deck
        assertTrue(deck.any { it.id == otp.id })
        assertTrue(deck.none { it.id == receipt.id })
        assertTrue(viewModel.uiState.value.decisions.isEmpty())
        assertTrue(fakeGallery.items.size == 3)
    }

    @Test
    fun `weekly stats follow swipe undo restore reset and committed trash`() = runTest {
        val now = 1_800_000_000_000L
        val items = mutableListOf(
            media(1001L, "a.jpg", "Camera", 1_000_000L),
            media(1002L, "b.jpg", "Camera", 2_000_000L)
        )
        val store = FakeTriageStore()
        val gallery = FakeGalleryDataSource(items)
        val viewModel = SiftViewModel(
            galleryDataSource = gallery,
            triageStore = store,
            settingsRepository = FakeSettingsRepository(),
            trashCoordinator = FakeTrashCoordinator(gallery),
            mediaAnalyzer = FakeMediaAnalyzer(emptyMap()),
            nowProvider = { now },
            zoneId = ZoneId.of("UTC"),
            computeDispatcher = testDispatcher
        )
        viewModel.onAccessLevelUpdated(MediaAccessLevel.FULL)
        advanceUntilIdle()
        viewModel.openMission(viewModel.uiState.value.missions.first { it.type == MissionType.ALL_UNSORTED })
        advanceUntilIdle()

        // Swipe to Bin adds one log row with staged bytes.
        viewModel.swipeCurrent(TriageDecision.STAGED_BIN)
        advanceUntilIdle()
        assertEquals(1, viewModel.uiState.value.weeklyStats.todayTriagedCount)
        assertEquals(1_000_000L, viewModel.uiState.value.weeklyStats.weekFreedOrStagedBytes)

        // Undo deletes the latest log row.
        viewModel.undoLastAction()
        advanceUntilIdle()
        assertEquals(0, viewModel.uiState.value.weeklyStats.todayTriagedCount)
        assertEquals(0L, viewModel.uiState.value.weeklyStats.weekFreedOrStagedBytes)

        // Swipe again, then restore from Bin: KEPT is a new decision row but no staged bytes.
        viewModel.swipeCurrent(TriageDecision.STAGED_BIN)
        advanceUntilIdle()
        assertEquals(1, viewModel.uiState.value.weeklyStats.todayTriagedCount)
        viewModel.restoreItemFromBin(1001L)
        advanceUntilIdle()
        assertEquals(2, viewModel.uiState.value.weeklyStats.todayTriagedCount)
        // The log is an activity log: the earlier STAGED_BIN row remains until reset/undo.
        assertEquals(1_000_000L, viewModel.uiState.value.weeklyStats.weekFreedOrStagedBytes)

        // Reset clears non-committed decisions and their log rows.
        viewModel.resetSortingHistory()
        advanceUntilIdle()
        assertEquals(0, viewModel.uiState.value.weeklyStats.todayTriagedCount)
        assertEquals(0L, viewModel.uiState.value.weeklyStats.weekFreedOrStagedBytes)
        assertTrue(store.decisions.isEmpty())

        // Committed trash keeps its decision and log row across a later reset.
        viewModel.openMission(viewModel.uiState.value.missions.first { it.type == MissionType.ALL_UNSORTED })
        advanceUntilIdle()
        viewModel.swipeCurrent(TriageDecision.STAGED_BIN)
        advanceUntilIdle()
        viewModel.commitStagedItemsToPhoneTrash()
        advanceUntilIdle()
        assertEquals(TriageDecision.COMMITTED_TRASH, store.decisions[1001L])
        // Staging then committing is two real decision changes in the activity log.
        assertEquals(2, viewModel.uiState.value.weeklyStats.todayTriagedCount)
        assertEquals(2_000_000L, viewModel.uiState.value.weeklyStats.weekFreedOrStagedBytes)

        viewModel.resetSortingHistory()
        advanceUntilIdle()
        assertEquals(TriageDecision.COMMITTED_TRASH, store.decisions[1001L])
        // Reset removes the non-committed STAGED_BIN row but keeps the committed trash row.
        assertEquals(1, viewModel.uiState.value.weeklyStats.todayTriagedCount)
        assertEquals(1_000_000L, viewModel.uiState.value.weeklyStats.weekFreedOrStagedBytes)
    }

    @Test
    fun `deck swipes are ignored while an album save is in progress`() = runTest {
        val items = mutableListOf(
            media(1101L, "a.jpg", "Camera", 1_000_000L, dateTakenMs = 3_000L),
            media(1102L, "b.jpg", "Camera", 2_000_000L, dateTakenMs = 2_000L)
        )
        val gallery = FakeGalleryDataSource(items)
        val gate = CompletableDeferred<Unit>()
        gallery.saveGate = gate
        val viewModel = SiftViewModel(
            galleryDataSource = gallery,
            triageStore = FakeTriageStore(),
            settingsRepository = FakeSettingsRepository(),
            trashCoordinator = FakeTrashCoordinator(),
            mediaAnalyzer = FakeMediaAnalyzer(emptyMap()),
            nowProvider = { 50_000L },
            zoneId = ZoneId.of("UTC"),
            computeDispatcher = testDispatcher
        )
        viewModel.onAccessLevelUpdated(MediaAccessLevel.FULL)
        advanceUntilIdle()
        viewModel.openMission(viewModel.uiState.value.missions.first { it.type == MissionType.ALL_UNSORTED })
        advanceUntilIdle()
        assertEquals(1101L, viewModel.uiState.value.sessionEngine.currentItem?.id)

        viewModel.saveSingleItemDirectToAlbum(items[0], "Memes")
        testScheduler.runCurrent()
        assertTrue(viewModel.uiState.value.isSavingToAlbum)

        // A swipe while the copy is still being written must be ignored, not race the save result.
        viewModel.swipeCurrent(TriageDecision.STAGED_BIN)
        testScheduler.runCurrent()
        assertNull(viewModel.uiState.value.decisions[1101L])
        assertEquals(1101L, viewModel.uiState.value.sessionEngine.currentItem?.id)

        gate.complete(Unit)
        advanceUntilIdle()
        val done = viewModel.uiState.value
        assertFalse(done.isSavingToAlbum)
        assertEquals(TriageDecision.KEPT, done.decisions[1101L])
        assertEquals(1102L, done.sessionEngine.currentItem?.id)
    }

    @Test
    fun `verified identical copies enter plan and review revalidates fresh sha256`() = runTest {
        val now = 1_800_000_000_000L
        val day = 86_400_000L
        val original = media(1201L, "dup_original.jpg", "Camera", 2_000_000L, now - 30 * day)
        val copy1 = media(1202L, "dup_copy1.jpg", "Download", 2_000_000L, now - 20 * day)
        val copy2 = media(1203L, "dup_copy2.jpg", "Download", 2_000_000L, now - 10 * day)
        val sha = "a".repeat(64)
        val digests = mapOf(
            original.id to ExactDigest(original.id, original.sizeBytes, original.dateModifiedSec, sha, "probe"),
            copy1.id to ExactDigest(copy1.id, copy1.sizeBytes, copy1.dateModifiedSec, sha, "probe"),
            copy2.id to ExactDigest(copy2.id, copy2.sizeBytes, copy2.dateModifiedSec, sha, "probe")
        )
        val gallery = FakeGalleryDataSource(mutableListOf(original, copy1, copy2))
        gallery.exactShaById[original.id] = sha
        gallery.exactShaById[copy1.id] = sha
        gallery.exactShaById[copy2.id] = sha
        val viewModel = SiftViewModel(
            galleryDataSource = gallery,
            triageStore = FakeTriageStore(),
            settingsRepository = FakeSettingsRepository(),
            trashCoordinator = FakeTrashCoordinator(),
            mediaAnalyzer = FakeMediaAnalyzer(
                mapOf(
                    original.id to MediaInsight(original.id, 100L, 1L, 100.0, 120.0, true, ScreenshotCategory.NONE),
                    copy1.id to MediaInsight(copy1.id, 100L, 2L, 100.0, 120.0, true, ScreenshotCategory.NONE),
                    copy2.id to MediaInsight(copy2.id, 100L, 3L, 100.0, 120.0, true, ScreenshotCategory.NONE)
                ),
                digests = digests
            ),
            nowProvider = { now },
            zoneId = ZoneId.of("UTC"),
            computeDispatcher = testDispatcher
        )
        viewModel.onAccessLevelUpdated(MediaAccessLevel.FULL)
        advanceUntilIdle()

        val verified = viewModel.uiState.value.cleanupPlan.selectedItems
            .filter { it.category == CleanupCategory.VERIFIED_IDENTICAL }
        assertEquals(setOf(copy1.id, copy2.id), verified.map { it.item.id }.toSet())

        viewModel.startAutopilotReview()
        advanceUntilIdle()
        assertEquals(
            setOf(copy1.id, copy2.id),
            viewModel.uiState.value.sessionEngine.deck.map { it.id }.toSet()
        )
        assertTrue(viewModel.uiState.value.decisions.isEmpty())
        assertEquals(3, gallery.items.size)

        // Bytes change after planning: the fresh SHA-256 check must drop the changed copy.
        viewModel.closeFocusedStudio()
        advanceUntilIdle()
        gallery.exactShaById[copy1.id] = "b".repeat(64)
        viewModel.setAutopilotOpen(true)
        advanceUntilIdle()
        viewModel.startAutopilotReview()
        advanceUntilIdle()
        val reopenedDeck = viewModel.uiState.value.sessionEngine.deck.map { it.id }.toSet()
        assertFalse(copy1.id in reopenedDeck)
        assertTrue(copy2.id in reopenedDeck)
    }

    @Test
    fun `backup v2 carries protected ids and folders and import adds protection`() = runTest {
        val item = media(1301L, "keep.jpg", "Camera", 1_000_000L)
        val store = FakeTriageStore()
        val viewModel = SiftViewModel(
            galleryDataSource = FakeGalleryDataSource(mutableListOf(item)),
            triageStore = store,
            settingsRepository = FakeSettingsRepository(),
            trashCoordinator = FakeTrashCoordinator(),
            mediaAnalyzer = FakeMediaAnalyzer(emptyMap()),
            nowProvider = { 50_000L },
            zoneId = ZoneId.of("UTC"),
            computeDispatcher = testDispatcher
        )
        viewModel.onAccessLevelUpdated(MediaAccessLevel.FULL)
        advanceUntilIdle()
        viewModel.setMediaProtected(item.id, true)
        viewModel.toggleProtectedFolder("Camera")
        advanceUntilIdle()

        val json = viewModel.buildBackupJson()
        assertTrue(json.contains("\"version\": 3"))
        assertTrue(json.contains("\"protectedIds\": [1301]"))
        assertTrue(json.contains("\"protectedFolders\""))
        assertTrue(json.contains("\"Camera\""))

        // Remove protection locally, then import: protection returns.
        viewModel.setMediaProtected(item.id, false)
        viewModel.toggleProtectedFolder("Camera")
        advanceUntilIdle()
        assertTrue(viewModel.uiState.value.protectedIds.isEmpty())
        assertTrue(viewModel.uiState.value.settings.protectedFolders.isEmpty())

        viewModel.importBackup(json)
        advanceUntilIdle()
        assertTrue(item.id in viewModel.uiState.value.protectedIds)
        assertTrue(item.id in store.protectedIds)
        assertTrue(viewModel.uiState.value.settings.protectedFolders.any { it == "Camera" })
    }

    @Test
    fun `screenshot facts build inbox and can be cleared`() = runTest {
        val now = 1_800_000_000_000L
        val shot = media(1401L, "Screenshot_Bill.png", "Screenshots", 500_000L, now - 86_400_000L)
        val store = FakeTriageStore()
        val facts = mapOf(
            shot.id to ScreenshotFacts(
                amounts = listOf("₹1,299"),
                merchant = "Amazon",
                referenceCodes = listOf("UTR1234567890")
            )
        )
        val viewModel = SiftViewModel(
            galleryDataSource = FakeGalleryDataSource(mutableListOf(shot)),
            triageStore = store,
            settingsRepository = FakeSettingsRepository(),
            trashCoordinator = FakeTrashCoordinator(),
            mediaAnalyzer = FakeMediaAnalyzer(
                predefined = mapOf(
                    shot.id to MediaInsight(
                        shot.id, 100L, 1L, 100.0, 120.0, true, ScreenshotCategory.PAYMENT_RECEIPT
                    )
                ),
                facts = facts
            ),
            nowProvider = { now },
            zoneId = ZoneId.of("UTC"),
            computeDispatcher = testDispatcher
        )
        viewModel.onAccessLevelUpdated(MediaAccessLevel.FULL)
        advanceUntilIdle()
        assertEquals(1, viewModel.uiState.value.screenshotInbox.size)
        assertEquals(
            ScreenshotInboxSection.FINANCIAL_RECORDS,
            viewModel.uiState.value.screenshotInbox.first().section
        )
        viewModel.setScreenshotInboxOpen(true)
        assertTrue(viewModel.uiState.value.isScreenshotInboxOpen)

        viewModel.updateScreenshotIndexEnabled(true)
        advanceUntilIdle()
        assertTrue(viewModel.uiState.value.settings.screenshotIndexEnabled)

        viewModel.clearScreenshotIndex()
        advanceUntilIdle()
        assertTrue(viewModel.uiState.value.screenshotInbox.isEmpty())
        assertTrue(viewModel.uiState.value.screenshotFacts.isEmpty())
        assertTrue(store.facts.isEmpty())
    }

    @Test
    fun `autopilot plan save load revalidate and delete`() = runTest {
        val now = 1_800_000_000_000L
        val day = 86_400_000L
        val otp = media(1501L, "Screenshot_OTP.png", "Screenshots", 500_000L, now - 2 * day)
        val blurry = media(1502L, "blurry.jpg", "Camera", 2_000_000L, now - 5 * day)
        val store = FakeTriageStore()
        val viewModel = SiftViewModel(
            galleryDataSource = FakeGalleryDataSource(mutableListOf(otp, blurry)),
            triageStore = store,
            settingsRepository = FakeSettingsRepository(),
            trashCoordinator = FakeTrashCoordinator(),
            mediaAnalyzer = FakeMediaAnalyzer(
                mapOf(
                    otp.id to MediaInsight(otp.id, 100L, 1L, 100.0, 120.0, true, ScreenshotCategory.OTP_CODE),
                    blurry.id to MediaInsight(blurry.id, 100L, 0x0F0F0F0F0F0F0F0FL, 5.0, 100.0, true, ScreenshotCategory.NONE)
                )
            ),
            nowProvider = { now },
            zoneId = ZoneId.of("UTC"),
            computeDispatcher = testDispatcher
        )
        viewModel.onAccessLevelUpdated(MediaAccessLevel.FULL)
        advanceUntilIdle()
        viewModel.setAutopilotOpen(true)
        advanceUntilIdle()
        viewModel.saveCurrentPlan()
        advanceUntilIdle()

        val savedList = viewModel.uiState.value.savedPlans
        assertEquals(1, savedList.size)
        val saved: SavedCleanupPlan = savedList.first()
        assertEquals(setOf(otp.id, blurry.id), saved.candidateIds.toSet())
        assertTrue(saved.savedBytes > 0L)

        // Protect OTP after saving, then load: only the still-valid item opens.
        viewModel.setMediaProtected(otp.id, true)
        advanceUntilIdle()
        viewModel.loadSavedPlan(saved)
        advanceUntilIdle()
        val loadedDeck = viewModel.uiState.value.sessionEngine.deck.map { it.id }
        assertEquals(listOf(blurry.id), loadedDeck)
        assertTrue(viewModel.uiState.value.decisions.isEmpty())

        viewModel.closeFocusedStudio()
        viewModel.deleteSavedPlan(saved)
        advanceUntilIdle()
        assertTrue(viewModel.uiState.value.savedPlans.isEmpty())
    }

    @Test
    fun `offline search finds items saves smart collection and opens it later`() = runTest {
        val now = utcNoon("2026-12-26")
        val party = media(1L, "party.jpg", "Camera", 8_000_000L, dateTakenMs = utcNoon("2026-12-10"))
        val sunset = media(2L, "sunset.jpg", "Camera", 1_000_000L, dateTakenMs = utcNoon("2026-12-01"))
        val trip = media(3L, "trip.jpg", "Camera", 2_000_000L, dateTakenMs = utcNoon("2026-11-15"))
        val otp = media(4L, "Screenshot_OTP.png", "Screenshots", 1_000_000L, dateTakenMs = utcNoon("2026-12-20"))
        val store = FakeTriageStore()
        val viewModel = SiftViewModel(
            galleryDataSource = FakeGalleryDataSource(mutableListOf(party, sunset, trip, otp)),
            triageStore = store,
            settingsRepository = FakeSettingsRepository(),
            trashCoordinator = FakeTrashCoordinator(),
            mediaAnalyzer = FakeMediaAnalyzer(
                mapOf(
                    1L to MediaInsight(1L, 100L, 5L, 2.0, 120.0, isAnalyzed = true),
                    2L to MediaInsight(2L, 100L, 6L, 150.0, 120.0, isAnalyzed = true),
                    3L to MediaInsight(3L, 100L, 7L, 150.0, 120.0, isAnalyzed = true),
                    4L to MediaInsight(4L, 100L, 8L, 150.0, 120.0, isAnalyzed = true, screenshotCategory = ScreenshotCategory.OTP_CODE)
                )
            ),
            nowProvider = { now },
            zoneId = ZoneId.of("UTC"),
            computeDispatcher = testDispatcher
        )
        viewModel.onAccessLevelUpdated(MediaAccessLevel.FULL)
        advanceUntilIdle()

        viewModel.setSearchOpen(true)
        advanceUntilIdle()
        assertTrue(viewModel.uiState.value.isSearchOpen)

        viewModel.updateSearchQuery("blurry photos over 5 mb")
        advanceUntilIdle()
        val filtered = viewModel.uiState.value
        assertEquals(listOf(1L), filtered.searchResults.map { it.id })
        assertTrue(filtered.searchChips.containsAll(listOf("Photos", "Blurry or dark", "Over 5 MB")))

        viewModel.saveCurrentSearchAsCollection("Blurry big")
        advanceUntilIdle()
        val savedState = viewModel.uiState.value
        assertEquals(1, savedState.smartCollections.size)
        val saved = savedState.smartCollections.first()
        assertEquals("Blurry big", saved.name)
        assertEquals("blurry photos over 5 mb", saved.query)
        assertEquals(1, savedState.smartCollectionCounts[saved.id])

        // The same query cannot be saved twice.
        viewModel.saveCurrentSearchAsCollection("Again")
        advanceUntilIdle()
        assertEquals(1, viewModel.uiState.value.smartCollections.size)

        // Empty queries and empty filter sets cannot be saved.
        viewModel.updateSearchQuery("   ")
        advanceUntilIdle()
        assertTrue(viewModel.uiState.value.searchResults.isEmpty())
        viewModel.saveCurrentSearchAsCollection("Empty")
        advanceUntilIdle()
        assertEquals(1, viewModel.uiState.value.smartCollections.size)

        // Relative date query: "last month" in Dec 2026 is Nov 2026.
        viewModel.updateSearchQuery("last month")
        advanceUntilIdle()
        assertEquals(listOf(3L), viewModel.uiState.value.searchResults.map { it.id })

        // Opening a saved collection restores its query and results.
        viewModel.setSearchOpen(false)
        viewModel.openSmartCollection(saved)
        advanceUntilIdle()
        assertTrue(viewModel.uiState.value.isSearchOpen)
        assertEquals(saved.query, viewModel.uiState.value.searchQueryText)
        assertEquals(listOf(1L), viewModel.uiState.value.searchResults.map { it.id })

        viewModel.deleteSmartCollection(saved.id)
        advanceUntilIdle()
        assertTrue(viewModel.uiState.value.smartCollections.isEmpty())
        assertTrue(viewModel.uiState.value.smartCollectionCounts.isEmpty())
    }

    @Test
    fun `camera search reads EXIF camera names only for matching candidates`() = runTest {
        val now = utcNoon("2026-12-26")
        val pixel = media(11L, "IMG_1001.jpg", "Camera", 2_000_000L, dateTakenMs = now)
        val samsung = media(12L, "IMG_1002.jpg", "Camera", 2_000_000L, dateTakenMs = now - 3_600_000L)
        val shot = media(13L, "Screenshot_1.png", "Screenshots", 500_000L, dateTakenMs = now)
        val gallery = FakeGalleryDataSource(mutableListOf(pixel, samsung, shot))
        gallery.cameraByMediaId[11L] = "Google Pixel 8"
        gallery.cameraByMediaId[12L] = "Samsung SM-S918B"
        val viewModel = SiftViewModel(
            galleryDataSource = gallery,
            triageStore = FakeTriageStore(),
            settingsRepository = FakeSettingsRepository(),
            trashCoordinator = FakeTrashCoordinator(),
            mediaAnalyzer = FakeMediaAnalyzer(emptyMap()),
            nowProvider = { now },
            zoneId = ZoneId.of("UTC"),
            computeDispatcher = testDispatcher
        )
        viewModel.onAccessLevelUpdated(MediaAccessLevel.FULL)
        advanceUntilIdle()
        viewModel.setSearchOpen(true)
        advanceUntilIdle()

        viewModel.updateSearchQuery("camera:pixel")
        advanceUntilIdle()
        assertEquals(listOf(11L), viewModel.uiState.value.searchResults.map { it.id })
        // EXIF is read once per candidate (11, 12, 13); a cached item is never read twice.
        assertEquals(3, gallery.exifReadCount)
        assertFalse(viewModel.uiState.value.searchIsCheckingCamera)

        viewModel.updateSearchQuery("camera:samsung")
        advanceUntilIdle()
        assertEquals(listOf(12L), viewModel.uiState.value.searchResults.map { it.id })
        assertEquals(3, gallery.exifReadCount)

        viewModel.updateSearchQuery("camera:iphone")
        advanceUntilIdle()
        assertTrue(viewModel.uiState.value.searchResults.isEmpty())
        assertEquals(3, gallery.exifReadCount)
    }

    @Test
    fun `search results open in swipe deck without automatic decisions`() = runTest {
        val now = utcNoon("2026-12-26")
        val first = media(21L, "first.jpg", "Camera", 2_000_000L, dateTakenMs = now)
        val second = media(22L, "second.jpg", "Camera", 3_000_000L, dateTakenMs = now - 86_400_000L)
        val clip = media(23L, "clip.mp4", "Camera", 50_000_000L, dateTakenMs = now - 1000L).copy(
            mimeType = "video/mp4",
            isVideo = true,
            durationMs = 30_000L
        )
        val store = FakeTriageStore()
        val viewModel = SiftViewModel(
            galleryDataSource = FakeGalleryDataSource(mutableListOf(first, second, clip)),
            triageStore = store,
            settingsRepository = FakeSettingsRepository(),
            trashCoordinator = FakeTrashCoordinator(),
            mediaAnalyzer = FakeMediaAnalyzer(emptyMap()),
            nowProvider = { now },
            zoneId = ZoneId.of("UTC"),
            computeDispatcher = testDispatcher
        )
        viewModel.onAccessLevelUpdated(MediaAccessLevel.FULL)
        advanceUntilIdle()
        viewModel.setSearchOpen(true)
        advanceUntilIdle()
        viewModel.updateSearchQuery("photos")
        advanceUntilIdle()
        val expectedIds = viewModel.uiState.value.searchResults.map { it.id }
        assertEquals(listOf(21L, 22L), expectedIds)

        viewModel.openSearchResultsInDeck()
        advanceUntilIdle()
        val opened = viewModel.uiState.value
        assertFalse(opened.isSearchOpen)
        assertTrue(opened.isSwipeDeckOpen)
        assertEquals(MissionType.SEARCH_RESULTS, opened.activeMission?.type)
        assertEquals(expectedIds, opened.sessionEngine.deck.map { it.id })
        assertTrue(store.decisions.isEmpty())

        viewModel.swipeCurrent(TriageDecision.KEPT)
        advanceUntilIdle()
        assertEquals(TriageDecision.KEPT, store.decisions[21L])
        // Video was not part of the photo search and cannot enter the search review deck.
        assertTrue(viewModel.uiState.value.sessionEngine.deck.none { it.id == 23L })

        viewModel.closeFocusedStudio()
        advanceUntilIdle()
        assertFalse(viewModel.uiState.value.isSwipeDeckOpen)
    }

    @Test
    fun `learned ordering uses recent swipes only when enabled and reset clears it`() = runTest {
        val now = utcNoon("2026-12-26")
        val items = (31..35).map { id ->
            media(id.toLong(), "chat_$id.jpg", "Chats", 1_000_000L, dateTakenMs = now - id * 1_000L)
        }
        val store = FakeTriageStore()
        val viewModel = SiftViewModel(
            galleryDataSource = FakeGalleryDataSource(items.toMutableList()),
            triageStore = store,
            settingsRepository = FakeSettingsRepository(),
            trashCoordinator = FakeTrashCoordinator(),
            mediaAnalyzer = FakeMediaAnalyzer(emptyMap()),
            nowProvider = { now },
            zoneId = ZoneId.of("UTC"),
            computeDispatcher = testDispatcher
        )
        viewModel.onAccessLevelUpdated(MediaAccessLevel.FULL)
        advanceUntilIdle()
        // Off by default: no profile yet.
        assertTrue(viewModel.uiState.value.preferenceProfile.isEmpty)

        val all = viewModel.uiState.value.missions.first { it.type == MissionType.ALL_UNSORTED }
        viewModel.openMission(all)
        advanceUntilIdle()
        repeat(5) { viewModel.swipeCurrent(TriageDecision.STAGED_BIN) }
        advanceUntilIdle()
        // Still disabled, so no learned weights are used.
        assertTrue(viewModel.uiState.value.preferenceProfile.isEmpty)

        viewModel.updatePreferenceLearningEnabled(true)
        advanceUntilIdle()
        val profile = viewModel.uiState.value.preferenceProfile
        assertFalse(profile.isEmpty)
        assertTrue(profile.folderWeights.containsKey("Chats"))
        assertTrue(viewModel.uiState.value.preferenceSummary.contains("Chats"))

        viewModel.resetLearnedPreferences()
        advanceUntilIdle()
        assertTrue(viewModel.uiState.value.preferenceProfile.isEmpty)
        assertTrue(viewModel.uiState.value.preferenceSummary.contains("Not enough swipes"))
    }

    @Test
    fun `radar reports new unsorted clutter after baseline and mark seen clears it`() = runTest {
        val start = utcNoon("2026-12-26")
        var clock = start
        val old = media(40L, "old.jpg", "Camera", 1_000_000L, dateTakenMs = start - 30_000L)
        val gallery = FakeGalleryDataSource(mutableListOf(old))
        val viewModel = SiftViewModel(
            galleryDataSource = gallery,
            triageStore = FakeTriageStore(),
            settingsRepository = FakeSettingsRepository(),
            trashCoordinator = FakeTrashCoordinator(),
            mediaAnalyzer = FakeMediaAnalyzer(emptyMap()),
            nowProvider = { clock },
            zoneId = ZoneId.of("UTC"),
            computeDispatcher = testDispatcher
        )
        viewModel.onAccessLevelUpdated(MediaAccessLevel.FULL)
        advanceUntilIdle()
        assertFalse(viewModel.uiState.value.radarReport.isEnabled)

        viewModel.updateRadarEnabled(true)
        advanceUntilIdle()
        assertTrue(viewModel.uiState.value.radarReport.isEnabled)
        assertTrue(viewModel.uiState.value.radarReport.isBaselineSet)
        assertEquals(0, viewModel.uiState.value.radarReport.newCount)

        // A new screenshot arrives after the baseline.
        clock = start + 10_000L
        gallery.items.add(
            media(41L, "Screenshot_9.png", "Screenshots", 500_000L, dateTakenMs = start + 5_000L)
        )
        viewModel.refreshLibrary()
        advanceUntilIdle()
        val report = viewModel.uiState.value.radarReport
        assertEquals(1, report.newCount)
        assertEquals(1, report.clutterCount)
        assertEquals(listOf("New screenshots"), report.buckets.map { it.label })

        viewModel.dismissRadarReport()
        advanceUntilIdle()
        assertEquals(0, viewModel.uiState.value.radarReport.newCount)
    }

    @Test
    fun `privacy check reports GPS and screenshot facts in details`() = runTest {
        val now = utcNoon("2026-12-26")
        val gpsPhoto = media(51L, "IMG_1.jpg", "Camera", 2_000_000L, dateTakenMs = now)
        val linkShot = media(52L, "Screenshot_2.png", "Screenshots", 300_000L, dateTakenMs = now)
        val gallery = FakeGalleryDataSource(mutableListOf(gpsPhoto, linkShot))
        gallery.exifById[51L] = MediaExifDetails(
            cameraModel = "Pixel 8",
            aperture = null,
            shutterSpeed = null,
            iso = null,
            focalLength = null,
            hasLocationTag = true
        )
        val store = FakeTriageStore()
        store.facts[52L] = ScreenshotFacts(urls = listOf("https://example.com/order"), merchant = "Shop")
        val viewModel = SiftViewModel(
            galleryDataSource = gallery,
            triageStore = store,
            settingsRepository = FakeSettingsRepository(),
            trashCoordinator = FakeTrashCoordinator(),
            mediaAnalyzer = FakeMediaAnalyzer(emptyMap()),
            nowProvider = { now },
            zoneId = ZoneId.of("UTC"),
            computeDispatcher = testDispatcher
        )
        viewModel.onAccessLevelUpdated(MediaAccessLevel.FULL)
        advanceUntilIdle()

        viewModel.openDetailsFor(gpsPhoto)
        advanceUntilIdle()
        val photoReport = viewModel.uiState.value.selectedDetailPrivacy
        assertEquals(PrivacyRisk.HIGH, photoReport?.risk)
        assertTrue(photoReport!!.findings.any { it.title.contains("GPS") })

        viewModel.closeDetails()
        assertNull(viewModel.uiState.value.selectedDetailPrivacy)
        viewModel.openDetailsFor(linkShot)
        advanceUntilIdle()
        val shotReport = viewModel.uiState.value.selectedDetailPrivacy
        assertEquals(PrivacyRisk.MEDIUM, shotReport?.risk)
        assertTrue(shotReport!!.findings.any { it.title.contains("link") })
        assertTrue(shotReport.findings.any { it.title.contains("Payment") })
    }

    @Test
    fun `backup v3 saves smart collections and import restores them`() = runTest {
        val now = utcNoon("2026-12-26")
        val items = mutableListOf(media(61L, "beach.jpg", "Camera", 2_000_000L, dateTakenMs = now))
        val store = FakeTriageStore()
        val viewModel = SiftViewModel(
            galleryDataSource = FakeGalleryDataSource(items),
            triageStore = store,
            settingsRepository = FakeSettingsRepository(),
            trashCoordinator = FakeTrashCoordinator(),
            mediaAnalyzer = FakeMediaAnalyzer(emptyMap()),
            nowProvider = { now },
            zoneId = ZoneId.of("UTC"),
            computeDispatcher = testDispatcher
        )
        viewModel.onAccessLevelUpdated(MediaAccessLevel.FULL)
        advanceUntilIdle()
        viewModel.setSearchOpen(true)
        advanceUntilIdle()
        viewModel.updateSearchQuery("beach")
        advanceUntilIdle()
        viewModel.saveCurrentSearchAsCollection("Beach days")
        advanceUntilIdle()
        val saved = viewModel.uiState.value.smartCollections.single()

        val json = viewModel.buildBackupJson()
        assertTrue(json.contains("\"version\": 3"))
        assertTrue(json.contains("Beach days"))

        viewModel.deleteSmartCollection(saved.id)
        advanceUntilIdle()
        assertTrue(viewModel.uiState.value.smartCollections.isEmpty())

        viewModel.importBackup(json)
        advanceUntilIdle()
        val restored = viewModel.uiState.value.smartCollections
        assertEquals(1, restored.size)
        assertEquals("Beach days", restored.single().name)
        assertEquals("beach", restored.single().query)
    }

    private fun utcNoon(date: String): Long =
        java.time.LocalDate.parse(date).atStartOfDay(ZoneId.of("UTC")).toInstant().toEpochMilli() + 43_200_000L

    private fun media(
        id: Long,
        name: String,
        bucket: String,
        size: Long,
        dateTakenMs: Long = 1_700_000_000_000L
    ) = MediaItem(
        id = id,
        uriString = "content://media/$id",
        displayName = name,
        mimeType = "image/jpeg",
        sizeBytes = size,
        dateTakenMs = dateTakenMs,
        dateModifiedSec = 100L,
        width = 4000,
        height = 3000,
        durationMs = 0L,
        bucketName = bucket,
        relativePath = "Pictures/$bucket/",
        isVideo = false
    )

    private class FakeGalleryDataSource(val items: MutableList<MediaItem>) : GalleryDataSource {
        private var nextCopyId = 90_000L
        val skippedIds = mutableSetOf<Long>()
        val deletedUris = mutableListOf<String>()
        var failAllSaves = false
        var throwOnSave = false
        var deleteReturnsZero = false
        var saveGate: CompletableDeferred<Unit>? = null
        val exactShaById = mutableMapOf<Long, String>()
        val cameraByMediaId = mutableMapOf<Long, String>()
        val exifById = mutableMapOf<Long, MediaExifDetails>()
        var exifReadCount = 0
        var loadIncomplete = false
        var availableBytes: Long? = null
        var phoneTrashItems: List<MediaItem> = emptyList()
        override fun lastLoadWasIncomplete(): Boolean = loadIncomplete
        override suspend fun readAvailableBytes(): Long? = availableBytes
        override suspend fun readExactDigest(item: MediaItem): String? = exactShaById[item.id]
        override suspend fun loadGalleryMedia(): List<MediaItem> = items.toList()
        override suspend fun loadPhoneTrashMedia(): List<MediaItem> = phoneTrashItems
        override suspend fun loadPhoneTrashMediaOrNull(): List<MediaItem>? = phoneTrashItems
        override suspend fun readExifDetails(item: MediaItem): MediaExifDetails? {
            exifReadCount++
            exifById[item.id]?.let { return it }
            val camera = cameraByMediaId[item.id] ?: return null
            return MediaExifDetails(
                cameraModel = camera,
                aperture = null,
                shutterSpeed = null,
                iso = null,
                focalLength = null,
                hasLocationTag = false
            )
        }
        override suspend fun deleteOwnedMedia(uriStrings: List<String>): Int {
            if (deleteReturnsZero) return 0
            deletedUris.addAll(uriStrings)
            items.removeAll { it.uriString in uriStrings }
            return uriStrings.size
        }
        override suspend fun saveItemsToAlbum(items: List<MediaItem>, albumName: String): AlbumSaveResult {
            saveGate?.await()
            if (throwOnSave) throw IllegalStateException("save failed")
            if (failAllSaves) return AlbumSaveResult(failedCount = items.size)
            val skipped = items.filter { it.id in skippedIds }
            val toSave = items.filterNot { it.id in skippedIds }
            val created = toSave.map { src ->
                val newId = nextCopyId++
                src.copy(
                    id = newId,
                    uriString = "content://media/$newId",
                    bucketName = albumName,
                    relativePath = "Pictures/$albumName/"
                )
            }
            this.items.addAll(0, created)
            return AlbumSaveResult(
                savedItems = created,
                succeededSourceIds = toSave.map { it.id }.toSet(),
                skippedCount = skipped.size,
                failedCount = 0,
                skippedSourceIds = skipped.map { it.id }.toSet()
            )
        }
    }

    /** Mirrors the SQLite log rules: log rows are appended only on real decision changes. */
    private class FakeTriageStore : TriageStore {
        val decisions = mutableMapOf<Long, TriageDecision>()
        val protectedIds = mutableSetOf<Long>()
        val digests = mutableMapOf<Long, ExactDigest>()
        val facts = mutableMapOf<Long, ScreenshotFacts>()
        private val sizes = mutableMapOf<Long, Long>()
        private val log = mutableListOf<DecisionLogEntry>()
        private         val savedPlans = mutableListOf<SavedCleanupPlan>()
        private var nextPlanId = 1L
        private val smartCollections = mutableListOf<SmartCollection>()
        private var nextCollectionId = 1L
        private val snapshots = mutableMapOf<String, GallerySnapshotRecord>()
        private val insights = mutableMapOf<Long, MediaInsight>()
        val removalLedger = mutableMapOf<Long, RemovalLedgerEntry>()
        var pruneCalls = 0
        var snapshotUpsertCount = 0

        override suspend fun getAllDecisions(): Map<Long, TriageDecision> = decisions.toMap()
        override suspend fun getProtectedIds(): Set<Long> = protectedIds.toSet()
        override suspend fun setProtected(mediaId: Long, isProtected: Boolean) {
            if (isProtected) protectedIds.add(mediaId) else protectedIds.remove(mediaId)
        }

        override suspend fun getRecentDecisionLog(sinceMs: Long): List<DecisionLogEntry> =
            log.filter { it.updatedAtMs >= sinceMs }

        override suspend fun getTotalCommittedReclaimedBytes(): Long = decisions
            .filterValues { it == TriageDecision.COMMITTED_TRASH }
            .keys
            .sumOf { sizes[it] ?: 0L }

        override suspend fun upsertDecision(mediaId: Long, decision: TriageDecision, sizeBytes: Long, timestampMs: Long) {
            upsertDecisions(listOf(Triple(mediaId, decision, sizeBytes)), timestampMs)
        }

        override suspend fun upsertDecisions(entries: List<Triple<Long, TriageDecision, Long>>, timestampMs: Long) {
            for ((id, dec, size) in entries) {
                if (decisions[id] == dec) continue
                decisions[id] = dec
                sizes[id] = size
                log.add(DecisionLogEntry(id, dec, size, timestampMs))
            }
        }

        override suspend fun removeDecision(mediaId: Long) {
            decisions.remove(mediaId)
            sizes.remove(mediaId)
            removeLatestLog(mediaId)
        }

        override suspend fun undoDecision(
            mediaId: Long,
            previousDecision: TriageDecision?,
            sizeBytes: Long,
            timestampMs: Long
        ) {
            val existing = decisions[mediaId]
            if (previousDecision == null) {
                decisions.remove(mediaId)
            } else {
                decisions[mediaId] = previousDecision
            }
            sizes[mediaId] = sizeBytes
            // Undo removes the latest log row only if the decision actually changed.
            if (existing != previousDecision) removeLatestLog(mediaId)
        }

        private fun removeLatestLog(mediaId: Long) {
            val index = log.indexOfLast { it.mediaId == mediaId }
            if (index >= 0) log.removeAt(index)
        }

        override suspend fun clearNonCommittedDecisions() {
            val toRemove = decisions.filterValues { it != TriageDecision.COMMITTED_TRASH }.keys.toList()
            toRemove.forEach {
                decisions.remove(it)
                sizes.remove(it)
            }
            log.removeAll { it.decision != TriageDecision.COMMITTED_TRASH }
        }

        override suspend fun getAllInsights(): Map<Long, MediaInsight> = insights.toMap()

        override suspend fun upsertInsights(insights: List<MediaInsight>) {
            insights.forEach { this.insights[it.mediaId] = it }
        }

        override suspend fun clearInsights() = insights.clear()

        override suspend fun getAllDigests(): Map<Long, ExactDigest> = digests.toMap()
        override suspend fun upsertDigests(digests: List<ExactDigest>) {
            digests.forEach { this.digests[it.mediaId] = it }
        }

        override suspend fun getScreenshotFacts(): Map<Long, ScreenshotFacts> = facts.toMap()
        override suspend fun upsertScreenshotFacts(facts: List<Pair<Long, ScreenshotFacts>>) {
            facts.forEach { (id, entry) -> this.facts[id] = entry }
        }

        override suspend fun clearScreenshotFacts() = facts.clear()

        override suspend fun getSavedPlans(): List<SavedCleanupPlan> = savedPlans.sortedByDescending { it.createdAtMs }
        override suspend fun savePlan(plan: SavedCleanupPlan): Long {
            val id = if (plan.id > 0L) plan.id else nextPlanId++
            savedPlans.removeAll { it.id == id }
            savedPlans.add(plan.copy(id = id))
            return id
        }

        override suspend fun deletePlan(planId: Long) {
            savedPlans.removeAll { it.id == planId }
        }

        override suspend fun getSmartCollections(): List<SmartCollection> =
            smartCollections.sortedWith(
                compareByDescending<SmartCollection> { it.createdAtMs }.thenByDescending { it.id }
            )

        override suspend fun saveSmartCollection(name: String, query: String, timestampMs: Long): SmartCollection? {
            val saved = SmartCollection(nextCollectionId++, name, query, timestampMs)
            smartCollections.add(saved)
            return saved
        }

        override suspend fun deleteSmartCollection(id: Long) {
            smartCollections.removeAll { it.id == id }
        }

        override suspend fun getGallerySnapshots(): List<GallerySnapshotRecord> =
            snapshots.values.sortedBy { it.monthKey }

        override suspend fun upsertGallerySnapshot(record: GallerySnapshotRecord) {
            snapshotUpsertCount++
            snapshots[record.monthKey] = record
        }

        override suspend fun pruneInsights(validIds: Set<Long>) {
            pruneCalls++
            insights.keys.retainAll(validIds)
        }

        override suspend fun pruneDigests(validIds: Set<Long>) {
            pruneCalls++
            digests.keys.retainAll(validIds)
        }

        override suspend fun pruneScreenshotFacts(validIds: Set<Long>) {
            pruneCalls++
            facts.keys.retainAll(validIds)
        }

        override suspend fun getRemovalLedger(): List<RemovalLedgerEntry> = removalLedger.values.toList()

        override suspend fun upsertRemovalLedger(entries: List<RemovalLedgerEntry>) {
            entries.forEach { removalLedger[it.mediaId] = it }
        }
    }

    private class FakeSettingsRepository : SettingsRepository {
        private val flow = MutableStateFlow(UserSettings())
        override val settingsFlow: Flow<UserSettings> = flow
        override suspend fun setSwapLeftRight(enabled: Boolean) { flow.value = flow.value.copy(swapLeftRight = enabled) }
        override suspend fun setHapticsEnabled(enabled: Boolean) { flow.value = flow.value.copy(hapticsEnabled = enabled) }
        override suspend fun setAutoplayVideos(enabled: Boolean) { flow.value = flow.value.copy(autoplayVideos = enabled) }
        override suspend fun setShowFilmstrip(enabled: Boolean) { flow.value = flow.value.copy(showFilmstrip = enabled) }
        override suspend fun setThemePreference(preference: ThemePreference) { flow.value = flow.value.copy(themePreference = preference) }
        override suspend fun setUseDynamicColor(enabled: Boolean) { flow.value = flow.value.copy(useDynamicColor = enabled) }
        override suspend fun setSavedAlbums(albums: List<String>) { flow.value = flow.value.copy(savedAlbums = albums) }
        override suspend fun setMoveWhenSavingToAlbum(enabled: Boolean) { flow.value = flow.value.copy(moveWhenSavingToAlbum = enabled) }
        override suspend fun setQuickCornerLeftAlbum(album: String?) { flow.value = flow.value.copy(quickCornerLeftAlbum = album) }
        override suspend fun setQuickCornerRightAlbum(album: String?) { flow.value = flow.value.copy(quickCornerRightAlbum = album) }
        override suspend fun setStripExifOnShare(enabled: Boolean) { flow.value = flow.value.copy(stripExifOnShare = enabled) }
        override suspend fun setSwipeSoundsEnabled(enabled: Boolean) { flow.value = flow.value.copy(swipeSoundsEnabled = enabled) }
        override suspend fun setShakeToShuffleEnabled(enabled: Boolean) { flow.value = flow.value.copy(shakeToShuffleEnabled = enabled) }
        override suspend fun setVoiceSwipeEnabled(enabled: Boolean) { flow.value = flow.value.copy(voiceSwipeEnabled = enabled) }
        override suspend fun setThemeSkin(skin: ThemeSkin) { flow.value = flow.value.copy(themeSkin = skin) }
        override suspend fun setAppLockEnabled(enabled: Boolean) { flow.value = flow.value.copy(appLockEnabled = enabled) }
        override suspend fun setBlockScreenshots(enabled: Boolean) { flow.value = flow.value.copy(blockScreenshots = enabled) }
        override suspend fun setWeeklyGoal(goal: Int) { flow.value = flow.value.copy(weeklyGoal = goal) }
        override suspend fun setAlbumCover(album: String, uriString: String?) {
            val covers = flow.value.albumLastSavedUris.toMutableMap()
            if (uriString == null) covers.remove(album.lowercase()) else covers[album.lowercase()] = uriString
            flow.value = flow.value.copy(albumLastSavedUris = covers)
        }
        override suspend fun setProtectedFolders(folders: Set<String>) {
            flow.value = flow.value.copy(protectedFolders = folders)
        }
        override suspend fun setScreenshotIndexEnabled(enabled: Boolean) {
            flow.value = flow.value.copy(screenshotIndexEnabled = enabled)
        }
        override suspend fun setPreferenceLearningEnabled(enabled: Boolean) {
            flow.value = flow.value.copy(preferenceLearningEnabled = enabled)
        }
        override suspend fun setPreferenceResetAtMs(timestampMs: Long) {
            flow.value = flow.value.copy(preferenceResetAtMs = timestampMs)
        }
        override suspend fun setRadarEnabled(enabled: Boolean) {
            flow.value = flow.value.copy(radarEnabled = enabled)
        }
        override suspend fun setRadarBaselineAtMs(timestampMs: Long) {
            flow.value = flow.value.copy(radarBaselineAtMs = timestampMs)
        }
        override suspend fun replaceAllSettings(settings: UserSettings) {
            flow.value = settings
        }
    }

    private class FakeWidgetSync : WidgetSync {
        val published = mutableListOf<WidgetSnapshot>()
        override suspend fun publish(snapshot: WidgetSnapshot) {
            published.add(snapshot)
        }
    }

    private class FakeTrashCoordinator(
        private val gallery: FakeGalleryDataSource? = null
    ) : TrashCoordinator {
        var moveCalls = 0
        var deleteCalls = 0
        var duringRequest: (() -> Unit)? = null

        private fun simulateSystemRemoval(uriStrings: List<String>) {
            gallery?.items?.removeAll { it.uriString in uriStrings }
            duringRequest?.invoke()
        }

        override suspend fun requestMoveToTrash(uriStrings: List<String>): TrashCommitResult {
            moveCalls++
            simulateSystemRemoval(uriStrings)
            return TrashCommitResult.CompletedImmediately(uriStrings.size)
        }

        override suspend fun requestRestoreFromPhoneTrash(uriStrings: List<String>): TrashCommitResult =
            TrashCommitResult.CompletedImmediately(uriStrings.size)

        override suspend fun requestPermanentDelete(uriStrings: List<String>): TrashCommitResult {
            deleteCalls++
            simulateSystemRemoval(uriStrings)
            return TrashCommitResult.CompletedImmediately(uriStrings.size)
        }
    }

    private class FakeMediaAnalyzer(
        private val predefined: Map<Long, MediaInsight>,
        private val digests: Map<Long, ExactDigest> = emptyMap(),
        private val facts: Map<Long, ScreenshotFacts> = emptyMap()
    ) : MediaAnalyzer {
        override fun analyzeMissing(
            items: List<MediaItem>,
            existingInsights: Map<Long, MediaInsight>,
            existingDigests: Map<Long, ExactDigest>,
            existingFacts: Map<Long, ScreenshotFacts>
        ): Flow<AnalysisProgress> {
            val total = predefined.size + digests.size + facts.size
            return flowOf(
                AnalysisProgress(
                    processed = total,
                    total = total,
                    latestBatch = predefined,
                    latestDigests = digests,
                    latestFacts = facts
                )
            )
        }
    }
}
