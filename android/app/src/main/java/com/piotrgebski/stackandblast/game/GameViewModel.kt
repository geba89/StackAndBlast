package com.piotrgebski.stackandblast.game

import android.os.SystemClock
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableDoubleStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.piotrgebski.stackandblast.AppContainer
import com.piotrgebski.stackandblast.R
import com.piotrgebski.stackandblast.data.GameLedger
import com.piotrgebski.stackandblast.data.SavedGame
import com.piotrgebski.stackandblast.data.Wallet
import com.piotrgebski.stackandblast.engine.BoardSketch
import com.piotrgebski.stackandblast.engine.BombResult
import com.piotrgebski.stackandblast.engine.GameEngine
import com.piotrgebski.stackandblast.engine.PlacementResult
import com.piotrgebski.stackandblast.engine.TutorialLesson
import com.piotrgebski.stackandblast.model.BlockColor
import com.piotrgebski.stackandblast.model.BoosterInventory
import com.piotrgebski.stackandblast.model.BoosterType
import com.piotrgebski.stackandblast.model.DailyChallengeDate
import com.piotrgebski.stackandblast.model.DailyTier
import com.piotrgebski.stackandblast.model.GameConstants
import com.piotrgebski.stackandblast.model.GameMode
import com.piotrgebski.stackandblast.model.GameState
import com.piotrgebski.stackandblast.model.GridPosition
import com.piotrgebski.stackandblast.model.MissionEvent
import com.piotrgebski.stackandblast.model.Piece
import com.piotrgebski.stackandblast.model.PowerUpType
import com.piotrgebski.stackandblast.model.grouped
import com.piotrgebski.stackandblast.services.Sound
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** What the screens show of a game. The engine itself can't be observed, so this is a snapshot of it. */
data class GameUi(
    val mode: GameMode = GameMode.CLASSIC,
    val state: GameState = GameState.MENU,
    val gridSize: Int = GameConstants.DEFAULT_GRID_SIZE,
    val score: Int = 0,
    val goal: Int = 0,
    val blasts: Int = 0,
    val maxCombo: Int = 0,
    val pieces: Int = 0,
    val inventory: BoosterInventory = BoosterInventory.disabled,
    val hasContinued: Boolean = false,
    /** Best score of this mode before the game started. */
    val bestBefore: Int = 0,
    /** A blast is playing; the board doesn't take input. */
    val isAnimating: Boolean = false,
    /** Blasts of the move being shown. */
    val combo: Int = 0,
    val canUndo: Boolean = false,
    /** Choosing where the bomb of a continue goes. */
    val isContinuing: Boolean = false,
    /** Choosing where an earned bomb goes. */
    val isTargeting: Boolean = false,
    val coinsEarned: Int = 0,
    val hasDoubledCoins: Boolean = false,
    val tier: DailyTier? = null,
    val dayKey: String = "",
    /** Lesson being played; the number of lessons means the closing card. */
    val lesson: Int = 0,
    val lessonDone: Boolean = false,
) {
    val isNewBest: Boolean get() = score > bestBefore && score > 0
    val isPaused: Boolean get() = state == GameState.PAUSED
    val isTimed: Boolean get() = mode == GameMode.BLAST_RUSH || mode == GameMode.DAILY_CHALLENGE

    /** The final blast plays out before the game over card covers it. */
    val showsGameOver: Boolean get() = state == GameState.GAME_OVER && !isContinuing && !isAnimating

    /** Whether [booster] can be used right now. */
    fun canUse(booster: BoosterType): Boolean = when {
        isAnimating || inventory.count(booster) == 0 -> false
        // An undo also takes back the move that ended a Classic game
        booster == BoosterType.UNDO ->
            canUndo && (state == GameState.PLAYING || (mode == GameMode.CLASSIC && showsGameOver))
        else -> state == GameState.PLAYING
    }
}

/**
 * Runs a game: passes the player's moves to the [GameEngine], shows the results on the
 * [BoardScene], and takes care of the clock, saving, coins, missions and game over.
 */
class GameViewModel(private val app: AppContainer) : ViewModel(), BoardInput, BlastFeedback {
    override val engine = GameEngine()
    val scene = BoardScene(this)

    var ui by mutableStateOf(GameUi())
        private set

    /** Seconds on the clock. Apart from [ui], so ten ticks a second only redraw the clock. */
    var timeRemaining by mutableDoubleStateOf(0.0)
        private set

    private var mode = GameMode.CLASSIC
    private var bestBefore = 0
    private var hasCelebratedBest = false
    private var ledger = GameLedger()
    private var tier: DailyTier? = null
    private var dayKey = ""
    private var blastColors = mutableListOf<BlockColor>()
    private var lessons: List<TutorialLesson> = emptyList()
    private var lesson = 0
    private var lessonDone = false
    private var isContinuing = false
    private var isTargeting = false
    private var combo = 0

    /** A game can end twice, e.g. when the clock runs out while the last blast plays. */
    private var isGameOverHandled = false

    /** Seconds the last move added to the clock; an undo takes them back. */
    private var lastBonus = 0.0

    /** Changes with every new game, so a late ad reward can't reach the wrong one. */
    private var generation = 0
    private var animation: Job? = null
    private var clock: Job? = null

    private val isAnimating: Boolean get() = animation?.isActive == true

    /** Colours of this game's blasts, for sharing. */
    val sharedColors: List<BlockColor> get() = blastColors

    private fun refresh(animating: Boolean = isAnimating) {
        ui = GameUi(
            mode, engine.state, engine.gridSize, engine.score, engine.currentMinGroupSize, engine.totalBlasts,
            engine.maxCombo, engine.piecesPlaced, engine.inventory, engine.hasContinued, bestBefore, animating, combo,
            engine.canUndo, isContinuing, isTargeting, ledger.coinsEarned, ledger.hasDoubledCoins, tier, dayKey, lesson, lessonDone,
        )
    }

    // region Starting, pausing, leaving

    /** Whether a game is on the screen; after Android closed the app in the background it isn't. */
    val hasGame: Boolean get() = engine.state != GameState.MENU

    /** Continue the saved game of [mode], or start a new one. */
    fun startOrResume(mode: GameMode) {
        val saved = app.savedGames.load(mode)
        if (saved == null || !resume(saved)) start(mode)
    }

    /** Start a new game. Everything that belongs to the previous one is reset here. */
    fun start(mode: GameMode) {
        reset(mode)
        app.savedGames.delete(mode)
        when (mode) {
            GameMode.CLASSIC -> engine.startNewGame(app.settings.gridSize)
            GameMode.BLAST_RUSH -> {
                engine.startNewGame(GameConstants.FIXED_GRID_SIZE)
                startClock(GameConstants.BLAST_RUSH_SECONDS)
            }
            GameMode.DAILY_CHALLENGE -> {
                dayKey = DailyChallengeDate.key()
                engine.startDailyChallenge(dayKey)
                // Used up from here on, so closing the app can't buy another try. The run itself is saved.
                app.daily.recordPlayed(dayKey)
                app.reminders.reschedule()
                startClock(GameConstants.DAILY_CHALLENGE_SECONDS)
            }
            GameMode.TUTORIAL -> {
                lessons = TutorialLesson.all()
                loadLesson(0)
            }
        }
        bestBefore = app.scores.best(mode, engine.gridSize)
        showBoard()
        save()
        app.analytics.log("game_start", "mode" to mode.key)
    }

    private fun resume(saved: SavedGame): Boolean {
        if (saved.mode == GameMode.DAILY_CHALLENGE && saved.dayKey != DailyChallengeDate.key()) {
            finishOldDaily()
            return false
        }
        reset(saved.mode)
        if (!engine.restore(saved.engine)) return false
        dayKey = saved.dayKey
        bestBefore = saved.bestScoreBeforeGame
        hasCelebratedBest = engine.score > bestBefore
        blastColors = saved.blastColors.toMutableList()
        ledger = saved.ledger
        showBoard()
        updateDanger()
        if (saved.mode != GameMode.CLASSIC) {
            startClock(saved.timeRemaining)
            pause() // the clock waits until the player is ready
        }
        return true
    }

    /** A Daily that was interrupted and never continued still counts, with the score it had. */
    fun finishOldDaily() {
        val saved = app.savedGames.load(GameMode.DAILY_CHALLENGE) ?: return
        if (saved.dayKey == DailyChallengeDate.key()) return
        val game = saved.engine
        app.scores.submit(game.score, GameMode.DAILY_CHALLENGE, game.gridSize)
        app.stats.updateBests(game.score, game.maxCombo, game.piecesPlaced)
        app.stats.addGame(game.score, game.totalBlasts, game.piecesPlaced, isNewGame = true)
        app.wallet.earn(Wallet.coinsForScore(game.score), "gameplay")
        app.daily.claimReward(game.score, saved.dayKey)
        app.savedGames.delete(GameMode.DAILY_CHALLENGE)
    }

    private fun reset(mode: GameMode) {
        generation += 1
        animation?.cancel()
        animation = null
        clock?.cancel()
        scene.reset()
        this.mode = mode
        hasCelebratedBest = false
        ledger = GameLedger()
        tier = null
        dayKey = ""
        blastColors = mutableListOf()
        lesson = 0
        lessonDone = false
        isContinuing = false
        isTargeting = false
        isGameOverHandled = false
        combo = 0
        lastBonus = 0.0
        timeRemaining = 0.0
    }

    private fun showBoard() {
        scene.setBoard(engine.grid)
        scene.setTray(engine.tray)
        refresh()
    }

    /** Write the running game to disk, so nothing is lost if Android closes the app. */
    private fun save() {
        if (mode == GameMode.TUTORIAL) return
        val state = engine.savedState ?: return
        // Nothing to continue before the first move. (The Daily is different: it's the day's only try.)
        if (engine.piecesPlaced == 0 && mode != GameMode.DAILY_CHALLENGE) return
        app.savedGames.save(SavedGame(mode, state, timeRemaining, dayKey, bestBefore, blastColors.toList(), ledger))
    }

    /** Pause, also when the app goes to the background or offline. The tutorial has no clock and no pause. */
    fun pause() {
        scene.cancelDrag()
        if (engine.state != GameState.PLAYING || mode == GameMode.TUTORIAL) return
        isTargeting = false
        engine.pause()
        save()
        refresh()
    }

    fun resume() {
        engine.resume()
        refresh()
    }

    /** RESTART from the pause menu. Not in the Daily: one attempt a day. */
    fun restart() {
        if (mode == GameMode.DAILY_CHALLENGE) return
        recordResults()
        app.ads.gameFinished()
        app.ads.showInterstitialIfDue { start(mode) }
    }

    /**
     * QUIT from the pause menu, then [next]. A Classic game stays saved and can be continued;
     * timed games are over.
     */
    fun quit(next: () -> Unit) {
        clock?.cancel()
        if (mode == GameMode.CLASSIC) {
            submitBests()
            save()
            next()
        } else {
            recordResults()
            app.savedGames.delete(mode)
            app.ads.gameFinished()
            app.ads.showInterstitialIfDue(next)
        }
    }

    /** Leave a finished game: count it, show an ad if one is due, then go on. */
    fun leaveFinishedGame(next: () -> Unit) {
        app.ads.gameFinished()
        app.ads.showInterstitialIfDue(next)
    }

    // endregion
    // region Tutorial

    val lessonCount: Int get() = lessons.size
    private val currentLesson: TutorialLesson?
        get() = if (mode == GameMode.TUTORIAL) lessons.getOrNull(lesson) else null

    /** ID of the running lesson for its texts, or `null` on the closing card. */
    val lessonId: TutorialLesson.Id? get() = lessons.getOrNull(ui.lesson)?.id

    fun nextLesson() {
        loadLesson(lesson + 1)
        refresh()
    }

    fun finishTutorial() {
        app.settings.hasCompletedTutorial = true
        scene.setTutorialTarget(emptyList())
    }

    private fun loadLesson(index: Int) {
        lesson = index
        lessonDone = false
        scene.setTutorialTarget(emptyList())
        // The closing card keeps whatever is left on the board
        val lesson = currentLesson ?: return
        engine.startScenario(BoardSketch.grid(lesson.board), listOf(lesson.piece), TutorialLesson.GOAL)
        scene.setBoard(engine.grid)
        scene.setTray(engine.tray)
        scene.setTutorialTarget(lesson.piece.absolutePositions(lesson.target))
    }

    // endregion
    // region Moves

    override val isPlacingBomb: Boolean get() = isContinuing || isTargeting
    override val acceptsTouch: Boolean
        get() = !isAnimating && (engine.state == GameState.PLAYING || isContinuing)

    override fun canDrop(piece: Piece, origin: GridPosition): Boolean {
        val lesson = currentLesson ?: return engine.canPlace(piece, origin)
        return !lessonDone && origin == lesson.target && engine.canPlace(piece, origin)
    }

    override fun onPickUp(piece: Piece) {
        app.audio.pickUp(piece.cellCount)
        app.haptics.pickUp()
    }

    override fun onAimedAtBlast() = app.haptics.tick()

    override fun onDrop(piece: Piece, origin: GridPosition) {
        val goalBefore = engine.currentMinGroupSize
        val result = engine.placePiece(piece, origin)
        if (!result.success) return
        lastBonus = if (mode == GameMode.BLAST_RUSH) GameConstants.BLAST_RUSH_BONUS_PER_BLAST * result.blastEvents.size else 0.0
        timeRemaining += lastBonus
        result.blastEvents.filter { it.powerUpSource == null }.mapTo(blastColors) { it.groupColor }
        // The move counts from now on, even if the app is closed while it still plays
        save()
        app.audio.play(Sound.PLACE)
        app.haptics.place()
        scene.removeFromTray(piece)
        if (mode == GameMode.TUTORIAL) scene.setTutorialTarget(emptyList())

        val before = result.preBlastGrid
        if (before == null) {
            showBoard()
            finishMove(piece, result, goalBefore)
            return
        }
        combo = result.comboCount
        if (combo >= 2) scene.showCombo(combo)
        animate({ scene.playBlasts(result.blastEvents, before, engine.grid, this) }) {
            combo = 0
            showBoard()
            finishMove(piece, result, goalBefore)
        }
    }

    /** Run [play] with the board locked, then [finish]. A new game cancels both. */
    private fun animate(play: suspend () -> Unit, finish: () -> Unit) {
        animation = viewModelScope.launch {
            play()
            animation = null
            finish()
            refresh()
        }
        refresh(animating = true)
    }

    private fun finishMove(piece: Piece, result: PlacementResult, goalBefore: Int) {
        if (mode != GameMode.TUTORIAL) recordMissions(piece, result)
        when {
            result.gameOver -> handleGameOver()
            mode == GameMode.TUTORIAL -> lessonDone = true
            else -> announce(result, goalBefore)
        }
        updateDanger()
        refresh()
    }

    private fun recordMissions(piece: Piece, result: PlacementResult) {
        val missions = app.missions
        missions.record(if (piece.isPowerUp) MissionEvent.PowerUpUsed else MissionEvent.PiecePlaced)
        for (event in result.blastEvents) {
            if (event.powerUpSource == null) missions.record(MissionEvent.Blast(event.groupColor, event.groupSize))
        }
        if (result.comboCount > 0) missions.record(MissionEvent.Combo(result.comboCount))
        missions.record(MissionEvent.Score(engine.score))
    }

    /** Tell the player about a new booster, a new best and a higher goal, one after the other. */
    private fun announce(result: PlacementResult, goalBefore: Int) {
        val text = scene.resources
        val locale = text.configuration.locales[0]
        var delay = 0.0
        result.earnedBoosters.firstOrNull()?.let { booster ->
            scene.showBanner(text.getString(booster.earnedTitle), text.getString(booster.hint), 0xFF8CF0C0.toInt(), delay)
            app.haptics.success()
            delay += 1.2
        }
        if (!hasCelebratedBest && bestBefore > 0 && engine.score > bestBefore) {
            hasCelebratedBest = true
            scene.showBanner(text.getString(R.string.new_best), text.getString(R.string.previous_best, bestBefore.grouped(locale)), 0xFFFFC733.toInt(), delay)
            app.audio.chain(3)
            app.haptics.success()
            delay += 1.4
        }
        val goal = engine.currentMinGroupSize
        if (goal > goalBefore) {
            scene.showBanner(text.getString(R.string.goal_raised, goal), text.getString(R.string.goal_raised_text, goal), 0xFFFF9A33.toInt(), delay)
        }
    }

    private fun updateDanger() {
        val threshold = GameConstants.DANGER_PLACEMENT_THRESHOLD
        val isInDanger = engine.state == GameState.PLAYING && mode != GameMode.TUTORIAL &&
            engine.placementOptionCount(threshold + 1) <= threshold
        if (isInDanger && !scene.isInDanger) app.haptics.heartbeat()
        if (isInDanger != scene.isInDanger) scene.isInDanger = isInDanger
    }

    override fun onCharge(chainLevel: Int) {
        if (chainLevel == 0) return app.audio.play(Sound.CHIME)
        app.audio.chain(chainLevel)
        app.haptics.success()
    }

    override fun onBlast() {
        app.audio.play(Sound.BLAST)
        app.haptics.blast()
    }

    override fun onPowerUp(type: PowerUpType) {
        app.audio.play(
            when (type) {
                PowerUpType.COLOR_BOMB -> Sound.COLOR_BOMB
                PowerUpType.ROW_BLAST -> Sound.ROW_BLAST
                PowerUpType.COLUMN_BLAST -> Sound.COLUMN_BLAST
            }
        )
        app.haptics.blast()
    }

    // endregion
    // region Boosters

    fun use(booster: BoosterType) {
        when (booster) {
            // Tapping again cancels; the bomb is only used up when it goes off
            BoosterType.BOMB -> {
                isTargeting = !isTargeting && ui.canUse(BoosterType.BOMB)
                refresh()
            }
            BoosterType.SHUFFLE -> shuffle()
            BoosterType.UNDO -> undo()
        }
    }

    /** Stop choosing a place for the bomb. Returns `false` if the player wasn't. */
    fun cancelTargeting(): Boolean {
        if (!isTargeting) return false
        isTargeting = false
        refresh()
        return true
    }

    private fun shuffle() {
        if (!ui.canUse(BoosterType.SHUFFLE) || !engine.shuffleTray()) return
        isTargeting = false
        lastBonus = 0.0
        app.audio.play(Sound.PLACE)
        app.haptics.place()
        app.analytics.log("booster_used", "type" to BoosterType.SHUFFLE.key)
        // On a completely full board no piece can ever fit
        if (engine.state == GameState.GAME_OVER) handleGameOver() else save()
        updateDanger()
        showBoard()
    }

    private fun undo() {
        if (!ui.canUse(BoosterType.UNDO) || !engine.undoLastMove()) return
        isTargeting = false
        isGameOverHandled = false // if the move had ended the game, it's back on
        timeRemaining = maxOf(0.0, timeRemaining - lastBonus)
        lastBonus = 0.0
        save()
        app.audio.play(Sound.UNDO)
        app.haptics.place()
        app.analytics.log("booster_used", "type" to BoosterType.UNDO.key)
        updateDanger()
        showBoard()
    }

    override fun onBomb(center: GridPosition) {
        val result: BombResult
        if (isContinuing) {
            isContinuing = false
            result = engine.useBomb(center)
            isGameOverHandled = false // the game is on again, so its next ending counts
        } else {
            isTargeting = false
            result = engine.useEarnedBomb(center)
            if (result.success) app.analytics.log("booster_used", "type" to BoosterType.BOMB.key)
        }
        if (!result.success) return refresh() // nothing there to clear: the player keeps the bomb
        lastBonus = 0.0
        save()
        animate({ scene.playBomb(result, this) }) {
            showBoard()
            updateDanger()
        }
    }

    // endregion
    // region Clock

    private fun startClock(seconds: Double) {
        timeRemaining = seconds
        clock?.cancel()
        clock = viewModelScope.launch {
            var last = SystemClock.elapsedRealtime()
            while (true) {
                delay(100)
                val now = SystemClock.elapsedRealtime()
                // Capped, so one long stall can't eat the clock
                val passed = minOf((now - last) / 1000.0, 0.25)
                last = now
                // Time only runs while the player can act
                if (engine.state != GameState.PLAYING || isAnimating) continue
                timeRemaining = maxOf(0.0, timeRemaining - passed)
                if (timeRemaining == 0.0) {
                    scene.cancelDrag()
                    engine.endGame()
                    handleGameOver()
                    refresh()
                    break
                }
            }
        }
    }

    // endregion
    // region Results

    private fun handleGameOver() {
        if (isGameOverHandled) return
        isGameOverHandled = true
        isTargeting = false
        clock?.cancel()
        app.savedGames.delete(mode)
        app.audio.play(Sound.GAME_OVER)
        recordResults()

        val coins = Wallet.coinsToAward(engine.score, ledger.coinsForScore)
        ledger = ledger.copy(coinsForScore = ledger.coinsForScore + coins, coinsEarned = ledger.coinsEarned + coins)
        app.wallet.earn(coins, "gameplay")
        app.analytics.log(
            "game_over", "mode" to mode.key, "score" to engine.score, "blasts" to engine.totalBlasts,
            "pieces" to engine.piecesPlaced, "combo" to engine.maxCombo,
        )
        app.achievements.check()
        app.missions.record(MissionEvent.GameFinished(mode))
        if (mode == GameMode.DAILY_CHALLENGE) {
            app.daily.claimReward(engine.score, dayKey)?.let {
                tier = it
                ledger = ledger.copy(coinsEarned = ledger.coinsEarned + it.coins)
            }
        }
        updateDanger()
    }

    /**
     * Add this game to the totals and best scores: at every ending, and on quit and restart. Called
     * again after a continue or an undo, it only adds what is new.
     */
    private fun recordResults() {
        if (mode == GameMode.TUTORIAL) return
        submitBests()
        app.stats.addGame(
            maxOf(0, engine.score - ledger.score), maxOf(0, engine.totalBlasts - ledger.blasts),
            maxOf(0, engine.piecesPlaced - ledger.pieces), isNewGame = !ledger.isCounted,
        )
        ledger = ledger.copy(
            isCounted = true, score = maxOf(ledger.score, engine.score),
            blasts = maxOf(ledger.blasts, engine.totalBlasts), pieces = maxOf(ledger.pieces, engine.piecesPlaced),
        )
    }

    private fun submitBests() {
        app.scores.submit(engine.score, mode, engine.gridSize)
        app.leaderboards.submit(engine.score, mode, engine.gridSize)
        app.stats.updateBests(engine.score, engine.maxCombo, engine.piecesPlaced)
    }

    /** CONTINUE: watch an ad, then place a bomb and play on. Classic only, once per game. */
    fun watchAdToContinue() {
        if (mode != GameMode.CLASSIC || engine.hasContinued) return
        val game = generation
        app.ads.showRewarded {
            if (game != generation || engine.state != GameState.GAME_OVER) return@showRewarded
            isContinuing = true
            app.analytics.log("continue_ad", "score" to engine.score)
            refresh()
        }
    }

    /** DOUBLE COINS: watch an ad for this game's coins again. Never changes the score. */
    fun watchAdForDoubleCoins() {
        if (ledger.hasDoubledCoins || ledger.coinsEarned == 0) return
        val game = generation
        app.ads.showRewarded {
            if (game != generation || ledger.hasDoubledCoins) return@showRewarded
            val coins = ledger.coinsEarned
            ledger = ledger.copy(hasDoubledCoins = true, coinsEarned = coins * 2)
            app.wallet.earn(coins, "double_coins_ad")
            refresh()
        }
    }

    /** A good moment to ask for a rating: a beaten best or a gold medal. */
    val isHappyMoment: Boolean get() = (ui.isNewBest && bestBefore > 0) || tier == DailyTier.GOLD

    // endregion
}

/** Banner title when the meter gives this booster. */
val BoosterType.earnedTitle: Int
    get() = when (this) {
        BoosterType.BOMB -> R.string.bomb_earned
        BoosterType.SHUFFLE -> R.string.shuffle_earned
        BoosterType.UNDO -> R.string.undo_earned
    }

/** One line on what this booster does. */
val BoosterType.hint: Int
    get() = when (this) {
        BoosterType.BOMB -> R.string.bomb_hint
        BoosterType.SHUFFLE -> R.string.shuffle_hint
        BoosterType.UNDO -> R.string.undo_hint
    }
