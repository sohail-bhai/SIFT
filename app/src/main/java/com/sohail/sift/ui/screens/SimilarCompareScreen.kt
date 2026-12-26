package com.sohail.sift.ui.screens

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Swipe
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import com.sohail.sift.data.analysis.SimilarCluster
import com.sohail.sift.data.model.MediaItem
import com.sohail.sift.domain.BestShotEngine
import com.sohail.sift.domain.Formatters
import com.sohail.sift.ui.components.pressScale
import com.sohail.sift.ui.components.staggeredEntrance
import com.sohail.sift.ui.viewmodel.SiftUiState

@Composable
fun SimilarCompareScreen(
    state: SiftUiState,
    onResolveCluster: (SimilarCluster, Set<Long>) -> Unit,
    onSwitchToSwipeDeck: () -> Unit,
    onInspectItem: (MediaItem) -> Unit,
    onClose: () -> Unit,
    modifier: Modifier = Modifier
) {
    val clusters = state.activeSimilarClusters
    val selectedKeepByCluster = remember(clusters) {
        mutableStateMapOf<String, Set<Long>>().apply {
            clusters.forEach { cluster ->
                put(cluster.clusterId, setOf(cluster.sharpestMediaId))
            }
        }
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .padding(horizontal = 16.dp, vertical = 10.dp)
    ) {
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
                        contentDescription = "Back",
                        tint = MaterialTheme.colorScheme.onBackground
                    )
                }
                Column {
                    Text(
                        text = "Similar & Bursts",
                        style = MaterialTheme.typography.titleLarge,
                        color = MaterialTheme.colorScheme.onBackground,
                        maxLines = 1
                    )
                    Text(
                        text = "${clusters.size} groups found on device",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1
                    )
                }
            }

            if (clusters.isNotEmpty()) {
                TextButton(onClick = onSwitchToSwipeDeck) {
                    Icon(Icons.Rounded.Swipe, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Swipe", maxLines = 1)
                }
            }
        }

        Spacer(modifier = Modifier.height(8.dp))

        if (clusters.isEmpty()) {
            Box(
                modifier = Modifier.fillMaxSize(),
                contentAlignment = Alignment.Center
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Icon(
                        imageVector = Icons.Rounded.AutoAwesome,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(54.dp)
                    )
                    Spacer(modifier = Modifier.height(12.dp))
                    Text(
                        text = "No duplicate bursts waiting!",
                        style = MaterialTheme.typography.titleLarge,
                        color = MaterialTheme.colorScheme.onBackground
                    )
                    Spacer(modifier = Modifier.height(6.dp))
                    Text(
                        text = "All detected burst groups are sorted.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(modifier = Modifier.height(18.dp))
                    OutlinedButton(onClick = onClose) {
                        Text("Back to Missions")
                    }
                }
            }
        } else {
            LazyColumn(
                verticalArrangement = Arrangement.spacedBy(16.dp),
                contentPadding = PaddingValues(bottom = 24.dp)
            ) {
                itemsIndexed(clusters, key = { _, cluster -> cluster.clusterId }) { clusterIdx, cluster ->
                    val keepIds = selectedKeepByCluster[cluster.clusterId] ?: setOf(cluster.sharpestMediaId)
                    val binItems = cluster.items.filterNot { it.id in keepIds }
                    val binBytes = binItems.sumOf { it.sizeBytes }
                    val bestShot = remember(cluster.clusterId, state.insights) {
                        runCatching { BestShotEngine.rank(cluster.items, state.insights) }.getOrNull()
                    }

                    val distinctFolders = cluster.items.map { it.bucketName }.distinct()

                    Surface(
                        modifier = Modifier.staggeredEntrance(index = clusterIdx, key = "cluster_${cluster.clusterId}"),
                        shape = RoundedCornerShape(26.dp),
                        color = MaterialTheme.colorScheme.surfaceContainer,
                        border = BorderStroke(
                            1.dp,
                            Brush.linearGradient(
                                listOf(
                                    MaterialTheme.colorScheme.primary.copy(alpha = 0.30f),
                                    Color.Transparent,
                                    MaterialTheme.colorScheme.tertiary.copy(alpha = 0.18f)
                                )
                            )
                        ),
                        shadowElevation = 8.dp
                    ) {
                        Column(modifier = Modifier.padding(15.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = "${cluster.items.size} similar shots • ${Formatters.formatBytes(cluster.totalBytes)}",
                                    style = MaterialTheme.typography.titleMedium,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                                Text(
                                    text = if (distinctFolders.size > 1) {
                                        "Across ${distinctFolders.size} folders"
                                    } else {
                                        "Tap to toggle Keep"
                                    },
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }

                            if (bestShot != null) {
                                Spacer(modifier = Modifier.height(6.dp))
                                Text(
                                    text = bestShot.explanation,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                val alternative = bestShot.alternativeMediaId?.let { altId ->
                                    cluster.items.firstOrNull { it.id == altId }
                                }
                                if (alternative != null) {
                                    Text(
                                        text = "Also good: ${alternative.displayName}. Tap any photo to change the keep choice yourself.",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.primary
                                    )
                                }
                            }

                            Spacer(modifier = Modifier.height(12.dp))

                            LazyRow(
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                items(cluster.items, key = { it.id }) { item ->
                                    val isKept = item.id in keepIds
                                    val isSharpest = item.id == cluster.sharpestMediaId
                                    val tileInteraction = remember(item.id) { MutableInteractionSource() }
                                    val animatedBorder by animateColorAsState(
                                        targetValue = if (isKept) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error,
                                        animationSpec = androidx.compose.animation.core.tween(220),
                                        label = "compareBorder"
                                    )
                                    val selectedScale by animateFloatAsState(
                                        targetValue = if (isKept) 1f else 0.95f,
                                        animationSpec = spring(dampingRatio = 0.55f, stiffness = 420f),
                                        label = "compareScale"
                                    )

                                    Box(
                                        modifier = Modifier
                                            .width(142.dp)
                                            .height(186.dp)
                                            .graphicsLayer {
                                                scaleX = selectedScale
                                                scaleY = selectedScale
                                            }
                                            .pressScale(tileInteraction, pressedScale = 0.95f)
                                            .clip(RoundedCornerShape(18.dp))
                                            .border(2.5.dp, animatedBorder, RoundedCornerShape(18.dp))
                                            .clickable(
                                                interactionSource = tileInteraction,
                                                indication = null
                                            ) {
                                                val updated = keepIds.toMutableSet()
                                                if (isKept && updated.size > 1) {
                                                    updated.remove(item.id)
                                                } else if (!isKept) {
                                                    updated.add(item.id)
                                                }
                                                selectedKeepByCluster[cluster.clusterId] = updated
                                            }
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
                                                        0.55f to Color.Transparent,
                                                        1f to Color.Black.copy(alpha = 0.5f)
                                                    )
                                                )
                                        )

                                        if (isSharpest) {
                                            Surface(
                                                shape = RoundedCornerShape(99.dp),
                                                color = MaterialTheme.colorScheme.tertiary,
                                                modifier = Modifier
                                                    .align(Alignment.TopStart)
                                                    .padding(8.dp)
                                            ) {
                                                Text(
                                                    text = if (bestShot?.bestMediaId == item.id) "Best shot" else "Sharpest",
                                                    style = MaterialTheme.typography.labelMedium,
                                                    fontWeight = FontWeight.Bold,
                                                    color = Color(0xFF281800),
                                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                                                )
                                            }
                                        }

                                        // Top right Keep/Bin toggle badge
                                        Box(
                                            modifier = Modifier
                                                .align(Alignment.TopEnd)
                                                .padding(8.dp)
                                                .size(28.dp)
                                                .clip(CircleShape)
                                                .background(animatedBorder),
                                            contentAlignment = Alignment.Center
                                        ) {
                                            Icon(
                                                imageVector = if (isKept) Icons.Rounded.Check else Icons.Rounded.Close,
                                                contentDescription = if (isKept) "Keep" else "Move to Bin",
                                                tint = Color.White,
                                                modifier = Modifier.size(16.dp)
                                            )
                                        }

                                        // Bottom folder + size & info bar
                                        Row(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .align(Alignment.BottomCenter)
                                                .background(Color.Black.copy(alpha = 0.68f))
                                                .padding(start = 8.dp, end = 2.dp, top = 2.dp, bottom = 2.dp),
                                            horizontalArrangement = Arrangement.SpaceBetween,
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            Column(modifier = Modifier.weight(1f)) {
                                                if (distinctFolders.size > 1) {
                                                    Text(
                                                        text = item.bucketName,
                                                        style = MaterialTheme.typography.labelSmall,
                                                        color = Color.White.copy(alpha = 0.78f),
                                                        maxLines = 1
                                                    )
                                                }
                                                Text(
                                                    text = Formatters.formatBytes(item.sizeBytes),
                                                    style = MaterialTheme.typography.labelMedium,
                                                    color = Color.White
                                                )
                                            }
                                            Box(
                                                modifier = Modifier
                                                    .size(34.dp)
                                                    .clickable { onInspectItem(item) },
                                                contentAlignment = Alignment.Center
                                            ) {
                                                Icon(
                                                    imageVector = Icons.Rounded.Info,
                                                    contentDescription = "Details",
                                                    tint = Color.White.copy(alpha = 0.9f),
                                                    modifier = Modifier.size(18.dp)
                                                )
                                            }
                                        }
                                    }
                                }
                            }

                            Spacer(modifier = Modifier.height(12.dp))

                            Button(
                                onClick = { onResolveCluster(cluster, keepIds) },
                                enabled = binItems.isNotEmpty(),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(48.dp),
                                shape = RoundedCornerShape(14.dp),
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = MaterialTheme.colorScheme.primary,
                                    contentColor = MaterialTheme.colorScheme.onPrimary
                                )
                            ) {
                                Text(
                                    text = if (binItems.isEmpty()) {
                                        "Select at least 1 photo to bin"
                                    } else {
                                        "Keep ${keepIds.size} & Bin ${binItems.size} (${Formatters.formatBytes(binBytes)})"
                                    },
                                    fontWeight = FontWeight.Bold
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}
