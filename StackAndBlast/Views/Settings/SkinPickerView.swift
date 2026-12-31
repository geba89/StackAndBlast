import SwiftUI

/// Grid of skin cards showing all available themes with lock status.
struct SkinPickerView: View {
    @Environment(\.dismiss) private var dismiss
    @State private var activeSkinID = SettingsManager.shared.activeSkinID

    private let columns = [
        GridItem(.flexible(), spacing: 12),
        GridItem(.flexible(), spacing: 12)
    ]

    var body: some View {
        NavigationStack {
            ZStack {
                CandyBackground()

                ScrollView {
                    LevelProgress()
                        .padding(14)
                        .candyCard()
                        .padding([.horizontal, .top])

                    LazyVGrid(columns: columns, spacing: 12) {
                        ForEach(SkinManager.shared.skins, id: \.id) { skin in
                            SkinCard(
                                skin: skin,
                                isActive: activeSkinID == skin.id,
                                onSelect: {
                                    activeSkinID = skin.id
                                    SettingsManager.shared.activeSkinID = skin.id
                                    AnalyticsManager.shared.logSkinSelected(skinID: skin.id)
                                }
                            )
                        }
                    }
                    .padding()
                }
            }
            .navigationTitle("Block Skins")
            .navigationBarTitleDisplayMode(.inline)
            .toolbarColorScheme(.dark, for: .navigationBar)
            .toolbar {
                ToolbarItem(placement: .topBarTrailing) {
                    Button("Done") { dismiss() }
                        .foregroundStyle(.white)
                }
            }
        }
    }
}

// MARK: - Skin Card

private struct SkinCard: View {
    let skin: SkinDefinition
    let isActive: Bool
    let onSelect: () -> Void

    /// Unlocked by playing, or bought in an earlier version.
    private var isUnlocked: Bool {
        skin.isUnlocked() || PurchaseHistory.shared.ownsSkin(skin.id)
    }

    var body: some View {
        VStack(spacing: 8) {
            // Skin name + animated badge
            HStack(spacing: 6) {
                Text(skin.name)
                    .font(.system(.headline, design: .rounded))
                    .fontWeight(.bold)
                    .foregroundStyle(isUnlocked ? .white : Color.candyMuted)

                if skin.animationType != nil {
                    Text("ANIMATED")
                        .font(.system(size: 8, weight: .heavy, design: .rounded))
                        .foregroundStyle(.white)
                        .padding(.horizontal, 5)
                        .padding(.vertical, 2)
                        .background(
                            LinearGradient(
                                colors: [Color.purple, Color.blue],
                                startPoint: .leading,
                                endPoint: .trailing
                            ),
                            in: Capsule()
                        )
                }
            }

            // 6-color palette preview
            HStack(spacing: 4) {
                ForEach(BlockColor.allCases, id: \.rawValue) { color in
                    Circle()
                        .fill(Color(uiColor: skin.colors[color] ?? color.uiColor))
                        .frame(width: 20, height: 20)
                }
            }

            // Lock status
            if !isUnlocked {
                HStack(spacing: 4) {
                    Image(systemName: "lock.fill")
                        .font(.caption2)
                    Text(skin.unlockCondition)
                        .font(.system(.caption2, design: .rounded))
                }
                .foregroundStyle(Color.candyMuted)
            } else if isActive {
                HStack(spacing: 4) {
                    Image(systemName: "checkmark.circle.fill")
                        .font(.caption)
                    Text("Active")
                        .font(.system(.caption, design: .rounded))
                        .fontWeight(.semibold)
                }
                .foregroundStyle(Color(red: 0.0, green: 0.722, blue: 0.580))
            } else {
                Text("Tap to select")
                    .font(.system(.caption2, design: .rounded))
                    .foregroundStyle(.white.opacity(0.5))
            }
        }
        .frame(maxWidth: .infinity)
        .padding(.vertical, 16)
        .background(
            RoundedRectangle(cornerRadius: 12)
                .fill(Color.white.opacity(isActive ? 0.1 : 0.05))
                .overlay(
                    RoundedRectangle(cornerRadius: 12)
                        .strokeBorder(
                            isActive ? Color(red: 0.0, green: 0.722, blue: 0.580) : Color.clear,
                            lineWidth: 2
                        )
                )
        )
        .opacity(isUnlocked ? 1.0 : 0.6)
        .onTapGesture {
            if isUnlocked { onSelect() }
        }
    }
}
