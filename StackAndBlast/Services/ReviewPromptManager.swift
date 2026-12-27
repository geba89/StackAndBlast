import Foundation

/// Decides when to ask for an App Store rating: once, ever, after a few games.
///
/// Apple's own prompt does the asking (see ContentView) and decides whether it really
/// appears; the app is never told. Custom rating pop-ups and rewards for ratings are
/// against the App Store rules (5.6.1, 3.2.2).
final class ReviewPromptManager {
    static let shared = ReviewPromptManager()

    /// From this many finished games on, ask at the next happy moment (new best, gold medal)...
    static let earliestGame = 3
    /// ...and from this many on, after any game.
    static let latestGame = 6

    /// Also set by versions before 1.2, so nobody is asked again after updating.
    private static let askedKey = "review_lastAskedDate"

    private let defaults: UserDefaults

    init(defaults: UserDefaults = .standard) {
        self.defaults = defaults
    }

    /// Whether to ask after the game that just ended.
    func shouldAsk(isHappyMoment: Bool, gamesPlayed: Int) -> Bool {
        guard defaults.object(forKey: Self.askedKey) == nil else { return false }
        return gamesPlayed >= (isHappyMoment ? Self.earliestGame : Self.latestGame)
    }

    func didAsk() {
        defaults.set(Date(), forKey: Self.askedKey)
    }
}
