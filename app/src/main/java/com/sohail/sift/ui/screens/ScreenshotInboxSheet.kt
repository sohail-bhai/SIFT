package com.sohail.sift.ui.screens

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.provider.CalendarContract
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.net.toUri
import com.sohail.sift.domain.ScreenshotInboxEntry
import com.sohail.sift.domain.ScreenshotInboxSection
import com.sohail.sift.ui.viewmodel.SiftUiState
import java.time.LocalDate
import java.time.ZoneId

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun ScreenshotInboxSheet(
    state: SiftUiState,
    onToggleProtect: (Long, Boolean) -> Unit,
    onEnableIndex: () -> Unit,
    onClearIndex: () -> Unit,
    onInspectItem: (String) -> Unit,
    onDismiss: () -> Unit
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val context = LocalContext.current
    var confirmUrl by remember { mutableStateOf<String?>(null) }
    var confirmClear by remember { mutableStateOf(false) }
    val entries = state.screenshotInbox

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
            Text(
                text = "Screenshot inbox",
                style = MaterialTheme.typography.headlineSmall,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onSurface
            )
            Spacer(modifier = Modifier.height(4.dp))
            Text(
                text = "Dates, amounts, merchants, links and reference codes found on this phone. Raw OCR text and OTP codes are never saved.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            if (!state.settings.screenshotIndexEnabled) {
                Spacer(modifier = Modifier.height(12.dp))
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = MaterialTheme.colorScheme.surfaceContainerHigh,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = "Screenshot index is off. Turn it on to read screenshot facts on this device. You can clear the index at any time.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.padding(12.dp)
                    )
                }
                Spacer(modifier = Modifier.height(8.dp))
                Button(
                    onClick = onEnableIndex,
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(14.dp)
                ) {
                    Text("Turn on screenshot index")
                }
            } else if (entries.isEmpty()) {
                Spacer(modifier = Modifier.height(12.dp))
                Text(
                    text = "No indexed screenshots yet. Sift reads screenshots during the next local scan or refresh.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            if (entries.isNotEmpty()) {
                for (section in ScreenshotInboxSection.entries) {
                    val sectionEntries = entries.filter { it.section == section }
                    if (sectionEntries.isEmpty()) continue
                    Spacer(modifier = Modifier.height(14.dp))
                    Text(
                        text = "${section.title} · ${sectionEntries.size}",
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    for (entry in sectionEntries) {
                        Spacer(modifier = Modifier.height(8.dp))
                        InboxEntryCard(
                            entry = entry,
                            isProtected = entry.item.id in state.protectedIds,
                            onToggleProtect = { onToggleProtect(entry.item.id, entry.item.id !in state.protectedIds) },
                            onCopy = { copyFacts(context, entry) },
                            onCalendar = { openCalendar(context, entry) },
                            onOpenUrl = { confirmUrl = it },
                            onInspect = { onInspectItem(entry.item.uriString) }
                        )
                    }
                }
                Spacer(modifier = Modifier.height(12.dp))
                OutlinedButton(
                    onClick = { confirmClear = true },
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(14.dp)
                ) {
                    Text("Clear screenshot index")
                }
            }

            Spacer(modifier = Modifier.height(8.dp))
            TextButton(onClick = onDismiss, modifier = Modifier.fillMaxWidth()) {
                Text("Close")
            }
        }
    }

    confirmUrl?.let { url ->
        AlertDialog(
            onDismissRequest = { confirmUrl = null },
            title = { Text("Open this link?") },
            text = { Text("$url\n\nThis opens your browser and leaves Sift. The site may track you.") },
            confirmButton = {
                TextButton(onClick = {
                    confirmUrl = null
                    runCatching {
                        context.startActivity(
                            Intent(Intent.ACTION_VIEW, url.toUri()).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                        )
                    }
                }) { Text("Open link") }
            },
            dismissButton = {
                TextButton(onClick = { confirmUrl = null }) { Text("Cancel") }
            }
        )
    }

    if (confirmClear) {
        AlertDialog(
            onDismissRequest = { confirmClear = false },
            title = { Text("Clear the screenshot index?") },
            text = { Text("All stored screenshot facts are removed from this phone. Your screenshot files stay in the gallery.") },
            confirmButton = {
                TextButton(onClick = {
                    confirmClear = false
                    onClearIndex()
                }) { Text("Clear", color = MaterialTheme.colorScheme.error, fontWeight = FontWeight.Bold) }
            },
            dismissButton = {
                TextButton(onClick = { confirmClear = false }) { Text("Cancel") }
            }
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun InboxEntryCard(
    entry: ScreenshotInboxEntry,
    isProtected: Boolean,
    onToggleProtect: () -> Unit,
    onCopy: () -> Unit,
    onCalendar: () -> Unit,
    onOpenUrl: (String) -> Unit,
    onInspect: () -> Unit
) {
    Surface(
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(12.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = entry.item.displayName,
                        style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = entry.summary,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                TextButton(onClick = onInspect) {
                    Text("Open")
                }
            }
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                FilterChip(
                    selected = isProtected,
                    onClick = onToggleProtect,
                    label = { Text(if (isProtected) "Protected" else "Protect") }
                )
                TextButton(onClick = onCopy) { Text("Copy facts") }
                val hasDate = entry.facts.expiryIso != null || entry.facts.datesIso.isNotEmpty()
                if (hasDate) {
                    TextButton(onClick = onCalendar) { Text("Add to calendar") }
                }
                entry.facts.urls.firstOrNull()?.let { url ->
                    TextButton(onClick = { onOpenUrl(url) }) { Text("Open link") }
                }
            }
        }
    }
}

private fun copyFacts(context: Context, entry: ScreenshotInboxEntry) {
    val lines = buildList {
        add(entry.item.displayName)
        entry.facts.datesIso.forEach { add("Date: $it") }
        entry.facts.expiryIso?.let { add("Expires: $it") }
        entry.facts.amounts.forEach { add("Amount: $it") }
        entry.facts.merchant?.let { add("Merchant: $it") }
        entry.facts.referenceCodes.forEach { add("Ref: $it") }
        entry.facts.urls.forEach { add("Link: $it") }
    }
    val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager ?: return
    clipboard.setPrimaryClip(ClipData.newPlainText("Screenshot facts", lines.joinToString("\n")))
}

private fun openCalendar(context: Context, entry: ScreenshotInboxEntry) {
    val dateIso = entry.facts.expiryIso ?: entry.facts.datesIso.firstOrNull() ?: return
    val date = runCatching { LocalDate.parse(dateIso) }.getOrNull() ?: return
    val beginMs = date.atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli()
    val intent = Intent(Intent.ACTION_INSERT).apply {
        data = CalendarContract.Events.CONTENT_URI
        putExtra(CalendarContract.Events.TITLE, "${entry.item.displayName} reminder")
        putExtra(CalendarContract.Events.DESCRIPTION, entry.summary)
        putExtra(CalendarContract.EXTRA_EVENT_BEGIN_TIME, beginMs)
        putExtra(CalendarContract.EXTRA_EVENT_END_TIME, beginMs + 86_400_000L)
        putExtra(CalendarContract.EXTRA_EVENT_ALL_DAY, true)
        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    }
    runCatching { context.startActivity(intent) }
}
