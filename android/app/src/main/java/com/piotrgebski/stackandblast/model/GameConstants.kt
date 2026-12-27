package com.piotrgebski.stackandblast.model

/**
 * The numbers behind the rules. They must match `GameConstants.swift`: scores and Daily
 * Challenges are compared between the two apps.
 */
object GameConstants {
    /** Board sizes the player can choose for Classic. */
    val gridSizes = listOf(8, 9, 10, 12)
    const val DEFAULT_GRID_SIZE = 9

    /** Daily Challenge and Blast Rush are always 9×9, so everyone plays the same game. */
    const val FIXED_GRID_SIZE = 9

    const val PIECES_PER_TRAY = 3
    const val MAX_CASCADE_DEPTH = 10

    /** Blocks a first blast needs at the start of a game. */
    fun initialMinGroupSize(gridSize: Int): Int = when (gridSize) {
        8 -> 8
        10 -> 12
        12 -> 16
        else -> 10
    }

    /** The highest the goal ever gets. */
    fun maxMinGroupSize(gridSize: Int): Int = when (gridSize) {
        8 -> 12
        10 -> 16
        12 -> 20
        else -> 14
    }

    /** The goal rises by one each time the score passes another multiple of this. */
    const val GROUP_SIZE_INCREASE_INTERVAL = 500

    /** Group size that keeps a chain going, once a pushed block has joined the group. */
    const val CHAIN_MIN_GROUP_SIZE = 6

    const val POINTS_PER_CELL = 1
    const val BASE_BLAST_SCORE = 20

    /** Extra points for groups larger than the board's starting goal. */
    fun groupBonus(groupSize: Int, gridSize: Int): Int {
        val base = initialMinGroupSize(gridSize)
        return when {
            groupSize >= base + 4 -> 300
            groupSize >= base + 2 -> 150
            groupSize >= base + 1 -> 50
            else -> 0
        }
    }

    const val DAILY_CHALLENGE_SECONDS = 60.0
    const val BLAST_RUSH_SECONDS = 90.0
    const val BLAST_RUSH_BONUS_PER_BLAST = 5.0

    /** Every third tray contains a power-up piece. */
    const val POWER_UP_TRAY_INTERVAL = 3

    /** Warn the player when the tray fits in this many ways or fewer. */
    const val DANGER_PLACEMENT_THRESHOLD = 6

    const val CHARGE_PER_BOOSTER = 4
    const val MAX_HELD_BOOSTERS = 3
}
