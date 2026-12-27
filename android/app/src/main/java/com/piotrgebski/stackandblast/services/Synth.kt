package com.piotrgebski.stackandblast.services

import kotlin.math.PI
import kotlin.math.exp
import kotlin.math.min
import kotlin.math.sin
import kotlin.random.Random

/** Computes the sounds and the music, with the same recipes as `AudioManager.swift`. */
object Synth {
    const val RATE = 44_100

    /** The music has no high notes, so half the rate sounds the same and takes half the memory. */
    const val MUSIC_RATE = 22_050

    private const val C5 = 523.25
    private const val E5 = 659.25
    private const val G5 = 783.99
    private const val C6 = 1046.50

    fun render(sound: Sound): ShortArray = toPcm(
        when (sound) {
            Sound.PLACE -> thud()
            Sound.CHIME -> notes(listOf(C5, E5, G5), length = 0.08, gap = 0.04, decay = 12.0)
            Sound.BLAST -> blast()
            Sound.UNDO -> sweep(400.0, 800.0, 0.15)
            Sound.GAME_OVER -> sweep(330.0, 131.0, 1.2, decay = 1.5)
            Sound.ROW_BLAST -> sweep(200.0, 1200.0, 0.12)
            Sound.COLUMN_BLAST -> sweep(1200.0, 200.0, 0.12)
            Sound.COLOR_BOMB -> notes(listOf(C5, E5, G5, C6), length = 0.03, gap = 0.0, decay = 20.0)
            else -> when {
                sound >= Sound.CHAIN_1 -> chord(sound.ordinal - Sound.CHAIN_1.ordinal + 1)
                // Bigger pieces have a slightly higher pick-up sound
                else -> notes(listOf(1250.0 + sound.ordinal * 50), length = 0.025, gap = 0.0, decay = 80.0)
            }
        }
    )

    private fun toPcm(samples: DoubleArray) =
        ShortArray(samples.size) { (samples[it].coerceIn(-1.0, 1.0) * Short.MAX_VALUE).toInt().toShort() }

    /** Sine with some triangle and an octave: warmer than a pure tone. [cycles] counts full waves. */
    private fun warm(cycles: Double): Double {
        val p = cycles - kotlin.math.floor(cycles)
        val triangle = if (p < 0.25) 4 * p else if (p < 0.75) 2 - 4 * p else 4 * p - 4
        return 0.6 * sin(2 * PI * p) + 0.25 * triangle + 0.075 * sin(4 * PI * p)
    }

    private inline fun samples(seconds: Double, sample: (Double) -> Double) =
        DoubleArray((seconds * RATE).toInt()) { sample(it.toDouble() / RATE) }

    private fun notes(frequencies: List<Double>, length: Double, gap: Double, decay: Double) =
        samples(frequencies.size * (length + gap)) { t ->
            val index = min((t / (length + gap)).toInt(), frequencies.lastIndex)
            val since = t - index * (length + gap)
            if (since < length) warm(frequencies[index] * since) * exp(-since * decay) else 0.0
        }

    private fun thud() = samples(0.07) { t ->
        val click = if (t < 0.01) Random.nextDouble(-0.2, 0.2) * exp(-t * 120) else 0.0
        warm(160 * t) * exp(-t * 35) + click
    }

    /** The pitch changes evenly, so the phase is its running total (not frequency × time). */
    private fun sweep(from: Double, to: Double, seconds: Double, decay: Double = 3.0): DoubleArray {
        var cycles = 0.0
        return samples(seconds) { t ->
            cycles += (from + (to - from) * t / seconds) / RATE
            warm(cycles) * exp(-t * decay)
        }
    }

    private fun blast(): DoubleArray {
        val seconds = 0.3
        var cycles = 0.0
        var noise = 0.0
        return samples(seconds) { t ->
            val progress = t / seconds
            cycles += (200 - 140 * progress) / RATE
            // A low-pass filter that closes over time turns noise into a "whoosh"
            noise += maxOf(0.02, 0.15 * (1 - progress)) * (Random.nextDouble(-1.0, 1.0) - noise)
            warm(cycles) * exp(-t * 5) + noise * exp(-t * 8) * 0.4
        }
    }

    /** Longer chains get fuller chords, and from the fourth link a rising sweep. */
    private fun chord(level: Int): DoubleArray {
        val seconds = min(0.15 + level * 0.04, 0.30)
        val notes = listOf(C5, G5, E5, C6).take(level + 1)
        var cycles = 0.0
        return samples(seconds) { t ->
            val chord = notes.sumOf { warm(it * t) } / notes.size * exp(-t * (10 - min(level, 4)))
            if (level < 4) chord else {
                cycles += (800 + 1200 * t / seconds) / RATE
                chord + warm(cycles) * exp(-t * 6) * 0.3
            }
        }
    }

    /**
     * A calm 32-second loop: soft chords (C – Am – F – G, twice) under a sparse music-box melody
     * from the C major pentatonic scale, so no note clashes with the sound effects.
     */
    fun music(): ShortArray {
        val bar = 4.0
        val chords = listOf(
            listOf(130.81, 196.00, 329.63), listOf(110.00, 164.81, 261.63),
            listOf(87.31, 174.61, 220.00), listOf(98.00, 196.00, 246.94),
        )
        val mix = FloatArray((bar * 8 * MUSIC_RATE).toInt())

        // A note's tail wraps around to the start, which makes the loop seamless
        fun add(frequency: Double, start: Double, length: Double, volume: Double, envelope: (Double) -> Double) {
            val first = (start * MUSIC_RATE).toInt()
            for (i in 0 until (length * MUSIC_RATE).toInt()) {
                val t = i.toDouble() / MUSIC_RATE
                val index = (first + i) % mix.size
                mix[index] += (sin(2 * PI * frequency * t) * envelope(t) * volume).toFloat()
            }
        }
        for ((index, chord) in (chords + chords).withIndex()) for (note in chord) {
            val length = bar + 1.5 // chords overlap
            add(note, index * bar, length, 0.16) { t -> min(1.0, t / 1.2) * min(1.0, (length - t) / 1.5) }
        }
        // One letter per half second; a dot is a rest
        val melody = "e..g.c.." + ".a.ce..." + "c.a..g.." + "d...g..." + "..e.d.c." + "a....c.." + ".a.c..d." + "e.d....."
        val pitch = mapOf('g' to 392.00, 'a' to 440.00, 'c' to 523.25, 'd' to 587.33, 'e' to 659.25)
        for ((step, letter) in melody.withIndex()) {
            val note = pitch[letter] ?: continue
            add(note, step * 0.5, 2.0, 0.20) { t -> min(1.0, t / 0.01) * exp(-t * 3) }
            add(note * 2, step * 0.5, 1.0, 0.05) { t -> min(1.0, t / 0.01) * exp(-t * 6) }
        }
        return ShortArray(mix.size) { (mix[it].coerceIn(-1f, 1f) * Short.MAX_VALUE).toInt().toShort() }
    }
}
