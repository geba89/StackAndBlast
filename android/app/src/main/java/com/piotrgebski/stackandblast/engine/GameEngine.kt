package com.piotrgebski.stackandblast.engine

import com.piotrgebski.stackandblast.model.BlastEvent
import com.piotrgebski.stackandblast.model.Block
import com.piotrgebski.stackandblast.model.BlockColor
import com.piotrgebski.stackandblast.model.BoosterInventory
import com.piotrgebski.stackandblast.model.BoosterType
import com.piotrgebski.stackandblast.model.DailyChallengeDate
import com.piotrgebski.stackandblast.model.GameConstants
import com.piotrgebski.stackandblast.model.GameState
import com.piotrgebski.stackandblast.model.Grid
import com.piotrgebski.stackandblast.model.GridPosition
import com.piotrgebski.stackandblast.model.Ids
import com.piotrgebski.stackandblast.model.Piece
import com.piotrgebski.stackandblast.model.PowerUpType
import com.piotrgebski.stackandblast.model.copyGrid
import com.piotrgebski.stackandblast.model.emptyGrid
import kotlinx.serialization.Serializable

/** What a move did, for the UI to animate. */
class PlacementResult(
    val success: Boolean,
    val blastEvents: List<BlastEvent> = emptyList(),
    /** The board with the piece placed but nothing blasted yet; `null` if nothing blasted. */
    val preBlastGrid: Grid? = null,
    val gameOver: Boolean = false,
    /** Boosters this move earned by filling the meter. */
    val earnedBoosters: List<BoosterType> = emptyList(),
) {
    /** Blasts of matching groups; a power-up's own effect isn't one. */
    val comboCount: Int get() = blastEvents.count { it.powerUpSource == null }

    companion object {
        val failed = PlacementResult(success = false)
    }
}

/** What a bomb cleared. */
class BombResult(
    val success: Boolean,
    val clearedPositions: List<GridPosition> = emptyList(),
    val clearedBlockIds: List<Long> = emptyList(),
    /** Whether play goes on afterwards. */
    val gameResumed: Boolean = false,
)

/**
 * The rules of the game: board, tray, score, blasts, boosters, undo and saving.
 *
 * A port of `GameEngine.swift`, which is the reference. It knows nothing about Android, time or
 * drawing. [grid] and [tray] must not be changed from outside. Not thread-safe.
 */
class GameEngine {
    /** Cells per side of the game in progress. Fixed when a game starts, whatever Settings say later. */
    var gridSize = GameConstants.DEFAULT_GRID_SIZE
        private set
    var grid: Grid = emptyGrid(gridSize)
        private set
    var tray: List<Piece> = emptyList()
        private set
    var score = 0
        private set

    /** Most blasts set off by a single move. */
    var maxCombo = 0
        private set
    var totalBlasts = 0
        private set
    var piecesPlaced = 0
        private set
    var state = GameState.MENU
        private set

    /** Whether the one continue of this game was used. */
    var hasContinued = false
        private set
    var inventory = BoosterInventory.disabled
        private set

    /** A hand-made position (tutorial or test): an empty tray isn't refilled and never ends the game. */
    var isScenario = false
        private set
    private var isDaily = false
    private var fixedGoal: Int? = null
    private val generator = PieceGenerator()

    /** Everything a move can change, for undo. Boards are never changed in place, so sharing is safe. */
    private class Snapshot(
        val grid: Grid, val tray: List<Piece>, val score: Int, val maxCombo: Int,
        val totalBlasts: Int, val piecesPlaced: Int, val inventory: BoosterInventory,
    )

    private var undoSnapshot: Snapshot? = null

    // region Starting

    /** Start a game with random pieces on a board of [gridSize] cells per side. */
    fun startNewGame(gridSize: Int) {
        generator.clearSeed()
        reset(gridSize)
        inventory = BoosterInventory.standard
        dealTray()
        state = GameState.PLAYING
    }

    /** Start the Daily Challenge of [dayKey] ("yyyy-MM-dd"): fixed pieces, 9×9, no boosters. */
    fun startDailyChallenge(dayKey: String = DailyChallengeDate.key()) {
        generator.setSeed(PieceGenerator.seedForKey(dayKey))
        reset(GameConstants.FIXED_GRID_SIZE)
        isDaily = true
        dealTray()
        state = GameState.PLAYING
    }

    /**
     * Load a hand-made position for a lesson or a test.
     *
     * @param minGroupSize fixed blast goal, or `null` for the normal goal that rises with the score
     */
    fun startScenario(
        grid: Grid, tray: List<Piece>, minGroupSize: Int?, score: Int = 0,
        inventory: BoosterInventory = BoosterInventory.disabled,
    ) {
        require(grid.all { it.size == grid.size }) { "Scenario grid must be square" }
        generator.clearSeed()
        reset(grid.size)
        this.grid = grid
        this.tray = tray
        this.score = score
        this.inventory = inventory
        isScenario = true
        fixedGoal = minGroupSize
        state = GameState.PLAYING
    }

    private fun reset(size: Int) {
        gridSize = size
        grid = emptyGrid(size)
        tray = emptyList()
        score = 0
        maxCombo = 0
        totalBlasts = 0
        piecesPlaced = 0
        hasContinued = false
        isScenario = false
        isDaily = false
        inventory = BoosterInventory.disabled
        fixedGoal = null
        undoSnapshot = null
    }

    // endregion
    // region Moves

    /** Drop [piece] with its first cell at [origin]. */
    fun placePiece(piece: Piece, origin: GridPosition): PlacementResult {
        if (state != GameState.PLAYING) return PlacementResult.failed
        piece.powerUp?.let { return activatePowerUp(it, piece, origin) }
        val cells = piece.absolutePositions(origin)
        if (cells.any { !isFree(it) }) return PlacementResult.failed
        saveUndoSnapshot()

        // The goal the player saw when dropping the piece is the one that counts. Read it before
        // adding points, which could cross a 500-point step and raise it for this very move.
        val goal = currentMinGroupSize
        val board = grid.copyGrid()
        for (cell in cells) board[cell.row][cell.col] = Block(piece.color, cell)
        val preBlastGrid = board.copyGrid()
        score += piece.cellCount * GameConstants.POINTS_PER_CELL
        piecesPlaced += 1
        tray = tray.filter { it.id != piece.id }
        return finishMove(board, preBlastGrid, goal, powerUpEvent = null)
    }

    private fun activatePowerUp(type: PowerUpType, piece: Piece, origin: GridPosition): PlacementResult {
        if (!origin.isValid(gridSize)) return PlacementResult.failed
        saveUndoSnapshot()
        val goal = currentMinGroupSize
        piecesPlaced += 1
        tray = tray.filter { it.id != piece.id }

        val blocks = grid.flatMap { row -> row.filterNotNull() }
        var color = BlockColor.CORAL
        val hit: List<Block> = when (type) {
            PowerUpType.COLOR_BOMB -> {
                val counts = blocks.groupingBy { it.color }.eachCount()
                // A tie goes to the first colour in the list, so everyone's Daily plays out alike.
                // On an empty board the piece is used up without any effect.
                val target = BlockColor.entries.filter { it in counts }.maxByOrNull { counts.getValue(it) }
                    ?: return PlacementResult(success = true, gameOver = finishTurn())
                color = target
                blocks.filter { it.color == target }
            }
            PowerUpType.ROW_BLAST -> blocks.filter { it.position.row == origin.row }
            PowerUpType.COLUMN_BLAST -> blocks.filter { it.position.col == origin.col }
        }
        val preBlastGrid = grid
        val board = grid.copyGrid()
        for (block in hit) board[block.position.row][block.position.col] = null
        val points = hit.size * GameConstants.BASE_BLAST_SCORE
        score += points
        val event = if (hit.isEmpty()) null else {
            totalBlasts += 1
            BlastEvent(hit.map { it.position }, hit.map { it.id }, color, 0, emptyList(), type, origin, points)
        }
        return finishMove(board, preBlastGrid, goal, event)
    }

    /** Resolve blasts on [board], score them, make it the current board and check for game over. */
    private fun finishMove(board: Grid, preBlastGrid: Grid, goal: Int, powerUpEvent: BlastEvent?): PlacementResult {
        val blasts = simulateBlasts(board, goal)
        grid = board
        score += blasts.sumOf { it.points }
        totalBlasts += blasts.size
        maxCombo = maxOf(maxCombo, blasts.size)
        // One charge per blast, two for each link of a chain
        val (charged, earned) = inventory.addCharge(blasts.sumOf { chargeFor(it) })
        inventory = charged
        val events = listOfNotNull(powerUpEvent) + blasts
        return PlacementResult(true, events, preBlastGrid.takeIf { events.isNotEmpty() }, finishTurn(), earned)
    }

    private fun chargeFor(event: BlastEvent): Int = if (event.cascadeLevel > 0) 2 else 1

    /** Refill an empty tray. Returns whether the game is over. */
    private fun finishTurn(): Boolean {
        if (tray.isEmpty()) {
            if (isScenario) return false // whoever set it up decides what comes next
            dealTray()
        }
        if (canPlaceAnyPiece()) return false
        state = GameState.GAME_OVER
        return true
    }

    /**
     * The blasts [board] produces, changing it. Real moves and the drop preview share this, so the
     * preview can never promise something else.
     */
    private fun simulateBlasts(board: Grid, minGroupSize: Int): List<BlastEvent> {
        val all = mutableListOf<BlastEvent>()
        var pushedIds: Set<Long>? = null // the first step considers every group
        for (level in 0 until GameConstants.MAX_CASCADE_DEPTH) {
            val goal = if (level == 0) minGroupSize else minOf(minGroupSize, GameConstants.CHAIN_MIN_GROUP_SIZE)
            val events = BlastResolver.resolve(board, level, goal, pushedIds)
            if (events.isEmpty()) break
            events.mapTo(all) { it.copy(points = blastScore(it.groupSize, level)) }
            pushedIds = events.flatMap { it.pushedBlocks }.filter { it.to != null }.mapTo(HashSet()) { it.blockId }
        }
        return all
    }

    private fun blastScore(groupSize: Int, level: Int): Int =
        (groupSize * GameConstants.BASE_BLAST_SCORE + GameConstants.groupBonus(groupSize, gridSize)) shl level

    // endregion
    // region Pause and end

    fun pause() {
        if (state == GameState.PLAYING) state = GameState.PAUSED
    }

    fun resume() {
        if (state == GameState.PAUSED) state = GameState.PLAYING
    }

    /** End the game now: the clock ran out. That can't be undone. */
    fun endGame() {
        state = GameState.GAME_OVER
        undoSnapshot = null
    }

    // endregion
    // region Boosters

    /**
     * Swap the tray for new pieces. Returns `false` if there is no shuffle. Only on a completely
     * full board can the new pieces all fail to fit; then the game ends instead of getting stuck.
     */
    fun shuffleTray(): Boolean {
        if (state != GameState.PLAYING) return false
        inventory = inventory.use(BoosterType.SHUFFLE) ?: return false
        dealTray()
        undoSnapshot = null
        if (!canPlaceAnyPiece()) state = GameState.GAME_OVER
        return true
    }

    /** Whether the last move can be taken back, also right after it ended the game. */
    val canUndo: Boolean
        get() = undoSnapshot != null && inventory.count(BoosterType.UNDO) > 0 &&
            (state == GameState.PLAYING || state == GameState.GAME_OVER)

    /** Take back the last move. Only one move can be undone. */
    fun undoLastMove(): Boolean {
        val snapshot = undoSnapshot
        if (!canUndo || snapshot == null) return false
        // Charge earned by the undone move goes too, or blast + undo would farm boosters
        inventory = snapshot.inventory.use(BoosterType.UNDO) ?: snapshot.inventory
        grid = snapshot.grid
        tray = snapshot.tray
        score = snapshot.score
        maxCombo = snapshot.maxCombo
        totalBlasts = snapshot.totalBlasts
        piecesPlaced = snapshot.piecesPlaced
        undoSnapshot = null
        state = GameState.PLAYING
        return true
    }

    private fun saveUndoSnapshot() {
        undoSnapshot = Snapshot(grid, tray, score, maxCombo, totalBlasts, piecesPlaced, inventory)
    }

    /** Drop an earned bomb during play. On an empty area nothing happens and it isn't used up. */
    fun useEarnedBomb(center: GridPosition): BombResult {
        val used = inventory.use(BoosterType.BOMB)
        if (state != GameState.PLAYING || used == null) return BombResult(false, gameResumed = true)
        val hit = clearBombArea(center)
        if (hit.isEmpty()) return BombResult(false, gameResumed = true)
        inventory = used
        undoSnapshot = null
        return BombResult(true, hit.map { it.position }, hit.map { it.id }, gameResumed = true)
    }

    /** The continue after a game over, once per game. It must always save the game: the player watched an ad. */
    fun useBomb(center: GridPosition): BombResult {
        if (state != GameState.GAME_OVER || hasContinued) return BombResult(false)
        val hit = clearBombArea(center)
        hasContinued = true
        undoSnapshot = null
        if (!isScenario && (tray.isEmpty() || !canPlaceAnyPiece())) dealTray()
        val canResume = canPlaceAnyPiece()
        if (canResume) state = GameState.PLAYING
        return BombResult(true, hit.map { it.position }, hit.map { it.id }, canResume)
    }

    private fun clearBombArea(center: GridPosition): List<Block> {
        val area = bombArea(center, gridSize)
        val hit = area.mapNotNull { grid[it.row][it.col] }
        if (hit.isNotEmpty()) {
            grid = grid.copyGrid().also { board -> area.forEach { board[it.row][it.col] = null } }
        }
        return hit
    }

    // endregion
    // region Questions

    /** Blocks a group needs to blast right now. */
    val currentMinGroupSize: Int
        get() = fixedGoal ?: minOf(
            GameConstants.initialMinGroupSize(gridSize) + score / GameConstants.GROUP_SIZE_INCREASE_INTERVAL,
            GameConstants.maxMinGroupSize(gridSize),
        )

    private fun isFree(cell: GridPosition) = cell.isValid(gridSize) && grid[cell.row][cell.col] == null

    /** Whether [piece] can be dropped at [origin]. Power-ups can go on any cell. */
    fun canPlace(piece: Piece, origin: GridPosition): Boolean = canPlace(piece, origin.row, origin.col)

    private fun canPlace(piece: Piece, row: Int, col: Int): Boolean {
        if (piece.isPowerUp) return row in 0 until gridSize && col in 0 until gridSize
        return piece.cells.all { cell ->
            val r = row + cell.row
            val c = col + cell.col
            r in 0 until gridSize && c in 0 until gridSize && grid[r][c] == null
        }
    }

    /** In how many ways the tray can be placed, counting up to [limit]. Few means danger. */
    fun placementOptionCount(limit: Int): Int {
        var count = 0
        for (piece in tray) {
            if (piece.isPowerUp) return limit
            for (row in 0 until gridSize) for (col in 0 until gridSize) {
                if (canPlace(piece, row, col) && ++count >= limit) return limit
            }
        }
        return count
    }

    /** The block at [position], if any. */
    fun block(position: GridPosition): Block? =
        if (position.isValid(gridSize)) grid[position.row][position.col] else null

    /** The group [piece] would be part of at [origin], its own cells included. Empty if it can't go there. */
    fun projectedGroup(piece: Piece, origin: GridPosition): List<GridPosition> {
        if (piece.isPowerUp || !canPlace(piece, origin)) return emptyList()
        val group = piece.absolutePositions(origin).toMutableList()
        val visited = group.toHashSet()
        var next = 0
        while (next < group.size) {
            val (row, col) = group[next++]
            for (neighbour in listOf(
                GridPosition(row - 1, col), GridPosition(row + 1, col),
                GridPosition(row, col - 1), GridPosition(row, col + 1),
            )) {
                if (block(neighbour)?.color == piece.color && visited.add(neighbour)) group += neighbour
            }
        }
        return group
    }

    /** What dropping [piece] at [origin] would set off, chains included. */
    fun previewBlasts(piece: Piece, origin: GridPosition): List<BlastEvent> {
        if (piece.isPowerUp || !canPlace(piece, origin)) return emptyList()
        val board = grid.copyGrid()
        for (cell in piece.absolutePositions(origin)) board[cell.row][cell.col] = Block(piece.color, cell)
        return simulateBlasts(board, currentMinGroupSize)
    }

    private fun canPlaceAnyPiece() = tray.any(::fitsSomewhere)

    private fun fitsSomewhere(piece: Piece): Boolean {
        for (row in 0 until gridSize) for (col in 0 until gridSize) if (canPlace(piece, row, col)) return true
        return false
    }

    private fun dealTray() {
        tray = if (isDaily) generator.generateTray() else generator.generateTray(::fitsSomewhere)
    }

    // endregion
    // region Saving

    /** A game in progress, ready to be written to disk. */
    @Serializable
    data class SavedState(
        val gridSize: Int, val blocks: List<Block>, val tray: List<Piece>, val score: Int, val maxCombo: Int,
        val totalBlasts: Int, val piecesPlaced: Int, val hasContinued: Boolean, val isDaily: Boolean,
        val inventory: BoosterInventory, val generator: PieceGenerator.State,
    )

    /** The running game, or `null` if there is nothing to continue. */
    val savedState: SavedState?
        get() {
            if (isScenario || (state != GameState.PLAYING && state != GameState.PAUSED)) return null
            return SavedState(
                gridSize, grid.flatMap { it.filterNotNull() }, tray, score, maxCombo, totalBlasts,
                piecesPlaced, hasContinued, isDaily, inventory, generator.state,
            )
        }

    /** Continue a saved game. Returns `false`, changing nothing, if the save makes no sense. */
    fun restore(saved: SavedState): Boolean {
        if (saved.gridSize !in GameConstants.gridSizes || saved.tray.isEmpty() ||
            saved.tray.any { it.cells.isEmpty() } || saved.blocks.any { !it.position.isValid(saved.gridSize) }
        ) return false
        reset(saved.gridSize)
        // New IDs: the saved ones could clash with IDs already handed out since the app started
        for (block in saved.blocks) grid[block.position.row][block.position.col] = block.copy(id = Ids.next())
        tray = saved.tray.map { it.copy(id = Ids.next()) }
        score = saved.score
        maxCombo = saved.maxCombo
        totalBlasts = saved.totalBlasts
        piecesPlaced = saved.piecesPlaced
        hasContinued = saved.hasContinued
        isDaily = saved.isDaily
        inventory = saved.inventory
        generator.state = saved.generator
        state = GameState.PLAYING
        return true
    }

    // endregion

    companion object {
        /** The up to 6×6 cells a bomb at [center] clears, cut off at the edges of the board. */
        fun bombArea(center: GridPosition, gridSize: Int): List<GridPosition> = buildList {
            for (row in maxOf(center.row - 2, 0)..minOf(center.row + 3, gridSize - 1)) {
                for (col in maxOf(center.col - 2, 0)..minOf(center.col + 3, gridSize - 1)) add(GridPosition(row, col))
            }
        }
    }
}
