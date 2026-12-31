package com.piotrgebski.stackandblast.model

import kotlinx.serialization.Serializable

/** Helpers above the board, in the order shown. */
@Serializable
enum class BoosterType(val key: String) { BOMB("bomb"), SHUFFLE("shuffle"), UNDO("undo") }

/**
 * The player's free boosters for one game. Everyone starts with the same kit and nothing refills
 * it, so a high score comes from skill. (Boosters used to be earned by blasting: good players got
 * so many that their games never ended.) Immutable: an undo simply puts an older one back.
 */
@Serializable
data class BoosterInventory(
    /** The Daily Challenge has no boosters: same pieces, same tools, for everyone. */
    val isEnabled: Boolean,
    private val counts: Map<BoosterType, Int> = emptyMap(),
) {
    fun count(type: BoosterType): Int = counts[type] ?: 0

    /** Take one booster, or `null` if there is none. */
    fun use(type: BoosterType): BoosterInventory? =
        if (count(type) > 0) copy(counts = counts + (type to count(type) - 1)) else null

    companion object {
        /** Classic and Blast Rush start with one of each, for the whole game. */
        val standard = BoosterInventory(true, BoosterType.entries.associateWith { 1 })
        val disabled = BoosterInventory(false)
    }
}
