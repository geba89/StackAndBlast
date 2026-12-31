import Foundation
import Observation

/// How XP turns into levels. The Android app uses the same numbers (`Levels` in Progress.kt).
enum LevelCurve {
    /// XP needed in total to reach `level`. Level 2 takes 100 XP; every further level takes 50 more
    /// than the one before, so the first ones come quickly and later ones stay worth something.
    static func xpToReach(_ level: Int) -> Int {
        let steps = max(0, level - 1)
        return 100 * steps + 25 * steps * (steps - 1)
    }

    /// The level a player with `xp` has. Everybody starts at level 1; there is no last level.
    static func level(forXP xp: Int) -> Int {
        var level = 1
        while xp >= xpToReach(level + 1) { level += 1 }
        return level
    }
}

/// The player's XP and level. XP is earned by playing and never lost; levels unlock block
/// skins. Neither affects a score, so the leaderboards only show skill.
@Observable
final class LevelManager {

    static let shared = LevelManager(defaults: .standard)

    @ObservationIgnored private let defaults: UserDefaults

    // MARK: - State

    private(set) var xp: Int {
        didSet { defaults.set(xp, forKey: "player_xp") }
    }

    /// Levels reached but not yet celebrated with a toast, lowest first.
    var levelUps: [Int] = []

    var level: Int { LevelCurve.level(forXP: xp) }

    /// XP collected since the current level began, and how much the whole level takes.
    var progress: (done: Int, needed: Int) {
        let start = LevelCurve.xpToReach(level)
        return (xp - start, LevelCurve.xpToReach(level + 1) - start)
    }

    // MARK: - Init

    init(defaults: UserDefaults) {
        self.defaults = defaults
        xp = defaults.object(forKey: "player_xp") as? Int ?? Self.xpFromCoins(
            balance: defaults.integer(forKey: "coin_balance"), earned: defaults.integer(forKey: "coin_totalEarned"))
        // didSet doesn't run in an initializer. Stored right away, so coins are only converted once
        defaults.set(xp, forKey: "player_xp")
    }

    /// Up to version 1.2 there were coins, which bought skins. Every coin ever earned becomes one
    /// XP; unspent ones count twice, so nobody who was saving for a skin ends up worse off.
    static func xpFromCoins(balance: Int, earned: Int) -> Int {
        max(balance, earned) + balance
    }

    // MARK: - Actions

    /// Add XP from a source (gameplay, ad, achievement...).
    func earn(_ amount: Int, source: String) {
        guard amount > 0 else { return }
        let before = level
        xp += amount
        // Several levels at once are one celebration, for the highest
        if level > before { levelUps.append(level) }
    }

    // MARK: - XP for a Score

    /// XP a finished game is worth. Higher scores yield more.
    static func xpForScore(_ score: Int) -> Int {
        switch score {
        case ..<100:     return 10
        case ..<500:     return 20
        case ..<1000:    return 30
        case ..<2000:    return 50
        case ..<5000:    return 75
        default:         return 100
        }
    }

    /// XP to award at a game over, given how much this game already earned from its score.
    ///
    /// After a continue or an undo a game ends twice. Awarding `xpForScore` both times would pay
    /// the score out twice; paying only the difference makes the total match a single game over.
    static func xpToAward(forScore score: Int, alreadyAwarded: Int) -> Int {
        max(0, xpForScore(score) - alreadyAwarded)
    }
}
