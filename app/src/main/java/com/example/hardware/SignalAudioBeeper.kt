package com.example.hardware

import android.media.AudioManager
import android.media.ToneGenerator
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/**
 * Acoustic dish-alignment beeper using Android ToneGenerator.
 * Emits faster, higher-urgency tones as signal quality increases.
 */
class SignalAudioBeeper {
    private var toneGenerator: ToneGenerator? = null
    private var beepJob: Job? = null

    @Volatile
    private var latestQuality: Int = 0

    @Volatile
    private var latestLocked: Boolean = false

    fun updateTelemetry(qualityPercent: Int, isLocked: Boolean) {
        latestQuality = qualityPercent.coerceIn(0, 100)
        latestLocked = isLocked
    }

    fun start(scope: CoroutineScope) {
        if (beepJob?.isActive == true) return
        if (toneGenerator == null) {
            toneGenerator = runCatching {
                ToneGenerator(AudioManager.STREAM_MUSIC, 80)
            }.getOrNull()
        }

        beepJob = scope.launch(Dispatchers.Default) {
            while (isActive) {
                val q = latestQuality
                val locked = latestLocked
                if (q > 5) {
                    val tone = when {
                        locked && q >= 75 -> ToneGenerator.TONE_PROP_ACK
                        locked -> ToneGenerator.TONE_PROP_BEEP2
                        else -> ToneGenerator.TONE_PROP_BEEP
                    }
                    runCatching { toneGenerator?.startTone(tone, 65) }
                }
                val cadenceMs = when {
                    q >= 85 -> 160L
                    q >= 65 -> 260L
                    q >= 45 -> 420L
                    q >= 25 -> 650L
                    else -> 950L
                }
                delay(cadenceMs)
            }
        }
    }

    fun stop() {
        beepJob?.cancel()
        beepJob = null
    }

    fun release() {
        stop()
        runCatching { toneGenerator?.release() }
        toneGenerator = null
    }
}
