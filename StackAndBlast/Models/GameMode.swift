import Foundation

/// The available game modes.
enum GameMode: String, Codable {
    case classic
    case dailyChallenge
    case blastRush
    /// Interactive "learn to play" lessons — no score, stats, or leaderboards.
    case tutorial
}
