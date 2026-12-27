import Foundation

/// Types of power-ups that appear as tray pieces and trigger on placement.
enum PowerUpType: Int, CaseIterable, Codable {
    case colorBomb    // Clears all blocks of the most common color
    case rowBlast     // Clears the entire row
    case columnBlast  // Clears the entire column

    /// Unicode symbol displayed on the power-up piece.
    var symbol: String {
        switch self {
        case .colorBomb:   return "\u{2605}" // ★
        case .rowBlast:    return "\u{2192}" // →
        case .columnBlast: return "\u{2193}" // ↓
        }
    }

    /// Short name for display.
    var name: String {
        switch self {
        case .colorBomb:   return String(localized: "Color Bomb")
        case .rowBlast:    return String(localized: "Row Blast")
        case .columnBlast: return String(localized: "Column Blast")
        }
    }

    /// Player-facing description of what the power-up does.
    var description: String {
        switch self {
        case .colorBomb:   return String(localized: "Clears ALL blocks of the most common color on the grid")
        case .rowBlast:    return String(localized: "Clears the entire row where placed")
        case .columnBlast: return String(localized: "Clears the entire column where placed")
        }
    }
}
