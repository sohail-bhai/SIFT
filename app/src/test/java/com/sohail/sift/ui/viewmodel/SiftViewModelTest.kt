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
import com.sohail.sift.domain.DecisionLogEntry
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
        val fakeTrash = FakeTrashCoordinator()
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

        // Re-swipe to bin and commit to phone trash
        viewModel.swipeCurrent(TriageDecision.STAGED_BIN)
        advanceUntilIdle()
        fakeGallery.items.removeAll { it.id == 1L }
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
                    receipt.id to MediaInsight(receipt.id, 100L, 2L, 100.0, 120.0, true, ScreenshotCategory.PAYMENT_RECEIPT),
                    blurry.id to MediaInsight(blurry.id, 100L, 3L, 5.0, 100.0, true, ScreenshotCategory.NONE)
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
        override suspend fun loadGalleryMedia(): List<MediaItem> = items.toList()
        override suspend fun loadPhoneTrashMedia(): List<MediaItem> = emptyList()
        override suspend fun readExifDetails(item: MediaItem): MediaExifDetails? = null
        override suspend fun deleteOwnedMedia(uriStrings: List<String>): Int {
            if (deleteReturnsZero) return 0
            deletedUris.addAll(uriStrings)
            items.removeAll { it.uriString in uriStrings }
            return uriStrings.size
        }
        override suspend fun saveItemsToAlbum(items: List<MediaItem>, albumName: String): AlbumSaveResult {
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

    private class FakeTriageStore : TriageStore {
        val decisions = mutableMapOf<Long, TriageDecision>()
        val protectedIds = mutableSetOf<Long>()
        private val sizes = mutableMapOf<Long, Long>()
        private val timestamps = mutableMapOf<Long, Long>()
        private val insights = mutableMapOf<Long, MediaInsight>()

        override suspend fun getAllDecisions(): Map<Long, TriageDecision> = decisions.toMap()
        override suspend fun getProtectedIds(): Set<Long> = protectedIds.toSet()
        override suspend fun setProtected(mediaId: Long, isProtected: Boolean) {
            if (isProtected) protectedIds.add(mediaId) else protectedIds.remove(mediaId)
        }

        override suspend fun getRecentDecisionLog(sinceMs: Long): List<DecisionLogEntry> =
            decisions.entries.mapNotNull { (id, dec) ->
                val ts = timestamps[id] ?: 0L
                if (ts >= sinceMs) DecisionLogEntry(id, dec, sizes[id] ?: 0L, ts) else null
            }

        override suspend fun getTotalCommittedReclaimedBytes(): Long = decisions
            .filterValues { it == TriageDecision.COMMITTED_TRASH }
            .keys
            .sumOf { sizes[it] ?: 0L }

        override suspend fun upsertDecision(mediaId: Long, decision: TriageDecision, sizeBytes: Long, timestampMs: Long) {
            decisions[mediaId] = decision
            sizes[mediaId] = sizeBytes
            timestamps[mediaId] = timestampMs
        }

        override suspend fun upsertDecisions(entries: List<Triple<Long, TriageDecision, Long>>, timestampMs: Long) {
            for ((id, dec, size) in entries) {
                decisions[id] = dec
                sizes[id] = size
                timestamps[id] = timestampMs
            }
        }

        override suspend fun removeDecision(mediaId: Long) {
            decisions.remove(mediaId)
            timestamps.remove(mediaId)
        }

        override suspend fun undoDecision(
            mediaId: Long,
            previousDecision: TriageDecision?,
            sizeBytes: Long,
            timestampMs: Long
        ) {
            if (previousDecision == null) {
                decisions.remove(mediaId)
                sizes.remove(mediaId)
                timestamps.remove(mediaId)
            } else {
                decisions[mediaId] = previousDecision
                sizes[mediaId] = sizeBytes
                // Undo removes the latest log row for this item.
                timestamps.remove(mediaId)
            }
        }

        override suspend fun clearNonCommittedDecisions() {
            val toRemove = decisions.filterValues { it != TriageDecision.COMMITTED_TRASH }.keys.toList()
            toRemove.forEach {
                decisions.remove(it)
                timestamps.remove(it)
            }
        }

        override suspend fun getAllInsights(): Map<Long, MediaInsight> = insights.toMap()

        override suspend fun upsertInsights(insights: List<MediaInsight>) {
            insights.forEach { this.insights[it.mediaId] = it }
        }

        override suspend fun clearInsights() = insights.clear()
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
            // Keep any parenthesized settings used by the app lock / backup settings flow intact.
        }
    }

    private class FakeWidgetSync : WidgetSync {
        val published = mutableListOf<WidgetSnapshot>()
        override suspend fun publish(snapshot: WidgetSnapshot) {
            published.add(snapshot)
        }
    }

    private class FakeTrashCoordinator : TrashCoordinator {
        override suspend fun requestMoveToTrash(uriStrings: List<String>): TrashCommitResult =
            TrashCommitResult.CompletedImmediately(uriStrings.size)

        override suspend fun requestRestoreFromPhoneTrash(uriStrings: List<String>): TrashCommitResult =
            TrashCommitResult.CompletedImmediately(uriStrings.size)

        override suspend fun requestPermanentDelete(uriStrings: List<String>): TrashCommitResult =
            TrashCommitResult.CompletedImmediately(uriStrings.size)
    }

    private class FakeMediaAnalyzer(
        private val predefined: Map<Long, MediaInsight>
    ) : MediaAnalyzer {
        override fun analyzeMissing(items: List<MediaItem>, existingInsights: Map<Long, MediaInsight>): Flow<AnalysisProgress> {
            return flowOf(
                AnalysisProgress(
                    processed = predefined.size,
                    total = predefined.size,
                    latestBatch = predefined
                )
            )
        }
    }
}
