import Foundation

/// Tracks lifetime statistics across all game sessions.
/// Persists to UserDefaults and provides a method to record game results.
@Observable
final class StatsManager {

    static let shared = StatsManager()

    private let defaults = UserDefaults.standard

    // MARK: - Lifetime Stats

    private(set) var totalGamesPlayed: Int {
        didSet { defaults.set(totalGamesPlayed, forKey: "stats_totalGamesPlayed") }
    }

    private(set) var totalScore: Int {
        didSet { defaults.set(totalScore, forKey: "stats_totalScore") }
    }

    private(set) var totalBlasts: Int {
        didSet { defaults.set(totalBlasts, forKey: "stats_totalBlasts") }
    }

    private(set) var totalPiecesPlaced: Int {
        didSet { defaults.set(totalPiecesPlaced, forKey: "stats_totalPiecesPlaced") }
    }

    private(set) var highestCombo: Int {
        didSet { defaults.set(highestCombo, forKey: "stats_highestCombo") }
    }

    private(set) var highestSingleGameScore: Int {
        didSet { defaults.set(highestSingleGameScore, forKey: "stats_highestSingleGameScore") }
    }

    /// Most pieces placed in a single game (for the "Speed Demon" achievement).
    private(set) var mostPiecesInSingleGame: Int {
        didSet { defaults.set(mostPiecesInSingleGame, forKey: "stats_mostPiecesInSingleGame") }
    }

    // MARK: - Init

    private init() {
        totalGamesPlayed = defaults.integer(forKey: "stats_totalGamesPlayed")
        totalScore = defaults.integer(forKey: "stats_totalScore")
        totalBlasts = defaults.integer(forKey: "stats_totalBlasts")
        totalPiecesPlaced = defaults.integer(forKey: "stats_totalPiecesPlaced")
        highestCombo = defaults.integer(forKey: "stats_highestCombo")
        highestSingleGameScore = defaults.integer(forKey: "stats_highestSingleGameScore")
        mostPiecesInSingleGame = defaults.integer(forKey: "stats_mostPiecesInSingleGame")
    }

    // MARK: - Recording

    /// Add a game to the lifetime totals.
    /// - Parameter isNewGame: `false` for what a continued game added after it was counted.
    func recordGameTotals(score: Int, blasts: Int, piecesPlaced: Int, isNewGame: Bool) {
        if isNewGame { totalGamesPlayed += 1 }
        totalScore += score
        totalBlasts += blasts
        totalPiecesPlaced += piecesPlaced
    }

    /// Update "best of" records. Safe to call multiple times per game (e.g. after bomb continue).
    func updateBests(score: Int, maxCombo: Int, piecesPlaced: Int) {
        if maxCombo > highestCombo { highestCombo = maxCombo }
        if score > highestSingleGameScore { highestSingleGameScore = score }
        if piecesPlaced > mostPiecesInSingleGame { mostPiecesInSingleGame = piecesPlaced }
    }
}
