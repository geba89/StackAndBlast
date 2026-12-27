package com.piotrgebski.stackandblast

import com.piotrgebski.stackandblast.data.KeyValueStore
import com.piotrgebski.stackandblast.engine.BoardSketch
import com.piotrgebski.stackandblast.engine.GameEngine
import com.piotrgebski.stackandblast.model.BlockColor
import com.piotrgebski.stackandblast.model.BoosterInventory
import com.piotrgebski.stackandblast.model.GameState
import com.piotrgebski.stackandblast.model.GridPosition
import com.piotrgebski.stackandblast.model.Piece
import com.piotrgebski.stackandblast.model.PieceDefinitions
import com.piotrgebski.stackandblast.model.PowerUpType

/** Loads a board drawn as text, one string per row. */
fun GameEngine.load(
    vararg rows: String, tray: List<Piece>, goal: Int? = 5, score: Int = 0,
    inventory: BoosterInventory = BoosterInventory.disabled,
) = startScenario(BoardSketch.grid(rows.toList()), tray, goal, score, inventory)

fun piece(template: PieceDefinitions.Template, color: BlockColor) = Piece(template.cells, color)
fun powerUp(type: PowerUpType) = Piece(listOf(GridPosition(0, 0)), BlockColor.BLUE, type)
fun at(row: Int, col: Int) = GridPosition(row, col)
fun GameEngine.blocks() = grid.flatMap { it.filterNotNull() }
fun GameEngine.picture() = BoardSketch.draw(grid)

/** The first move (tray order, then reading order) that builds the biggest group. */
fun GameEngine.firstBestMove(): Pair<Piece, GridPosition>? {
    var best: Pair<Piece, GridPosition>? = null
    var bestSize = -1
    for (piece in tray) for (row in 0 until gridSize) for (col in 0 until gridSize) {
        val origin = GridPosition(row, col)
        if (!canPlace(piece, origin)) continue
        val size = if (piece.isPowerUp) 6 else projectedGroup(piece, origin).size
        if (size > bestSize) {
            bestSize = size
            best = piece to origin
        }
    }
    return best
}

/** Plays up to [moves] moves of [firstBestMove]. */
fun GameEngine.playBest(moves: Int) {
    repeat(moves) {
        if (state != GameState.PLAYING) return
        val (piece, origin) = firstBestMove() ?: return
        placePiece(piece, origin)
    }
}

/** [KeyValueStore] that forgets everything after the test. */
class MemoryStore : KeyValueStore {
    private val values = mutableMapOf<String, Any>()
    override fun getInt(key: String) = values[key] as Int?
    override fun getBoolean(key: String) = values[key] as Boolean?
    override fun getString(key: String) = values[key] as String?
    override fun put(key: String, value: Any) {
        values[key] = value
    }
}
