import Foundation
import Observation

/// Personal bests: one per mode, and in Classic one per board size (a 12×12 board scores
/// far higher than an 8×8, so a shared best said little).
@Observable
final class ScoreManager {

    static let shared = ScoreManager()

    private let defaults: UserDefaults
    private var bests: [String: Int] = [:]

    init(defaults: UserDefaults = .standard, currentGridSize: Int = SettingsManager.shared.gridSize) {
        self.defaults = defaults
        // Before 1.2 all board sizes shared one best: it goes to the size the player uses now
        let current = Self.key(.classic, gridSize: currentGridSize)
        if let shared = defaults.object(forKey: "classicHighScore") as? Int {
            defaults.set(max(shared, defaults.integer(forKey: current)), forKey: current)
            defaults.removeObject(forKey: "classicHighScore")
        }
        for size in [8, 9, 10, 12] {
            let key = Self.key(.classic, gridSize: size)
            bests[key] = defaults.integer(forKey: key)
        }
        for mode in [GameMode.blastRush, .dailyChallenge] {
            let key = Self.key(mode, gridSize: 9)
            bests[key] = defaults.integer(forKey: key)
        }
    }

    /// Store a score if it's a new best.
    func submitScore(_ score: Int, mode: GameMode, gridSize: Int) {
        let key = Self.key(mode, gridSize: gridSize)
        guard mode != .tutorial, score > bests[key, default: 0] else { return }
        bests[key] = score
        defaults.set(score, forKey: key)
    }

    /// - Parameter gridSize: only matters in Classic.
    func highScore(for mode: GameMode, gridSize: Int = SettingsManager.shared.gridSize) -> Int {
        bests[Self.key(mode, gridSize: gridSize), default: 0]
    }

    private static func key(_ mode: GameMode, gridSize: Int) -> String {
        switch mode {
        case .classic: return "classicHighScore_\(gridSize)"
        case .blastRush: return "blastRushHighScore"
        case .dailyChallenge: return "dailyChallengeHighScore"
        case .tutorial: return "tutorialHighScore" // never stored
        }
    }
}
