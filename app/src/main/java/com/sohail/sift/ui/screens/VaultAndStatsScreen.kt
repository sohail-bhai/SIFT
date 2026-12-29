package com.sohail.sift.ui.screens

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.LocalFireDepartment
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.VerticalDivider
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import com.sohail.sift.data.model.MediaItem
import com.sohail.sift.domain.Formatters
import com.sohail.sift.ui.components.StorageBreakdownBar
import com.sohail.sift.ui.components.pressScale
import com.sohail.sift.ui.components.staggeredEntrance
import com.sohail.sift.ui.viewmodel.SiftUiState

@Composable
fun VaultAndStatsScreen(
    state: SiftUiState,
    onInspectItem: (MediaItem) -> Unit,
    onUnstarItem: (Long) -> Unit,
    onOpenSettings: () -> Unit,
    modifier: Modifier = Modifier
) {
    LazyVerticalGrid(
        columns = GridCells.Fixed(3),
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 18.dp, end = 18.dp, top = 12.dp, bottom = 28.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        item(span = { GridItemSpan(3) }) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .staggeredEntrance(index = 0, key = "vaultHeader"),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Vault",
                        style = MaterialTheme.typography.displayLarge,
                        color = MaterialTheme.colorScheme.onBackground
                    )
                    Text(
                        text = "Storage accounting & starred shots",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                IconButton(onClick = onOpenSettings) {
                    Icon(
                        imageVector = Icons.Rounded.Settings,
                        contentDescription = "Settings",
                        tint = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }

        item(span = { GridItemSpan(3) }) {
            Surface(
                modifier = Modifier.staggeredEntrance(index = 1, key = "vaultReclaimed"),
                shape = RoundedCornerShape(26.dp),
                color = MaterialTheme.colorScheme.surfaceContainer,
                border = BorderStroke(
                    1.dp,
                    Brush.linearGradient(
                        listOf(
                            MaterialTheme.colorScheme.primary.copy(alpha = 0.40f),
                            Color.Transparent,
                            MaterialTheme.colorScheme.tertiary.copy(alpha = 0.20f)
                        )
                    )
                ),
                shadowElevation = 10.dp
            ) {
                Column(
                    modifier = Modifier
                        .background(
                            Brush.linearGradient(
                                listOf(
                                    MaterialTheme.colorScheme.primary.copy(alpha = 0.14f),
                                    Color.Transparent,
                                    Color.Transparent
                                )
                            )
                        )
                        .padding(20.dp)
                ) {
                    val accounting = state.storageAccounting
                    Text(
                        text = "Storage accounting",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(modifier = Modifier.height(4.dp))
                    val headlineBytes = when {
                        accounting.confirmedRemovedBytes > 0L -> accounting.confirmedRemovedBytes
                        accounting.trashedBytes > 0L -> accounting.trashedBytes
                        else -> 0L
                    }
                    Text(
                        text = Formatters.formatBytes(headlineBytes),
                        style = MaterialTheme.typography.displayLarge,
                        color = MaterialTheme.colorScheme.primary
                    )
                    Text(
                        text = when {
                            accounting.confirmedRemovedBytes > 0L -> "confirmed removed after permanent delete"
                            accounting.trashedBytes > 0L -> "in Phone Trash (recoverable, not freed yet)"
                            else -> "no media removed yet"
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(modifier = Modifier.height(10.dp))
                    val accountingRows = buildList {
                        add("Potential plan savings (estimate)" to Formatters.formatBytes(accounting.potentialSavingsBytes))
                        add("Selected for target" to Formatters.formatBytes(accounting.selectedBytes))
                        add("Staged in Bin" to Formatters.formatBytes(accounting.stagedBytes))
                        if (accounting.trashedBytes > 0L) {
                            add("Moved to Phone Trash (30-day, not freed)" to Formatters.formatBytes(accounting.trashedBytes))
                        }
                        if (accounting.confirmedRemovedBytes > 0L) {
                            add("Confirmed removed" to Formatters.formatBytes(accounting.confirmedRemovedBytes))
                        }
                        if (accounting.unknownVerificationBytes > 0L) {
                            add("Verification unknown (not counted)" to Formatters.formatBytes(accounting.unknownVerificationBytes))
                        }
                        if (accounting.stillPresentBytes > 0L) {
                            add("Still in gallery (not removed)" to Formatters.formatBytes(accounting.stillPresentBytes))
                        }
                        accounting.observedFreeSpaceDeltaBytes?.let { delta ->
                            val sign = if (delta >= 0L) "+" else "-"
                            add(
                                "Device free space change (observed)" to
                                    "$sign${Formatters.formatBytes(kotlin.math.abs(delta))}"
                            )
                        }
                    }
                    for ((label, value) in accountingRows) {
                        Spacer(modifier = Modifier.height(4.dp))
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(
                                text = label,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Text(
                                text = value,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                        }
                    }

                    Spacer(modifier = Modifier.height(16.dp))

                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(IntrinsicSize.Min),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        VaultStatColumn(
                            label = "Kept",
                            value = "${state.totalKeptCount}",
                            color = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.weight(1f)
                        )
                        StatHairlineDivider()
                        VaultStatColumn(
                            label = "Staged",
                            value = "${state.stagedBinItems.size}",
                            color = MaterialTheme.colorScheme.error,
                            modifier = Modifier.weight(1f)
                        )
                        StatHairlineDivider()
                        VaultStatColumn(
                            label = "Maybe",
                            value = "${state.totalMaybeCount}",
                            color = MaterialTheme.colorScheme.secondary,
                            modifier = Modifier.weight(1f)
                        )
                        StatHairlineDivider()
                        VaultStatColumn(
                            label = "Unsorted",
                            value = "${state.totalUnsortedCount}",
                            color = MaterialTheme.colorScheme.tertiary,
                            modifier = Modifier.weight(1f)
                        )
                    }

                    if (state.storageBreakdown.totalBytes > 0L) {
                        Spacer(modifier = Modifier.height(16.dp))
                        StorageBreakdownBar(breakdown = state.storageBreakdown)
                    }
                }
            }
        }

        if (state.weeklyStats.dailyPoints.isNotEmpty()) {
            item(span = { GridItemSpan(3) }) {
                val weekly = state.weeklyStats
                val maxDay = (weekly.dailyPoints.maxOfOrNull { it.triagedCount } ?: 0).coerceAtLeast(1)
                Surface(
                    modifier = Modifier.staggeredEntrance(index = 2, key = "vaultWeekly"),
                    shape = RoundedCornerShape(26.dp),
                    color = MaterialTheme.colorScheme.surfaceContainer,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.35f))
                ) {
                    Column(modifier = Modifier.padding(18.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column {
                                Text(
                                    text = "7-day triage activity",
                                    style = MaterialTheme.typography.titleMedium,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                                Text(
                                    text = "${weekly.weekTotalTriaged} sorted · ${Formatters.formatBytes(weekly.weekFreedOrStagedBytes)} cleared",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            if (weekly.streakDays > 0) {
                                Surface(
                                    shape = RoundedCornerShape(99.dp),
                                    color = MaterialTheme.colorScheme.primary.copy(alpha = 0.16f)
                                ) {
                                    Row(
                                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Icon(
                                            imageVector = Icons.Rounded.LocalFireDepartment,
                                            contentDescription = null,
                                            tint = MaterialTheme.colorScheme.primary,
                                            modifier = Modifier.size(15.dp)
                                        )
                                        Spacer(modifier = Modifier.width(4.dp))
                                        Text(
                                            text = "${weekly.streakDays}d streak",
                                            style = MaterialTheme.typography.labelMedium,
                                            fontWeight = FontWeight.Bold,
                                            color = MaterialTheme.colorScheme.primary
                                        )
                                    }
                                }
                            }
                        }

                        Spacer(modifier = Modifier.height(16.dp))

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.Bottom
                        ) {
                            weekly.dailyPoints.forEach { day ->
                                val fraction = if (day.triagedCount == 0) 0.08f
                                else (day.triagedCount.toFloat() / maxDay.toFloat()).coerceIn(0.16f, 1f)
                                val animatedFraction by animateFloatAsState(
                                    targetValue = fraction,
                                    animationSpec = spring(dampingRatio = 0.6f, stiffness = 160f),
                                    label = "barHeight"
                                )
                                Column(
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                    modifier = Modifier.weight(1f)
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .height(56.dp)
                                            .width(16.dp),
                                        contentAlignment = Alignment.BottomCenter
                                    ) {
                                        Box(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .height((56f * animatedFraction).dp)
                                                .clip(RoundedCornerShape(8.dp))
                                                .background(
                                                    if (day.triagedCount > 0) {
                                                        Brush.verticalGradient(listOf(MaterialTheme.colorScheme.primary, MaterialTheme.colorScheme.primary))
                                                    } else {
                                                        Brush.verticalGradient(
                                                            listOf(
                                                                MaterialTheme.colorScheme.surfaceContainerHigh,
                                                                MaterialTheme.colorScheme.surfaceContainerHigh
                                                            )
                                                        )
                                                    }
                                                )
                                        )
                                    }
                                    Spacer(modifier = Modifier.height(7.dp))
                                    Text(
                                        text = day.shortLabel,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = if (day.triagedCount > 0) MaterialTheme.colorScheme.onSurface
                                        else MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }

        item(span = { GridItemSpan(3) }) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(
                    imageVector = Icons.Rounded.Star,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.tertiary,
                    modifier = Modifier.size(20.dp)
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = "Starred Favorites (${state.favoriteItems.size})",
                    style = MaterialTheme.typography.titleLarge,
                    color = MaterialTheme.colorScheme.onBackground
                )
            }
        }

        if (state.favoriteItems.isEmpty()) {
            item(span = { GridItemSpan(3) }) {
                Surface(
                    shape = RoundedCornerShape(18.dp),
                    color = MaterialTheme.colorScheme.surfaceContainer
                ) {
                    Text(
                        text = "Swipe up on standout photos while sorting to keep them quick to find here.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(16.dp)
                    )
                }
            }
        } else {
            itemsIndexed(state.favoriteItems, key = { _, item -> item.id }) { idx, item ->
                val tileInteraction = remember(item.id) { MutableInteractionSource() }
                Box(
                    modifier = Modifier
                        .aspectRatio(1f)
                        .staggeredEntrance(index = idx, key = "fav_${item.id}")
                        .pressScale(tileInteraction, pressedScale = 0.94f)
                        .clip(RoundedCornerShape(16.dp))
                        .background(MaterialTheme.colorScheme.surfaceContainerHigh)
                        .clickable(
                            interactionSource = tileInteraction,
                            indication = null,
                            onClick = { onInspectItem(item) }
                        )
                ) {
                    AsyncImage(
                        model = item.uriString,
                        contentDescription = item.displayName,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize()
                    )
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .background(
                                Brush.verticalGradient(
                                    0.65f to Color.Transparent,
                                    1f to Color.Black.copy(alpha = 0.35f)
                                )
                            )
                    )
                    Box(
                        modifier = Modifier
                            .align(Alignment.TopEnd)
                            .size(48.dp)
                            .clickable(role = Role.Button) { onUnstarItem(item.id) },
                        contentAlignment = Alignment.TopEnd
                    ) {
                        Surface(
                            shape = CircleShape,
                            color = Color.Black.copy(alpha = 0.68f),
                            modifier = Modifier
                                .padding(6.dp)
                                .size(26.dp)
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Icon(
                                    imageVector = Icons.Rounded.Star,
                                    contentDescription = "Unstar",
                                    tint = MaterialTheme.colorScheme.tertiary,
                                    modifier = Modifier.size(15.dp)
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun StatHairlineDivider() {
    VerticalDivider(
        modifier = Modifier
            .fillMaxHeight()
            .padding(vertical = 4.dp),
        color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.55f)
    )
}

@Composable
private fun VaultStatColumn(
    label: String,
    value: String,
    color: Color,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier.padding(horizontal = 4.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Text(
            text = value,
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.Bold,
            color = color
        )
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}
