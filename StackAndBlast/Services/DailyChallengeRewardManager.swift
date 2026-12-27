import Foundation
import Observation

/// Tiered reward levels for daily challenge completion.
enum DailyChallengeTier: String, CaseIterable {
    case bronze
    case silver
    case gold

    var label: String {
        switch self {
        case .bronze: return String(localized: "Bronze")
        case .silver: return String(localized: "Silver")
        case .gold:   return String(localized: "Gold")
        }
    }

    var icon: String {
        switch self {
        case .bronze: return "medal.fill"
        case .silver: return "medal.fill"
        case .gold:   return "medal.fill"
        }
    }

    var color: String {
        switch self {
        case .bronze: return "brown"
        case .silver: return "gray"
        case .gold:   return "yellow"
        }
    }

    /// Medal for the shared Daily Challenge summary.
    var medalEmoji: String {
        switch self {
        case .bronze: return "🥉"
        case .silver: return "🥈"
        case .gold:   return "🥇"
        }
    }

    var minimumScore: Int {
        switch self {
        case .bronze: return 0
        case .silver: return 1000
        case .gold:   return 2000
        }
    }

    var coinReward: Int {
        switch self {
        case .bronze: return 50
        case .silver: return 100
        case .gold:   return 200
        }
    }

    /// Determine the highest tier achieved for a given score.
    static func tierForScore(_ score: Int) -> DailyChallengeTier {
        if score >= DailyChallengeTier.gold.minimumScore { return .gold }
        if score >= DailyChallengeTier.silver.minimumScore { return .silver }
        return .bronze
    }
}

/// Manages daily challenge reward claiming and tracking.
@Observable
final class DailyChallengeRewardManager {

    static let shared = DailyChallengeRewardManager()

    private let defaults = UserDefaults.standard

    // MARK: - State

    /// Total daily challenges completed across all time.
    private(set) var totalCompleted: Int {
        didSet { defaults.set(totalCompleted, forKey: "dc_totalCompleted") }
    }

    /// Day key of the last challenge that was rewarded. (The challenge's own day, not the day it
    /// was finished: a run across midnight used to cost the player the next day's reward.)
    private var lastRewardedDay: String {
        didSet { defaults.set(lastRewardedDay, forKey: "dc_lastRewardedDay") }
    }

    /// Challenges played on consecutive days, up to `lastPlayedDay`.
    private var streakCount: Int {
        didSet { defaults.set(streakCount, forKey: "dc_streak") }
    }

    private var lastPlayedDay: String {
        didSet { defaults.set(lastPlayedDay, forKey: "dc_lastPlayedDay") }
    }

    /// The running streak; 0 once a day was missed.
    var currentStreak: Int {
        let today = DailyChallengeDate.key()
        return lastPlayedDay == today || lastPlayedDay == Self.dayBefore(today) ? streakCount : 0
    }

    // MARK: - Init

    private init() {
        totalCompleted = defaults.integer(forKey: "dc_totalCompleted")
        streakCount = defaults.integer(forKey: "dc_streak")
        lastPlayedDay = defaults.string(forKey: "dc_lastPlayedDay") ?? ""
        // Versions before 1.2 stored the claim as a date
        let oldClaim = defaults.object(forKey: "dc_lastRewardClaimDate") as? Date
        lastRewardedDay = defaults.string(forKey: "dc_lastRewardedDay")
            ?? oldClaim.map { DailyChallengeDate.key(for: $0) } ?? ""
    }

    // MARK: - Streak

    /// Record that the challenge of `day` was started.
    func recordPlayed(day: String) {
        guard day != lastPlayedDay else { return }
        streakCount = lastPlayedDay == Self.dayBefore(day) ? streakCount + 1 : 1
        lastPlayedDay = day
    }

    /// The day key before `key` ("yyyy-MM-dd").
    private static func dayBefore(_ key: String) -> String? {
        let parts = key.split(separator: "-").compactMap { Int($0) }
        guard parts.count == 3,
              let date = Calendar.current.date(from: DateComponents(year: parts[0], month: parts[1], day: parts[2], hour: 12)),
              let before = Calendar.current.date(byAdding: .day, value: -1, to: date) else { return nil }
        return DailyChallengeDate.key(for: before)
    }

    // MARK: - Claim

    /// Claim the reward for the challenge of `day`.
    /// Returns the tier and coin reward, or nil if that day was already rewarded.
    @discardableResult
    func claimReward(score: Int, day: String) -> (tier: DailyChallengeTier, coins: Int)? {
        guard day != lastRewardedDay else { return nil }

        let tier = DailyChallengeTier.tierForScore(score)
        let coins = tier.coinReward

        totalCompleted += 1
        lastRewardedDay = day

        CoinManager.shared.earn(coins, source: "daily_challenge_\(tier.rawValue)")
        AnalyticsManager.shared.logDailyChallengeCompleted(score: score, tier: tier.rawValue.capitalized)

        return (tier, coins)
    }
}
