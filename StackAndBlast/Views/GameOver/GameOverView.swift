import SwiftUI

/// Score summary screen shown when the game ends.
struct GameOverView: View {
    let viewModel: GameViewModel
    let onPlayAgain: () -> Void
    let onMainMenu: () -> Void

    @State private var isReminderOn = ReminderManager.shared.isEnabled
    @State private var isReminderBlocked = false

    private var engine: GameEngine { viewModel.engine }
    private var isDaily: Bool { viewModel.gameMode == .dailyChallenge }
    /// Best score for this mode and board size (including this game).
    private var bestScore: Int {
        max(engine.score, ScoreManager.shared.highScore(for: viewModel.gameMode, gridSize: GameConstants.gridSize))
    }

    var body: some View {
        ZStack {
            // Dimmed background
            Color.black.opacity(0.6)
                .ignoresSafeArea()

            // The card, scrollable only if a small screen can't fit every button
            ViewThatFits(in: .vertical) {
                card
                ScrollView(showsIndicators: false) {
                    card.padding(.vertical, 12)
                }
            }
        }
    }

    private var card: some View {
        VStack(spacing: 16) {
            OutlinedTitle(text: String(localized: "GAME OVER"), size: 38,
                          fill: [.white, Color(hex: 0xE4DEFF)],
                          outline: Color(hex: 0x2A1B7A), drop: Color(hex: 0x1A1060))

            // Score
            VStack(spacing: 4) {
                Text("SCORE")
                    .font(.system(size: 13, weight: .heavy, design: .rounded))
                    .tracking(1.2)
                    .foregroundStyle(.white.opacity(0.6))
                OutlinedTitle(text: engine.score.grouped, size: 54)

                // Personal best: celebrate a new one, otherwise show the target to beat
                if viewModel.isNewBest {
                    NewBestRibbon()
                        .padding(.top, 6)
                } else if bestScore > 0 {
                    HStack(spacing: 5) {
                        Image(systemName: "crown.fill")
                        Text("BEST \(bestScore.grouped)")
                    }
                    .font(.system(size: 14, weight: .heavy, design: .rounded))
                    .foregroundStyle(Color(hex: 0xFFD76A))
                    .candyChip(height: 30)
                    .padding(.top, 6)
                }
            }

            // XP, daily challenge medal and streak
            HStack(spacing: 8) {
                if viewModel.xpEarnedThisGame > 0 {
                    XPAmount(amount: viewModel.xpEarnedThisGame, size: 17)
                        .contentTransition(.numericText())
                        .candyChip()
                }
                if let tier = viewModel.dailyChallengeTier {
                    DailyChallengeTierBadge(tier: tier)
                }
                if isDaily {
                    Label("\(DailyChallengeRewardManager.shared.currentStreak)", systemImage: "flame.fill")
                        .font(.system(size: 15, weight: .black, design: .rounded))
                        .foregroundStyle(Color(hex: 0xFF9A3C))
                        .candyChip()
                        .accessibilityLabel("Daily streak: \(DailyChallengeRewardManager.shared.currentStreak)")
                }
            }

            LevelProgress()

            // Stats
            HStack(spacing: 10) {
                StatTile(label: "BLASTS", value: "\(engine.totalBlasts)")
                StatTile(label: "BEST COMBO", value: engine.maxCombo > 0 ? "×\(engine.maxCombo)" : "-")
                StatTile(label: "PIECES", value: "\(engine.piecesPlaced)")
            }

            // Action buttons
            VStack(spacing: 10) {
                // Ad offers are always shown when they apply: if no ad is available, tapping
                // one says so, instead of the button silently being absent
                if viewModel.gameMode == .classic && !engine.hasContinued {
                    Button(action: viewModel.watchAdToContinue) {
                        AdOfferLabel(icon: "flame.fill", title: "CONTINUE",
                                     subtitle: "Watch an ad, clear a 6×6 area")
                    }
                    .buttonStyle(ChunkyButtonStyle(colors: .orange, cornerRadius: 18, depth: 5))
                }

                if viewModel.xpEarnedThisGame > 0 && !viewModel.hasDoubledXP {
                    Button(action: viewModel.watchAdForDoubleXP) {
                        AdOfferLabel(icon: "star.circle.fill", title: "DOUBLE XP",
                                     subtitle: "Watch an ad for +\(viewModel.xpEarnedThisGame) XP")
                    }
                    .buttonStyle(ChunkyButtonStyle(colors: .blue, cornerRadius: 18, depth: 5))
                }

                // Take back the move that ended the game, if there's an undo left
                if viewModel.canUse(.undo) {
                    Button(action: viewModel.useUndo) {
                        Label("UNDO LAST MOVE", systemImage: "arrow.uturn.backward")
                            .font(.system(size: 16, weight: .black, design: .rounded))
                            .frame(maxWidth: .infinity)
                            .frame(height: 48)
                    }
                    .buttonStyle(ChunkyButtonStyle(colors: .purple, cornerRadius: 16, depth: 5))
                }

                if isDaily && !isReminderOn {
                    Button {
                        Task {
                            isReminderOn = await ReminderManager.shared.setEnabled(true)
                            isReminderBlocked = !isReminderOn
                        }
                    } label: {
                        Label("REMIND ME TOMORROW", systemImage: "bell.fill")
                            .font(.system(size: 16, weight: .black, design: .rounded))
                            .frame(maxWidth: .infinity)
                            .frame(height: 48)
                    }
                    .buttonStyle(ChunkyButtonStyle(colors: .purple, cornerRadius: 16, depth: 5))
                }

                Button(action: onPlayAgain) {
                    // The Daily is once a day
                    Label(isDaily ? "PLAY CLASSIC" : "PLAY AGAIN", systemImage: "play.fill")
                        .font(.system(size: 21, weight: .black, design: .rounded))
                        .frame(maxWidth: .infinity)
                        .frame(height: 58)
                }
                .buttonStyle(ChunkyButtonStyle(colors: .green, cornerRadius: 20, depth: 6))

                HStack(spacing: 10) {
                    Button(action: share) {
                        Label("SHARE", systemImage: "square.and.arrow.up")
                            .font(.system(size: 15, weight: .black, design: .rounded))
                            .frame(maxWidth: .infinity)
                            .frame(height: 46)
                    }
                    .buttonStyle(ChunkyButtonStyle(colors: .glass, cornerRadius: 16, depth: 4))

                    Button(action: LeaderboardManager.shared.showLeaderboard) {
                        Image(systemName: "list.number")
                            .font(.system(size: 18, weight: .black))
                            .frame(width: 52, height: 46)
                    }
                    .buttonStyle(ChunkyButtonStyle(colors: .glass, cornerRadius: 16, depth: 4))
                    .accessibilityLabel("Leaderboards")

                    Button(action: onMainMenu) {
                        Label("MENU", systemImage: "house.fill")
                            .font(.system(size: 15, weight: .black, design: .rounded))
                            .frame(maxWidth: .infinity)
                            .frame(height: 46)
                    }
                    .buttonStyle(ChunkyButtonStyle(colors: .glass, cornerRadius: 16, depth: 4))
                }
            }
        }
        .padding(24)
        .frame(maxWidth: 400)
        .background(
            RoundedRectangle(cornerRadius: 32, style: .continuous)
                .fill(LinearGradient(colors: [.candyTop, .candyMid, .candyBottom], startPoint: .top, endPoint: .bottom))
        )
        .overlay(RoundedRectangle(cornerRadius: 32, style: .continuous).strokeBorder(.white.opacity(0.14), lineWidth: 1.5))
        .shadow(color: .black.opacity(0.45), radius: 28, y: 14)
        .padding(.horizontal, 20)
        .alert("Notifications are off", isPresented: $isReminderBlocked) {
            Button("OK", role: .cancel) {}
        } message: {
            Text("Allow notifications for Stack & Blast in the Settings app to get a reminder.")
        }
    }

    private func share() {
        ShareHelper.shareScoreCard(
            score: engine.score, blasts: engine.totalBlasts, maxCombo: engine.maxCombo,
            piecesPlaced: engine.piecesPlaced, gameMode: viewModel.gameMode,
            dailySummary: viewModel.dailyShareText)
    }
}

// MARK: - New Best Ribbon

/// Gold "🏆 NEW BEST!" ribbon that gently pulses.
private struct NewBestRibbon: View {
    @State private var isPulsing = false

    var body: some View {
        HStack(spacing: 6) {
            Image(systemName: "trophy.fill")
            Text("NEW BEST!")
        }
        .font(.system(size: 17, weight: .black, design: .rounded))
        .foregroundStyle(Color.candyCocoa)
        .padding(.horizontal, 16)
        .frame(height: 36)
        .background(
            Capsule().fill(LinearGradient(colors: [Color(hex: 0xFFF1A6), Color(hex: 0xFFC53D)],
                                          startPoint: .top, endPoint: .bottom))
        )
        .background(Capsule().fill(Color(hex: 0xB86E00)).offset(y: 3))
        .scaleEffect(isPulsing ? 1.06 : 1.0)
        .animation(.easeInOut(duration: 0.8).repeatForever(autoreverses: true), value: isPulsing)
        .onAppear { isPulsing = true }
    }
}

// MARK: - Ad Offer Label

/// Label for a rewarded-ad offer: icon, title and a line about what the ad gives.
private struct AdOfferLabel: View {
    let icon: String
    let title: LocalizedStringKey
    let subtitle: LocalizedStringKey

    var body: some View {
        HStack(spacing: 12) {
            Image(systemName: icon)
                .font(.system(size: 20, weight: .bold))
            VStack(alignment: .leading, spacing: 1) {
                Text(title)
                    .font(.system(size: 17, weight: .black, design: .rounded))
                Text(subtitle)
                    .font(.system(size: 12, weight: .bold, design: .rounded))
                    .opacity(0.85)
            }
            Spacer(minLength: 4)
            Image(systemName: "play.rectangle.fill")
                .font(.system(size: 18))
                .opacity(0.85)
        }
        .padding(.horizontal, 16)
        .frame(maxWidth: .infinity)
        .frame(height: 56)
    }
}

// MARK: - Daily Challenge Tier Badge

private struct DailyChallengeTierBadge: View {
    let tier: DailyChallengeTier

    private var tierColor: Color {
        switch tier {
        case .bronze: return Color(red: 0.93, green: 0.62, blue: 0.35)
        case .silver: return Color(white: 0.85)
        case .gold:   return Color.candyGold
        }
    }

    var body: some View {
        HStack(spacing: 6) {
            Image(systemName: "medal.fill")
            Text("\(tier.label) · +\(tier.xpReward) XP")
        }
        .font(.system(size: 15, weight: .black, design: .rounded))
        .foregroundStyle(tierColor)
        .candyChip()
    }
}

// MARK: - Stat Tile

private struct StatTile: View {
    let label: LocalizedStringKey
    let value: String

    var body: some View {
        VStack(spacing: 2) {
            Text(value)
                .font(.system(size: 22, weight: .black, design: .rounded))
                .foregroundStyle(.white)
            Text(label)
                .font(.system(size: 10, weight: .heavy, design: .rounded))
                .tracking(0.6)
                .foregroundStyle(.white.opacity(0.6))
                .lineLimit(1)
                .minimumScaleFactor(0.8)
        }
        .frame(maxWidth: .infinity)
        .padding(.vertical, 10)
        .background(RoundedRectangle(cornerRadius: 14, style: .continuous).fill(Color.candyInk.opacity(0.45)))
        .overlay(RoundedRectangle(cornerRadius: 14, style: .continuous).strokeBorder(.white.opacity(0.1), lineWidth: 1))
        .accessibilityElement(children: .combine)
    }
}
