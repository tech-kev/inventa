package de.techkev.inventa.nfc

import android.content.Context
import android.media.AudioManager
import android.media.ToneGenerator
import android.os.VibrationEffect
import android.os.VibratorManager
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton

/** Haptic + audible confirmation for scans (useful in a noisy basement, with gloves). */
@Singleton
class Feedback @Inject constructor(@ApplicationContext private val context: Context) {
    private val tone by lazy { runCatching { ToneGenerator(AudioManager.STREAM_NOTIFICATION, 70) }.getOrNull() }

    fun success() {
        vibrate(longArrayOf(0, 40, 60, 40))
        tone?.startTone(ToneGenerator.TONE_PROP_ACK, 150)
    }

    fun error() {
        vibrate(longArrayOf(0, 250))
        tone?.startTone(ToneGenerator.TONE_PROP_NACK, 200)
    }

    fun tick() = vibrate(longArrayOf(0, 20))

    private fun vibrate(pattern: LongArray) {
        val vm = context.getSystemService(VibratorManager::class.java) ?: return
        vm.defaultVibrator.vibrate(VibrationEffect.createWaveform(pattern, -1))
    }
}
