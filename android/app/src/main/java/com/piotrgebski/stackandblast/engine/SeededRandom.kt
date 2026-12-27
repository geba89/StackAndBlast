package com.piotrgebski.stackandblast.engine

import java.security.SecureRandom

/** A source of 64 random bits, like Swift's `RandomNumberGenerator`. */
fun interface RandomSource {
    fun next(): ULong
}

/** Unpredictable numbers, for Classic and Blast Rush. */
object SystemRandom : RandomSource {
    private val random = SecureRandom()
    override fun next(): ULong = random.nextLong().toULong()
}

/** SplitMix64: the same numbers for the same seed on every device (and in the iOS app). */
class SeededRandom(seed: ULong) : RandomSource {
    /** Internal state, saved with a game so that its next pieces stay the same. */
    var state: ULong = seed
        private set

    override fun next(): ULong {
        state += 0x9e3779b97f4a7c15uL
        var z = state
        z = (z xor (z shr 30)) * 0xbf58476d1ce4e5b9uL
        z = (z xor (z shr 27)) * 0x94d049bb133111ebuL
        return z xor (z shr 31)
    }
}

// The functions below repeat what Swift's standard library does with a generator, bit by bit.
// Kotlin's own `random()` and `shuffled()` use other algorithms, which would give Android
// players other Daily Challenge pieces. DailyParityTest compares the results with real Swift.

/** Swift's `next(upperBound:)`: Lemire's method for a fair number below [bound]. */
fun RandomSource.nextBelow(bound: ULong): ULong {
    require(bound > 0uL)
    var random = next()
    var low = random * bound
    if (low < bound) {
        val threshold = (0uL - bound) % bound
        while (low < threshold) {
            random = next()
            low = random * bound
        }
    }
    return multiplyHigh(random, bound)
}

/** The upper 64 bits of a 128-bit product. (`Math.multiplyHigh` needs a newer Android and is signed.) */
private fun multiplyHigh(a: ULong, b: ULong): ULong {
    val mask = 0xFFFFFFFFuL
    val aLow = a and mask
    val aHigh = a shr 32
    val bLow = b and mask
    val bHigh = b shr 32
    val carry = (aLow * bLow) shr 32
    val middle1 = aHigh * bLow + carry
    val middle2 = aLow * bHigh + (middle1 and mask)
    return aHigh * bHigh + (middle1 shr 32) + (middle2 shr 32)
}

/** Swift's `Double.random(in: 0..<upperBound)`. */
fun RandomSource.nextDouble(upperBound: Double): Double {
    while (true) {
        val bits = next() and ((1uL shl 53) - 1uL)
        val value = upperBound * (bits.toLong().toDouble() * (Math.ulp(1.0) / 2)) + 0.0
        // Rounding can reach the bound itself, which the range excludes: draw again, as Swift does
        if (value != upperBound) return value
    }
}

/** Swift's `randomElement(using:)`. */
fun <T> List<T>.randomElement(random: RandomSource): T = this[random.nextBelow(size.toULong()).toInt()]

/** Swift's `shuffled(using:)`: Fisher–Yates from the front. */
fun <T> List<T>.shuffledLikeSwift(random: RandomSource): List<T> {
    val result = toMutableList()
    for (index in 0 until size - 1) {
        val other = index + random.nextBelow((size - index).toULong()).toInt()
        val moved = result[index]
        result[index] = result[other]
        result[other] = moved
    }
    return result
}
