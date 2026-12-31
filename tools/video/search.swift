import Foundation

/// Stand-in for the app's settings: the engine only asks for the board size.
final class SettingsManager { static let shared = SettingsManager(); var gridSize = 9 }

@main struct Search {
    /// search FIRST LAST : plays one game per seed and prints its longest chains.
    static func main() {
        let range = UInt64(CommandLine.arguments[1])!...UInt64(CommandLine.arguments[2])!
        for seed in range {
            let engine = GameEngine()
            engine.startNewGame(gridSize: 9)
            engine.demoRestart(seed: seed)
            var log: [(Int, Int)] = [], move = 0
            while engine.state == .playing, move < 110, let next = DemoPlayer.best(for: engine) {
                let result = engine.placePiece(engine.tray[next.piece], at: next.origin)
                guard result.success else { break }
                if result.blastEvents.count >= 4 { log.append((move, result.blastEvents.count)) }
                move += 1
            }
            if let top = log.max(by: { $0.1 < $1.1 }) {
                print(top.1, "blasts at move", top.0, "seed", seed, "moves", move, "score", engine.score, "all", log.map { "\($0.0):\($0.1)" }.joined(separator: " "))
                fflush(stdout)
            }
        }
    }
}
