import StoreKit
import SwiftUI

/// Root view that handles navigation between menu and game screens.
struct ContentView: View {
    @AppStorage("hasSeenOnboarding") private var hasSeenOnboarding = false
    @State private var selectedMode: GameMode?
    @State private var viewModel = GameViewModel()
    @State private var showDailyReward = false
    @State private var achievementToast: Achievement?
    @State private var missionToast: DailyMission?
    @State private var levelToast: Int?
    private let network = NetworkMonitor.shared
    private let ads = AdManager.shared
    @Environment(\.scenePhase) private var scenePhase
    /// Apple's "Enjoying Stack & Blast?" rating prompt (see maybeAskForReview)
    @Environment(\.requestReview) private var requestReview
    /// Day key of the last daily-reward check, to re-check when the app resumes on a new day.
    @State private var lastDailyRewardCheckDay = ""

    /// Whether this launch is a CI screenshot run (always false in Release builds).
    private var isScreenshotRun: Bool {
        #if DEBUG
        return ScreenshotScenario.current != nil
        #else
        return false
        #endif
    }

    var body: some View {
        ZStack {
            if !hasSeenOnboarding {
                OnboardingView {
                    withAnimation {
                        hasSeenOnboarding = true
                    }
                }
                .transition(.opacity)
            } else if selectedMode != nil {
                // Active game
                GameView(viewModel: viewModel)
                    .transition(.opacity)

                // Game over overlay — hidden during bomb placement, and held back until the
                // final blast animation has played (the engine reports game over instantly)
                if viewModel.engine.state == .gameOver && !viewModel.isBombMode && !viewModel.isAnimating {
                    GameOverView(
                        viewModel: viewModel,
                        onPlayAgain: {
                            leaveFinishedGame {
                                if viewModel.gameMode == .dailyChallenge {
                                    // One Daily per day; changing the mode starts Classic (see below)
                                    selectedMode = .classic
                                } else {
                                    viewModel.startGame(mode: viewModel.gameMode)
                                }
                            }
                        },
                        onMainMenu: {
                            leaveFinishedGame { withAnimation { selectedMode = nil } }
                        }
                    )
                    .transition(.opacity)
                    // After a few games: ask for a rating, once
                    .task { await maybeAskForReview() }
                }
            } else {
                // Main menu
                MenuView(selectedMode: $selectedMode)
                    .transition(.opacity)
            }

            // Toasts: new levels, unlocked achievements and completed missions (stacked if several appear).
            // Purely informational, so touches pass through to the game underneath.
            VStack(spacing: 8) {
                if let level = levelToast {
                    RewardToast(icon: "star.circle.fill", caption: "Level up!", title: levelUpText(level))
                        .transition(.move(edge: .top).combined(with: .opacity))
                }
                if let achievement = achievementToast {
                    RewardToast(icon: achievement.icon, caption: "Achievement unlocked!",
                                title: achievement.name, xp: achievement.xpReward)
                        .transition(.move(edge: .top).combined(with: .opacity))
                }
                if let mission = missionToast {
                    RewardToast(icon: "checkmark.circle.fill", caption: "Mission complete!",
                                title: mission.title, xp: mission.reward)
                        .transition(.move(edge: .top).combined(with: .opacity))
                }
                Spacer()
            }
            .padding(.top, 60)
            .allowsHitTesting(false)

            if ads.isLoadingOffer {
                LoadingAdView().transition(.opacity)
            }
            if isOffline {
                OfflineView().transition(.opacity)
            }
        }
        .animation(.easeInOut(duration: 0.25), value: isOffline)
        .animation(.easeInOut(duration: 0.2), value: ads.isLoadingOffer)
        .animation(.easeInOut(duration: 0.3), value: selectedMode)
        .preferredColorScheme(.dark)
        .onChange(of: selectedMode) { _, newMode in
            if let mode = newMode {
                viewModel.startOrResume(mode: mode)
            } else {
                // Returned to menu — check daily reward
                checkDailyReward()
            }
        }
        .onChange(of: isOffline) { _, offline in
            if offline {
                viewModel.pauseIfPlaying()
                showDailyReward = false // a sheet would lie on top of the offline screen
            } else {
                ads.refresh()
                checkDailyReward()
            }
        }
        // Every way an ad can be missing ends up here, so the player is always told
        .alert("No ad right now", isPresented: Binding(get: { ads.notice != nil }, set: { if !$0 { ads.notice = nil } })) {
            Button("OK", role: .cancel) {}
        } message: {
            Text(ads.notice ?? "")
        }
        // Privacy, tracking and Game Center questions wait until onboarding is done, so a new
        // player sees the game before any system dialog — and then only one at a time
        .task(id: hasSeenOnboarding) {
            guard hasSeenOnboarding, !isScreenshotRun else { return }
            // The daily reward opens half a second after the menu: let the player claim it first
            try? await Task.sleep(for: .seconds(1.5))
            while showDailyReward && !Task.isCancelled { try? await Task.sleep(for: .seconds(0.5)) }
            guard !Task.isCancelled else { return }
            ads.start()
            LeaderboardManager.shared.configure()
        }
        // Tutorial finished or skipped: straight into a real game
        // (changing the mode starts Classic via onChange(of: selectedMode) above)
        .onChange(of: viewModel.tutorialFinished) { _, finished in
            if finished {
                viewModel.tutorialFinished = false
                selectedMode = .classic
            }
        }
        .onChange(of: viewModel.wantsQuitToMenu) { _, wantsQuit in
            guard wantsQuit else { return }
            viewModel.wantsQuitToMenu = false
            ads.showInterstitialIfDue { withAnimation { selectedMode = nil } }
        }
        // Show daily reward popup on first appear
        .onAppear {
            #if DEBUG
            if let scenario = ScreenshotScenario.current {
                hasSeenOnboarding = scenario != "onboarding"
                stageScreenshot(scenario)
                return
            }
            #endif
            checkDailyReward()
        }
        // ...and when the app comes back to the foreground on a new day
        // (iOS can keep the app suspended overnight, so onAppear won't run again)
        .onChange(of: scenePhase) { _, phase in
            guard phase == .active else { return }
            MissionManager.shared.refreshIfNewDay()
            if hasSeenOnboarding && !isScreenshotRun { ads.refresh() }
            if DailyChallengeDate.key() != lastDailyRewardCheckDay {
                checkDailyReward()
            }
        }
        .sheet(isPresented: $showDailyReward) {
            DailyRewardPopupView()
        }
        // New levels, one toast after the other
        .task(id: LevelManager.shared.levelUps.first) {
            guard let level = LevelManager.shared.levelUps.first else { return }
            AnalyticsManager.shared.logLevelUp(level: level)
            withAnimation { levelToast = level }
            try? await Task.sleep(for: .seconds(3))
            withAnimation { levelToast = nil }
            try? await Task.sleep(for: .seconds(0.4))
            if !LevelManager.shared.levelUps.isEmpty { LevelManager.shared.levelUps.removeFirst() }
        }
        // Achievements, one toast after the other
        .task(id: AchievementManager.shared.toastQueue.first?.id) {
            guard let achievement = AchievementManager.shared.toastQueue.first else { return }
            withAnimation { achievementToast = achievement }
            try? await Task.sleep(for: .seconds(2.5))
            withAnimation { achievementToast = nil }
            try? await Task.sleep(for: .seconds(0.4))
            // Moving on changes the task's id, which starts the next toast
            if !AchievementManager.shared.toastQueue.isEmpty { AchievementManager.shared.toastQueue.removeFirst() }
        }
        // Completed missions: a newer one replaces the older, and restarts the time
        .onChange(of: MissionManager.shared.recentlyCompleted) { _, mission in
            guard let mission else { return }
            withAnimation { missionToast = mission }
            MissionManager.shared.recentlyCompleted = nil
        }
        .task(id: missionToast) {
            guard missionToast != nil, (try? await Task.sleep(for: .seconds(3))) != nil else { return }
            withAnimation { missionToast = nil }
        }
    }

    /// "Level 5 · new skin: Candy", or only the level when it unlocks nothing.
    private func levelUpText(_ level: Int) -> String {
        guard let skin = SkinManager.shared.skin(unlockedAt: level) else { return String(localized: "Level \(level)") }
        return String(localized: "Level \(level) · new skin: \(skin.name)")
    }

    /// The game is only playable online. (Onboarding isn't blocked: it needs nothing.)
    private var isOffline: Bool {
        #if DEBUG
        if ScreenshotScenario.current == "offline" { return true }
        #endif
        return network.isOffline && hasSeenOnboarding && !isScreenshotRun
    }

    /// Between games: count the finished one, show an ad if it's time, then go on.
    private func leaveFinishedGame(then next: @escaping () -> Void) {
        ads.gameFinished()
        ads.showInterstitialIfDue(then: next)
    }

    #if DEBUG
    /// Set up the screen a CI screenshot scenario asks for (see `ScreenshotScenario`).
    private func stageScreenshot(_ scenario: String) {
        switch scenario {
        case "tutorial":
            selectedMode = .tutorial
        case "classic":
            selectedMode = .classic
        case "board", "gameover":
            if scenario == "gameover" {
                // A previous best to beat (→ NEW BEST)
                ScoreManager.shared.submitScore(2_980, mode: .classic, gridSize: SettingsManager.shared.gridSize)
            }
            selectedMode = .classic
            // Give the game screen a moment to appear, then swap in the hand-made board
            DispatchQueue.main.asyncAfter(deadline: .now() + 2) {
                viewModel.stageScreenshot(scenario)
            }
        case "missions":
            // Some progress to show: one mission done, two under way.
            // (MenuView opens the missions sheet in this scenario.)
            let missions = MissionManager.shared
            for _ in 0..<14 { missions.record(.piecePlaced) }
            for color in [BlockColor.blue, .coral, .green, .blue] {
                missions.record(.blast(color: color, size: 11))
            }
            missions.record(.combo(2))
            missions.record(.score(1_250))
        default:
            break // "menu", "onboarding"
        }
    }
    #endif

    /// Ask for an App Store rating, once, after a few games — ReviewPromptManager has the rules.
    /// Apple's own prompt does the asking and decides whether it really appears (never in
    /// TestFlight builds). No rewards: the App Store rules forbid them.
    @MainActor
    private func maybeAskForReview() async {
        guard !isScreenshotRun else { return }
        // Let the NEW BEST ribbon land first. If the player leaves the screen before
        // that, SwiftUI cancels this task and the sleep throws — then we don't ask.
        do {
            try await Task.sleep(for: .seconds(1.5))
        } catch {
            return
        }
        let reviews = ReviewPromptManager.shared
        let isHappyMoment = (viewModel.isNewBest && viewModel.bestScoreBeforeGame > 0)
            || viewModel.dailyChallengeTier == .gold
        guard reviews.shouldAsk(isHappyMoment: isHappyMoment,
                                gamesPlayed: StatsManager.shared.totalGamesPlayed) else { return }
        reviews.didAsk()
        ads.postponeInterstitial() // not a rating prompt and an ad right after each other
        requestReview()
    }

    private func checkDailyReward() {
        guard !isScreenshotRun else { return }
        lastDailyRewardCheckDay = DailyChallengeDate.key()
        // The app may have been suspended for days — make sure the popup shows the right day
        StreakManager.shared.resetStreakIfDayWasMissed()
        if hasSeenOnboarding && selectedMode == nil && !isOffline && !StreakManager.shared.hasClaimedToday {
            // Small delay to let the view settle
            DispatchQueue.main.asyncAfter(deadline: .now() + 0.5) {
                if selectedMode == nil && !isOffline { showDailyReward = true }
            }
        }
    }
}

// MARK: - CI Screenshots

#if DEBUG
/// CI screenshots only: launching with the environment variable SCREENSHOT_SCENARIO
/// (onboarding, menu, missions, tutorial, classic, board, gameover) jumps straight to that screen,
/// with some staged content, and skips onboarding, ads, sign-in prompts and popups.
/// Not compiled into Release (TestFlight / App Store) builds.
/// See .github/ci/screenshots.sh.
enum ScreenshotScenario {
    static let current = ProcessInfo.processInfo.environment["SCREENSHOT_SCENARIO"]
}
#endif
