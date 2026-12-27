import Foundation
import Observation

/// Result of placing a piece — contains everything the view layer needs for animation.
struct PlacementResult {
    /// Whether placement was successful.
    let success: Bool
    /// Blast events in cascade order (empty if no groups cleared).
    let blastEvents: [BlastEvent]
    /// Grid snapshot BEFORE blasts resolved (for animation diffing). Nil if no blasts.
    let preBlastGrid: [[Block?]]?
    /// Whether the game ended after this placement.
    let gameOver: Bool
    /// Boosters this move earned (the charge meter filled up).
    var earnedBoosters: [BoosterType] = []

    /// Convenience for failed placements.
    static let failed = PlacementResult(success: false, blastEvents: [], preBlastGrid: nil, gameOver: false)
}

/// Result of using the bomb continue mechanic.
struct BombResult {
    let success: Bool
    let clearedPositions: [GridPosition]
    let clearedBlockIDs: [UUID]
    /// Whether the game can resume (at least one piece can be placed after clearing).
    let gameResumed: Bool
}

/// Core game logic: owns the grid state, handles placement, scoring, and blast resolution.
/// This is the "single source of truth" for the game — views observe it via GameViewModel.
@Observable
final class GameEngine {

    // MARK: - State

    /// The grid (`GameConstants.gridSize` × `GameConstants.gridSize`). `nil` means the cell is empty.
    private(set) var grid: [[Block?]] = Array(
        repeating: Array(repeating: nil, count: GameConstants.gridSize),
        count: GameConstants.gridSize
    )

    /// Current set of pieces available in the tray (up to 3).
    private(set) var tray: [Piece] = []

    /// Current score.
    private(set) var score: Int = 0

    /// Highest combo reached in the current game (total blasts from a single placement).
    private(set) var maxCombo: Int = 0

    /// Total number of blasts triggered in the current game.
    private(set) var totalBlasts: Int = 0

    /// Total pieces placed.
    private(set) var piecesPlaced: Int = 0

    /// Current game state.
    private(set) var state: GameState = .menu

    /// Whether the bomb continue has been used this game (max 1 per game).
    private(set) var hasContinued: Bool = false

    /// The player's free boosters (bomb, shuffle, undo) and the meter that earns more.
    private(set) var inventory = PowerUpInventory.disabled

    /// Whether this is a hand-made scenario (tutorial lesson): when the tray is used
    /// up it is not refilled — the engine waits for the next scenario instead.
    private(set) var isScenario: Bool = false

    /// Whether this is the Daily Challenge (fixed pieces, no boosters).
    private var isDaily = false

    /// Fixed blast goal for scenarios (`nil` = normal score-based goal).
    private var minGroupSizeOverride: Int?

    /// Everything a move can change, captured just before it (single-level undo).
    private struct Snapshot {
        let grid: [[Block?]]
        let tray: [Piece]
        let score: Int
        let maxCombo: Int
        let totalBlasts: Int
        let piecesPlaced: Int
        let inventory: PowerUpInventory
    }

    /// The state before the last piece was placed. Anything else that changes the
    /// board or score (bombs, shuffle, the clock running out) clears it.
    private var undoSnapshot: Snapshot?

    // MARK: - Dependencies

    let pieceGenerator = PieceGenerator()
    private let blastResolver = BlastResolver()

    // MARK: - Public API

    /// Start a new game: reset grid, score, and deal the first tray.
    /// - Parameter gridSize: the board for this whole game; by default the one from Settings.
    func startNewGame(gridSize: Int = SettingsManager.shared.gridSize) {
        GameConstants.useGridSize(gridSize)
        pieceGenerator.clearSeed()
        resetBoard()
        inventory = .standard
        dealTray()
        state = .playing
    }

    /// Start a Daily Challenge game with deterministic pieces based on today's date.
    /// - Parameter dayKey: the day to play ("yyyy-MM-dd"), normally today.
    func startDailyChallenge(dayKey: String = DailyChallengeDate.key()) {
        // Everyone plays the daily on the same board size, whatever their setting
        GameConstants.useGridSize(GameConstants.dailyChallengeGridSize)
        pieceGenerator.setSeed(PieceGenerator.seedForKey(dayKey))
        resetBoard()
        isDaily = true
        dealTray()
        state = .playing
    }

    /// Load a hand-made board, e.g. for a tutorial lesson or a unit test.
    ///
    /// - Parameters:
    ///   - scenarioGrid: a square grid; each block's `position` must match its cell
    ///     (`BoardSketch` takes care of that).
    ///   - scenarioTray: the exact pieces to offer. When they're used up the tray is
    ///     NOT refilled and the game doesn't end — the caller decides what's next.
    ///   - minGroupSize: fixed blast goal, or `nil` for the normal score-based goal.
    ///   - score: starting score (lets tests check score-dependent rules).
    func startScenario(grid scenarioGrid: [[Block?]], tray scenarioTray: [Piece], minGroupSize: Int?, score startingScore: Int = 0,
                       inventory startingInventory: PowerUpInventory = .disabled) {
        precondition(scenarioGrid.allSatisfy { $0.count == scenarioGrid.count }, "Scenario grid must be square")
        GameConstants.useGridSize(scenarioGrid.count)
        pieceGenerator.clearSeed()
        resetBoard()
        grid = scenarioGrid
        tray = scenarioTray
        score = startingScore
        isScenario = true
        inventory = startingInventory
        minGroupSizeOverride = minGroupSize
        state = .playing
    }

    /// Attempt to place a piece at the given grid origin.
    /// Returns a `PlacementResult` with blast events and grid snapshot for animation.
    @discardableResult
    func placePiece(_ piece: Piece, at origin: GridPosition) -> PlacementResult {
        guard state == .playing else { return .failed }

        // Power-up pieces trigger their effect immediately instead of placing blocks
        if let powerUp = piece.powerUp {
            return activatePowerUp(powerUp, piece: piece, at: origin)
        }

        let positions = piece.absolutePositions(at: origin)

        // Validate: all positions must be in-bounds and empty
        guard positions.allSatisfy({ $0.isValid && grid[$0.row][$0.col] == nil }) else {
            return .failed
        }

        saveUndoSnapshot()

        // The goal the player saw when dropping the piece is the one that applies.
        // (Read it BEFORE adding placement points — those could cross a 500-point
        // step and silently raise the goal for this very move.)
        let blastGoal = currentMinGroupSize

        // Place blocks on the grid
        for pos in positions {
            grid[pos.row][pos.col] = Block(color: piece.color, position: pos)
        }

        score += piece.cellCount * GameConstants.pointsPerCell
        piecesPlaced += 1

        // Remove the placed piece from the tray
        tray.removeAll { $0.id == piece.id }

        // Snapshot the grid BEFORE blast resolution (for animation diffing)
        let preBlastGrid = grid

        // Find color groups and resolve blasts (including cascades)
        let blastEvents = resolveBlasts(minGroupSize: blastGoal)

        // Track combo as total blast events from this single placement
        if !blastEvents.isEmpty {
            maxCombo = max(maxCombo, blastEvents.count)
        }

        let earned = inventory.addCharge(Self.charge(for: blastEvents))
        let isGameOver = finishTurn()

        return PlacementResult(
            success: true,
            blastEvents: blastEvents,
            preBlastGrid: blastEvents.isEmpty ? nil : preBlastGrid,
            gameOver: isGameOver,
            earnedBoosters: earned
        )
    }

    /// Pause the game.
    func pause() {
        guard state == .playing else { return }
        state = .paused
    }

    /// Resume from pause.
    func resume() {
        guard state == .paused else { return }
        state = .playing
    }

    /// Force end the game (e.g. timer ran out in Blast Rush mode).
    func endGame() {
        state = .gameOver
        undoSnapshot = nil // time's up — no taking moves back
    }

    /// Use a shuffle: swap the tray for new pieces. Returns false if there is none left.
    ///
    /// The new tray always has a piece that fits (see `dealTray`); on a completely full
    /// board nothing can, and then the game ends instead of leaving the player stuck.
    @discardableResult
    func shuffleTray() -> Bool {
        guard state == .playing, inventory.use(.shuffle) else { return false }
        dealTray()
        undoSnapshot = nil
        if !canPlaceAnyPiece() { state = .gameOver }
        return true
    }

    // MARK: - Save & Resume

    /// A game in progress, ready to be written to disk.
    struct SavedState: Codable {
        fileprivate let grid: [[Block?]]
        fileprivate let tray: [Piece]
        let score: Int
        fileprivate let maxCombo: Int
        fileprivate let totalBlasts: Int
        fileprivate let piecesPlaced: Int
        fileprivate let hasContinued: Bool
        fileprivate let isDaily: Bool
        fileprivate let inventory: PowerUpInventory
        fileprivate let generator: PieceGenerator.State
        var gridSize: Int { grid.count }
    }

    /// The running game, or `nil` if there is nothing to continue.
    var savedState: SavedState? {
        guard state == .playing || state == .paused, !isScenario else { return nil }
        return SavedState(grid: grid, tray: tray, score: score, maxCombo: maxCombo, totalBlasts: totalBlasts,
                          piecesPlaced: piecesPlaced, hasContinued: hasContinued, isDaily: isDaily,
                          inventory: inventory, generator: pieceGenerator.state)
    }

    /// Continue a saved game. Returns false (and changes nothing) if the save is unusable,
    /// e.g. a damaged file.
    @discardableResult
    func restore(_ saved: SavedState) -> Bool {
        guard [8, 9, 10, 12].contains(saved.gridSize), !saved.tray.isEmpty,
              saved.grid.allSatisfy({ $0.count == saved.gridSize }) else { return false }
        GameConstants.useGridSize(saved.gridSize)
        resetBoard()
        grid = saved.grid
        tray = saved.tray
        score = saved.score
        maxCombo = saved.maxCombo
        totalBlasts = saved.totalBlasts
        piecesPlaced = saved.piecesPlaced
        hasContinued = saved.hasContinued
        isDaily = saved.isDaily
        inventory = saved.inventory
        pieceGenerator.state = saved.generator
        state = .playing
        return true
    }

    // MARK: - Undo

    /// Whether the last move can be taken back — during play, or right after that
    /// move ended the game.
    var canUndo: Bool {
        undoSnapshot != nil && inventory.count(of: .undo) > 0
            && (state == .playing || state == .gameOver)
    }

    /// Take back the last placed piece: board, tray, score and counters return to how
    /// they were before it, and play continues. Only one move can be undone.
    @discardableResult
    func undoLastMove() -> Bool {
        guard canUndo, let snapshot = undoSnapshot else { return false }
        // Charge earned by the undone move goes too (or blasting and undoing over and over
        // would farm boosters), and the undo itself is used up
        inventory = snapshot.inventory
        _ = inventory.use(.undo)
        grid = snapshot.grid
        tray = snapshot.tray
        score = snapshot.score
        maxCombo = snapshot.maxCombo
        totalBlasts = snapshot.totalBlasts
        piecesPlaced = snapshot.piecesPlaced
        undoSnapshot = nil
        state = .playing
        return true
    }

    private func saveUndoSnapshot() {
        undoSnapshot = Snapshot(grid: grid, tray: tray, score: score, maxCombo: maxCombo,
                                totalBlasts: totalBlasts, piecesPlaced: piecesPlaced,
                                inventory: inventory)
    }

    /// Use an earned bomb to clear a 6×6 area during play. A bomb on an empty area does
    /// nothing and isn't used up.
    func useEarnedBomb(at center: GridPosition) -> BombResult {
        guard state == .playing, inventory.count(of: .bomb) > 0 else {
            return BombResult(success: false, clearedPositions: [], clearedBlockIDs: [], gameResumed: true)
        }

        let cleared = clearBombArea(around: center)
        guard !cleared.positions.isEmpty else {
            return BombResult(success: false, clearedPositions: [], clearedBlockIDs: [], gameResumed: true)
        }
        _ = inventory.use(.bomb)
        undoSnapshot = nil

        return BombResult(
            success: true,
            clearedPositions: cleared.positions,
            clearedBlockIDs: cleared.blockIDs,
            gameResumed: true
        )
    }

    /// Use the bomb to clear a 6×6 area centered on `center`. Limited to 1 per game.
    /// Does not trigger blast cascades — simply removes blocks in the area.
    func useBomb(at center: GridPosition) -> BombResult {
        guard state == .gameOver, !hasContinued else {
            return BombResult(success: false, clearedPositions: [], clearedBlockIDs: [], gameResumed: false)
        }

        let cleared = clearBombArea(around: center)
        hasContinued = true
        undoSnapshot = nil

        // Refill tray if empty
        if tray.isEmpty && !isScenario {
            dealTray()
        }

        // The player watched an ad for this, so it must always save the game: if the
        // remaining pieces still don't fit anywhere, deal new ones
        if !canPlaceAnyPiece() && !isScenario { dealTray() }
        let canResume = canPlaceAnyPiece()
        if canResume {
            state = .playing
        }

        return BombResult(
            success: true,
            clearedPositions: cleared.positions,
            clearedBlockIDs: cleared.blockIDs,
            gameResumed: canResume
        )
    }

    // MARK: - Query

    /// Current minimum group size: grows by 1 every 500 points, up to a cap per grid size.
    var currentMinGroupSize: Int {
        if let fixedGoal = minGroupSizeOverride { return fixedGoal }
        let increases = score / GameConstants.groupSizeIncreaseInterval
        return min(GameConstants.initialMinGroupSize + increases, GameConstants.maxMinGroupSize)
    }

    /// Check if a piece can be placed at a given origin.
    func canPlace(_ piece: Piece, at origin: GridPosition) -> Bool {
        // Power-up pieces can be placed on any valid cell (they trigger instead of placing blocks)
        if piece.isPowerUp {
            return origin.isValid
        }
        let positions = piece.absolutePositions(at: origin)
        return positions.allSatisfy { $0.isValid && grid[$0.row][$0.col] == nil }
    }

    /// How many ways the tray's pieces can be placed right now (each piece × each
    /// origin where it fits), counting no higher than `limit`. Few options means the
    /// player is about to run out of moves. A power-up fits anywhere, so it counts as `limit`.
    func placementOptionCount(limit: Int) -> Int {
        var count = 0
        for piece in tray {
            if piece.isPowerUp { return limit }
            for row in 0..<GameConstants.gridSize {
                for col in 0..<GameConstants.gridSize where canPlace(piece, at: GridPosition(row: row, col: col)) {
                    count += 1
                    if count >= limit { return limit }
                }
            }
        }
        return count
    }

    /// The block at a given grid position, if any.
    func block(at position: GridPosition) -> Block? {
        guard position.isValid else { return nil }
        return grid[position.row][position.col]
    }

    /// The same-color group a piece would form if dropped at `origin`: the piece's own
    /// cells plus every block of its color connected to them. Empty if the piece can't
    /// go there (or is a power-up). Used to preview blasts while dragging.
    func projectedGroup(for piece: Piece, at origin: GridPosition) -> [GridPosition] {
        guard !piece.isPowerUp, canPlace(piece, at: origin) else { return [] }

        // Flood fill (depth-first) starting from the piece's cells, which are all
        // connected and all the same color, walking through matching neighbors.
        let pieceCells = piece.absolutePositions(at: origin)
        var visited = Set(pieceCells)
        var toVisit = pieceCells
        var group: [GridPosition] = []

        while let current = toVisit.popLast() {
            group.append(current)
            for (dRow, dCol) in [(-1, 0), (1, 0), (0, -1), (0, 1)] {
                let neighbor = GridPosition(row: current.row + dRow, col: current.col + dCol)
                guard neighbor.isValid,
                      !visited.contains(neighbor),
                      grid[neighbor.row][neighbor.col]?.color == piece.color else { continue }
                visited.insert(neighbor)
                toVisit.append(neighbor)
            }
        }
        return group
    }

    // MARK: - Private

    /// Clear the board and per-game counters for a new game.
    private func resetBoard() {
        grid = Array(
            repeating: Array(repeating: nil, count: GameConstants.gridSize),
            count: GameConstants.gridSize
        )
        score = 0
        maxCombo = 0
        totalBlasts = 0
        piecesPlaced = 0
        hasContinued = false
        isScenario = false
        isDaily = false
        inventory = .disabled
        minGroupSizeOverride = nil
        undoSnapshot = nil
    }

    /// End-of-move bookkeeping: refill an empty tray and detect game over.
    /// Returns whether the game is over.
    private func finishTurn() -> Bool {
        if tray.isEmpty {
            // A scenario waits for its owner to hand out the next pieces
            if isScenario { return false }
            dealTray()
        }

        if !canPlaceAnyPiece() {
            state = .gameOver
            return true
        }
        return false
    }

    /// Remove every block in the 6×6 bomb area: center −2…+3 rows and columns
    /// (clamped to the grid). Returns what was cleared, for animation.
    private func clearBombArea(around center: GridPosition) -> (positions: [GridPosition], blockIDs: [UUID]) {
        let minRow = max(center.row - 2, 0)
        let maxRow = min(center.row + 3, GameConstants.gridSize - 1)
        let minCol = max(center.col - 2, 0)
        let maxCol = min(center.col + 3, GameConstants.gridSize - 1)

        var clearedPositions: [GridPosition] = []
        var clearedBlockIDs: [UUID] = []

        for row in minRow...maxRow {
            for col in minCol...maxCol {
                if let block = grid[row][col] {
                    clearedPositions.append(GridPosition(row: row, col: col))
                    clearedBlockIDs.append(block.id)
                    grid[row][col] = nil
                }
            }
        }
        return (clearedPositions, clearedBlockIDs)
    }

    /// Resolve all blast chains until no more color groups qualify, and score them.
    /// Returns all blast events in cascade order for animation.
    private func resolveBlasts(minGroupSize: Int) -> [BlastEvent] {
        let events = simulateBlasts(on: &grid, minGroupSize: minGroupSize)
        score += events.reduce(0) { $0 + $1.points }
        totalBlasts += events.count
        return events
    }

    /// The blasts a board would produce, without touching the game's score — shared by real
    /// moves and the drop preview, so the preview can never promise something else.
    private func simulateBlasts(on board: inout [[Block?]], minGroupSize: Int) -> [BlastEvent] {
        var allEvents: [BlastEvent] = []
        // Level 0 considers every group; chains only those a pushed block belongs to
        var pushedIDs: Set<UUID>?

        for level in 0..<GameConstants.maxCascadeDepth {
            let goal = level == 0 ? minGroupSize : min(minGroupSize, GameConstants.chainMinGroupSize)
            var events = blastResolver.resolve(grid: &board, cascadeLevel: level,
                                               minGroupSize: goal, touching: pushedIDs)
            if events.isEmpty { break }
            for index in events.indices {
                events[index].points = calculateBlastScore(event: events[index], cascadeLevel: level)
            }
            pushedIDs = Set(events.flatMap(\.pushedBlocks).filter { $0.to != nil }.map(\.blockID))
            allEvents.append(contentsOf: events)
        }
        return allEvents
    }

    /// What dropping a piece would set off, chains included. Empty if it can't go there,
    /// wouldn't blast, or is a power-up. Used to preview pushes and chains while dragging.
    func previewBlasts(for piece: Piece, at origin: GridPosition) -> [BlastEvent] {
        guard !piece.isPowerUp, canPlace(piece, at: origin) else { return [] }
        var board = grid
        for pos in piece.absolutePositions(at: origin) {
            board[pos.row][pos.col] = Block(color: piece.color, position: pos)
        }
        return simulateBlasts(on: &board, minGroupSize: currentMinGroupSize)
    }

    /// Booster charge a move earns: 1 per blast, 2 per chain-reaction blast.
    private static func charge(for events: [BlastEvent]) -> Int {
        events.filter { $0.powerUpSource == nil }.reduce(0) { $0 + ($1.cascadeLevel > 0 ? 2 : 1) }
    }

    /// Fill the tray. Outside the Daily Challenge at least one piece always fits.
    private func dealTray() {
        tray = isDaily
            ? pieceGenerator.generateTray()
            : pieceGenerator.generateTray(where: { piece in self.fitsSomewhere(piece) })
    }

    private func fitsSomewhere(_ piece: Piece) -> Bool {
        for row in 0..<GameConstants.gridSize {
            for col in 0..<GameConstants.gridSize where canPlace(piece, at: GridPosition(row: row, col: col)) {
                return true
            }
        }
        return false
    }

    /// Calculate score for a blast event: per-cell base + size bonus, scaled by cascade level.
    private func calculateBlastScore(event: BlastEvent, cascadeLevel: Int) -> Int {
        let cellScore = event.groupSize * GameConstants.baseBlastScore
        let sizeBonus = GameConstants.groupBonusThresholds
            .last(where: { event.groupSize >= $0.size })?.bonus ?? 0
        let cascadeMultiplier = 1 << cascadeLevel // 1, 2, 4, 8...
        return (cellScore + sizeBonus) * cascadeMultiplier
    }

    /// Check if any piece in the tray can be placed somewhere on the grid.
    private func canPlaceAnyPiece() -> Bool {
        tray.contains(where: fitsSomewhere)
    }

    // MARK: - Power-Ups

    /// Activate a power-up piece at the given grid position.
    /// Triggers the effect immediately and returns a PlacementResult for animation.
    private func activatePowerUp(_ type: PowerUpType, piece: Piece, at origin: GridPosition) -> PlacementResult {
        // Power-up pieces only need the origin cell to be valid
        guard origin.isValid else { return .failed }

        saveUndoSnapshot()

        // Lock in the goal before scoring (see placePiece)
        let blastGoal = currentMinGroupSize

        piecesPlaced += 1

        // Remove the power-up piece from the tray
        tray.removeAll { $0.id == piece.id }

        // Snapshot the grid BEFORE power-up effect (for animation diffing)
        let preBlastGrid = grid

        // Apply the power-up effect
        var clearedPositions: [GridPosition] = []
        var clearedBlockIDs: [UUID] = []
        var effectColor: BlockColor = .coral

        switch type {
        case .colorBomb:
            // Find the most common color on the grid and clear all blocks of that color
            var colorCounts: [BlockColor: Int] = [:]
            for row in 0..<GameConstants.gridSize {
                for col in 0..<GameConstants.gridSize {
                    if let block = grid[row][col] {
                        colorCounts[block.color, default: 0] += 1
                    }
                }
            }
            // A tie goes to the first color in the list. (Taking whichever the dictionary
            // returned first was random, so the same Daily Challenge move could clear
            // different colors on different phones.)
            let highestCount = colorCounts.values.max() ?? 0
            guard highestCount > 0,
                  let targetColor = BlockColor.allCases.first(where: { colorCounts[$0] == highestCount }) else {
                // No blocks on the grid — still consume the piece
                return PlacementResult(success: true, blastEvents: [], preBlastGrid: nil, gameOver: finishTurn())
            }
            effectColor = targetColor
            for row in 0..<GameConstants.gridSize {
                for col in 0..<GameConstants.gridSize {
                    if let block = grid[row][col], block.color == targetColor {
                        clearedPositions.append(GridPosition(row: row, col: col))
                        clearedBlockIDs.append(block.id)
                        grid[row][col] = nil
                    }
                }
            }

        case .rowBlast:
            for col in 0..<GameConstants.gridSize {
                if let block = grid[origin.row][col] {
                    clearedPositions.append(GridPosition(row: origin.row, col: col))
                    clearedBlockIDs.append(block.id)
                    grid[origin.row][col] = nil
                }
            }

        case .columnBlast:
            for row in 0..<GameConstants.gridSize {
                if let block = grid[row][origin.col] {
                    clearedPositions.append(GridPosition(row: row, col: origin.col))
                    clearedBlockIDs.append(block.id)
                    grid[row][origin.col] = nil
                }
            }
        }

        // Score the power-up clear
        let clearScore = clearedPositions.count * GameConstants.baseBlastScore
        score += clearScore
        if !clearedPositions.isEmpty { totalBlasts += 1 }

        var allEvents: [BlastEvent] = []

        if !clearedPositions.isEmpty {
            allEvents.append(BlastEvent(
                clearedPositions: clearedPositions,
                clearedBlockIDs: clearedBlockIDs,
                groupColor: effectColor,
                cascadeLevel: 0,
                pushedBlocks: [],
                powerUpSource: type,
                powerUpOrigin: origin,
                points: clearScore
            ))
        }

        // Resolve any cascading blasts caused by the power-up clear
        let cascadeEvents = resolveBlasts(minGroupSize: blastGoal)
        if !cascadeEvents.isEmpty {
            maxCombo = max(maxCombo, cascadeEvents.count)
        }
        allEvents.append(contentsOf: cascadeEvents)

        let earned = inventory.addCharge(Self.charge(for: cascadeEvents))
        let isGameOver = finishTurn()

        return PlacementResult(
            success: true,
            blastEvents: allEvents,
            preBlastGrid: allEvents.isEmpty ? nil : preBlastGrid,
            gameOver: isGameOver,
            earnedBoosters: earned
        )
    }
}
