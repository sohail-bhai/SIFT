package com.sohail.sift

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.sohail.sift.data.local.SiftDatabaseHelper
import com.sohail.sift.data.local.SqliteTriageStore
import com.sohail.sift.data.model.MediaInsight
import com.sohail.sift.data.model.MediaItem
import com.sohail.sift.data.model.TriageDecision
import com.sohail.sift.data.model.UserSettings
import com.sohail.sift.ui.screens.BinReviewScreen
import com.sohail.sift.ui.screens.PermissionOnboardingScreen
import com.sohail.sift.ui.screens.SettingsSheet
import com.sohail.sift.ui.theme.SiftTheme
import com.sohail.sift.ui.viewmodel.SiftUiState
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class SiftInstrumentedTest {

    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun sqliteTriageStore_persistsDecisionsAndInsightsAndReclaimedTotal() = runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        context.deleteDatabase("sift_triage.db")
        val helper = SiftDatabaseHelper(context)
        val store = SqliteTriageStore(helper)

        store.upsertDecision(101L, TriageDecision.STAGED_BIN, 2_000_000L, 1_000L)
        store.upsertDecision(102L, TriageDecision.KEPT, 1_500_000L, 1_100L)
        store.upsertDecision(103L, TriageDecision.COMMITTED_TRASH, 4_500_000L, 1_200L)

        val decisions = store.getAllDecisions()
        assertEquals(TriageDecision.STAGED_BIN, decisions[101L])
        assertEquals(TriageDecision.KEPT, decisions[102L])
        assertEquals(TriageDecision.COMMITTED_TRASH, decisions[103L])
        assertEquals(4_500_000L, store.getTotalCommittedReclaimedBytes())

        store.upsertInsights(
            listOf(
                MediaInsight(101L, 55L, 999L, 320.5, 140.0, true)
            )
        )
        val insights = store.getAllInsights()
        assertTrue(insights[101L]?.isAnalyzed == true)
        assertEquals(999L, insights[101L]?.dHash)

        // Resetting non-committed keeps COMMITTED_TRASH history intact
        store.clearNonCommittedDecisions()
        val afterReset = store.getAllDecisions()
        assertEquals(1, afterReset.size)
        assertEquals(TriageDecision.COMMITTED_TRASH, afterReset[103L])
    }

    @Test
    fun permissionOnboardingScreen_rendersPrivacyPromiseAndTriggersCallback() {
        var requested = false
        composeRule.setContent {
            SiftTheme {
                PermissionOnboardingScreen(
                    onRequestAccess = { requested = true },
                    onOpenSettings = {}
                )
            }
        }

        composeRule.onNodeWithText("Clear gallery clutter without the stress.").assertIsDisplayed()
        composeRule.onNodeWithText("Allow Photo & Video Access").assertIsDisplayed().performClick()
        assertTrue(requested)
    }

    @Test
    fun settingsSheet_searchFiltersRowsAndShowsBackupActions() {
        var exported = false
        composeRule.setContent {
            SiftTheme {
                SettingsSheet(
                    settings = UserSettings(),
                    onSwapLeftRight = {},
                    onHapticsChanged = {},
                    onAutoplayChanged = {},
                    onShowFilmstripChanged = {},
                    onDynamicColorChanged = {},
                    onStripExifChanged = {},
                    onCornerLeftChanged = {},
                    onCornerRightChanged = {},
                    onThemeChanged = {},
                    onThemeSkinChanged = {},
                    onSwipeSoundsChanged = {},
                    onShakeToShuffleChanged = {},
                    onVoiceSwipeChanged = {},
                    onAppLockChanged = {},
                    onBlockScreenshotsChanged = {},
                    onResetSortingHistory = {},
                    onDismiss = {},
                    onExportBackup = { exported = true }
                )
            }
        }

        composeRule.onNodeWithText("App lock").assertIsDisplayed()
        composeRule.onNodeWithText("Search settings").performTextInput("backup")
        composeRule.onNodeWithText("Export backup").assertIsDisplayed().performClick()
        composeRule.onNodeWithText("App lock").assertDoesNotExist()
        assertTrue(exported)
    }

    @Test
    fun binReview_restoreAllFromPhoneTrashRequiresConfirmation() {
        val trashed = MediaItem(
            id = 77L,
            uriString = "content://media/external/images/media/77",
            displayName = "trash.jpg",
            mimeType = "image/jpeg",
            sizeBytes = 4096L,
            dateTakenMs = 1_700_000_000_000L,
            dateModifiedSec = 1_700_000_000L,
            width = 100,
            height = 100,
            durationMs = 0L,
            bucketName = "Camera",
            relativePath = "DCIM/Camera/",
            isVideo = false
        )
        var restored = false
        composeRule.setContent {
            SiftTheme {
                BinReviewScreen(
                    state = SiftUiState(phoneTrashMedia = listOf(trashed)),
                    onRestoreStagedItem = {},
                    onRestoreAllStaged = {},
                    onMoveStagedToPhoneTrash = {},
                    onPermanentDeleteStaged = {},
                    onRestoreFromPhoneTrash = { restored = true },
                    onInspectItem = {}
                )
            }
        }

        composeRule.onNodeWithText("Phone Trash (1)").performClick()
        composeRule.onNodeWithText("Restore All 1 to Gallery").performClick()
        composeRule.onNodeWithText("Restore all trashed items?").assertIsDisplayed()
        composeRule.onNodeWithText("Cancel").performClick()
        composeRule.onNodeWithText("Restore all trashed items?").assertDoesNotExist()
        assertFalse(restored)
    }
}
