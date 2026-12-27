package com.piotrgebski.stackandblast.model

/**
 * Decides when a full-screen ad between games is due. Ads are the game's only income, but they
 * only appear at a natural break and never back to back. Times are seconds of any steady clock.
 *
 * @param now app start; the first long gap counts from here
 */
class AdPacing(now: Double) {
    private var gamesSinceAd = 0
    private var lastInterstitial = now
    private var lastFullScreenAd: Double? = null

    fun gameFinished() {
        gamesSinceAd += 1
    }

    /** @param lifetimeGames games ever finished, so nobody's very first game ends in an ad */
    fun isInterstitialDue(now: Double, lifetimeGames: Int): Boolean {
        if (lifetimeGames <= 1) return false
        lastFullScreenAd?.let { if (now - it < SHORTEST_GAP) return false }
        return gamesSinceAd >= GAMES_BETWEEN_ADS || now - lastInterstitial >= LONGEST_GAP
    }

    fun interstitialShown(now: Double) {
        gamesSinceAd = 0
        lastInterstitial = now
        lastFullScreenAd = now
    }

    /** A rewarded ad or the rating prompt was just on screen: leave the player alone for a bit. */
    fun otherInterruptionShown(now: Double) {
        lastFullScreenAd = now
    }

    companion object {
        const val GAMES_BETWEEN_ADS = 2

        /** An ad is also due this long after the last one (long Classic runs). */
        const val LONGEST_GAP = 180.0

        /** Minimum time after any full-screen ad. */
        const val SHORTEST_GAP = 60.0

        /** Seconds before retrying a failed ad load: 5, 10, 20 … at most 300. */
        fun retryDelay(failures: Int): Int = minOf(300, 5 shl (failures.coerceIn(1, 10) - 1))
    }
}
