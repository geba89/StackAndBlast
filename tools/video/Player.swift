import Foundation

/// The robot player for promotion videos: it plays by the normal rules and only picks its moves.
/// Shared by `search.swift` (finds good games) and `DemoScene.swift` (plays them in the app), so both agree.
enum DemoPlayer {
    struct Move { let piece: Int; let origin: GridPosition; let blasts: Int }

    /// The best next move, tried out on a copy of the board.
    static func best(for engine: GameEngine) -> Move? {
        var best: (score: Double, move: Move)?
        let goal = engine.currentMinGroupSize
        let size = engine.grid.count
        let filled = engine.grid.reduce(0) { $0 + $1.reduce(0) { $0 + ($1 == nil ? 0 : 1) } }
        // Saving up makes long chains; near the end every blast is welcome
        let crowded = Double(filled) / Double(size * size)
        for (index, piece) in engine.tray.enumerated() {
            for row in 0..<size {
                for col in 0..<size {
                    let origin = GridPosition(row: row, col: col)
                    guard engine.canPlace(piece, at: origin) else { continue }
                    let trial = GameEngine()
                    trial.startScenario(grid: engine.grid, tray: [piece], minGroupSize: goal)
                    let result = trial.placePiece(trial.tray[0], at: origin)
                    let blasts = result.blastEvents.count
                    var score = blasts >= 2 ? 1_000.0 * Double(blasts) : Double(blasts) * (crowded > 0.62 ? 600 : -40)
                    if piece.isPowerUp { score = crowded > 0.6 ? 300 + Double(blasts) * 500 : -200 }
                    score += closeness(trial.grid, goal: goal)
                    // Fixed order for equal scores: the app must choose exactly what the search chose
                    if best == nil || score > best!.score + 0.0001 {
                        best = (score, Move(piece: index, origin: origin, blasts: blasts))
                    }
                }
            }
        }
        return best?.move
    }

    /// How ready the board is: same-color neighbors are good, free neighbors keep options open.
    private static func closeness(_ grid: [[Block?]], goal: Int) -> Double {
        var total = 0.0
        let size = grid.count
        for row in 0..<size {
            for col in 0..<size {
                guard let block = grid[row][col] else { continue }
                if row + 1 < size, let below = grid[row + 1][col] { total += below.color == block.color ? 3 : 0 }
                if col + 1 < size, let right = grid[row][col + 1] { total += right.color == block.color ? 3 : 0 }
            }
        }
        return total
    }
}
