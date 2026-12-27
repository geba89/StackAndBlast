import XCTest
@testable import StackAndBlastCore

/// Games that continue after the app was closed, and personal bests.
final class SavedGameTests: XCTestCase {
    private var directory: URL!

    override func setUp() {
        super.setUp()
        directory = FileManager.default.temporaryDirectory.appending(path: "SavedGameTests-\(UUID().uuidString)")
    }

    override func tearDown() {
        try? FileManager.default.removeItem(at: directory)
        GameEngine().startNewGame(gridSize: 9) // the board size is shared state
        super.tearDown()
    }

    func testAGameContinuesWhereItWasLeft() throws {
        let engine = GameEngine()
        engine.startNewGame(gridSize: 10)
        let piece = try XCTUnwrap(engine.tray.first)
        let spot = try XCTUnwrap((0..<10).lazy.flatMap { row in (0..<10).lazy.map { GridPosition(row: row, col: $0) } }
            .first { engine.canPlace(piece, at: $0) })
        engine.placePiece(piece, at: spot)
        let state = try XCTUnwrap(engine.savedState)

        SavedGameStore(directory: directory).save(SavedGame(
            mode: .classic, engine: state, timeRemaining: 42, dayKey: "", bestScoreBeforeGame: 900,
            blastColors: [.coral], ledger: GameLedger(isCounted: true, score: 10)))

        // A new store and engine: the app was closed and opened again
        let store = SavedGameStore(directory: directory)
        XCTAssertEqual(store.scores[.classic], engine.score)
        let game = try XCTUnwrap(store.load(.classic))
        XCTAssertEqual(game.ledger, GameLedger(isCounted: true, score: 10))
        XCTAssertEqual(game.timeRemaining, 42)

        let restored = GameEngine()
        restored.startNewGame(gridSize: 9)
        XCTAssertTrue(restored.restore(game.engine))
        XCTAssertEqual(GameConstants.gridSize, 10, "the board keeps the size it was started with")
        XCTAssertEqual(restored.score, engine.score)
        XCTAssertEqual(restored.piecesPlaced, 1)
        XCTAssertEqual(restored.tray.map(\.cells), engine.tray.map(\.cells))
        XCTAssertEqual(restored.grid.map { $0.map { $0?.color } }, engine.grid.map { $0.map { $0?.color } })

        store.delete(.classic)
        XCTAssertNil(SavedGameStore(directory: directory).load(.classic))
        XCTAssertNil(store.scores[.classic])
    }

    func testAnUnreadableSaveIsIgnored() throws {
        try FileManager.default.createDirectory(at: directory, withIntermediateDirectories: true)
        try Data("not a game".utf8).write(to: directory.appending(path: "\(GameMode.classic.rawValue).json"))
        let store = SavedGameStore(directory: directory)
        XCTAssertTrue(store.scores.isEmpty)
        XCTAssertNil(store.load(.classic))
    }

    // MARK: - Personal bests

    private func freshDefaults() -> UserDefaults { UserDefaults(suiteName: "ScoreTests-\(UUID().uuidString)")! }

    func testEachBoardSizeHasItsOwnBest() {
        let scores = ScoreManager(defaults: freshDefaults(), currentGridSize: 9)
        scores.submitScore(5000, mode: .classic, gridSize: 12)
        scores.submitScore(800, mode: .classic, gridSize: 8)
        scores.submitScore(700, mode: .classic, gridSize: 8)
        XCTAssertEqual(scores.highScore(for: .classic, gridSize: 12), 5000)
        XCTAssertEqual(scores.highScore(for: .classic, gridSize: 8), 800)
        XCTAssertEqual(scores.highScore(for: .classic, gridSize: 9), 0)
    }

    func testTheOldSharedBestSurvivesTheUpdate() {
        let defaults = freshDefaults()
        defaults.set(4321, forKey: "classicHighScore") // written by version 1.1
        XCTAssertEqual(ScoreManager(defaults: defaults, currentGridSize: 10).highScore(for: .classic, gridSize: 10), 4321)
        // Next launch, with another size chosen: it stays with the 10×10 board
        let later = ScoreManager(defaults: defaults, currentGridSize: 8)
        XCTAssertEqual(later.highScore(for: .classic, gridSize: 10), 4321)
        XCTAssertEqual(later.highScore(for: .classic, gridSize: 8), 0)
    }
}
