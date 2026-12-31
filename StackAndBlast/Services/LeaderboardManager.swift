import GameKit
import UIKit

/// Manages Game Center authentication, leaderboard score submission, and leaderboard UI presentation.
@Observable
final class LeaderboardManager: NSObject {

    static let shared = LeaderboardManager()

    // MARK: - Leaderboard IDs (must match App Store Connect configuration)

    private enum LeaderboardID {
        /// 9×9 keeps the original board; the other sizes have their own.
        static func classic(gridSize: Int) -> String {
            gridSize == 9 ? "classic_highscore" : "classic_highscore_\(gridSize)"
        }
        static let blastRush = "blast_rush_highscore"
        static let dailyChallenge = "daily_challenge_highscore"
    }

    // MARK: - State

    /// Whether the local player is authenticated with Game Center.
    private(set) var isAuthenticated: Bool = false

    /// Best scores not yet accepted by Game Center (offline, or not signed in), by leaderboard.
    @ObservationIgnored private var unsent: [String: Int] {
        didSet { UserDefaults.standard.set(unsent, forKey: "leaderboard_unsent") }
    }

    private override init() {
        unsent = UserDefaults.standard.dictionary(forKey: "leaderboard_unsent") as? [String: Int] ?? [:]
        super.init()
    }

    // MARK: - Authentication

    /// Authenticate the local player with Game Center.
    /// Call once at app launch. If the player isn't signed in, GameKit shows a sign-in prompt.
    func configure() {
        GKLocalPlayer.local.authenticateHandler = { [weak self] viewController, error in
            guard let self else { return }

            if let error {
                print("[LeaderboardManager] Auth failed: \(error.localizedDescription)")
                DispatchQueue.main.async { self.isAuthenticated = false }
                return
            }

            if let vc = viewController {
                DispatchQueue.main.async { self.presentViewController(vc) }
                return
            }

            // Successfully authenticated — update on main thread so SwiftUI observes the change
            let authenticated = GKLocalPlayer.local.isAuthenticated
            DispatchQueue.main.async {
                self.isAuthenticated = authenticated
                if authenticated {
                    self.sendUnsentScores()
                }
            }
        }
    }

    // MARK: - Score Submission

    /// Submit a score to the leaderboard for the mode (and, in Classic, the board size).
    /// It's kept until Game Center has accepted it.
    func submitScore(_ score: Int, mode: GameMode, gridSize: Int) {
        guard score > 0, let id = leaderboardID(for: mode, gridSize: gridSize) else { return }
        unsent[id] = max(score, unsent[id] ?? 0)
        sendUnsentScores()
    }

    private func sendUnsentScores() {
        guard isAuthenticated else { return }
        for (id, score) in unsent {
            GKLeaderboard.submitScore(score, context: 0, player: GKLocalPlayer.local,
                                      leaderboardIDs: [id]) { [weak self] error in
                DispatchQueue.main.async {
                    if let error {
                        print("[LeaderboardManager] Score submit failed: \(error.localizedDescription)")
                    } else if self?.unsent[id] == score { // not beaten in the meantime
                        self?.unsent[id] = nil
                    }
                }
            }
        }
    }

    // MARK: - Leaderboard UI

    /// Present the Game Center leaderboards, or say how to sign in. (GameKit shows its own sign-in
    /// screen only once per launch, so it can't be opened again from a button.)
    func showLeaderboard() {
        guard isAuthenticated else {
            let alert = UIAlertController(
                title: String(localized: "Leaderboards"),
                message: String(localized: "Sign in to Game Center in the Settings app to compare your scores with other players. Your best scores are kept until then."),
                preferredStyle: .alert)
            alert.addAction(UIAlertAction(title: String(localized: "OK"), style: .default))
            presentViewController(alert)
            return
        }

        let gcVC = GKGameCenterViewController(state: .leaderboards)
        gcVC.gameCenterDelegate = self
        presentViewController(gcVC)
    }

    // MARK: - Helpers

    /// The leaderboard for a mode, or `nil` if the mode has none (tutorial).
    private func leaderboardID(for mode: GameMode, gridSize: Int) -> String? {
        switch mode {
        case .classic:        return LeaderboardID.classic(gridSize: gridSize)
        case .blastRush:      return LeaderboardID.blastRush
        case .dailyChallenge: return LeaderboardID.dailyChallenge
        case .tutorial:       return nil
        }
    }

    private func presentViewController(_ vc: UIViewController) {
        guard let windowScene = UIApplication.shared.connectedScenes.first as? UIWindowScene,
              let rootVC = windowScene.windows.first?.rootViewController else { return }

        // Walk the presentation chain to find the topmost presented VC
        var topVC = rootVC
        while let presented = topVC.presentedViewController {
            topVC = presented
        }
        topVC.present(vc, animated: true)
    }
}

// MARK: - GKGameCenterControllerDelegate

extension LeaderboardManager: GKGameCenterControllerDelegate {
    func gameCenterViewControllerDidFinish(_ gameCenterViewController: GKGameCenterViewController) {
        gameCenterViewController.dismiss(animated: true)
    }
}
