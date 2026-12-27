import Foundation

/// A helper the player triggers from the buttons above the board.
enum BoosterType: String, CaseIterable, Codable {
    case bomb    // clears a 6×6 area
    case shuffle // deals a new tray
    case undo    // takes back the last move
}

/// The player's free boosters for one game. They are earned by blasting — coins can't
/// buy them, so nobody gets a better score by paying.
struct PowerUpInventory: Codable, Equatable {

    private(set) var counts: [BoosterType: Int]

    /// Progress towards the next booster: 0 ..< `GameConstants.chargePerPowerUp`.
    private(set) var charge = 0

    /// Which booster the next full meter gives (they take turns, bomb first).
    private var nextIndex = 0

    /// The Daily Challenge has no boosters: same pieces, same tools, for everyone.
    let isEnabled: Bool

    /// Classic / Blast Rush: every game starts with one shuffle and one undo.
    static let standard = PowerUpInventory(counts: [.shuffle: 1, .undo: 1], isEnabled: true)
    static let disabled = PowerUpInventory(counts: [:], isEnabled: false)

    private init(counts: [BoosterType: Int], isEnabled: Bool) {
        self.counts = counts
        self.isEnabled = isEnabled
    }

    func count(of type: BoosterType) -> Int { counts[type] ?? 0 }

    /// What the meter is filling up for.
    var nextReward: BoosterType { BoosterType.allCases[nextIndex] }

    /// Take one booster. Returns false if there is none.
    mutating func use(_ type: BoosterType) -> Bool {
        guard count(of: type) > 0 else { return false }
        counts[type] = count(of: type) - 1
        return true
    }

    /// Add charge from a move and return the boosters it earned.
    mutating func addCharge(_ amount: Int) -> [BoosterType] {
        guard isEnabled else { return [] }
        charge += amount
        var earned: [BoosterType] = []
        while charge >= GameConstants.chargePerPowerUp {
            charge -= GameConstants.chargePerPowerUp
            // Skip kinds that are already full, so a reward is never wasted
            let order = BoosterType.allCases.indices.map { (nextIndex + $0) % BoosterType.allCases.count }
            guard let index = order.first(where: {
                count(of: BoosterType.allCases[$0]) < GameConstants.maxHeldPowerUps
            }) else { break }
            let reward = BoosterType.allCases[index]
            counts[reward] = count(of: reward) + 1
            nextIndex = (index + 1) % BoosterType.allCases.count
            earned.append(reward)
        }
        return earned
    }
}
