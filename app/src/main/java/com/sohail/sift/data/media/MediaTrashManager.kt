package com.sohail.sift.data.media

import android.app.RecoverableSecurityException
import android.content.ContentValues
import android.content.Context
import android.content.IntentSender
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import androidx.core.net.toUri
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

sealed interface TrashCommitResult {
    data class RequiresConfirmation(val intentSender: IntentSender) : TrashCommitResult
    data class CompletedImmediately(val affectedCount: Int) : TrashCommitResult
    data class Error(val message: String) : TrashCommitResult
}

/**
 * Safely executes Android MediaStore Trash (30-day OS recycle bin on API 30+), Untrash, or Permanent Delete.
 */
class MediaTrashManager(private val context: Context) : TrashCoordinator {

    private val resolver = context.contentResolver

    override suspend fun requestMoveToTrash(uriStrings: List<String>): TrashCommitResult = withContext(Dispatchers.IO) {
        if (uriStrings.isEmpty()) return@withContext TrashCommitResult.CompletedImmediately(0)
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) {
            return@withContext TrashCommitResult.Error(
                "Phone Trash needs Android 11 or newer. Use Delete permanently instead."
            )
        }
        val uris = uriStrings.map { it.toUri() }

        return@withContext runCatching {
            val pendingIntent = MediaStore.createTrashRequest(resolver, uris, true)
            TrashCommitResult.RequiresConfirmation(pendingIntent.intentSender)
        }.getOrElse { error ->
            TrashCommitResult.Error(error.localizedMessage ?: "Failed to create phone trash request")
        }
    }

    override suspend fun requestRestoreFromPhoneTrash(uriStrings: List<String>): TrashCommitResult = withContext(Dispatchers.IO) {
        if (uriStrings.isEmpty()) return@withContext TrashCommitResult.CompletedImmediately(0)
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) {
            return@withContext TrashCommitResult.Error("Phone Trash needs Android 11 or newer")
        }
        val uris = uriStrings.map { it.toUri() }
        runCatching {
            val pendingIntent = MediaStore.createTrashRequest(resolver, uris, false)
            TrashCommitResult.RequiresConfirmation(pendingIntent.intentSender)
        }.getOrElse { error ->
            TrashCommitResult.Error(error.localizedMessage ?: "Failed to create restore request")
        }
    }

    override suspend fun requestPermanentDelete(uriStrings: List<String>): TrashCommitResult = withContext(Dispatchers.IO) {
        if (uriStrings.isEmpty()) return@withContext TrashCommitResult.CompletedImmediately(0)
        val uris = uriStrings.map { it.toUri() }

        return@withContext if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            runCatching {
                val pendingIntent = MediaStore.createDeleteRequest(resolver, uris)
                TrashCommitResult.RequiresConfirmation(pendingIntent.intentSender)
            }.getOrElse { error ->
                TrashCommitResult.Error(error.localizedMessage ?: "Failed to create delete request")
            }
        } else {
            deleteLegacy(uris)
        }
    }

    override suspend fun finishPermanentDelete(uriStrings: List<String>): TrashCommitResult =
        withContext(Dispatchers.IO) {
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R && uriStrings.isNotEmpty()) {
                deleteLegacy(uriStrings.map { it.toUri() })
            } else {
                TrashCommitResult.CompletedImmediately(0)
            }
        }

    /**
     * Restores the original date/time columns after Android untrashes an item, because the
     * provider re-scans the restored file and can reset DATE_TAKEN/DATE_MODIFIED to now.
     * Rows owned by other apps are not writable directly, so a system write request is
     * returned for confirmation and the caller retries once permission is granted.
     */
    override suspend fun applyRestoredTimestamps(entries: List<RestoredMediaTimestamp>): TrashCommitResult =
        withContext(Dispatchers.IO) {
            if (entries.isEmpty()) return@withContext TrashCommitResult.CompletedImmediately(0)
            var updated = 0
            val failedUris = ArrayList<Uri>()
            for (entry in entries) {
                val values = ContentValues().apply {
                    if (entry.dateTakenMs > 0L) put(MediaStore.MediaColumns.DATE_TAKEN, entry.dateTakenMs)
                    if (entry.dateModifiedSec > 0L) put(MediaStore.MediaColumns.DATE_MODIFIED, entry.dateModifiedSec)
                }
                if (values.size() == 0) continue
                val uri = entry.uriString.toUri()
                val changed = runCatching { resolver.update(uri, values, null, null) > 0 }
                    .getOrDefault(false)
                if (changed) updated++ else failedUris.add(uri)
            }
            when {
                failedUris.isEmpty() -> TrashCommitResult.CompletedImmediately(updated)
                Build.VERSION.SDK_INT >= Build.VERSION_CODES.R -> runCatching {
                    val request = MediaStore.createWriteRequest(resolver, failedUris)
                    TrashCommitResult.RequiresConfirmation(request.intentSender)
                }.getOrElse { TrashCommitResult.CompletedImmediately(updated) }
                else -> TrashCommitResult.CompletedImmediately(updated)
            }
        }

    private fun deleteLegacy(uris: List<Uri>): TrashCommitResult {
        var deleted = 0
        for (uri in uris) {
            try {
                deleted += resolver.delete(uri, null, null)
            } catch (security: SecurityException) {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q && security is RecoverableSecurityException) {
                    return TrashCommitResult.RequiresConfirmation(security.userAction.actionIntent.intentSender)
                }
                return TrashCommitResult.Error("Storage permission required to delete item")
            }
        }
        return TrashCommitResult.CompletedImmediately(deleted)
    }
}
