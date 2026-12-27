import Foundation

/// Decides when a full-screen ad between games is due. Ads are the game's only income,
/// but they only ever appear at a natural break, and never back to back.
struct AdPacing {
    /// Finished games between two interstitials...
    static let gamesBetweenAds = 2
    /// ...or this long since the last one, whichever comes first (long Classic runs).
    static let longestGap: TimeInterval = 180
    /// Minimum time after ANY full-screen ad, so a rewarded ad is never followed by another ad.
    static let shortestGap: TimeInterval = 60

    private var gamesSinceAd = 0
    private var lastInterstitial: Date
    private var lastFullScreenAd: Date?

    init(now: Date = Date()) {
        lastInterstitial = now // the first gap counts from app start
    }

    mutating func gameFinished() { gamesSinceAd += 1 }

    /// - Parameter lifetimeGames: games ever finished, so nobody's first game ends in an ad.
    func isInterstitialDue(now: Date = Date(), lifetimeGames: Int) -> Bool {
        guard lifetimeGames > 1 else { return false }
        if let last = lastFullScreenAd, now.timeIntervalSince(last) < Self.shortestGap { return false }
        return gamesSinceAd >= Self.gamesBetweenAds
            || now.timeIntervalSince(lastInterstitial) >= Self.longestGap
    }

    mutating func interstitialShown(now: Date = Date()) {
        gamesSinceAd = 0
        lastInterstitial = now
        lastFullScreenAd = now
    }

    /// A rewarded ad (or the rating prompt) was just on screen: leave the player alone for a bit.
    mutating func otherInterruptionShown(now: Date = Date()) { lastFullScreenAd = now }

    /// Wait before retrying a failed ad load: 5, 10, 20 … at most 300 seconds.
    static func retryDelay(afterFailures failures: Int) -> TimeInterval {
        min(300, 5 * pow(2, Double(max(0, min(failures, 10) - 1))))
    }
}
