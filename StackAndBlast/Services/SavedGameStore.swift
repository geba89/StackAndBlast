import Foundation
import Observation

/// What one game has already added to the lifetime totals and paid out. A continue or an
/// undo ends a game twice; the second time only the difference counts.
struct GameLedger: Codable, Equatable {
    var isCounted = false
    var score = 0
    var blasts = 0
    var pieces = 0
    var xpForScore = 0
    var xpEarned = 0
    var hasDoubledXP = false

    /// Games saved by version 1.2 used the names on the right.
    private enum CodingKeys: String, CodingKey {
        case isCounted, score, blasts, pieces
        case xpForScore = "coinsForScore", xpEarned = "coinsEarned", hasDoubledXP = "hasDoubledCoins"
    }
}

/// Everything needed to continue a game after the app was closed.
struct SavedGame: Codable {
    let mode: GameMode
    let engine: GameEngine.SavedState
    let timeRemaining: TimeInterval
    /// The day a Daily Challenge belongs to ("" in other modes).
    let dayKey: String
    let bestScoreBeforeGame: Int
    let blastColors: [BlockColor]
    let ledger: GameLedger
}

/// Keeps the running game on disk, one per mode.
@Observable
final class SavedGameStore {

    static let shared = SavedGameStore(
        directory: URL.applicationSupportDirectory.appending(path: "SavedGames", directoryHint: .isDirectory))

    /// Score of each saved game, for the menu ("CONTINUE · 1,250").
    private(set) var scores: [GameMode: Int] = [:]

    private let directory: URL

    init(directory: URL) {
        self.directory = directory
        try? FileManager.default.createDirectory(at: directory, withIntermediateDirectories: true)
        for mode in [GameMode.classic, .blastRush, .dailyChallenge] {
            if let game = load(mode) { scores[mode] = game.engine.score }
        }
    }

    func save(_ game: SavedGame) {
        do {
            // Atomic: a crash while writing leaves the previous save intact
            try JSONEncoder().encode(game).write(to: file(for: game.mode), options: .atomic)
            scores[game.mode] = game.engine.score
        } catch {
            print("[SavedGameStore] Save failed: \(error.localizedDescription)")
        }
    }

    /// The saved game, or `nil` if there is none or it's unreadable (e.g. from an incompatible version).
    func load(_ mode: GameMode) -> SavedGame? {
        guard let data = try? Data(contentsOf: file(for: mode)) else { return nil }
        return try? JSONDecoder().decode(SavedGame.self, from: data)
    }

    func delete(_ mode: GameMode) {
        try? FileManager.default.removeItem(at: file(for: mode))
        scores[mode] = nil
    }

    private func file(for mode: GameMode) -> URL {
        directory.appending(path: "\(mode.rawValue).json")
    }
}
