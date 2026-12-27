import Foundation

/// How boosters look and what they're called in the UI.
extension BoosterType {
    var icon: String {
        switch self {
        case .bomb: return "flame.fill"
        case .shuffle: return "shuffle"
        case .undo: return "arrow.uturn.backward"
        }
    }

    var name: String {
        switch self {
        case .bomb: return String(localized: "Bomb")
        case .shuffle: return String(localized: "Shuffle")
        case .undo: return String(localized: "Undo")
        }
    }

    var earnedTitle: String {
        switch self {
        case .bomb: return String(localized: "BOMB EARNED!")
        case .shuffle: return String(localized: "SHUFFLE EARNED!")
        case .undo: return String(localized: "UNDO EARNED!")
        }
    }

    /// One line on what it does.
    var hint: String {
        switch self {
        case .bomb: return String(localized: "Clears a 6×6 area")
        case .shuffle: return String(localized: "Swaps your pieces for new ones")
        case .undo: return String(localized: "Takes back your last move")
        }
    }
}
