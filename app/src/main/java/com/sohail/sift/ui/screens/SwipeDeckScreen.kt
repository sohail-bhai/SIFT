package com.sohail.sift.ui.screens

import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.Undo
import androidx.compose.material.icons.rounded.BookmarkBorder
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.CheckCircleOutline
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.CreateNewFolder
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.GridView
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.MicOff
import androidx.compose.material.icons.rounded.PlayCircleOutline
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material.icons.rounded.Style
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import coil3.compose.AsyncImage
import com.sohail.sift.data.model.DeckFilter
import com.sohail.sift.data.model.DeckSortOrder
import com.sohail.sift.data.model.MediaFilterKind
import com.sohail.sift.data.model.MediaItem
import com.sohail.sift.data.model.TriageDecision
import com.sohail.sift.domain.Formatters
import com.sohail.sift.ui.components.AllClearIllustration
import com.sohail.sift.ui.components.ProgrammaticSwipeRequest
import com.sohail.sift.ui.components.ShakeToShuffleEffect
import com.sohail.sift.ui.components.SwipeablePhotoCard
import com.sohail.sift.ui.components.VoiceSwipeEffect
import com.sohail.sift.ui.components.buildAlbumCoverMap
import com.sohail.sift.ui.components.pressScale
import com.sohail.sift.ui.components.staggeredEntrance
import com.sohail.sift.ui.viewmodel.SiftUiState
import java.util.Locale

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun SwipeDeckScreen(
    state: SiftUiState,
    onSwipe: (TriageDecision) -> Unit,
    onUndo: () -> Unit,
    onJumpToIndex: (Int) -> Unit,
    onInspectItem: (MediaItem) -> Unit,
    onShareItem: (MediaItem) -> Unit,
    onSaveToAlbum: (List<MediaItem>) -> Unit,
    onFlickToCornerAlbum: (MediaItem, String) -> Unit,
    onUpdateFilter: (DeckFilter) -> Unit,
    onToggleGridMode: () -> Unit,
    onBatchBinSelected: (Set<Long>) -> Unit,
    onOpenBin: () -> Unit,
    onShakeToRandom: () -> Unit,
    onClose: () -> Unit,
    modifier: Modifier = Modifier,
    inputEnabled: Boolean = true
) {
    val engine = state.sessionEngine
    val totalCount = engine.deck.size
    val currentPosition = engine.currentIndex.coerceAtMost(totalCount)
    val progress = if (totalCount == 0) 1f else currentPosition.toFloat() / totalCount.toFloat()
    val animatedProgress by animateFloatAsState(
        targetValue = progress,
        animationSpec = spring(dampingRatio = 0.75f, stiffness = 180f),
        label = "deckProgress"
    )

    var swipeNonce by remember { mutableIntStateOf(0) }
    var pendingRequest by remember { mutableStateOf<ProgrammaticSwipeRequest?>(null) }
    var showFilterBar by remember { mutableStateOf(false) }
    var selectedGridIds by remember(engine.deck) { mutableStateOf(emptySet<Long>()) }
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val albumCovers = remember(state.allMedia, state.settings.albumLastSavedUris) {
        buildAlbumCoverMap(state.allMedia, state.settings.albumLastSavedUris)
    }
    var hasMicPermission by remember {
        mutableStateOf(
            ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) ==
                PackageManager.PERMISSION_GRANTED
        )
    }
    var voiceListening by remember { mutableStateOf(false) }
    var voiceStatus by remember { mutableStateOf<String?>(null) }
    val micPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        hasMicPermission = granted
        voiceListening = granted && state.settings.voiceSwipeEnabled
        if (!granted) {
            voiceStatus = "Microphone permission is needed for voice swipe."
        }
    }
    LaunchedEffect(state.settings.voiceSwipeEnabled, hasMicPermission) {
        if (state.settings.voiceSwipeEnabled && hasMicPermission) {
            voiceListening = true
        }
        if (!state.settings.voiceSwipeEnabled) {
            voiceListening = false
            voiceStatus = null
        }
    }
    // Re-check microphone permission when coming back from system settings.
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                hasMicPermission = ContextCompat.checkSelfPermission(
                    context, Manifest.permission.RECORD_AUDIO
                ) == PackageManager.PERMISSION_GRANTED
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }
    // Drop stale programmatic swipe requests when the card, filter, or input state changes.
    LaunchedEffect(state.deckCardResetNonce) {
        pendingRequest = null
    }
    LaunchedEffect(state.deckFilter) {
        pendingRequest = null
    }
    LaunchedEffect(inputEnabled) {
        if (!inputEnabled) pendingRequest = null
    }
    LaunchedEffect(engine.currentItem?.id) {
        if (pendingRequest != null && pendingRequest?.mediaId != engine.currentItem?.id) {
            pendingRequest = null
        }
    }

    val hasActiveFilter = state.deckFilter != DeckFilter()

    fun triggerSwipeButton(decision: TriageDecision) {
        if (!inputEnabled) return
        val current = engine.currentItem ?: return
        swipeNonce++
        pendingRequest = ProgrammaticSwipeRequest(
            mediaId = current.id,
            decision = decision,
            nonce = swipeNonce
        )
    }

    VoiceSwipeEffect(
        active = inputEnabled && state.settings.voiceSwipeEnabled && voiceListening &&
            !state.isGridModeInDeck && !engine.isSessionComplete,
        onCommand = { decision ->
            if (inputEnabled) triggerSwipeButton(decision)
        },
        onStatus = { status -> voiceStatus = status },
        onStopped = { voiceListening = false }
    )
    ShakeToShuffleEffect(
        enabled = inputEnabled && state.settings.shakeToShuffleEnabled &&
            !state.isGridModeInDeck &&
            !engine.isSessionComplete,
        onShake = { if (inputEnabled) onShakeToRandom() }
    )

    Column(
        modifier = modifier
            .fillMaxSize()
            .padding(horizontal = 16.dp, vertical = 10.dp)
    ) {
        // Top HUD
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.weight(1f)
            ) {
                IconButton(onClick = onClose) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                        contentDescription = "Back to Missions",
                        tint = MaterialTheme.colorScheme.onBackground
                    )
                }
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = state.activeMission?.title ?: "Swipe Studio",
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onBackground,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    val subtitle = if (state.stagedBinItems.isEmpty()) {
                        "$currentPosition of $totalCount"
                    } else {
                        "$currentPosition of $totalCount · ${Formatters.formatBytes(state.stagedBinBytes)} binned"
                    }
                    Text(
                        text = subtitle,
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }

            Row(verticalAlignment = Alignment.CenterVertically) {
                if (state.settings.voiceSwipeEnabled) {
                    IconButton(
                        enabled = inputEnabled,
                        onClick = {
                            if (voiceListening) {
                                voiceListening = false
                            } else if (hasMicPermission) {
                                voiceListening = true
                            } else {
                                micPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
                            }
                        }
                    ) {
                        Icon(
                            imageVector = if (voiceListening) Icons.Rounded.Mic else Icons.Rounded.MicOff,
                            contentDescription = if (voiceListening) "Voice swipe listening" else "Voice swipe",
                            tint = if (voiceListening) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }

                IconButton(onClick = { showFilterBar = !showFilterBar }) {
                    Icon(
                        imageVector = Icons.Rounded.Tune,
                        contentDescription = "Filter & sort",
                        tint = if (showFilterBar || hasActiveFilter) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }

                IconButton(onClick = onToggleGridMode) {
                    Icon(
                        imageVector = if (state.isGridModeInDeck) Icons.Rounded.Style else Icons.Rounded.GridView,
                        contentDescription = if (state.isGridModeInDeck) "Switch to swipe cards" else "Switch to grid multi-select",
                        tint = if (state.isGridModeInDeck) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }

                Surface(
                    onClick = onOpenBin,
                    shape = RoundedCornerShape(99.dp),
                    color = if (state.stagedBinItems.isNotEmpty()) {
                        MaterialTheme.colorScheme.error.copy(alpha = 0.16f)
                    } else {
                        MaterialTheme.colorScheme.surfaceContainerHigh
                    }
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 11.dp, vertical = 7.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.DeleteOutline,
                            contentDescription = "Open Staging Bin",
                            tint = if (state.stagedBinItems.isNotEmpty()) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(modifier = Modifier.width(4.dp))
                        Text(
                            text = if (state.stagedBinItems.isEmpty()) "0" else "${state.stagedBinItems.size}",
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.Bold,
                            color = if (state.stagedBinItems.isNotEmpty()) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        }

        AnimatedVisibility(
            visible = showFilterBar,
            enter = fadeIn(tween(200)) + androidx.compose.animation.expandVertically(tween(240)),
            exit = fadeOut(tween(140)) + androidx.compose.animation.shrinkVertically(tween(200))
        ) {
            DeckFilterBar(
                filter = state.deckFilter,
                onUpdateFilter = onUpdateFilter
            )
        }

        if (voiceStatus != null) {
            Surface(
                shape = RoundedCornerShape(12.dp),
                color = MaterialTheme.colorScheme.surfaceContainerHigh,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 4.dp)
            ) {
                Text(
                    text = voiceStatus.orEmpty(),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                )
            }
        }

        if (!state.isGridModeInDeck) {
            LinearProgressIndicator(
                progress = { animatedProgress },
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 8.dp, vertical = 6.dp)
                    .height(4.dp)
                    .clip(RoundedCornerShape(99.dp)),
                color = MaterialTheme.colorScheme.primary,
                trackColor = MaterialTheme.colorScheme.surfaceContainerHigh
            )
        }

        if (state.isGridModeInDeck) {
            GridMultiSelectBody(
                items = engine.deck,
                decisions = state.decisions,
                selectedIds = selectedGridIds,
                onToggleSelect = { id ->
                    selectedGridIds = if (id in selectedGridIds) {
                        selectedGridIds - id
                    } else {
                        selectedGridIds + id
                    }
                },
                onSelectAll = {
                    val allIds = engine.deck.map { it.id }.toSet()
                    selectedGridIds = if (selectedGridIds.size == allIds.size) emptySet() else allIds
                },
                onInspectItem = onInspectItem,
                onSaveSelectedToAlbum = {
                    val selectedItems = engine.deck.filter { it.id in selectedGridIds }
                    selectedGridIds = emptySet()
                    onSaveToAlbum(selectedItems)
                },
                onBatchBinSelected = {
                    val toBin = selectedGridIds
                    selectedGridIds = emptySet()
                    onBatchBinSelected(toBin)
                },
                modifier = Modifier.weight(1f)
            )
        } else {
            // Main card stack area
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f)
                    .padding(vertical = 6.dp),
                contentAlignment = Alignment.Center
            ) {
                val upcoming = engine.upcomingItems
                if (upcoming.isEmpty() && engine.deck.isEmpty() && hasActiveFilter) {
                    FilterEmptyCard(onResetFilter = { onUpdateFilter(DeckFilter()) })
                } else if (upcoming.isEmpty()) {
                    SessionCompletedCard(
                        keptCount = engine.keptCount,
                        stagedBinCount = engine.stagedBinCount,
                        stagedBinBytes = engine.stagedBinBytes,
                        canUndo = engine.undoCount > 0,
                        onUndo = onUndo,
                        onOpenBin = onOpenBin,
                        onBackToMissions = onClose
                    )
                } else {
                    upcoming.asReversed().forEachIndexed { reversedIdx, item ->
                        val stackIndex = upcoming.size - 1 - reversedIdx
                        key(item.id) {
                            SwipeablePhotoCard(
                                item = item,
                                insight = state.insights[item.id],
                                isTopCard = stackIndex == 0,
                                stackIndex = stackIndex,
                                swapLeftRight = state.settings.swapLeftRight,
                                hapticsEnabled = state.settings.hapticsEnabled,
                                autoplayVideos = state.settings.autoplayVideos,
                                swipeSoundsEnabled = state.settings.swipeSoundsEnabled,
                                programmaticRequest = pendingRequest,
                                onSwiped = { decision ->
                                    pendingRequest = null
                                    onSwipe(decision)
                                },
                                onInspectDetails = { onInspectItem(item) },
                                onShare = { onShareItem(item) },
                                onSaveToAlbum = { onSaveToAlbum(listOf(item)) },
                                cornerLeftAlbum = state.settings.quickCornerLeftAlbum,
                                cornerRightAlbum = state.settings.quickCornerRightAlbum,
                                cornerLeftCoverUri = state.settings.quickCornerLeftAlbum?.let {
                                    albumCovers[it.lowercase(Locale.ROOT)]
                                },
                                cornerRightCoverUri = state.settings.quickCornerRightAlbum?.let {
                                    albumCovers[it.lowercase(Locale.ROOT)]
                                },
                                onFlickToCornerAlbum = { album -> onFlickToCornerAlbum(item, album) },
                                resetNonce = state.deckCardResetNonce,
                                modifier = Modifier.fillMaxSize(),
                                interactionEnabled = inputEnabled
                            )
                        }
                    }
                }
            }

            if (state.settings.showFilmstrip && engine.deck.isNotEmpty()) {
                FilmstripScrubber(
                    deck = engine.deck,
                    currentIndex = engine.currentIndex,
                    decisions = state.decisions,
                    onSelectIndex = onJumpToIndex
                )
                Spacer(modifier = Modifier.height(8.dp))
            }

            // Bottom ergonomic thumb dock (all buttons >= 48dp touch target)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(bottom = 8.dp, top = 4.dp),
                horizontalArrangement = Arrangement.SpaceEvenly,
                verticalAlignment = Alignment.CenterVertically
            ) {
                DockCircleButton(
                    icon = Icons.AutoMirrored.Rounded.Undo,
                    label = if (engine.undoCount > 0) "Undo (${engine.undoCount})" else "Undo",
                    tint = MaterialTheme.colorScheme.tertiary,
                    enabled = engine.undoCount > 0,
                    sizeDp = 48,
                    onClick = onUndo
                )

                DockCircleButton(
                    icon = Icons.Rounded.Close,
                    label = "Bin",
                    tint = MaterialTheme.colorScheme.error,
                    enabled = !engine.isSessionComplete,
                    sizeDp = 62,
                    filled = true,
                    onClick = { triggerSwipeButton(TriageDecision.STAGED_BIN) }
                )

                DockCircleButton(
                    icon = Icons.Rounded.BookmarkBorder,
                    label = "Later",
                    tint = MaterialTheme.colorScheme.secondary,
                    enabled = !engine.isSessionComplete,
                    sizeDp = 48,
                    onClick = { triggerSwipeButton(TriageDecision.MAYBE) }
                )

                DockCircleButton(
                    icon = Icons.Rounded.Star,
                    label = "Star",
                    tint = MaterialTheme.colorScheme.tertiary,
                    enabled = !engine.isSessionComplete,
                    sizeDp = 48,
                    onClick = { triggerSwipeButton(TriageDecision.FAVORITE) }
                )

                DockCircleButton(
                    icon = Icons.Rounded.Check,
                    label = "Keep",
                    tint = MaterialTheme.colorScheme.primary,
                    enabled = !engine.isSessionComplete,
                    sizeDp = 62,
                    filled = true,
                    onClick = { triggerSwipeButton(TriageDecision.KEPT) }
                )
            }
        }
    }
}

@Composable
private fun DeckFilterBar(
    filter: DeckFilter,
    onUpdateFilter: (DeckFilter) -> Unit
) {
    Surface(
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surfaceContainer,
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 6.dp)
    ) {
        Column(modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)) {
            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                val kinds = listOf(
                    MediaFilterKind.ALL to "All",
                    MediaFilterKind.PHOTOS_ONLY to "Photos",
                    MediaFilterKind.VIDEOS_ONLY to "Videos"
                )
                itemsIndexed(kinds) { _, (kind, label) ->
                    val selected = filter.mediaKind == kind
                    FilterChip(
                        selected = selected,
                        onClick = { onUpdateFilter(filter.copy(mediaKind = kind)) },
                        label = { Text(label) },
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.2f),
                            selectedLabelColor = MaterialTheme.colorScheme.primary
                        )
                    )
                }
            }
            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                val orders = listOf(
                    DeckSortOrder.DEFAULT to "Queue order",
                    DeckSortOrder.LARGEST_FIRST to "Largest first",
                    DeckSortOrder.NEWEST_FIRST to "Newest first",
                    DeckSortOrder.OLDEST_FIRST to "Oldest first"
                )
                itemsIndexed(orders) { _, (order, label) ->
                    val selected = filter.sortOrder == order
                    FilterChip(
                        selected = selected,
                        onClick = { onUpdateFilter(filter.copy(sortOrder = order)) },
                        label = { Text(label) },
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.2f),
                            selectedLabelColor = MaterialTheme.colorScheme.primary
                        )
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun GridMultiSelectBody(
    items: List<MediaItem>,
    decisions: Map<Long, TriageDecision>,
    selectedIds: Set<Long>,
    onToggleSelect: (Long) -> Unit,
    onSelectAll: () -> Unit,
    onInspectItem: (MediaItem) -> Unit,
    onSaveSelectedToAlbum: () -> Unit,
    onBatchBinSelected: () -> Unit,
    modifier: Modifier = Modifier
) {
    val selectedBytes = remember(items, selectedIds) {
        items.filter { it.id in selectedIds }.sumOf { it.sizeBytes }
    }

    Column(modifier = modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(vertical = 4.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = if (selectedIds.isEmpty()) {
                    "Tap to select · hold for info"
                } else {
                    "${selectedIds.size} selected · ${Formatters.formatBytes(selectedBytes)}"
                },
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier
                    .weight(1f)
                    .padding(end = 8.dp)
            )
            TextButton(onClick = onSelectAll) {
                Text(
                    text = if (selectedIds.size == items.size && items.isNotEmpty()) "Clear" else "Select all",
                    maxLines = 1
                )
            }
        }

        if (items.isEmpty()) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = "No matching items in this filter.",
                    style = MaterialTheme.typography.bodyLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        } else {
            LazyVerticalGrid(
                columns = GridCells.Fixed(3),
                modifier = Modifier.weight(1f),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
                contentPadding = PaddingValues(bottom = 12.dp)
            ) {
                items(items, key = { it.id }) { item ->
                    val isSelected = item.id in selectedIds
                    val decision = decisions[item.id]
                    Box(
                        modifier = Modifier
                            .aspectRatio(1f)
                            .clip(RoundedCornerShape(12.dp))
                            .background(MaterialTheme.colorScheme.surfaceContainerHigh)
                            .border(
                                width = if (isSelected) 2.5.dp else 0.dp,
                                color = if (isSelected) MaterialTheme.colorScheme.error else Color.Transparent,
                                shape = RoundedCornerShape(12.dp)
                            )
                            .combinedClickable(
                                onClick = { onToggleSelect(item.id) },
                                onLongClick = { onInspectItem(item) }
                            )
                    ) {
                        AsyncImage(
                            model = item.uriString,
                            contentDescription = item.displayName,
                            contentScale = ContentScale.Crop,
                            modifier = Modifier.fillMaxSize()
                        )
                        if (isSelected) {
                            Box(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .background(MaterialTheme.colorScheme.error.copy(alpha = 0.28f))
                            )
                        }
                        if (item.isVideo) {
                            Icon(
                                imageVector = Icons.Rounded.PlayCircleOutline,
                                contentDescription = "Video",
                                tint = Color.White,
                                modifier = Modifier
                                    .align(Alignment.Center)
                                    .size(28.dp)
                            )
                        }
                        Icon(
                            imageVector = if (isSelected) Icons.Rounded.CheckCircle else Icons.Rounded.Info,
                            contentDescription = if (isSelected) "Selected" else "Inspect details",
                            tint = if (isSelected) MaterialTheme.colorScheme.error else Color.White.copy(alpha = 0.8f),
                            modifier = Modifier
                                .align(Alignment.TopEnd)
                                .padding(5.dp)
                                .size(20.dp)
                                .let { mod ->
                                    if (!isSelected) mod.clickable { onInspectItem(item) } else mod
                                }
                        )
                        Row(
                            modifier = Modifier
                                .align(Alignment.BottomStart)
                                .fillMaxWidth()
                                .background(Color.Black.copy(alpha = 0.62f))
                                .padding(horizontal = 6.dp, vertical = 2.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = Formatters.formatBytes(item.sizeBytes),
                                style = MaterialTheme.typography.labelSmall,
                                color = Color.White
                            )
                            if (decision == TriageDecision.STAGED_BIN) {
                                Text(
                                    text = "Bin",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.error,
                                    fontWeight = FontWeight.Bold
                                )
                            } else if (decision == TriageDecision.KEPT || decision == TriageDecision.FAVORITE) {
                                Text(
                                    text = "Kept",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.primary
                                )
                            }
                        }
                    }
                }
            }
        }

        if (selectedIds.isNotEmpty()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 6.dp, bottom = 6.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Button(
                    onClick = onSaveSelectedToAlbum,
                    modifier = Modifier
                        .weight(1f)
                        .height(52.dp),
                    shape = RoundedCornerShape(16.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                        contentColor = MaterialTheme.colorScheme.primary
                    )
                ) {
                    Icon(Icons.Rounded.CreateNewFolder, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = "Album",
                        fontWeight = FontWeight.Bold,
                        maxLines = 1
                    )
                }

                Button(
                    onClick = onBatchBinSelected,
                    modifier = Modifier
                        .weight(1.35f)
                        .height(52.dp),
                    shape = RoundedCornerShape(16.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.error,
                        contentColor = Color.White
                    )
                ) {
                    Icon(Icons.Rounded.DeleteOutline, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = "Bin ${selectedIds.size} (${Formatters.formatBytes(selectedBytes)})",
                        fontWeight = FontWeight.Bold,
                        maxLines = 1
                    )
                }
            }
        }
    }
}

@Composable
private fun FilmstripScrubber(
    deck: List<MediaItem>,
    currentIndex: Int,
    decisions: Map<Long, TriageDecision>,
    onSelectIndex: (Int) -> Unit
) {
    val listState = rememberLazyListState()
    LaunchedEffect(currentIndex) {
        if (currentIndex in deck.indices) {
            listState.animateScrollToItem((currentIndex - 2).coerceAtLeast(0))
        }
    }

    LazyRow(
        state = listState,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        contentPadding = PaddingValues(horizontal = 4.dp)
    ) {
        itemsIndexed(deck, key = { _, item -> item.id }) { idx, item ->
            val decision = decisions[item.id]
            val isCurrent = idx == currentIndex
            val ringColor = when (decision) {
                TriageDecision.KEPT -> MaterialTheme.colorScheme.primary
                TriageDecision.FAVORITE -> MaterialTheme.colorScheme.tertiary
                TriageDecision.STAGED_BIN -> MaterialTheme.colorScheme.error
                TriageDecision.MAYBE -> MaterialTheme.colorScheme.secondary
                else -> if (isCurrent) Color.White else Color.Transparent
            }
            Box(
                modifier = Modifier
                    .size(if (isCurrent) 48.dp else 44.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .border(
                        width = if (isCurrent || decision != null) 2.dp else 0.dp,
                        color = ringColor,
                        shape = RoundedCornerShape(10.dp)
                    )
                    .clickable { onSelectIndex(idx) }
            ) {
                AsyncImage(
                    model = item.uriString,
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize()
                )
                if (decision != null) {
                    Box(
                        modifier = Modifier
                            .align(Alignment.TopEnd)
                            .padding(3.dp)
                            .size(8.dp)
                            .clip(CircleShape)
                            .background(ringColor)
                    )
                }
            }
        }
    }
}

@Composable
private fun DockCircleButton(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    label: String,
    tint: Color,
    enabled: Boolean,
    sizeDp: Int,
    filled: Boolean = false,
    onClick: () -> Unit
) {
    val interaction = remember { MutableInteractionSource() }
    val effectiveTint = if (enabled) tint else MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.35f)
    val glowAlpha by animateFloatAsState(
        targetValue = if (filled && enabled) 0.55f else 0.25f,
        animationSpec = tween(320),
        label = "dockGlow"
    )
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Surface(
            onClick = onClick,
            enabled = enabled,
            interactionSource = interaction,
            shape = CircleShape,
            color = when {
                !enabled -> MaterialTheme.colorScheme.surfaceContainerLow
                filled -> tint.copy(alpha = 0.22f)
                else -> MaterialTheme.colorScheme.surfaceContainerHigh
            },
            border = BorderStroke(
                width = if (filled && enabled) 1.8.dp else 1.dp,
                brush = Brush.linearGradient(
                    listOf(
                        if (filled && enabled) tint.copy(alpha = glowAlpha) else MaterialTheme.colorScheme.outline.copy(alpha = 0.5f),
                        Color.Transparent
                    )
                )
            ),
            shadowElevation = if (filled && enabled) 10.dp else 0.dp,
            modifier = Modifier
                .size(sizeDp.dp)
                .pressScale(interaction, pressedScale = if (filled) 0.86f else 0.9f)
        ) {
            Box(contentAlignment = Alignment.Center) {
                Icon(
                    imageVector = icon,
                    contentDescription = label,
                    tint = effectiveTint,
                    modifier = Modifier.size((sizeDp * 0.44f).dp)
                )
            }
        }
        Spacer(modifier = Modifier.height(5.dp))
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = if (enabled) MaterialTheme.colorScheme.onSurfaceVariant else effectiveTint
        )
    }
}

@Composable
private fun FilterEmptyCard(onResetFilter: () -> Unit) {
    Surface(
        shape = RoundedCornerShape(30.dp),
        color = MaterialTheme.colorScheme.surfaceContainer,
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 8.dp)
    ) {
        Column(
            modifier = Modifier.padding(24.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Icon(
                imageVector = Icons.Rounded.Tune,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(48.dp)
            )
            Spacer(modifier = Modifier.height(12.dp))
            Text(
                text = "No matching items",
                style = MaterialTheme.typography.headlineMedium,
                color = MaterialTheme.colorScheme.onSurface
            )
            Spacer(modifier = Modifier.height(8.dp))
            Text(
                text = "Nothing in this queue matches your filter.",
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(modifier = Modifier.height(18.dp))
            Button(
                onClick = onResetFilter,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(48.dp),
                shape = RoundedCornerShape(16.dp)
            ) {
                Text("Reset filter", fontWeight = FontWeight.Bold)
            }
        }
    }
}

@Composable
private fun SessionCompletedCard(
    keptCount: Int,
    stagedBinCount: Int,
    stagedBinBytes: Long,
    canUndo: Boolean,
    onUndo: () -> Unit,
    onOpenBin: () -> Unit,
    onBackToMissions: () -> Unit
) {
    Surface(
        shape = RoundedCornerShape(30.dp),
        color = MaterialTheme.colorScheme.surfaceContainer,
        border = BorderStroke(
            1.dp,
            Brush.linearGradient(
                listOf(MaterialTheme.colorScheme.primary.copy(alpha = 0.4f), Color.Transparent, MaterialTheme.colorScheme.tertiary.copy(alpha = 0.25f))
            )
        ),
        shadowElevation = 12.dp,
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 8.dp)
            .staggeredEntrance(index = 1, key = "sessionComplete")
    ) {
        Column(
            modifier = Modifier.padding(24.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            AllClearIllustration(
                modifier = Modifier.size(108.dp),
                tint = MaterialTheme.colorScheme.primary
            )
            Spacer(modifier = Modifier.height(4.dp))
            Text(
                text = "Queue complete",
                style = MaterialTheme.typography.headlineMedium,
                color = MaterialTheme.colorScheme.onSurface
            )
            Spacer(modifier = Modifier.height(8.dp))
            Text(
                text = "Kept $keptCount photos · $stagedBinCount items staged (${Formatters.formatBytes(stagedBinBytes)}).",
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(modifier = Modifier.height(22.dp))
            if (stagedBinCount > 0) {
                Button(
                    onClick = onOpenBin,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(50.dp),
                    shape = RoundedCornerShape(16.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.error,
                        contentColor = Color.White
                    )
                ) {
                    Text(
                        text = "Review & Trash $stagedBinCount items",
                        fontWeight = FontWeight.Bold
                    )
                }
                Spacer(modifier = Modifier.height(10.dp))
            }
            Button(
                onClick = onBackToMissions,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(48.dp),
                shape = RoundedCornerShape(16.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = MaterialTheme.colorScheme.primary,
                    contentColor = Color(0xFF062617)
                )
            ) {
                Text("Back to Library", fontWeight = FontWeight.Bold)
            }
            if (canUndo) {
                Spacer(modifier = Modifier.height(8.dp))
                OutlinedButton(
                    onClick = onUndo,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(48.dp),
                    shape = RoundedCornerShape(16.dp)
                ) {
                    Icon(Icons.AutoMirrored.Rounded.Undo, contentDescription = null)
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Undo Last Swipe")
                }
            }
        }
    }
}
