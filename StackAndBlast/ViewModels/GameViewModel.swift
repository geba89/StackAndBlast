import Foundation
import Observation
import UIKit

/// Bridges the GameEngine to the view layer (SwiftUI + SpriteKit).
/// Translates user actions (drag-and-drop) into engine calls and exposes
/// observable state for the UI.
@Observable
final class GameViewModel {

    let engine = GameEngine()

    /// Reference to the SpriteKit scene for pushing visual updates.
    weak var scene: GameScene?

    /// The piece currently being dragged, if any.
    var draggedPiece: Piece?

    /// The grid position the dragged piece is hovering over.
    var hoverPosition: GridPosition?

    /// Whether the current hover position is a valid placement.
    var isHoverValid: Bool {
        guard let piece = draggedPiece, let origin = hoverPosition else { return false }
        return engine.canPlace(piece, at: origin)
    }

    /// Whether blast animations are currently playing.
    var isAnimating: Bool = false

    /// Current cascade combo level (for HUD display). 0 = no combo active.
    var currentCombo: Int = 0

    /// Whether the game is paused.
    var isPaused: Bool = false

    /// Whether the user wants to return to the main menu.
    var wantsQuitToMenu: Bool = false

    /// The current game mode.
    var gameMode: GameMode = .classic

    /// RESTART is offered for every mode except the Daily Challenge (one attempt per day).
    var canRestart: Bool { gameMode != .dailyChallenge }

    // MARK: - Personal Best

    /// The player's best score in this mode before this game started.
    private(set) var bestScoreBeforeGame = 0

    /// Whether the mid-game "NEW BEST!" banner was already shown this game.
    private var hasCelebratedNewBest = false

    /// Whether this game beats the player's previous best for the mode.
    var isNewBest: Bool { engine.score > 0 && engine.score > bestScoreBeforeGame }

    // MARK: - Tutorial

    /// The lessons of the running tutorial.
    private var tutorialLessons: [TutorialLesson] = []

    /// Current lesson index; `tutorialLessons.count` means the final "you're ready" card.
    private var tutorialLessonIndex = 0

    /// Whether the current lesson's move has been made (its result is showing).
    private var tutorialMoveDone = false

    /// Set when the player finishes or skips the tutorial — ContentView then starts a real game.
    var tutorialFinished = false

    /// The lesson being played, if any.
    private var currentTutorialLesson: TutorialLesson? {
        guard gameMode == .tutorial, tutorialLessons.indices.contains(tutorialLessonIndex) else { return nil }
        return tutorialLessons[tutorialLessonIndex]
    }

    /// What the tutorial's instruction card at the top of the screen shows.
    struct TutorialCard {
        let step: String
        let title: String
        let message: String
        /// NEXT / LET'S PLAY!, or `nil` while waiting for the player's move.
        let buttonTitle: String?
        let canSkip: Bool
    }

    /// The card for the current tutorial step (`nil` outside the tutorial).
    var tutorialCard: TutorialCard? {
        guard gameMode == .tutorial else { return nil }

        if let lesson = currentTutorialLesson {
            return TutorialCard(
                step: "\(tutorialLessonIndex + 1)/\(tutorialLessons.count)",
                title: lesson.title,
                message: tutorialMoveDone ? lesson.result : lesson.instruction,
                buttonTitle: tutorialMoveDone ? String(localized: "NEXT") : nil,
                canSkip: true
            )
        }

        // Wrap-up: the real game's rules, for the player's chosen grid size
        let goal = GameConstants.initialMinGroupSize(forGridSize: SettingsManager.shared.gridSize)
        return TutorialCard(
            step: "🎉",
            title: String(localized: "YOU'RE READY!"),
            message: String(localized: "The GOAL at the top shows how many connected blocks a blast needs: \(goal) to start, rising as you score. Every blast charges a free booster. The game ends when no piece fits. Good luck!"),
            buttonTitle: String(localized: "LET'S PLAY!"),
            canSkip: false
        )
    }

    /// The tutorial card's button: next lesson, or leave the tutorial after the last one.
    func tutorialButtonTapped() {
        guard gameMode == .tutorial else { return }
        if tutorialLessonIndex < tutorialLessons.count {
            loadTutorialLesson(tutorialLessonIndex + 1)
        } else {
            finishTutorial()
        }
    }

    /// SKIP, or LET'S PLAY! on the last card.
    func finishTutorial() {
        UserDefaults.standard.set(true, forKey: "hasCompletedTutorial")
        scene?.clearTutorialTarget()
        tutorialFinished = true
    }

    /// Set up lesson `index` (or the wrap-up card when past the last lesson).
    private func loadTutorialLesson(_ index: Int) {
        tutorialLessonIndex = index
        tutorialMoveDone = false
        scene?.clearTutorialTarget()

        // The wrap-up card keeps whatever is left on the board
        guard let lesson = currentTutorialLesson else { return }

        engine.startScenario(grid: BoardSketch.grid(lesson.board), tray: [lesson.piece],
                             minGroupSize: TutorialLesson.goal)
        scene?.updateGrid(engine.grid)
        scene?.updateTray(engine.tray)
        scene?.showTutorialTarget(cells: lesson.piece.absolutePositions(at: lesson.target))
    }

    /// Push everything the scene shows (layout, board, tray, tutorial hints) to a
    /// freshly created scene — `startGame` may have run before the scene existed.
    func syncScene() {
        scene?.setTutorialLayout(gameMode == .tutorial)
        scene?.updateGrid(engine.grid)
        scene?.updateTray(engine.tray)
        if let lesson = currentTutorialLesson, !tutorialMoveDone {
            scene?.showTutorialTarget(cells: lesson.piece.absolutePositions(at: lesson.target))
        }
    }

    // MARK: - Countdown (Blast Rush + Daily Challenge)

    /// Time remaining on the clock (seconds).
    var timeRemaining: TimeInterval = 0

    /// Timer driving the countdown.
    private var blastRushTimer: Timer?

    /// When the countdown last ticked (monotonic clock), so each tick subtracts the
    /// real elapsed time — a `Timer` fires late whenever the main thread is busy.
    private var lastTimerTick: TimeInterval = 0

    // MARK: - Game Over Bookkeeping

    /// Whether the player is in bomb placement mode (after watching ad).
    var isBombMode: Bool = false

    /// Whether the current ending has been processed. A game can report its end twice
    /// (e.g. the clock runs out while the final blast is still animating).
    private var isGameOverHandled = false

    /// The day key a Daily Challenge was started on — a run that crosses midnight
    /// still counts for the day whose pieces it used.
    private var dailyChallengeDayKey = ""

    /// What this game has already added to totals and coins.
    private var ledger = GameLedger()

    /// Bumped on every new game. Animation callbacks remember the generation they
    /// started in and do nothing if a new game has begun since (e.g. RESTART
    /// pressed from the pause menu while a cascade was still animating).
    private var gameGeneration = 0

    // MARK: - Coins

    /// Coins earned in the current game (for display on game over screen).
    var coinsEarnedThisGame: Int { ledger.coinsEarned }

    /// Whether this game's coins were already doubled by watching an ad.
    var hasDoubledCoins: Bool { ledger.hasDoubledCoins }

    /// The daily challenge tier achieved (nil if not a daily challenge or not yet over).
    var dailyChallengeTier: DailyChallengeTier?

    // MARK: - Boosters

    /// Whether the player is choosing where to drop an earned bomb (during play).
    private(set) var isBombTargeting = false

    /// Seconds the last move added to the Blast Rush clock — taken back by an undo.
    private var lastMoveTimeBonus: TimeInterval = 0

    /// Whether a booster can be used right now.
    func canUse(_ booster: BoosterType) -> Bool {
        guard !isAnimating, engine.inventory.count(of: booster) > 0 else { return false }
        guard booster == .undo else { return engine.state == .playing }
        // An undo also works on the Classic game over screen, for the move that ended the game
        return engine.canUndo && (engine.state == .playing || (gameMode == .classic && !isBombMode))
    }

    // MARK: - Danger & Share

    /// Whether the board is nearly full (few ways left to place the tray).
    private(set) var isInDanger = false

    /// Colors of this game's regular blasts, in order (for the Daily Challenge share).
    private var blastColorsThisGame: [BlockColor] = []

    /// Wordle-style summary for sharing a finished Daily Challenge (nil in other modes).
    var dailyShareText: String? {
        guard gameMode == .dailyChallenge else { return nil }
        return DailyChallengeShare.text(dayKey: dailyChallengeDayKey, score: engine.score,
                                        bestCombo: engine.maxCombo, medal: dailyChallengeTier?.medalEmoji,
                                        blastColors: blastColorsThisGame)
    }

    // MARK: - Actions

    /// Continue the saved game of this mode, or start a new one if there is none.
    func startOrResume(mode: GameMode) {
        guard let saved = SavedGameStore.shared.load(mode), resume(saved) else {
            startGame(mode: mode)
            return
        }
    }

    /// Start a new game in any mode. Every new game — from the menu, PLAY AGAIN or
    /// RESTART — goes through here, so no per-game state can leak between games.
    func startGame(mode: GameMode) {
        resetForNewGame(mode: mode)
        SavedGameStore.shared.delete(mode)

        switch mode {
        case .classic:
            engine.startNewGame()
        case .blastRush:
            // Always 9×9, so everyone on the leaderboard plays the same game
            engine.startNewGame(gridSize: GameConstants.dailyChallengeGridSize)
            startCountdown(from: GameConstants.blastRushDuration)
        case .dailyChallenge:
            dailyChallengeDayKey = DailyChallengeDate.key()
            engine.startDailyChallenge(dayKey: dailyChallengeDayKey)
            // The attempt counts from here, so closing the app can't buy another try
            // (the run itself is saved and can be continued)
            markDailyChallengePlayed()
            startCountdown(from: GameConstants.dailyChallengeDuration)
        case .tutorial:
            tutorialLessons = TutorialLesson.all
            loadTutorialLesson(0)
        }

        bestScoreBeforeGame = ScoreManager.shared.highScore(for: mode, gridSize: GameConstants.gridSize)
        syncScene()
        saveGame()

        AnalyticsManager.shared.logGameStart(mode: mode.analyticsName)
    }

    private func resume(_ saved: SavedGame) -> Bool {
        // Yesterday's Daily is over
        if saved.mode == .dailyChallenge && saved.dayKey != DailyChallengeDate.key() { return false }
        resetForNewGame(mode: saved.mode)
        guard engine.restore(saved.engine) else { return false }

        dailyChallengeDayKey = saved.dayKey
        bestScoreBeforeGame = saved.bestScoreBeforeGame
        hasCelebratedNewBest = isNewBest
        blastColorsThisGame = saved.blastColors
        ledger = saved.ledger
        syncScene()
        updateDanger()
        if saved.mode != .classic {
            startCountdown(from: saved.timeRemaining)
            pauseIfPlaying() // the clock waits until the player is ready
        }
        return true
    }

    /// Write the running game to disk, so nothing is lost if iOS closes the app.
    private func saveGame() {
        guard gameMode != .tutorial, let state = engine.savedState else { return }
        // Nothing to continue before the first move. (The Daily is different: it's the day's only try.)
        guard engine.piecesPlaced > 0 || gameMode == .dailyChallenge else { return }
        SavedGameStore.shared.save(SavedGame(
            mode: gameMode, engine: state, timeRemaining: timeRemaining, dayKey: dailyChallengeDayKey,
            bestScoreBeforeGame: bestScoreBeforeGame, blastColors: blastColorsThisGame, ledger: ledger))
    }

    /// RESTART from the pause menu: a fresh game in the same mode.
    func restart() {
        guard canRestart else { return }
        recordResults()
        AdManager.shared.gameFinished()
        AdManager.shared.showInterstitialIfDue { [self] in startGame(mode: gameMode) }
    }

    func togglePause() {
        if engine.state == .playing {
            engine.pause()
            isPaused = true
            saveGame()
        } else if engine.state == .paused {
            engine.resume()
            isPaused = false
        }
    }

    /// Pause automatically when the app leaves the foreground (incoming call, app
    /// switcher, Control Center) so the clock doesn't keep running behind the player's back.
    func pauseIfPlaying() {
        // The tutorial has no clock (and no pause menu)
        guard engine.state == .playing, gameMode != .tutorial else { return }
        engine.pause()
        isPaused = true
        saveGame()
    }

    /// QUIT from the pause menu. A Classic game stays saved (the menu shows CONTINUE);
    /// timed games are over.
    func quitToMenu() {
        isPaused = false
        stopCountdown()
        if gameMode == .classic {
            submitBestScores()
            saveGame()
        } else {
            recordResults()
            SavedGameStore.shared.delete(gameMode)
            AdManager.shared.gameFinished()
        }

        wantsQuitToMenu = true
    }

    func beginDrag(piece: Piece) {
        draggedPiece = piece
    }

    /// Whether a piece may be dropped at this origin (the scene's ghost preview and
    /// drop handling both ask here, so the rules live in one place).
    func canDrop(_ piece: Piece, at origin: GridPosition) -> Bool {
        // In a tutorial lesson the piece has to go on the highlighted cells
        if let lesson = currentTutorialLesson {
            return !tutorialMoveDone && origin == lesson.target && engine.canPlace(piece, at: origin)
        }
        return engine.canPlace(piece, at: origin)
    }

    func updateHover(position: GridPosition) {
        hoverPosition = position
    }

    func endDrag() {
        defer {
            draggedPiece = nil
            hoverPosition = nil
        }

        guard let piece = draggedPiece, let origin = hoverPosition else { return }

        let goalBeforeMove = engine.currentMinGroupSize
        let result = engine.placePiece(piece, at: origin)

        guard result.success else {
            // E.g. the clock ran out mid-drag — put the faded piece back in the tray
            scene?.updateTray(engine.tray)
            return
        }

        // The move counts from now on, even if the app is closed while it's still animating
        lastMoveTimeBonus = 0
        addBlastRushTimeBonus(blastCount: result.blastEvents.count)
        for event in result.blastEvents where event.powerUpSource == nil {
            blastColorsThisGame.append(event.groupColor)
        }
        saveGame()

        // Audio + haptic feedback for successful placement
        AudioManager.shared.playPlacement()
        HapticManager.shared.playPlacement()

        if gameMode == .tutorial {
            scene?.clearTutorialTarget() // the lesson's move is made
        }

        if !result.blastEvents.isEmpty, let preBlastGrid = result.preBlastGrid {
            // Blast occurred — queue animations
            isAnimating = true
            scene?.isAnimating = true
            // Combo = blasts from this single placement (a power-up's own effect isn't one,
            // here as in the engine's best combo and in missions)
            currentCombo = comboCount(of: result)

            // Show combo overlay when multiple blasts occur from one move
            if currentCombo >= 2 {
                scene?.showComboOverlay(level: currentCombo)
            }

            let generation = gameGeneration
            scene?.animateBlastSequence(
                events: result.blastEvents,
                preBlastGrid: preBlastGrid,
                finalGrid: engine.grid
            ) { [weak self] in
                // A new game may have started while this was animating — ignore it then
                guard let self, self.gameGeneration == generation else { return }
                self.isAnimating = false
                self.scene?.isAnimating = false
                self.currentCombo = 0
                self.scene?.updateTray(self.engine.tray)
                self.moveDidFinish(result, piece: piece, goalBeforeMove: goalBeforeMove)
            }
        } else {
            // No blast — just update the grid and tray immediately
            scene?.updateGrid(engine.grid)
            scene?.updateTray(engine.tray)
            moveDidFinish(result, piece: piece, goalBeforeMove: goalBeforeMove)
        }
    }

    /// Everything that happens once a move (and its animations) is over.
    private func moveDidFinish(_ result: PlacementResult, piece: Piece, goalBeforeMove: Int) {
        recordMissionProgress(for: piece, result: result)

        if result.gameOver {
            handleGameOver()
        } else if gameMode == .tutorial {
            tutorialMoveDone = true // show the lesson's result + NEXT
        } else {
            announceMilestones(goalBeforeMove: goalBeforeMove, earned: result.earnedBoosters)
        }
        updateDanger()
    }

    private func comboCount(of result: PlacementResult) -> Int {
        result.blastEvents.filter { $0.powerUpSource == nil }.count
    }

    /// Count a finished move towards the daily missions. Tutorial lessons don't count.
    private func recordMissionProgress(for piece: Piece, result: PlacementResult) {
        guard gameMode != .tutorial else { return }
        let missions = MissionManager.shared
        missions.record(piece.isPowerUp ? .powerUpUsed : .piecePlaced)
        for event in result.blastEvents where event.powerUpSource == nil {
            missions.record(.blast(color: event.groupColor, size: event.groupSize))
        }
        if comboCount(of: result) > 0 {
            missions.record(.combo(comboCount(of: result)))
        }
        missions.record(.score(engine.score))
    }

    /// Re-check whether the board is nearly full. The warning (with a heartbeat haptic)
    /// starts when the player gets into danger and stops once they escape or the game ends.
    private func updateDanger() {
        let threshold = GameConstants.dangerPlacementThreshold
        let inDanger = engine.state == .playing && gameMode != .tutorial
            && engine.placementOptionCount(limit: threshold + 1) <= threshold
        if inDanger && !isInDanger {
            HapticManager.shared.playHeartbeat()
        }
        isInDanger = inDanger
        scene?.setDangerWarning(inDanger)
    }

    /// After a move has played out: celebrate beating the previous best (once per game)
    /// and explain a GOAL increase. Shown one after the other if both happen at once.
    private func announceMilestones(goalBeforeMove: Int, earned: [BoosterType]) {
        var delay: TimeInterval = 0

        if let booster = earned.first {
            scene?.showBoosterBanner(booster)
            HapticManager.shared.playCascade()
            delay = 1.2
        }

        if !hasCelebratedNewBest && bestScoreBeforeGame > 0 && engine.score > bestScoreBeforeGame {
            hasCelebratedNewBest = true
            scene?.showNewBestBanner(previousBest: bestScoreBeforeGame, delay: delay)
            AudioManager.shared.playCascade(level: 3)
            HapticManager.shared.playCascade()
            delay += 1.4
        }

        let goal = engine.currentMinGroupSize
        if goal > goalBeforeMove {
            scene?.showGoalRaisedBanner(goal: goal, delay: delay)
        }
    }

    /// Centralized game-over handling: submit score, record stats, earn coins, check achievements.
    private func handleGameOver() {
        guard !isGameOverHandled else { return }
        isGameOverHandled = true
        isBombTargeting = false
        stopCountdown()
        SavedGameStore.shared.delete(gameMode)

        AudioManager.shared.playGameOver()
        recordResults()

        // Award coins based on score — after a continue, only the difference
        let coins = CoinManager.coinsToAward(forScore: engine.score, alreadyAwarded: ledger.coinsForScore)
        ledger.coinsForScore += coins
        ledger.coinsEarned += coins
        CoinManager.shared.earn(coins, source: "gameplay")

        // Log game over analytics
        AnalyticsManager.shared.logGameOver(
            mode: gameMode.analyticsName,
            score: engine.score,
            blasts: engine.totalBlasts,
            piecesPlaced: engine.piecesPlaced,
            maxCombo: engine.maxCombo
        )
        AnalyticsManager.shared.logCoinsEarned(amount: coins, source: "gameplay")

        // Check achievements and missions ("Play a game of Blast Rush", ...)
        AchievementManager.shared.checkAchievements()
        MissionManager.shared.record(.gameFinished(gameMode))
        updateDanger() // switch the warning off

        // Daily challenge reward
        if gameMode == .dailyChallenge {
            if let result = DailyChallengeRewardManager.shared.claimReward(score: engine.score,
                                                                           day: dailyChallengeDayKey) {
                dailyChallengeTier = result.tier
                ledger.coinsEarned += result.coins
            }
        }
    }

    func cancelDrag() {
        draggedPiece = nil
        hoverPosition = nil
    }

    // MARK: - Ad Offers

    /// CONTINUE: watch an ad, then place a bomb and play on. Classic only, once per game.
    func watchAdToContinue() {
        guard gameMode == .classic, !engine.hasContinued else { return }
        let generation = gameGeneration
        AdManager.shared.showRewarded { [weak self] in
            guard let self, self.gameGeneration == generation else { return }
            self.isBombMode = true
            AnalyticsManager.shared.logBombAdWatched(score: self.engine.score)
        }
    }

    /// DOUBLE COINS: watch an ad to get this game's coins again. The score stays as played,
    /// so the leaderboard only shows skill.
    func watchAdForDoubleCoins() {
        guard !ledger.hasDoubledCoins, ledger.coinsEarned > 0 else { return }
        let generation = gameGeneration
        AdManager.shared.showRewarded { [weak self] in
            guard let self, self.gameGeneration == generation else { return }
            let coins = self.ledger.coinsEarned
            self.ledger.hasDoubledCoins = true
            self.ledger.coinsEarned += coins
            CoinManager.shared.earn(coins, source: "double_coins_ad")
            AnalyticsManager.shared.logDoubleCoinsAdWatched(coins: coins)
        }
    }

    /// Place the bomb at the given grid position and animate the explosion.
    func placeBomb(at position: GridPosition) {
        guard isBombMode else { return }
        isBombMode = false

        let result = engine.useBomb(at: position)
        guard result.success else { return }

        if result.gameResumed {
            // The game is back on, so its next ending must be processed again
            isGameOverHandled = false
            saveGame()
        }

        // Animate the bomb explosion
        isAnimating = true
        scene?.isAnimating = true
        let generation = gameGeneration
        scene?.animateBombExplosion(result: result) { [weak self] in
            guard let self, self.gameGeneration == generation else { return }
            self.isAnimating = false
            self.scene?.isAnimating = false
            self.scene?.updateGrid(self.engine.grid)
            self.scene?.updateTray(self.engine.tray)
            self.updateDanger()

            if !result.gameResumed {
                // Board still too full — game stays over
                AudioManager.shared.playGameOver()
            }
        }
    }

    // MARK: - Boosters

    /// Tap on a booster button.
    func use(_ booster: BoosterType) {
        switch booster {
        case .bomb: toggleBombTargeting()
        case .shuffle: useShuffle()
        case .undo: useUndo()
        }
    }

    /// Start choosing a spot for the bomb, or back out (tapping the button again).
    /// The bomb is only used up when it goes off.
    private func toggleBombTargeting() {
        isBombTargeting = !isBombTargeting && canUse(.bomb)
    }

    /// Drop an earned bomb during play.
    func placeEarnedBomb(at position: GridPosition) {
        guard isBombTargeting else { return }
        isBombTargeting = false
        guard canUse(.bomb) else { return }

        let result = engine.useEarnedBomb(at: position)
        guard result.success else { return } // nothing there to clear: the player keeps the bomb
        lastMoveTimeBonus = 0
        saveGame()
        AnalyticsManager.shared.logBoosterUsed(type: "bomb")

        isAnimating = true
        scene?.isAnimating = true
        let generation = gameGeneration
        scene?.animateBombExplosion(result: result) { [weak self] in
            guard let self, self.gameGeneration == generation else { return }
            self.isAnimating = false
            self.scene?.isAnimating = false
            self.scene?.updateGrid(self.engine.grid)
            self.scene?.updateTray(self.engine.tray)
            self.updateDanger()
        }
    }

    private func useShuffle() {
        guard canUse(.shuffle), engine.shuffleTray() else { return }
        isBombTargeting = false
        lastMoveTimeBonus = 0
        scene?.updateTray(engine.tray)
        updateDanger()
        AudioManager.shared.playPlacement()
        HapticManager.shared.playPlacement()
        AnalyticsManager.shared.logBoosterUsed(type: "shuffle")
        if engine.state == .gameOver {
            handleGameOver() // completely full board: no piece can ever fit
        } else {
            saveGame()
        }
    }

    /// Take back the last move, also right after it ended a Classic game.
    func useUndo() {
        guard canUse(.undo) else { return }
        let wasGameOver = engine.state == .gameOver
        guard engine.undoLastMove() else { return }
        isBombTargeting = false
        if wasGameOver {
            isGameOverHandled = false // the game is back on
        }

        // Blast Rush: the undone move's time bonus goes too
        timeRemaining = max(0, timeRemaining - lastMoveTimeBonus)
        lastMoveTimeBonus = 0
        saveGame()

        scene?.updateGrid(engine.grid)
        scene?.updateTray(engine.tray)
        updateDanger()
        AudioManager.shared.playSwap()
        HapticManager.shared.playPlacement()
        AnalyticsManager.shared.logBoosterUsed(type: "undo")
    }

    // MARK: - Private Helpers

    /// Reset every piece of per-game UI state before a new game starts.
    private func resetForNewGame(mode: GameMode) {
        gameGeneration += 1 // orphan any animation still running from the last game
        scene?.cancelAnimations()
        stopCountdown()

        gameMode = mode
        hasCelebratedNewBest = false
        isPaused = false
        wantsQuitToMenu = false
        isAnimating = false
        currentCombo = 0
        draggedPiece = nil
        hoverPosition = nil
        isBombMode = false
        isBombTargeting = false
        ledger = GameLedger()
        isGameOverHandled = false
        dailyChallengeTier = nil
        dailyChallengeDayKey = ""
        timeRemaining = 0
        tutorialFinished = false
        tutorialMoveDone = false
        tutorialLessonIndex = 0
        scene?.clearTutorialTarget()
        lastMoveTimeBonus = 0
        blastColorsThisGame = []
        isInDanger = false
        scene?.setDangerWarning(false)
    }

    /// Add this game to the totals and best scores: at every ending, and when the player
    /// quits or restarts. Safe to call again after a continue or an undo — only what was
    /// added since the last call counts.
    private func recordResults() {
        guard gameMode != .tutorial else { return } // lessons aren't real games
        submitBestScores()
        StatsManager.shared.recordGameTotals(
            score: max(0, engine.score - ledger.score),
            blasts: max(0, engine.totalBlasts - ledger.blasts),
            piecesPlaced: max(0, engine.piecesPlaced - ledger.pieces),
            isNewGame: !ledger.isCounted
        )
        ledger.isCounted = true
        ledger.score = max(ledger.score, engine.score)
        ledger.blasts = max(ledger.blasts, engine.totalBlasts)
        ledger.pieces = max(ledger.pieces, engine.piecesPlaced)
    }

    private func submitBestScores() {
        ScoreManager.shared.submitScore(engine.score, mode: gameMode, gridSize: GameConstants.gridSize)
        LeaderboardManager.shared.submitScore(engine.score, mode: gameMode, gridSize: GameConstants.gridSize)
        StatsManager.shared.updateBests(score: engine.score, maxCombo: engine.maxCombo,
                                        piecesPlaced: engine.piecesPlaced)
    }

    /// Remember that today's Daily Challenge was played (the menu shows "DAILY COMPLETED").
    private func markDailyChallengePlayed() {
        UserDefaults.standard.set(dailyChallengeDayKey, forKey: "lastDailyChallengeDate")
        DailyChallengeRewardManager.shared.recordPlayed(day: dailyChallengeDayKey)
        ReminderManager.shared.reschedule() // no reminder needed today any more
    }

    // MARK: - Countdown

    private func startCountdown(from seconds: TimeInterval) {
        timeRemaining = seconds
        lastTimerTick = ProcessInfo.processInfo.systemUptime
        blastRushTimer = Timer.scheduledTimer(withTimeInterval: 0.1, repeats: true) { [weak self] _ in
            self?.tickCountdown()
        }
    }

    private func tickCountdown() {
        // Subtract the real time since the last tick, capped so one long stall
        // (e.g. the app being suspended) can't eat the clock in a single tick
        let now = ProcessInfo.processInfo.systemUptime
        let elapsed = min(now - lastTimerTick, 0.25)
        lastTimerTick = now

        // The clock only runs while the player can act: not when paused or over, and not while
        // a blast plays out (big chains used to cost the player seconds)
        guard engine.state == .playing, !isAnimating else { return }

        timeRemaining -= elapsed
        if timeRemaining <= 0 {
            timeRemaining = 0
            stopCountdown()
            engine.endGame()
            handleGameOver()
        }
    }

    private func stopCountdown() {
        blastRushTimer?.invalidate()
        blastRushTimer = nil
    }

    /// Add bonus time for blasts in Blast Rush mode (GDD: +5s per blast).
    private func addBlastRushTimeBonus(blastCount: Int) {
        guard gameMode == .blastRush, blastCount > 0 else { return }
        let bonus = GameConstants.blastRushTimeBonusPerBlast * Double(blastCount)
        timeRemaining += bonus
        lastMoveTimeBonus = bonus // an undo takes it back
    }

    // MARK: - CI Screenshots

    #if DEBUG
    /// CI screenshots only (see `ScreenshotScenario`): replace the Classic game that just
    /// started with a hand-made position. Not compiled into Release builds.
    /// - "board": a crowded board (danger warning on) with a blue piece held over the gap
    ///   between two blue groups, so the drop preview shows a 10-block blast.
    /// - "gameover": one free cell left; the last move is played for real, so the game
    ///   over screen (NEW BEST, UNDO) appears exactly as in a normal game.
    func stageScreenshot(_ scenario: String) {
        switch scenario {
        case "board":
            engine.startScenario(grid: BoardSketch.grid([
                "Y Y C C P P G . K",
                "Y G G C P K G G K",
                "P G B C C K K Y Y",
                "P P B B Y B K Y G",
                "G P Y B . B C C G",
                "G Y Y G . B P C G",
                "K K Y G G B P C Y",
                "C K P P G Y P K Y",
                "C . K P G Y Y K K",
            ]), tray: [
                Piece(cells: PieceDefinitions.dominoV.cells, color: .blue),
                Piece(cells: PieceDefinitions.lineH3.cells, color: .yellow),
                Piece(cells: PieceDefinitions.dot.cells, color: .pink),
            ], minGroupSize: nil, score: 460)
            syncScene()
            updateDanger()
            scene?.debugHoldFirstPiece(over: GridPosition(row: 4, col: 4))

        case "gameover":
            engine.startScenario(grid: BoardSketch.grid([
                "Y Y C C P P G G K",
                "Y G G C P K G G K",
                "P G B C C K K Y Y",
                "P P B B Y B K Y G",
                "G P Y B P B C C G",
                "G Y Y G P B P C G",
                "K K Y G G B P C Y",
                "C K P P G Y P K Y",
                "C . K P G Y Y K K",
            ]), tray: [
                Piece(cells: PieceDefinitions.dot.cells, color: .green),
                Piece(cells: PieceDefinitions.dominoH.cells, color: .pink),
            ], minGroupSize: nil, score: 3_149)
            syncScene()
            // The same calls the scene makes for a finger drag: the dot fills the last
            // cell and the pink domino has nowhere to go → game over
            beginDrag(piece: engine.tray[0])
            updateHover(position: GridPosition(row: 8, col: 1))
            endDrag()

        default:
            break
        }
    }
    #endif
}
