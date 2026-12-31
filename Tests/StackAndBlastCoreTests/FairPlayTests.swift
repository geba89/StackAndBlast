import XCTest
@testable import StackAndBlastCore

/// The starting kit of boosters, fair trays, deterministic Daily, chains, and save/resume.
final class FairPlayTests: XCTestCase {

    private let engine = GameEngine()

    override func setUp() {
        super.setUp()
        SettingsManager.shared.gridSize = 9
    }

    private func load(_ rows: [String], tray: [Piece], goal: Int? = 5,
                      inventory: PowerUpInventory = .disabled) {
        engine.startScenario(grid: BoardSketch.grid(rows), tray: tray, minGroupSize: goal, inventory: inventory)
    }

    private func piece(_ template: PieceDefinitions.Template, _ color: BlockColor) -> Piece {
        Piece(cells: template.cells, color: color)
    }

    // MARK: - Boosters

    func testEveryGameStartsWithOneOfEachBooster() {
        engine.startNewGame()
        for type in BoosterType.allCases { XCTAssertEqual(engine.inventory.count(of: type), 1) }
    }

    /// Boosters used to be earned by blasting, and good players never ran out of them.
    func testNothingRefillsTheKit() {
        engine.startNewGame()
        XCTAssertTrue(engine.shuffleTray())
        while engine.state == .playing, engine.piecesPlaced < 200 { // blasts happen along the way
            guard let move = engine.tray.lazy.compactMap({ piece in
                (0..<81).map { GridPosition(row: $0 / 9, col: $0 % 9) }
                    .filter { self.engine.canPlace(piece, at: $0) }
                    .max { self.engine.projectedGroup(for: piece, at: $0).count < self.engine.projectedGroup(for: piece, at: $1).count }
                    .map { (piece, $0) }
            }).first else { break }
            engine.placePiece(move.0, at: move.1)
        }
        XCTAssertEqual(engine.inventory.count(of: .shuffle), 0)
        XCTAssertEqual(engine.inventory.count(of: .bomb), 1)
        XCTAssertEqual(engine.inventory.count(of: .undo), 1)
        XCTAssertFalse(engine.shuffleTray())
    }

    func testDailyChallengeHasNoBoosters() {
        engine.startDailyChallenge(dayKey: "2026-12-27")
        XCTAssertFalse(engine.inventory.isEnabled)
        XCTAssertFalse(engine.shuffleTray())
        XCTAssertFalse(engine.useEarnedBomb(at: GridPosition(row: 4, col: 4)).success)
    }

    func testBombOnAnEmptyAreaIsNotUsedUp() {
        load([". . .", ". . .", ". . ."], tray: [piece(PieceDefinitions.dot, .blue)], inventory: .standard)
        XCTAssertFalse(engine.useEarnedBomb(at: GridPosition(row: 1, col: 1)).success)
        XCTAssertEqual(engine.inventory.count(of: .bomb), 1)
    }

    func testUndoTakesBackABlastAndIsUsedUp() {
        load([". . . . .", ". . . . .", ". B B B .", ". . . . .", ". . . . ."],
             tray: [piece(PieceDefinitions.dominoV, .blue)], inventory: .standard)
        engine.placePiece(engine.tray[0], at: GridPosition(row: 3, col: 2))
        XCTAssertEqual(engine.totalBlasts, 1)
        XCTAssertTrue(engine.undoLastMove())
        XCTAssertEqual(engine.totalBlasts, 0)
        XCTAssertEqual(engine.inventory.count(of: .undo), 0)
        XCTAssertEqual(engine.inventory.count(of: .bomb), 1)
    }

    // MARK: - Never stuck

    /// Regression: a shuffle on a nearly full board could deal three pieces that don't fit,
    /// with the game still "playing" — the player was stuck.
    func testShuffleNeverLeavesThePlayerStuck() {
        for _ in 0..<200 {
            load(["B C Y", "C . G", "Y G P"], tray: [piece(PieceDefinitions.lineH4, .blue)], inventory: .standard)
            XCTAssertTrue(engine.shuffleTray())
            XCTAssertEqual(engine.state, .playing)
            XCTAssertGreaterThan(engine.placementOptionCount(limit: 1), 0)
        }
    }

    func testShuffleOnAFullBoardEndsTheGame() {
        // A dealt power-up can be used anywhere, so then the game goes on
        load(["B C", "C B"], tray: [piece(PieceDefinitions.dot, .blue)], inventory: .standard)
        engine.shuffleTray()
        let hasPowerUp = engine.tray.contains(where: \.isPowerUp)
        XCTAssertEqual(engine.state, hasPowerUp ? .playing : .gameOver)
    }

    // MARK: - Same Daily for everyone

    /// Regression: with a tie the Color Bomb took whichever color the dictionary listed first.
    func testColorBombTieIsAlwaysTheSameColor() {
        for _ in 0..<30 {
            load(["P P . .", "C C . .", "G G . .", ". . . ."],
                 tray: [Piece(cells: [GridPosition(row: 0, col: 0)], color: .blue, powerUp: .colorBomb)])
            let result = engine.placePiece(engine.tray[0], at: GridPosition(row: 3, col: 3))
            let expected = BlockColor.allCases.first { [.purple, .coral, .green].contains($0) }
            XCTAssertEqual(result.blastEvents.first?.groupColor, expected)
        }
    }

    /// Two players making the same moves must get the same trays, boards and scores.
    func testDailyChallengePlaysOutIdentically() {
        func play() -> (Int, [[BlockColor?]]) {
            let game = GameEngine()
            game.startDailyChallenge(dayKey: "2026-12-27")
            while game.state == .playing && game.piecesPlaced < 60 {
                guard let move = Self.firstBestMove(in: game) else { break }
                game.placePiece(move.0, at: move.1)
            }
            return (game.score, game.grid.map { $0.map { $0?.color } })
        }
        let first = play()
        for _ in 0..<5 {
            let again = play()
            XCTAssertEqual(again.0, first.0)
            XCTAssertEqual(again.1, first.1)
        }
    }

    /// The first move (tray order, then reading order) that builds the biggest group.
    private static func firstBestMove(in game: GameEngine) -> (Piece, GridPosition)? {
        var best: (Int, Piece, GridPosition)?
        for piece in game.tray {
            for row in 0..<GameConstants.gridSize {
                for col in 0..<GameConstants.gridSize {
                    let origin = GridPosition(row: row, col: col)
                    guard game.canPlace(piece, at: origin) else { continue }
                    let size = piece.isPowerUp ? 6 : game.projectedGroup(for: piece, at: origin).count
                    if best == nil || size > best!.0 { best = (size, piece, origin) }
                }
            }
        }
        return best.map { ($0.1, $0.2) }
    }

    // MARK: - Chains

    /// The goal is 10, but a pushed block that completes a chain-size group sets it off.
    func testAPushedBlockStartsAChainBelowTheGoal() {
        let size = GameConstants.chainMinGroupSize
        var rows = Array(repeating: Array(repeating: ".", count: 9), count: 9)
        for col in 0..<9 { rows[4][col] = "B" }          // 9 blues; the dropped dot makes 10
        rows[3][4] = "G"                                  // gets pushed up to row 2...
        for step in 1..<size { rows[2][4 + (step % 2 == 0 ? -step / 2 : (step + 1) / 2)] = "G" } // ...joining these
        load(rows.map { $0.joined(separator: " ") }, tray: [piece(PieceDefinitions.dot, .blue)], goal: 10)

        let dropAt = GridPosition(row: 5, col: 0)
        let preview = engine.previewBlasts(for: engine.tray[0], at: dropAt)
        let result = engine.placePiece(engine.tray[0], at: dropAt)

        XCTAssertEqual(result.blastEvents.map(\.groupColor), [.blue, .green])
        XCTAssertEqual(preview.map(\.points), result.blastEvents.map(\.points), "the preview tells the truth")
    }

    /// A chain-size group nobody touched must not go off by itself.
    func testUntouchedGroupBelowTheGoalStays() {
        var rows = Array(repeating: Array(repeating: ".", count: 9), count: 9)
        for col in 0..<9 { rows[8][col] = "B" }
        for col in 0..<9 { rows[0][col] = "G" }
        load(rows.map { $0.joined(separator: " ") }, tray: [piece(PieceDefinitions.dot, .blue)], goal: 10)
        let result = engine.placePiece(engine.tray[0], at: GridPosition(row: 7, col: 0))
        XCTAssertEqual(result.blastEvents.map(\.groupColor), [.blue])
    }

    // MARK: - Save & resume

    func testSavedGameContinuesExactly() throws {
        engine.startDailyChallenge(dayKey: "2026-12-27") // seeded, so the next trays are comparable
        for _ in 0..<4 {
            let move = try XCTUnwrap(Self.firstBestMove(in: engine))
            engine.placePiece(move.0, at: move.1)
        }
        let data = try JSONEncoder().encode(XCTUnwrap(engine.savedState))
        let restored = GameEngine()
        XCTAssertTrue(restored.restore(try JSONDecoder().decode(GameEngine.SavedState.self, from: data)))

        for game in [engine, restored] {
            for _ in 0..<8 {
                guard let move = Self.firstBestMove(in: game) else { break }
                game.placePiece(move.0, at: move.1)
            }
        }
        XCTAssertEqual(restored.score, engine.score)
        XCTAssertEqual(restored.piecesPlaced, engine.piecesPlaced)
        XCTAssertEqual(restored.grid.map { $0.map { $0?.color } }, engine.grid.map { $0.map { $0?.color } })
    }

    func testFinishedGamesAndLessonsAreNotSaved() {
        load([". .", ". ."], tray: [])
        XCTAssertNil(engine.savedState)
        engine.startNewGame()
        engine.endGame()
        XCTAssertNil(engine.savedState)
    }
}
