package com.sohail.sift

import android.app.Activity
import android.app.KeyguardManager
import android.content.ClipData
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.os.SystemClock
import android.provider.Settings
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.foundation.rememberScrollState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.core.net.toUri
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.sohail.sift.data.local.PrivacyShieldStore
import com.sohail.sift.data.media.MediaAccessLevel
import com.sohail.sift.data.media.PermissionManager
import com.sohail.sift.data.media.PrivacyShareHelper
import com.sohail.sift.data.model.MediaItem
import com.sohail.sift.data.model.TriageDecision
import com.sohail.sift.ui.components.AmbientBackdrop
import com.sohail.sift.ui.components.PhotoDetailSheet
import com.sohail.sift.ui.components.buildAlbumCoverMap
import com.sohail.sift.ui.components.isReducedMotionEnabled
import com.sohail.sift.ui.components.SaveToAlbumSheet
import com.sohail.sift.ui.components.ShareOptionsSheet
import com.sohail.sift.ui.components.SiftSounds
import com.sohail.sift.ui.components.SiftBottomBar
import com.sohail.sift.ui.screens.AutopilotSheet
import com.sohail.sift.ui.screens.BinReviewScreen
import com.sohail.sift.ui.screens.HomeHubScreen
import com.sohail.sift.ui.screens.PermissionOnboardingScreen
import com.sohail.sift.ui.screens.ScreenshotInboxSheet
import com.sohail.sift.ui.screens.SearchSheet
import com.sohail.sift.ui.screens.SettingsSheet
import com.sohail.sift.ui.screens.SimilarCompareScreen
import com.sohail.sift.ui.screens.SwipeDeckScreen
import com.sohail.sift.ui.screens.TimeMachineSheet
import com.sohail.sift.ui.screens.VaultAndStatsScreen
import com.sohail.sift.ui.screens.WrappedSheet
import com.sohail.sift.ui.theme.SiftTheme
import com.sohail.sift.ui.viewmodel.SiftTab
import com.sohail.sift.ui.viewmodel.SiftUiEffect
import com.sohail.sift.ui.viewmodel.SiftViewModel
import com.sohail.sift.widget.SiftWidget
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class MainActivity : ComponentActivity() {

    private var pendingWidgetSprint by mutableStateOf(false)

    private val viewModel: SiftViewModel by viewModels {
        val container = (application as SiftApplication).container
        SiftViewModel.Factory(
            galleryDataSource = container.galleryDataSource,
            triageStore = container.triageStore,
            settingsRepository = container.settingsRepository,
            trashCoordinator = container.trashCoordinator,
            mediaAnalyzer = container.mediaAnalyzer,
            widgetSync = container.widgetSync,
            pendingTrashStore = container.pendingTrashStore
        )
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // Apply the privacy shield before the first frame, using the synchronous startup flag.
        if (PrivacyShieldStore.isSecureEnabled(this)) {
            window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        }
        enableEdgeToEdge()
        handleWidgetLaunchIntent(intent)
        setContent {
            SiftAppRoot(
                viewModel = viewModel,
                pendingWidgetSprint = pendingWidgetSprint,
                onPendingWidgetSprintConsumed = { pendingWidgetSprint = false }
            )
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleWidgetLaunchIntent(intent)
    }

    override fun onDestroy() {
        SiftSounds.release()
        super.onDestroy()
    }

    private fun handleWidgetLaunchIntent(intent: Intent?) {
        if (intent?.extras?.getBoolean(SiftWidget.EXTRA_START_QUICK_SPRINT, false) == true) {
            intent.removeExtra(SiftWidget.EXTRA_START_QUICK_SPRINT)
            // Wait until the app lock is passed before opening a mission.
            pendingWidgetSprint = true
        }
    }
}

@Composable
fun SiftAppRoot(
    viewModel: SiftViewModel,
    pendingWidgetSprint: Boolean = false,
    onPendingWidgetSprintConsumed: () -> Unit = {}
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val snackbarHostState = remember { SnackbarHostState() }
    val uiScope = rememberCoroutineScope()
    val reduceMotion = isReducedMotionEnabled()

    val permissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions()
    ) {
        viewModel.onAccessLevelUpdated(PermissionManager.evaluateAccessLevel(context))
    }

    val intentSenderLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartIntentSenderForResult()
    ) { result ->
        viewModel.onTrashSystemConfirmed(result.resultCode == Activity.RESULT_OK)
    }

    val activity = context.findActivity()
    val keyguardManager = remember(context) {
        context.getSystemService(Context.KEYGUARD_SERVICE) as? KeyguardManager
    }
    // Session lock flags are intentionally not saveable. After process death the app must
    // start locked again instead of restoring an old "unlocked" flag from saved state.
    var isLocked by remember { mutableStateOf(false) }
    var unlockedThisForeground by remember { mutableStateOf(false) }
    var backgroundAtMs by remember { mutableStateOf(0L) }
    var lockMessage by remember { mutableStateOf<String?>(null) }
    val appLockEnabled by rememberUpdatedState(state.settings.appLockEnabled)
    val lockDelay by rememberUpdatedState(state.settings.appLockDelay)

    // Offline backup export/import through the system file picker.
    var pendingExportJson by remember { mutableStateOf<String?>(null) }
    val exportBackupLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("application/json")
    ) { uri ->
        val json = pendingExportJson
        pendingExportJson = null
        if (uri != null && json != null) {
            uiScope.launch {
                val saved = withContext(Dispatchers.IO) {
                    runCatching {
                        context.contentResolver.openOutputStream(uri)?.use { out ->
                            out.write(json.toByteArray(Charsets.UTF_8))
                            true
                        } ?: false
                    }.getOrDefault(false)
                }
                snackbarHostState.showSnackbar(
                    if (saved) "Backup saved" else "Couldn't save the backup file"
                )
            }
        }
    }
    val importBackupLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            uiScope.launch {
                val text = withContext(Dispatchers.IO) {
                    runCatching {
                        context.contentResolver.openInputStream(uri)
                            ?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }
                    }.getOrNull()
                }
                if (text == null) {
                    snackbarHostState.showSnackbar("Couldn't read the backup file")
                } else {
                    viewModel.importBackup(text)
                }
            }
        }
    }

    val unlockLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult()
    ) { result ->
        if (result.resultCode == Activity.RESULT_OK) {
            isLocked = false
            unlockedThisForeground = true
            lockMessage = null
        }
    }

    fun requestUnlock() {
        val km = keyguardManager
        if (km == null || !km.isDeviceSecure) {
            lockMessage = "Set a device PIN, pattern, or biometric lock first."
            return
        }
        val intent = runCatching {
            km.createConfirmDeviceCredentialIntent(
                "Unlock Sift",
                "Confirm your device lock to view your photos"
            )
        }.getOrNull()
        if (intent != null) {
            runCatching { unlockLauncher.launch(intent) }.onFailure {
                lockMessage = "Could not open device lock. Try again."
            }
        } else {
            lockMessage = "Device lock is not available."
        }
    }

    LaunchedEffect(appLockEnabled, state.hasLoadedSettings) {
        if (!appLockEnabled) {
            isLocked = false
        } else if (state.hasLoadedSettings && !unlockedThisForeground) {
            isLocked = true
        }
    }
    LaunchedEffect(isLocked) {
        if (isLocked) requestUnlock()
    }

    // Privacy shield: blocks screenshots and recents preview when enabled.
    val secureScreen = state.settings.blockScreenshots || state.settings.appLockEnabled
    SideEffect {
        PrivacyShieldStore.setSecureEnabled(context.applicationContext, secureScreen)
        val window = activity?.window ?: return@SideEffect
        if (secureScreen) {
            window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        } else {
            window.clearFlags(WindowManager.LayoutParams.FLAG_SECURE)
        }
    }

    // Re-check media access on resume (e.g., returning from Android App Settings)
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_RESUME -> {
                    viewModel.onAccessLevelUpdated(PermissionManager.evaluateAccessLevel(context))
                }
                Lifecycle.Event.ON_START -> {
                    if (appLockEnabled && !unlockedThisForeground && !isLocked) {
                        val delayMs = lockDelay.delayMs
                        val withinGrace = backgroundAtMs > 0L && delayMs > 0L &&
                            (SystemClock.elapsedRealtime() - backgroundAtMs) < delayMs
                        if (withinGrace) {
                            unlockedThisForeground = true
                        } else {
                            isLocked = true
                        }
                    }
                }
                Lifecycle.Event.ON_STOP -> {
                    if (appLockEnabled) {
                        backgroundAtMs = SystemClock.elapsedRealtime()
                        unlockedThisForeground = false
                    }
                }
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    LaunchedEffect(Unit) {
        viewModel.onAccessLevelUpdated(PermissionManager.evaluateAccessLevel(context))
        viewModel.effects.collect { effect ->
            when (effect) {
                is SiftUiEffect.LaunchIntentSender -> {
                    val req = IntentSenderRequest.Builder(effect.intentSender).build()
                    intentSenderLauncher.launch(req)
                }
            }
        }
    }

    LaunchedEffect(state.bannerNonce) {
        val msg = state.bannerMessage ?: return@LaunchedEffect
        val action = state.bannerActionLabel
        val result = snackbarHostState.showSnackbar(
            message = msg,
            actionLabel = action,
            duration = SnackbarDuration.Short
        )
        if (result == SnackbarResult.ActionPerformed && action != null) {
            viewModel.undoLastAction()
        } else {
            viewModel.dismissBanner()
        }
    }

    LaunchedEffect(isLocked, pendingWidgetSprint) {
        if (!isLocked && pendingWidgetSprint) {
            onPendingWidgetSprintConsumed()
            viewModel.requestQuickSprintLaunch()
        }
    }

    // Consume Back while locked so the live UI and previous screens stay hidden.
    BackHandler(enabled = isLocked) { }
    BackHandler(enabled = !isLocked && (state.isSwipeDeckOpen || state.isSimilarCompareOpen)) {
        if (state.isSwipeDeckOpen && state.isGridModeInDeck) {
            viewModel.toggleDeckGridMode()
        } else {
            viewModel.closeFocusedStudio()
        }
    }
    BackHandler(enabled = !isLocked && state.isSearchOpen) {
        viewModel.setSearchOpen(false)
    }
    BackHandler(enabled = !isLocked && state.isTimeMachineOpen) {
        viewModel.setTimeMachineOpen(false)
    }
    BackHandler(enabled = !isLocked && state.isWrappedOpen) {
        viewModel.setWrappedOpen(false)
    }

    val deviceSecure = keyguardManager?.isDeviceSecure == true
    val inputEnabled = !isLocked &&
        state.selectedDetailItem == null &&
        state.pendingShareItem == null &&
        state.albumPickerTargetItems.isEmpty() &&
        !state.isSettingsOpen &&
        !state.isAutopilotOpen &&
        !state.isScreenshotInboxOpen &&
        !state.isSearchOpen &&
        !state.isTimeMachineOpen &&
        !state.isWrappedOpen &&
        !state.isSavingToAlbum &&
        !state.isSimilarCompareOpen

    SiftTheme(
        preference = state.settings.themePreference,
        useDynamicColor = state.settings.useDynamicColor,
        skin = state.settings.themeSkin
    ) {
        Box(modifier = Modifier.fillMaxSize()) {
        if (!state.hasLoadedSettings) {
            Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                CircularProgressIndicator(color = MaterialTheme.colorScheme.primary)
            }
            return@Box
        }
        if (isLocked) {
            PrivacyLockScreen(
                message = lockMessage,
                onUnlock = { requestUnlock() },
                onOpenSecuritySettings = {
                    runCatching {
                        context.startActivity(Intent(Settings.ACTION_SECURITY_SETTINGS))
                    }
                },
                onDisableLock = if (!deviceSecure) {
                    {
                        isLocked = false
                        lockMessage = null
                        unlockedThisForeground = false
                        viewModel.updateAppLockEnabled(false)
                    }
                } else null
            )
            return@Box
        }
        val showBottomNav = state.accessLevel != MediaAccessLevel.NONE &&
            !state.isSwipeDeckOpen &&
            !state.isSimilarCompareOpen
        val screenKey = when {
            state.accessLevel == MediaAccessLevel.NONE -> "onboarding"
            state.isSimilarCompareOpen -> "similar"
            state.isSwipeDeckOpen -> "deck"
            state.selectedTab == SiftTab.MISSIONS -> "missions"
            state.selectedTab == SiftTab.BIN -> "bin"
            else -> "vault"
        }

        Box(modifier = Modifier.fillMaxSize()) {
            AmbientBackdrop(
                modifier = Modifier.matchParentSize(),
                primaryGlow = MaterialTheme.colorScheme.primary,
                secondaryGlow = MaterialTheme.colorScheme.secondary,
                accentGlow = MaterialTheme.colorScheme.tertiary
            )
            Scaffold(
                modifier = Modifier.fillMaxSize(),
                containerColor = Color.Transparent,
                snackbarHost = { SnackbarHost(hostState = snackbarHostState) },
                bottomBar = {
                    if (showBottomNav) {
                        SiftBottomBar(
                            selectedTab = state.selectedTab,
                            stagedCount = state.stagedBinItems.size,
                            onSelectTab = viewModel::selectTab
                        )
                    }
                }
            ) { innerPadding ->
                AnimatedContent(
                    targetState = screenKey,
                    transitionSpec = {
                        if (reduceMotion) {
                            fadeIn(tween(120)) togetherWith fadeOut(tween(80))
                        } else {
                            (
                                fadeIn(tween(260)) +
                                    scaleIn(initialScale = 0.965f, animationSpec = tween(300)) +
                                    slideInVertically(tween(320)) { it / 26 }
                                ) togetherWith fadeOut(tween(170))
                        }
                    },
                    label = "screenTransition",
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(innerPadding)
                ) { key ->
                    when (key) {
                        "onboarding" -> {
                            PermissionOnboardingScreen(
                                onRequestAccess = {
                                    permissionLauncher.launch(PermissionManager.requiredMediaPermissions())
                                },
                                onOpenSettings = {
                                    val intent = Intent(
                                        Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                                        Uri.fromParts("package", context.packageName, null)
                                    )
                                    context.startActivity(intent)
                                }
                            )
                        }
                        "similar" -> {
                            SimilarCompareScreen(
                                state = state,
                                onResolveCluster = viewModel::resolveClusterKeepSelected,
                                onSwitchToSwipeDeck = viewModel::switchSimilarToSwipeDeck,
                                onInspectItem = viewModel::openDetailsFor,
                                onClose = viewModel::closeFocusedStudio
                            )
                        }
                        "deck" -> {
                            SwipeDeckScreen(
                                state = state,
                                inputEnabled = inputEnabled,
                                onSwipe = viewModel::swipeCurrent,
                                onUndo = viewModel::undoDeckAction,
                                onJumpToIndex = viewModel::jumpToDeckIndex,
                                onInspectItem = viewModel::openDetailsFor,
                                onShareItem = viewModel::openShareOptions,
                                onSaveToAlbum = viewModel::openAlbumPicker,
                                onFlickToCornerAlbum = viewModel::saveSingleItemDirectToAlbum,
                                onUpdateFilter = viewModel::updateDeckFilter,
                                onToggleGridMode = viewModel::toggleDeckGridMode,
                                onBatchBinSelected = viewModel::batchBinFromDeck,
                                onOpenBin = viewModel::openBinFromDeck,
                                onShakeToRandom = viewModel::shuffleToRandomCard,
                                onClose = viewModel::closeFocusedStudio
                            )
                        }
                        "missions" -> {
                            HomeHubScreen(
                                state = state,
                                onOpenMission = viewModel::openMission,
                                onOpenMonth = viewModel::openMonthBucket,
                                onOpenFolder = viewModel::openFolderBucket,
                                onOpenBin = { viewModel.selectTab(SiftTab.BIN) },
                                onOpenSettings = { viewModel.setSettingsOpen(true) },
                                onRefresh = viewModel::refreshLibrary,
                                onGrantMoreAccess = {
                                    permissionLauncher.launch(PermissionManager.requiredMediaPermissions())
                                },
                                onOpenAutopilot = { viewModel.setAutopilotOpen(true) },
                                onOpenScreenshotInbox = { viewModel.setScreenshotInboxOpen(true) },
                                onOpenSearch = { viewModel.setSearchOpen(true) },
                                onOpenTimeMachine = { viewModel.setTimeMachineOpen(true) },
                                onOpenWrapped = { viewModel.setWrappedOpen(true) },
                                onDismissRadar = viewModel::dismissRadarReport
                            )
                        }
                        "bin" -> {
                            BinReviewScreen(
                                state = state,
                                onRestoreStagedItem = viewModel::restoreItemFromBin,
                                onRestoreAllStaged = viewModel::restoreAllFromBin,
                                onMoveStagedToPhoneTrash = {
                                    viewModel.commitStagedItemsToPhoneTrash(permanent = false)
                                },
                                onPermanentDeleteStaged = {
                                    viewModel.commitStagedItemsToPhoneTrash(permanent = true)
                                },
                                onRestoreFromPhoneTrash = viewModel::restoreFromPhoneTrash,
                                onInspectItem = viewModel::openDetailsFor
                            )
                        }
                        else -> {
                            VaultAndStatsScreen(
                                state = state,
                                onInspectItem = viewModel::openDetailsFor,
                                onUnstarItem = viewModel::removeFromFavorites,
                                onOpenSettings = { viewModel.setSettingsOpen(true) }
                            )
                        }
                    }
                }
            }
        }

        if (state.isSavingToAlbum) {
            Surface(
                shape = RoundedCornerShape(99.dp),
                color = MaterialTheme.colorScheme.surfaceContainerHigh,
                shadowElevation = 8.dp,
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .padding(bottom = 88.dp)
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(16.dp),
                        strokeWidth = 2.dp,
                        color = MaterialTheme.colorScheme.primary
                    )
                    Spacer(modifier = Modifier.height(0.dp))
                    Text(
                        text = "  Saving to album…",
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                }
            }
        }

        val detailItem = state.selectedDetailItem
        if (detailItem != null) {
            PhotoDetailSheet(
                item = detailItem,
                exif = state.selectedDetailExif,
                insight = state.insights[detailItem.id],
                onDismiss = viewModel::closeDetails,
                onKeep = if (state.isSwipeDeckOpen && state.sessionEngine.currentItem?.id == detailItem.id) {
                    { viewModel.swipeCurrent(TriageDecision.KEPT) }
                } else null,
                onMoveToBin = if (state.isSwipeDeckOpen && state.sessionEngine.currentItem?.id == detailItem.id) {
                    { viewModel.swipeCurrent(TriageDecision.STAGED_BIN) }
                } else null,
                onShare = { viewModel.openShareOptions(detailItem) },
                onSaveToAlbum = { viewModel.openAlbumPicker(listOf(detailItem)) },
                onBinSameFolder = if (detailItem.bucketName.isNotBlank()) {
                    { viewModel.binRemainingFromSameFolder(detailItem) }
                } else null,
                isProtected = detailItem.id in state.protectedIds,
                onToggleProtect = {
                    viewModel.setMediaProtected(detailItem.id, detailItem.id !in state.protectedIds)
                },
                privacyReport = state.selectedDetailPrivacy
            )
        }

        val shareItem = state.pendingShareItem
        if (shareItem != null) {
            ShareOptionsSheet(
                item = shareItem,
                exif = state.pendingShareExif,
                privacyReport = state.pendingSharePrivacy,
                onShareCleanCopy = {
                    viewModel.closeShareOptions()
                    uiScope.launch {
                        val result = PrivacyShareHelper.createStrippedShareUri(context, shareItem)
                        if (result != null) {
                            if (!launchSystemShare(context, result.first, result.second)) {
                                snackbarHostState.showSnackbar("Couldn't open a share app.")
                            }
                        } else {
                            // Never fall back to sharing raw EXIF/GPS when a clean copy fails.
                            snackbarHostState.showSnackbar(
                                "Couldn't make a clean copy. Nothing was shared."
                            )
                        }
                    }
                },
                onShareOriginal = {
                    viewModel.closeShareOptions()
                    if (!shareRawMediaItem(context, shareItem)) {
                        uiScope.launch { snackbarHostState.showSnackbar("Couldn't open a share app.") }
                    }
                },
                onDismiss = viewModel::closeShareOptions
            )
        }

        if (state.albumPickerTargetItems.isNotEmpty()) {
            val albumCovers = remember(state.allMedia, state.settings.albumLastSavedUris) {
                buildAlbumCoverMap(state.allMedia, state.settings.albumLastSavedUris)
            }
            SaveToAlbumSheet(
                targets = state.albumPickerTargetItems,
                savedAlbums = state.settings.savedAlbums,
                existingGalleryAlbums = state.allMedia
                    .map { it.bucketName }
                    .filter { it.isNotBlank() }
                    .distinct()
                    .sorted(),
                albumCovers = albumCovers,
                initialMoveMode = state.settings.moveWhenSavingToAlbum,
                onSelectAlbum = { albumName, moveAfterCopy ->
                    viewModel.saveTargetsToAlbum(albumName, moveAfterCopy)
                },
                onDismiss = viewModel::closeAlbumPicker
            )
        }

        if (state.isAutopilotOpen) {
            AutopilotSheet(
                state = state,
                galleryFolders = state.folderSummaries.map { it.bucketName }.ifEmpty {
                    state.allMedia.map { it.bucketName }.filter { it.isNotBlank() }.distinct().sorted()
                },
                onSelectTarget = viewModel::updateAutopilotTarget,
                onSelectMode = viewModel::updateAutopilotMode,
                onToggleCategory = viewModel::toggleAutopilotCategory,
                onToggleProtectedFolder = viewModel::toggleProtectedFolder,
                onStartReview = viewModel::startAutopilotReview,
                onSavePlan = viewModel::saveCurrentPlan,
                onLoadSavedPlan = viewModel::loadSavedPlan,
                onDeleteSavedPlan = viewModel::deleteSavedPlan,
                onDismiss = { viewModel.setAutopilotOpen(false) }
            )
        }

        if (state.isScreenshotInboxOpen) {
            ScreenshotInboxSheet(
                state = state,
                onToggleProtect = viewModel::setMediaProtected,
                onEnableIndex = { viewModel.updateScreenshotIndexEnabled(true) },
                onClearIndex = viewModel::clearScreenshotIndex,
                onInspectItem = { uri ->
                    state.allMedia.firstOrNull { it.uriString == uri }?.let(viewModel::openDetailsFor)
                },
                onDismiss = { viewModel.setScreenshotInboxOpen(false) }
            )
        }

        if (state.isSearchOpen) {
            SearchSheet(
                state = state,
                onQueryChange = viewModel::updateSearchQuery,
                onSaveCollection = viewModel::saveCurrentSearchAsCollection,
                onOpenCollection = viewModel::openSmartCollection,
                onDeleteCollection = viewModel::deleteSmartCollection,
                onOpenInDeck = viewModel::openSearchResultsInDeck,
                onInspectItem = { uri ->
                    state.allMedia.firstOrNull { it.uriString == uri }?.let(viewModel::openDetailsFor)
                },
                onDismiss = { viewModel.setSearchOpen(false) }
            )
        }

        if (state.isTimeMachineOpen) {
            TimeMachineSheet(
                report = state.timeMachine,
                onDismiss = { viewModel.setTimeMachineOpen(false) }
            )
        }

        if (state.isWrappedOpen) {
            WrappedSheet(
                recap = state.wrappedRecap,
                onDismiss = { viewModel.setWrappedOpen(false) }
            )
        }

        if (state.isSettingsOpen) {
            SettingsSheet(
                settings = state.settings,
                onSwapLeftRight = viewModel::updateSwapLeftRight,
                onHapticsChanged = viewModel::updateHapticsEnabled,
                onAutoplayChanged = viewModel::updateAutoplayVideos,
                onShowFilmstripChanged = viewModel::updateShowFilmstrip,
                onDynamicColorChanged = viewModel::updateUseDynamicColor,
                onStripExifChanged = viewModel::updateStripExifOnShare,
                onCornerLeftChanged = viewModel::updateCornerLeftAlbum,
                onCornerRightChanged = viewModel::updateCornerRightAlbum,
                onThemeChanged = viewModel::updateThemePreference,
                onThemeSkinChanged = viewModel::updateThemeSkin,
                onSwipeSoundsChanged = viewModel::updateSwipeSoundsEnabled,
                onShakeToShuffleChanged = viewModel::updateShakeToShuffleEnabled,
                onVoiceSwipeChanged = viewModel::updateVoiceSwipeEnabled,
                onAppLockChanged = { enabled ->
                    if (enabled) {
                        if (keyguardManager != null && keyguardManager.isDeviceSecure) {
                            unlockedThisForeground = true
                            isLocked = false
                            lockMessage = null
                            viewModel.updateAppLockEnabled(true)
                            uiScope.launch { snackbarHostState.showSnackbar("App lock turned on") }
                        } else {
                            uiScope.launch {
                                snackbarHostState.showSnackbar("Set a device PIN, pattern, or biometric lock first.")
                            }
                        }
                    } else {
                        isLocked = false
                        lockMessage = null
                        unlockedThisForeground = false
                        viewModel.updateAppLockEnabled(false)
                    }
                },
                deviceSecure = deviceSecure,
                onWeeklyGoalChanged = viewModel::updateWeeklyGoal,
                onBlockScreenshotsChanged = viewModel::updateBlockScreenshots,
                onAppLockDelayChanged = viewModel::updateAppLockDelay,
                onExportBackup = {
                    pendingExportJson = viewModel.buildBackupJson()
                    exportBackupLauncher.launch("sift-backup.json")
                },
                onImportBackup = {
                    importBackupLauncher.launch(arrayOf("application/json", "text/plain"))
                },
                onResetSortingHistory = viewModel::resetSortingHistory,
                onScreenshotIndexChanged = viewModel::updateScreenshotIndexEnabled,
                onClearScreenshotIndex = viewModel::clearScreenshotIndex,
                preferenceSummary = state.preferenceSummary,
                onPreferenceLearningChanged = viewModel::updatePreferenceLearningEnabled,
                onResetLearnedPreferences = viewModel::resetLearnedPreferences,
                onRadarEnabledChanged = viewModel::updateRadarEnabled,
                onDismiss = { viewModel.setSettingsOpen(false) }
            )
        }

        }
    }
}

private tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}

@Composable
private fun PrivacyLockScreen(
    message: String?,
    onUnlock: () -> Unit,
    onOpenSecuritySettings: () -> Unit,
    onDisableLock: (() -> Unit)? = null
) {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background),
        contentAlignment = Alignment.Center
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(32.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center
        ) {
            Surface(
                shape = RoundedCornerShape(28.dp),
                color = MaterialTheme.colorScheme.primary.copy(alpha = 0.16f),
                modifier = Modifier.size(96.dp)
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        imageVector = Icons.Rounded.Lock,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(44.dp)
                    )
                }
            }
            Spacer(modifier = Modifier.height(20.dp))
            Text(
                text = "Sift is locked",
                style = MaterialTheme.typography.headlineMedium,
                color = MaterialTheme.colorScheme.onBackground
            )
            Spacer(modifier = Modifier.height(8.dp))
            Text(
                text = message ?: "Confirm your device PIN, pattern, or biometric to view your photos.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center
            )
            Spacer(modifier = Modifier.height(20.dp))
            Button(
                onClick = onUnlock,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(52.dp),
                shape = RoundedCornerShape(16.dp)
            ) {
                Text("Unlock Sift", fontWeight = FontWeight.Bold)
            }
            if (message != null) {
                Spacer(modifier = Modifier.height(8.dp))
                TextButton(onClick = onOpenSecuritySettings) {
                    Text("Open device security settings")
                }
            }
            if (onDisableLock != null) {
                Spacer(modifier = Modifier.height(4.dp))
                TextButton(onClick = onDisableLock) {
                    Text("Turn off App lock")
                }
            }
        }
    }
}

private fun shareRawMediaItem(context: Context, item: MediaItem): Boolean {
    val mime = item.mimeType.ifBlank { if (item.isVideo) "video/*" else "image/*" }
    return launchSystemShare(context, item.uriString.toUri(), mime)
}

private fun launchSystemShare(
    context: Context,
    streamUri: Uri,
    mimeType: String
): Boolean = runCatching {
    val sendIntent = Intent(Intent.ACTION_SEND).apply {
        type = mimeType
        putExtra(Intent.EXTRA_STREAM, streamUri)
        clipData = ClipData.newUri(context.contentResolver, "Shared media", streamUri)
        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    }
    context.startActivity(Intent.createChooser(sendIntent, "Share via"))
    true
}.getOrDefault(false)
