import SwiftUI

/// Displays lifetime gameplay statistics in a 2-column grid.
struct StatsView: View {
    @Environment(\.dismiss) private var dismiss
    @State private var showAchievements = false

    private let stats = StatsManager.shared
    private let scoreManager = ScoreManager.shared
    private let coinManager = CoinManager.shared
    private let dcManager = DailyChallengeRewardManager.shared

    private let columns = [
        GridItem(.flexible(), spacing: 12),
        GridItem(.flexible(), spacing: 12)
    ]

    var body: some View {
        NavigationStack {
            ZStack {
                CandyBackground()

                ScrollView {
                    VStack(spacing: 20) {
                        LazyVGrid(columns: columns, spacing: 12) {
                            StatCard(title: "Games Played", value: "\(stats.totalGamesPlayed)", icon: "gamecontroller.fill")
                            StatCard(title: "Total Score", value: formatNumber(stats.totalScore), icon: "star.fill")
                            StatCard(title: "Total Blasts", value: "\(stats.totalBlasts)", icon: "flame.fill")
                            StatCard(title: "Pieces Placed", value: formatNumber(stats.totalPiecesPlaced), icon: "square.grid.3x3.fill")
                            StatCard(title: "Best Combo", value: "\(stats.highestCombo)x", icon: "bolt.fill")
                            StatCard(title: "Best Score", value: formatNumber(stats.highestSingleGameScore), icon: "trophy.fill")
                            StatCard(title: "Coins Earned", value: formatNumber(coinManager.totalEarned), icon: "star.circle.fill")
                            StatCard(title: "Coins Spent", value: formatNumber(coinManager.totalSpent), icon: "paintpalette.fill")
                        }

                        // Daily challenges completed
                        if dcManager.totalCompleted > 0 {
                            StatCard(title: "Daily Challenges", value: "\(dcManager.totalCompleted)", icon: "calendar.badge.checkmark")
                                .frame(maxWidth: .infinity)
                        }

                        // High scores by game mode
                        VStack(spacing: 0) {
                            Text("HIGH SCORES")
                                .font(.system(.caption, design: .rounded))
                                .fontWeight(.bold)
                                .foregroundStyle(Color.candyMuted)
                                .frame(maxWidth: .infinity, alignment: .leading)
                                .padding(.bottom, 12)

                            // Classic has a best per board size: list the ones that were played
                            ForEach([8, 9, 10, 12].filter {
                                $0 == SettingsManager.shared.gridSize || scoreManager.highScore(for: .classic, gridSize: $0) > 0
                            }, id: \.self) { size in
                                HighScoreRow(label: "Classic \(size)×\(size)",
                                             score: scoreManager.highScore(for: .classic, gridSize: size), icon: "flame.fill")
                            }
                            HighScoreRow(label: "Daily Challenge", score: scoreManager.highScore(for: .dailyChallenge), icon: "calendar")
                            HighScoreRow(label: "Blast Rush", score: scoreManager.highScore(for: .blastRush), icon: "bolt.fill")
                        }
                        .padding(16)
                        .background(Color.white.opacity(0.05), in: RoundedRectangle(cornerRadius: 12))

                        // Achievements button
                        Button {
                            showAchievements = true
                        } label: {
                            HStack {
                                Image(systemName: "trophy.fill")
                                    .font(.title3)
                                Text("ACHIEVEMENTS")
                                    .font(.system(.headline, design: .rounded))
                                    .fontWeight(.bold)
                                Spacer()
                                Text("\(AchievementManager.shared.unlockedIDs.count)/\(AchievementManager.shared.achievements.count)")
                                    .font(.system(.subheadline, design: .rounded))
                                    .fontWeight(.semibold)
                                    .foregroundStyle(Color.candyMuted)
                                Image(systemName: "chevron.right")
                                    .font(.caption)
                                    .foregroundStyle(Color.candyMuted)
                            }
                            .foregroundStyle(.white)
                            .padding()
                            .background(Color(red: 0.882, green: 0.439, blue: 0.333), in: RoundedRectangle(cornerRadius: 12))
                        }
                    }
                    .padding()
                }
            }
            .navigationTitle("Lifetime Stats")
            .navigationBarTitleDisplayMode(.inline)
            .toolbarColorScheme(.dark, for: .navigationBar)
            .toolbar {
                ToolbarItem(placement: .topBarTrailing) {
                    Button("Done") { dismiss() }
                        .foregroundStyle(.white)
                }
            }
            .fullScreenCover(isPresented: $showAchievements) {
                AchievementsView()
            }
        }
    }

    private func formatNumber(_ n: Int) -> String {
        if n >= 1_000_000 {
            return String(format: "%.1fM", Double(n) / 1_000_000)
        } else if n >= 10_000 {
            return String(format: "%.1fK", Double(n) / 1_000)
        }
        return "\(n)"
    }
}

// MARK: - High Score Row

private struct HighScoreRow: View {
    let label: LocalizedStringKey
    let score: Int
    let icon: String

    var body: some View {
        HStack(spacing: 10) {
            Image(systemName: icon)
                .font(.subheadline)
                .foregroundStyle(Color(red: 0.882, green: 0.439, blue: 0.333))
                .frame(width: 20)
            Text(label)
                .font(.system(.subheadline, design: .rounded))
                .fontWeight(.medium)
                .foregroundStyle(.white.opacity(0.8))
            Spacer()
            Text("\(score)")
                .font(.system(.subheadline, design: .monospaced))
                .fontWeight(.bold)
                .foregroundStyle(.white)
        }
        .padding(.vertical, 8)
    }
}

// MARK: - Stat Card

private struct StatCard: View {
    let title: LocalizedStringKey
    let value: String
    let icon: String

    var body: some View {
        VStack(spacing: 8) {
            Image(systemName: icon)
                .font(.title2)
                .foregroundStyle(Color(red: 0.882, green: 0.439, blue: 0.333))

            Text(value)
                .font(.system(size: 28, weight: .black, design: .rounded))
                .foregroundStyle(.white)

            Text(title)
                .font(.system(.caption, design: .rounded))
                .foregroundStyle(Color.candyMuted)
        }
        .frame(maxWidth: .infinity)
        .padding(.vertical, 16)
        .background(Color.white.opacity(0.05), in: RoundedRectangle(cornerRadius: 12))
    }
}
