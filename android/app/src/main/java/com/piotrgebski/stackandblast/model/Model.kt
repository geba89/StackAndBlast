package com.piotrgebski.stackandblast.model

import java.util.concurrent.atomic.AtomicLong
import kotlinx.serialization.Serializable

/** The six block colours. The order is part of the Daily Challenge: colours are drawn by index. */
@Serializable
enum class BlockColor { CORAL, BLUE, PURPLE, GREEN, YELLOW, PINK }

/** The game modes. [key] is used for save files and analytics, so it must never change. */
@Serializable
enum class GameMode(val key: String) {
    CLASSIC("classic"),
    DAILY_CHALLENGE("daily_challenge"),
    BLAST_RUSH("blast_rush"),

    /** Interactive lessons: no score, stats or leaderboards. */
    TUTORIAL("tutorial"),
}

/** Where a game stands. */
enum class GameState { MENU, PLAYING, PAUSED, GAME_OVER }

/** A cell of the board. (0,0) is top-left; rows grow downward, columns to the right. */
@Serializable
data class GridPosition(val row: Int, val col: Int) {
    /** Whether the cell exists on a board with [gridSize] cells per side. */
    fun isValid(gridSize: Int): Boolean = row in 0 until gridSize && col in 0 until gridSize
}

/** Hands out IDs that are unique within the running app; saved games get new ones when loaded. */
internal object Ids {
    private val next = AtomicLong(1)
    fun next(): Long = next.getAndIncrement()
}

/** One block on the board. [id] follows the block through pushes, so it can be animated. */
@Serializable
data class Block(val color: BlockColor, val position: GridPosition, val id: Long = Ids.next())

/** The board, `[row][col]`; `null` is an empty cell. */
typealias Grid = Array<Array<Block?>>

/** An empty square board. */
fun emptyGrid(size: Int): Grid = Array(size) { arrayOfNulls(size) }

/** A copy that can be changed without touching the original ([Block]s themselves are immutable). */
fun Grid.copyGrid(): Grid = Array(size) { this[it].copyOf() }

/** Special pieces that trigger an effect where they are dropped. The order is part of the Daily. */
@Serializable
enum class PowerUpType(val symbol: String) {
    /** Clears every block of the most common colour. */
    COLOR_BOMB("★"),

    /** Clears a whole row. */
    ROW_BLAST("→"),

    /** Clears a whole column. */
    COLUMN_BLAST("↓"),
}

/** A piece in the tray. [cells] are offsets from the cell it is dropped on. */
@Serializable
data class Piece(
    val cells: List<GridPosition>,
    val color: BlockColor,
    val powerUp: PowerUpType? = null,
    val id: Long = Ids.next(),
) {
    val cellCount: Int get() = cells.size
    val isPowerUp: Boolean get() = powerUp != null

    /** The cells the piece covers when dropped at [origin]. */
    fun absolutePositions(origin: GridPosition): List<GridPosition> =
        cells.map { GridPosition(origin.row + it.row, origin.col + it.col) }
}

/** A block moved by a blast. [to] is `null` if it fell off the board. */
data class PushedBlock(val blockId: Long, val from: GridPosition, val to: GridPosition?)

/** One group of blocks clearing, with everything needed to animate it. */
data class BlastEvent(
    val clearedPositions: List<GridPosition>,
    val clearedBlockIds: List<Long>,
    val groupColor: BlockColor,
    /** 0 for the blast the player made, 1 for the first link of a chain, and so on. */
    val cascadeLevel: Int,
    val pushedBlocks: List<PushedBlock>,
    /** Set when a power-up piece cleared the blocks rather than a matching group. */
    val powerUpSource: PowerUpType? = null,
    val powerUpOrigin: GridPosition? = null,
    /** Points scored, chain multiplier included. */
    val points: Int = 0,
) {
    val groupSize: Int get() = clearedPositions.size
}
