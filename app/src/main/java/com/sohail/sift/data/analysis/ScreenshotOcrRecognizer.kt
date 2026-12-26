package com.sohail.sift.data.analysis

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.TextRecognizer
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlin.coroutines.resume

/**
 * Bundled 100% offline ML Kit text recognizer used strictly on screenshots.
 */
object ScreenshotOcrRecognizer {

    private const val MAX_OCR_DIMENSION_PX = 1024

    // One shared client for the app process so we do not leak a native recognizer per call.
    private val recognizer: TextRecognizer by lazy {
        TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)
    }

    suspend fun recognizeText(context: Context, uri: Uri): String? = withContext(Dispatchers.IO) {
        val bitmap = decodeForOcr(context, uri) ?: return@withContext null
        var recycled = false
        try {
            val image = InputImage.fromBitmap(bitmap, 0)
            suspendCancellableCoroutine { cont ->
                recognizer.process(image)
                    .addOnSuccessListener { visionText ->
                        if (cont.isActive) cont.resume(visionText.text)
                    }
                    .addOnFailureListener {
                        if (cont.isActive) cont.resume(null)
                    }
                    .addOnCompleteListener {
                        // Recycle only after ML Kit is fully done with the bitmap, even if the
                        // coroutine was cancelled while inference was still running.
                        if (!recycled) {
                            recycled = true
                            bitmap.recycle()
                        }
                    }
            }
        } catch (_: Throwable) {
            if (!recycled) {
                recycled = true
                bitmap.recycle()
            }
            null
        }
    }

    private fun decodeForOcr(context: Context, uri: Uri): Bitmap? = runCatching {
        val resolver = context.contentResolver
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        resolver.openInputStream(uri)?.use { stream ->
            BitmapFactory.decodeStream(stream, null, bounds)
        }
        val maxSide = maxOf(bounds.outWidth, bounds.outHeight)
        if (maxSide <= 0) return@runCatching null

        var sampleSize = 1
        while ((maxSide / sampleSize) > MAX_OCR_DIMENSION_PX) {
            sampleSize *= 2
        }

        val decodeOpts = BitmapFactory.Options().apply {
            inSampleSize = sampleSize
            inPreferredConfig = Bitmap.Config.ARGB_8888
        }
        resolver.openInputStream(uri)?.use { stream ->
            BitmapFactory.decodeStream(stream, null, decodeOpts)
        }
    }.getOrNull()
}
