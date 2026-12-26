package com.sohail.sift.ui.components

import android.content.Context
import android.media.AudioManager
import android.media.ToneGenerator
import android.os.Build
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import android.provider.Settings
import com.sohail.sift.data.model.TriageDecision

/**
 * Distinct small haptic pulses for Keep, Bin, Star, and Later.
 */
object SiftHaptics {

    fun perform(
        context: Context,
        decision: TriageDecision?,
        enabled: Boolean,
        quickAlbum: Boolean = false
    ) {
        if (!enabled) return
        if (!systemHapticsEnabled(context)) return
        val vibrator = vibrator(context) ?: return
        if (!vibrator.hasVibrator()) return

        val effect = when {
            quickAlbum -> VibrationEffect.createOneShot(24L, 150)
            decision == TriageDecision.KEPT -> VibrationEffect.createOneShot(18L, 110)
            decision == TriageDecision.STAGED_BIN -> VibrationEffect.createWaveform(
                longArrayOf(0L, 14L, 32L, 16L),
                intArrayOf(0, 135, 0, 100),
                -1
            )
            decision == TriageDecision.FAVORITE -> VibrationEffect.createWaveform(
                longArrayOf(0L, 8L, 18L, 8L, 18L, 14L),
                intArrayOf(0, 100, 0, 160, 0, 210),
                -1
            )
            decision == TriageDecision.MAYBE -> VibrationEffect.createOneShot(28L, 60)
            else -> VibrationEffect.createOneShot(20L, 110)
        }
        runCatching { vibrator.vibrate(effect) }
    }

    fun tick(context: Context, enabled: Boolean) {
        if (!enabled) return
        if (!systemHapticsEnabled(context)) return
        val vibrator = vibrator(context) ?: return
        if (!vibrator.hasVibrator()) return
        runCatching { vibrator.vibrate(VibrationEffect.createOneShot(8L, 70)) }
    }

    private fun systemHapticsEnabled(context: Context): Boolean = runCatching {
        Settings.System.getInt(context.contentResolver, Settings.System.HAPTIC_FEEDBACK_ENABLED, 1) != 0
    }.getOrDefault(true)

    private fun vibrator(context: Context): Vibrator? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
        context.getSystemService(VibratorManager::class.java)?.defaultVibrator
    } else {
        @Suppress("DEPRECATION")
        context.getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator
    }
}

/**
 * Optional soft card-shuffle sounds synthesized offline with ToneGenerator.
 */
object SiftSounds {

    private var toneGenerator: ToneGenerator? = null

    private fun generator(): ToneGenerator? {
        val existing = toneGenerator
        if (existing != null) return existing
        return runCatching { ToneGenerator(AudioManager.STREAM_MUSIC, 30) }
            .getOrNull()
            ?.also { toneGenerator = it }
    }

    fun play(
        context: Context,
        decision: TriageDecision?,
        enabled: Boolean,
        quickAlbum: Boolean = false
    ) {
        if (!enabled) return
        val soundEnabled = runCatching {
            Settings.System.getInt(context.contentResolver, Settings.System.SOUND_EFFECTS_ENABLED, 1) != 0
        }.getOrDefault(true)
        if (!soundEnabled) return
        val generator = generator() ?: return
        val tone = when {
            quickAlbum -> ToneGenerator.TONE_PROP_ACK
            decision == TriageDecision.KEPT -> ToneGenerator.TONE_PROP_ACK
            decision == TriageDecision.STAGED_BIN -> ToneGenerator.TONE_PROP_BEEP2
            decision == TriageDecision.FAVORITE -> ToneGenerator.TONE_PROP_BEEP
            decision == TriageDecision.MAYBE -> ToneGenerator.TONE_PROP_PROMPT
            else -> ToneGenerator.TONE_PROP_ACK
        }
        runCatching { generator.startTone(tone, 34) }
    }

    fun release() {
        runCatching { toneGenerator?.release() }
        toneGenerator = null
    }
}
