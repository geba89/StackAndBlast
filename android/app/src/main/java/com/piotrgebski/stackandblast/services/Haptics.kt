package com.piotrgebski.stackandblast.services

import android.content.Context
import android.os.Build
import android.os.VibrationAttributes
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import com.piotrgebski.stackandblast.data.Settings

/** Vibration feedback. */
class Haptics(context: Context, private val settings: Settings) {
    private val vibrator: Vibrator? =
        if (Build.VERSION.SDK_INT >= 31) context.getSystemService(VibratorManager::class.java)?.defaultVibrator
        else context.getSystemService(Vibrator::class.java)

    fun tick() = play(longArrayOf(0, 8), 60)
    fun pickUp() = play(longArrayOf(0, 12), 90)
    fun place() = play(longArrayOf(0, 18), 150)
    fun blast() = play(longArrayOf(0, 35), 255)
    fun success() = play(longArrayOf(0, 18, 70, 28), 180)

    /** "Lub-dub", when the board is nearly full. */
    fun heartbeat() = play(longArrayOf(0, 30, 110, 22), 200)

    /** @param pattern milliseconds, alternately still and vibrating */
    private fun play(pattern: LongArray, strength: Int) {
        val vibrator = vibrator?.takeIf { settings.haptics && it.hasVibrator() } ?: return
        // Phones without strength control would play a weak tick as a full-power buzz of the same
        // length, which is still short enough to feel like a tick
        val effect = VibrationEffect.createWaveform(pattern, IntArray(pattern.size) { if (it % 2 == 0) 0 else strength }, -1)
        if (Build.VERSION.SDK_INT >= 33) {
            // As touch feedback it follows the system's touch vibration setting
            vibrator.vibrate(effect, VibrationAttributes.createForUsage(VibrationAttributes.USAGE_TOUCH))
        } else {
            vibrator.vibrate(effect)
        }
    }
}
