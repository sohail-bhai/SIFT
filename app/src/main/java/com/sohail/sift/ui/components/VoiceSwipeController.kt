package com.sohail.sift.ui.components

import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.platform.LocalContext
import com.sohail.sift.data.model.TriageDecision
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.util.Locale
import kotlin.math.min

private val NEGATION_WORDS = setOf(
    "not", "no", "never", "dont", "doesnt", "didnt", "wont", "cannot", "cant",
    "shouldnt", "wouldnt", "stop", "without"
)

/**
 * Pure parser for hands-free swipe commands like "keep", "bin", "star", or "later".
 * Negated words are ignored. Ambiguous phrases with two different commands return null.
 */
fun parseVoiceDecision(phrases: List<String>): TriageDecision? {
    val found = LinkedHashSet<TriageDecision>()
    for (raw in phrases) {
        val normalized = raw.lowercase(Locale.ROOT).replace("'", "").replace("\u2019", "")
        val words = Regex("[a-z]+").findAll(normalized).map { it.value }.toList()
        for ((index, word) in words.withIndex()) {
            val decision = when (word) {
                "keep", "kept", "save" -> TriageDecision.KEPT
                "bin", "trash", "delete", "remove" -> TriageDecision.STAGED_BIN
                "star", "favorite", "favourite", "love" -> TriageDecision.FAVORITE
                "later", "maybe", "skip", "wait" -> TriageDecision.MAYBE
                else -> null
            } ?: continue
            val previous = words.getOrNull(index - 1)
            if (previous !in NEGATION_WORDS) found.add(decision)
        }
    }
    return if (found.size == 1) found.first() else null
}

/**
 * Continuous on-device speech recognition while [active] is true.
 * Uses Android 12+ on-device recognition only so audio never needs the cloud.
 */
@Composable
fun VoiceSwipeEffect(
    active: Boolean,
    onCommand: (TriageDecision) -> Unit,
    onStatus: (String?) -> Unit = {},
    onStopped: () -> Unit = {}
) {
    val context = LocalContext.current
    val currentOnCommand by rememberUpdatedState(onCommand)
    val currentOnStatus by rememberUpdatedState(onStatus)
    val currentOnStopped by rememberUpdatedState(onStopped)
    val scope = rememberCoroutineScope()

    DisposableEffect(active, context) {
        if (!active) return@DisposableEffect onDispose {}
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S ||
            !runCatching { SpeechRecognizer.isOnDeviceRecognitionAvailable(context) }.getOrDefault(false)
        ) {
            currentOnStatus("Voice swipe needs Android 12+ with an on-device speech pack.")
            currentOnStopped()
            return@DisposableEffect onDispose {}
        }

        val recognizer = runCatching { SpeechRecognizer.createOnDeviceSpeechRecognizer(context) }.getOrNull()
        if (recognizer == null) {
            currentOnStatus("On-device speech is not available on this phone.")
            currentOnStopped()
            return@DisposableEffect onDispose {}
        }
        var stopped = false
        var retryAttempt = 0

        fun startListening() {
            if (stopped) return
            val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                putExtra(RecognizerIntent.EXTRA_PREFER_OFFLINE, true)
                putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 3)
                putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, false)
                // Parser understands English commands only; listen in English to match it.
                putExtra(RecognizerIntent.EXTRA_LANGUAGE, "en-US")
            }
            val started = runCatching { recognizer.startListening(intent) }.isSuccess
            if (!started) {
                stopped = true
                currentOnStatus("Voice swipe could not start. Check microphone permission.")
                currentOnStopped()
            }
        }

        fun reschedule() {
            if (stopped) return
            val waitMs = min(5_000L, 700L * (1L shl retryAttempt.coerceAtMost(3)))
            retryAttempt++
            scope.launch {
                delay(waitMs)
                startListening()
            }
        }

        val listener = object : RecognitionListener {
            override fun onReadyForSpeech(params: Bundle?) {
                retryAttempt = 0
                currentOnStatus(null)
            }
            override fun onBeginningOfSpeech() = Unit
            override fun onRmsChanged(rmsdB: Float) = Unit
            override fun onBufferReceived(buffer: ByteArray?) = Unit
            override fun onEndOfSpeech() = Unit
            override fun onPartialResults(partialResults: Bundle?) = Unit
            override fun onEvent(eventType: Int, params: Bundle?) = Unit

            override fun onError(error: Int) {
                if (error == SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS ||
                    error == SpeechRecognizer.ERROR_CLIENT
                ) {
                    stopped = true
                    currentOnStatus("Voice swipe stopped. Check microphone permission.")
                    currentOnStopped()
                    return
                }
                if (error == SpeechRecognizer.ERROR_LANGUAGE_NOT_SUPPORTED ||
                    error == SpeechRecognizer.ERROR_LANGUAGE_UNAVAILABLE
                ) {
                    stopped = true
                    currentOnStatus("English on-device speech is not installed.")
                    currentOnStopped()
                    return
                }
                reschedule()
            }

            override fun onResults(results: Bundle?) {
                val phrases = results
                    ?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                    .orEmpty()
                val decision = parseVoiceDecision(phrases)
                if (decision != null) {
                    currentOnCommand(decision)
                }
                reschedule()
            }
        }

        recognizer.setRecognitionListener(listener)
        startListening()

        onDispose {
            stopped = true
            runCatching { recognizer.cancel() }
            runCatching { recognizer.destroy() }
        }
    }
}

/**
 * Shake detection helper that works without extra dependencies.
 */
@Composable
fun ShakeToShuffleEffect(
    enabled: Boolean,
    onShake: () -> Unit
) {
    val context = LocalContext.current
    val currentOnShake by rememberUpdatedState(onShake)

    DisposableEffect(enabled, context) {
        if (!enabled) return@DisposableEffect onDispose {}
        val sensorManager = context.getSystemService(Context.SENSOR_SERVICE)
            as? android.hardware.SensorManager ?: return@DisposableEffect onDispose {}
        val accelerometer = sensorManager.getDefaultSensor(android.hardware.Sensor.TYPE_ACCELEROMETER)
            ?: return@DisposableEffect onDispose {}

        var lastShakeMs = 0L
        val listener = object : android.hardware.SensorEventListener {
            override fun onSensorChanged(event: android.hardware.SensorEvent) {
                val gx = event.values[0] / android.hardware.SensorManager.GRAVITY_EARTH
                val gy = event.values[1] / android.hardware.SensorManager.GRAVITY_EARTH
                val gz = event.values[2] / android.hardware.SensorManager.GRAVITY_EARTH
                val gForce = kotlin.math.sqrt(gx * gx + gy * gy + gz * gz)
                if (gForce > 2.4f) {
                    val now = android.os.SystemClock.elapsedRealtime()
                    if (now - lastShakeMs > 1200L) {
                        lastShakeMs = now
                        currentOnShake()
                    }
                }
            }

            override fun onAccuracyChanged(sensor: android.hardware.Sensor?, accuracy: Int) = Unit
        }
        sensorManager.registerListener(
            listener,
            accelerometer,
            android.hardware.SensorManager.SENSOR_DELAY_UI
        )
        onDispose { sensorManager.unregisterListener(listener) }
    }
}
