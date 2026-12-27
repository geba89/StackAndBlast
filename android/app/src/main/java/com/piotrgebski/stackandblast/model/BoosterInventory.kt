package com.piotrgebski.stackandblast.model

import kotlinx.serialization.Serializable

/** Helpers above the board. The order is the order in which the meter gives them. */
@Serializable
enum class BoosterType(val key: String) { BOMB("bomb"), SHUFFLE("shuffle"), UNDO("undo") }

/**
 * The player's free boosters for one game. They are earned by blasting and can't be bought, so
 * nobody gets a better score by paying. Immutable: an undo simply puts an older one back.
 */
@Serializable
data class BoosterInventory(
    /** The Daily Challenge has no boosters: same pieces, same tools, for everyone. */
    val isEnabled: Boolean,
    private val counts: Map<BoosterType, Int> = emptyMap(),
    /** Progress towards the next booster, below [GameConstants.CHARGE_PER_BOOSTER]. */
    val charge: Int = 0,
    private val nextIndex: Int = 0,
) {
    fun count(type: BoosterType): Int = counts[type] ?: 0

    /** What the meter is filling up for. */
    val nextReward: BoosterType get() = BoosterType.entries[nextIndex]

    /** Take one booster, or `null` if there is none. */
    fun use(type: BoosterType): BoosterInventory? =
        if (count(type) > 0) copy(counts = counts + (type to count(type) - 1)) else null

    /** Add charge from a move. Returns the new inventory and the boosters it earned. */
    fun addCharge(amount: Int): Pair<BoosterInventory, List<BoosterType>> {
        if (!isEnabled) return this to emptyList()
        val types = BoosterType.entries
        val newCounts = counts.toMutableMap()
        val earned = mutableListOf<BoosterType>()
        var newCharge = charge + amount
        var next = nextIndex
        while (newCharge >= GameConstants.CHARGE_PER_BOOSTER) {
            newCharge -= GameConstants.CHARGE_PER_BOOSTER
            // Skip kinds that are already full, so a reward is never wasted
            val index = types.indices.map { (next + it) % types.size }
                .firstOrNull { (newCounts[types[it]] ?: 0) < GameConstants.MAX_HELD_BOOSTERS } ?: break
            val reward = types[index]
            newCounts[reward] = (newCounts[reward] ?: 0) + 1
            next = (index + 1) % types.size
            earned += reward
        }
        return copy(counts = newCounts, charge = newCharge, nextIndex = next) to earned
    }

    companion object {
        /** Classic and Blast Rush start with one shuffle and one undo. */
        val standard = BoosterInventory(true, mapOf(BoosterType.SHUFFLE to 1, BoosterType.UNDO to 1))
        val disabled = BoosterInventory(false)
    }
}
