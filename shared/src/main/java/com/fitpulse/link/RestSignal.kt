package com.fitpulse.link

import android.content.Context
import android.media.AudioAttributes
import android.os.VibrationEffect
import android.os.Vibrator

/** One short and one longer pulse. Respect system notification and vibration settings. */
fun Context.signalRestComplete() {
    val vibrator = getSystemService(Vibrator::class.java) ?: return
    if (!vibrator.hasVibrator()) return
    val effect = VibrationEffect.createWaveform(longArrayOf(0, 170, 140, 320), -1)
    val attributes = AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_NOTIFICATION_EVENT).build()
    @Suppress("DEPRECATION")
    vibrator.vibrate(effect, attributes)
}
