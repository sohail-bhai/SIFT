package com.sohail.sift.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.CreateNewFolder
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.FolderDelete
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.LockOpen
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import com.sohail.sift.data.media.MediaExifDetails
import com.sohail.sift.data.model.MediaInsight
import com.sohail.sift.data.model.MediaItem
import com.sohail.sift.domain.Formatters
import com.sohail.sift.domain.PrivacyReport
import com.sohail.sift.domain.VideoIntelligence

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PhotoDetailSheet(
    item: MediaItem,
    exif: MediaExifDetails?,
    insight: MediaInsight?,
    onDismiss: () -> Unit,
    onKeep: (() -> Unit)? = null,
    onMoveToBin: (() -> Unit)? = null,
    onShare: (() -> Unit)? = null,
    onSaveToAlbum: (() -> Unit)? = null,
    onBinSameFolder: (() -> Unit)? = null,
    isProtected: Boolean = false,
    onToggleProtect: (() -> Unit)? = null,
    privacyReport: PrivacyReport? = null
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp),
        containerColor = MaterialTheme.colorScheme.surface
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp)
                .padding(bottom = 28.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(14.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(
                    modifier = Modifier
                        .width(88.dp)
                        .height(88.dp)
                        .clip(RoundedCornerShape(18.dp))
                        .background(MaterialTheme.colorScheme.surfaceContainerHigh)
                ) {
                    AsyncImage(
                        model = item.uriString,
                        contentDescription = item.displayName,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxWidth().height(88.dp)
                    )
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(88.dp)
                            .background(
                                Brush.verticalGradient(
                                    0.55f to Color.Transparent,
                                    1f to Color.Black.copy(alpha = 0.35f)
                                )
                            )
                    )
                }
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = item.displayName,
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Spacer(modifier = Modifier.height(4.dp))
                    Text(
                        text = "${Formatters.formatBytes(item.sizeBytes)} • ${item.width} × ${item.height}",
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.primary
                    )
                    Spacer(modifier = Modifier.height(2.dp))
                    Text(
                        text = Formatters.formatFullDate(item.dateTakenMs),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                if (onShare != null) {
                    IconButton(onClick = onShare) {
                        Icon(
                            imageVector = Icons.Rounded.Share,
                            contentDescription = "Share item",
                            tint = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(16.dp))
            HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.5f))
            Spacer(modifier = Modifier.height(14.dp))

            DetailRow("Album / Folder", item.bucketName)
            DetailRow("Path", item.relativePath.ifBlank { "Device Storage" })
            DetailRow("Format", item.mimeType)
            if (item.isVideo && item.durationMs > 0L) {
                DetailRow("Duration", Formatters.formatDuration(item.durationMs))
            }
            if (exif?.cameraModel != null) {
                DetailRow("Camera", exif.cameraModel)
            }
            val exposureParts = listOfNotNull(exif?.focalLength, exif?.aperture, exif?.shutterSpeed, exif?.iso)
            if (exposureParts.isNotEmpty()) {
                DetailRow("Lens & Exposure", exposureParts.joinToString("  •  "))
            }
            if (exif?.hasLocationTag == true) {
                DetailRow("Location GPS", "Embedded in file")
            }
            if (insight?.isAnalyzed == true) {
                DetailRow(
                    "Focus & Exposure",
                    "Sharpness ${insight.sharpnessScore.toInt()} • Luma ${insight.meanBrightness.toInt()}/255"
                )
            }
            if (item.isVideo) {
                val videoFacts = VideoIntelligence.analyze(item, System.currentTimeMillis())
                if (videoFacts.flags.isNotEmpty()) {
                    DetailRow("Video signals", videoFacts.flags.joinToString(" · ") { it.label })
                }
            }

            if (privacyReport != null) {
                Spacer(modifier = Modifier.height(12.dp))
                HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.5f))
                Spacer(modifier = Modifier.height(10.dp))
                val riskPart = privacyReport.risk?.let { " · ${it.label} risk" } ?: " · Risk unknown"
                Text(
                    text = "Privacy check · ${privacyReport.coverage.label}$riskPart",
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurface
                )
                Spacer(modifier = Modifier.height(2.dp))
                Text(
                    text = privacyReport.summary,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                for (finding in privacyReport.findings) {
                    Spacer(modifier = Modifier.height(6.dp))
                    Text(
                        text = "${finding.severity.label} · ${finding.title}",
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Text(
                        text = finding.detail,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                for (limitation in privacyReport.limitations) {
                    Spacer(modifier = Modifier.height(6.dp))
                    Text(
                        text = "Not checked or incomplete: $limitation",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.tertiary
                    )
                }
            }

            if (onToggleProtect != null) {
                Spacer(modifier = Modifier.height(14.dp))
                OutlinedButton(
                    onClick = onToggleProtect,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Icon(
                        imageVector = if (isProtected) Icons.Rounded.Lock else Icons.Rounded.LockOpen,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = if (isProtected) "Protected · tap to remove protection" else "Protect from cleanup plans",
                        color = MaterialTheme.colorScheme.primary
                    )
                }
            }

            if (onKeep != null || onMoveToBin != null || onSaveToAlbum != null || onBinSameFolder != null) {
                Spacer(modifier = Modifier.height(18.dp))
                if (onSaveToAlbum != null) {
                    OutlinedButton(
                        onClick = {
                            onDismiss()
                            onSaveToAlbum()
                        },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.CreateNewFolder,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text("Save to Gallery Album", color = MaterialTheme.colorScheme.primary)
                    }
                    Spacer(modifier = Modifier.height(8.dp))
                }
                if (onKeep != null || onMoveToBin != null) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        if (onMoveToBin != null) {
                            OutlinedButton(
                                onClick = {
                                    onMoveToBin()
                                    onDismiss()
                                },
                                modifier = Modifier.weight(1f),
                                colors = ButtonDefaults.outlinedButtonColors(contentColor = MaterialTheme.colorScheme.error)
                            ) {
                                Icon(Icons.Rounded.DeleteOutline, contentDescription = null)
                                Spacer(modifier = Modifier.width(6.dp))
                                Text("Move to Bin")
                            }
                        }
                        if (onKeep != null) {
                            Button(
                                onClick = {
                                    onKeep()
                                    onDismiss()
                                },
                                modifier = Modifier.weight(1f),
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = MaterialTheme.colorScheme.primary,
                                    contentColor = MaterialTheme.colorScheme.onPrimary
                                )
                            ) {
                                Icon(Icons.Rounded.Check, contentDescription = null)
                                Spacer(modifier = Modifier.width(6.dp))
                                Text("Keep")
                            }
                        }
                    }
                }
                if (onBinSameFolder != null) {
                    Spacer(modifier = Modifier.height(6.dp))
                    TextButton(
                        onClick = {
                            onBinSameFolder()
                            onDismiss()
                        },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.FolderDelete,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.error
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = "Bin remaining unsorted in ${item.bucketName}",
                            color = MaterialTheme.colorScheme.error
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun DetailRow(label: String, value: String) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 5.dp),
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.weight(0.38f)
        )
        Text(
            text = value,
            style = MaterialTheme.typography.bodyMedium,
            fontWeight = FontWeight.Medium,
            color = MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.weight(0.62f)
        )
    }
}
