import Foundation

/// A helper the player triggers from the buttons above the board.
enum BoosterType: String, CaseIterable, Codable {
    case bomb    // clears a 6×6 area
    case shuffle // deals a new tray
    case undo    // takes back the last move
}

/// The player's free boosters for one game. Everyone starts with the same kit and nothing
/// refills it, so a high score comes from skill. (Boosters used to be earned by blasting:
/// good players got so many that their games never ended.)
struct PowerUpInventory: Codable, Equatable {

    private(set) var counts: [BoosterType: Int]

    /// The Daily Challenge has no boosters: same pieces, same tools, for everyone.
    let isEnabled: Bool

    /// Classic / Blast Rush: one of each for the whole game.
    static let standard = PowerUpInventory(counts: [.bomb: 1, .shuffle: 1, .undo: 1], isEnabled: true)
    static let disabled = PowerUpInventory(counts: [:], isEnabled: false)

    private init(counts: [BoosterType: Int], isEnabled: Bool) {
        self.counts = counts
        self.isEnabled = isEnabled
    }

    func count(of type: BoosterType) -> Int { counts[type] ?? 0 }

    /// Take one booster. Returns false if there is none.
    mutating func use(_ type: BoosterType) -> Bool {
        guard count(of: type) > 0 else { return false }
        counts[type] = count(of: type) - 1
        return true
    }
}
