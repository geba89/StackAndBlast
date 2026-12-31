package com.piotrgebski.stackandblast

import com.piotrgebski.stackandblast.data.Achievement
import com.piotrgebski.stackandblast.data.Achievements
import com.piotrgebski.stackandblast.data.DailyProgress
import com.piotrgebski.stackandblast.data.GameLedger
import com.piotrgebski.stackandblast.data.Levels
import com.piotrgebski.stackandblast.data.LoginStreak
import com.piotrgebski.stackandblast.data.Missions
import com.piotrgebski.stackandblast.data.PlayerLevel
import com.piotrgebski.stackandblast.data.ReviewPrompt
import com.piotrgebski.stackandblast.data.SavedGame
import com.piotrgebski.stackandblast.data.SavedGames
import com.piotrgebski.stackandblast.data.Scores
import com.piotrgebski.stackandblast.data.Settings
import com.piotrgebski.stackandblast.data.Skins
import com.piotrgebski.stackandblast.data.Stats
import com.piotrgebski.stackandblast.engine.GameEngine
import com.piotrgebski.stackandblast.model.AdPacing
import com.piotrgebski.stackandblast.model.BlockColor
import com.piotrgebski.stackandblast.model.BlockColor.BLUE
import com.piotrgebski.stackandblast.model.BlockColor.GREEN
import com.piotrgebski.stackandblast.model.BlockColor.PINK
import com.piotrgebski.stackandblast.model.DailyChallengeShare
import com.piotrgebski.stackandblast.model.DailyMission
import com.piotrgebski.stackandblast.model.DailyTier
import com.piotrgebski.stackandblast.model.GameMode
import com.piotrgebski.stackandblast.model.MissionEvent
import com.piotrgebski.stackandblast.services.Board
import com.piotrgebski.stackandblast.services.NoAnalytics
import com.piotrgebski.stackandblast.services.UnsentScores
import java.io.File
import java.util.Locale
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/** Everything around the game: missions, XP, streaks, saves, ads pacing, rating, sharing. */
class ProgressTest {
    @get:Rule val folder = TemporaryFolder()
    private val store = MemoryStore()
    private val level = PlayerLevel(store, NoAnalytics)
    private var day = "2026-09-24"

    // Missions

    @Test fun missionsVaryByDayAndNeverRepeatAKind() {
        val sets = (1..30).map { DailyMission.missions("2026-10-%02d".format(Locale.ROOT, it)) }
        for (missions in sets) {
            assertEquals(listOf(30, 50, 80), missions.map { it.reward })
            assertEquals(3, missions.map { it.kind }.toSet().size)
        }
        assertTrue(sets.toSet().size > 10)
    }

    @Test fun countingMissionsOnlyCountMatchingEvents() {
        val blue = DailyMission(DailyMission.Kind.BLAST_COLOR, 3, 30, BLUE)
        assertEquals(1, blue.progress(MissionEvent.Blast(BLUE, 10), 0))
        assertEquals(1, blue.progress(MissionEvent.Blast(GREEN, 10), 1))
        assertEquals(1, blue.progress(MissionEvent.PiecePlaced, 1))
        assertEquals(3, blue.progress(MissionEvent.Blast(BLUE, 10), 3))
        val rush = DailyMission(DailyMission.Kind.PLAY_BLAST_RUSH, 1, 30)
        assertEquals(0, rush.progress(MissionEvent.GameFinished(GameMode.CLASSIC), 0))
        assertEquals(1, rush.progress(MissionEvent.GameFinished(GameMode.BLAST_RUSH), 0))
    }

    @Test fun reachAValueMissionsKeepTheBest() {
        val score = DailyMission(DailyMission.Kind.SCORE, 1_500, 50)
        assertEquals(900, score.progress(MissionEvent.Score(900), 0))
        assertEquals(900, score.progress(MissionEvent.Score(400), 900))
        assertEquals(1_500, score.progress(MissionEvent.Score(4_000), 900))
        val big = DailyMission(DailyMission.Kind.BIG_BLAST, 14, 80)
        assertEquals(11, big.progress(MissionEvent.Blast(PINK, 11), 0))
        assertEquals(14, big.progress(MissionEvent.Blast(PINK, 15), 11))
    }

    /** Events that complete every possible mission. */
    private val everything = BlockColor.entries.flatMap { color -> List(5) { MissionEvent.Blast(color, 20) } } +
        List(130) { MissionEvent.PiecePlaced } + List(3) { MissionEvent.PowerUpUsed } +
        listOf(MissionEvent.Combo(5), MissionEvent.Score(10_000)) +
        listOf(GameMode.BLAST_RUSH, GameMode.DAILY_CHALLENGE).map { MissionEvent.GameFinished(it) }

    @Test fun missionsPayOnceThenTheBonus() {
        val payouts = mutableListOf<Pair<Int, String>>()
        val missions = Missions(store, { day }) { amount, source -> payouts += amount to source }
        everything.forEach(missions::record)
        assertEquals(3, missions.completedCount)
        assertEquals(listOf(30, 50, 80), payouts.filter { it.second == "mission" }.map { it.first }.sorted())
        assertEquals(listOf(70), payouts.filter { it.second == "mission_bonus" }.map { it.first })
        assertEquals(3, missions.toasts.size)
        everything.forEach(missions::record)
        assertEquals("playing on doesn't pay again", 4, payouts.size)
    }

    @Test fun missionProgressSurvivesRestartAndResetsOnANewDay() {
        val make = { Missions(store, { day }) { _, _ -> } }
        val first = make()
        first.record(MissionEvent.GameFinished(GameMode.BLAST_RUSH))
        first.record(MissionEvent.Score(2_000))
        assertEquals(first.progress, make().progress)
        day = "2026-09-25"
        first.refreshIfNewDay()
        assertEquals(DailyMission.missions(day), first.missions)
        assertEquals(listOf(0, 0, 0), first.progress)
        assertEquals(listOf(0, 0, 0), make().progress)
    }

    // XP, stats, streaks

    @Test fun aSecondGameOverOnlyTopsUpTheXp() {
        val first = PlayerLevel.xpToAward(1500, 0)
        assertEquals(50, first)
        assertEquals(75, first + PlayerLevel.xpToAward(2500, first))
        assertEquals(0, PlayerLevel.xpToAward(1600, 50))
    }

    @Test fun loginStreakGrowsCyclesAndResets() {
        day = "2026-09-01"
        val streak = LoginStreak(store, level) { day }
        val claimed = (1..8).map {
            day = "2026-09-%02d".format(Locale.ROOT, it)
            streak.claim()
        }
        assertEquals(LoginStreak.SCHEDULE + 50, claimed)
        assertEquals("only once a day", 0, streak.claim())
        assertEquals(claimed.sum(), level.xp)
        day = "2026-09-10" // the 9th was missed
        assertEquals(0, streak.current)
        assertEquals(50, streak.todayReward)
    }

    @Test fun dailyIsPaidOncePerChallengeAndCountsTheStreak() {
        val daily = DailyProgress(store, level) { day }
        daily.recordPlayed("2026-09-24")
        assertTrue(daily.isPlayedToday)
        day = "2026-09-25" // finished after midnight: still the challenge of the 24th
        assertEquals(DailyTier.SILVER, daily.claimReward(1500, "2026-09-24"))
        assertNull(daily.claimReward(1500, "2026-09-24"))
        assertFalse(daily.isPlayedToday)
        daily.recordPlayed("2026-09-25")
        assertEquals(2, daily.streak)
        assertEquals(DailyTier.GOLD, daily.claimReward(2000, "2026-09-25"))
        day = "2026-09-27"
        assertEquals(0, daily.streak)
        assertEquals(300, level.xp)
        daily.claimBonus()
        daily.claimBonus()
        assertEquals(350, level.xp)
    }

    @Test fun achievementsPayOnceAndQueueTheirToasts() {
        val stats = Stats(store)
        stats.addGame(600, 1, 10, isNewGame = true)
        stats.updateBests(600, 1, 10)
        val achievements = Achievements(store, stats, level, NoAnalytics)
        repeat(2) { achievements.check() }
        assertEquals(listOf(Achievement.FIRST_BLAST, Achievement.CENTURION, Achievement.HIGH_ROLLER), achievements.toasts.toList())
        assertEquals(300, level.xp)
        assertTrue(Achievements(store, stats, level, NoAnalytics).isUnlocked(Achievement.CENTURION))
    }

    @Test fun skinsAreUnlockedByLevelOrMilestone() {
        val stats = Stats(store)
        val skins = Skins(store, Settings(store), stats, level)
        fun skin(id: String) = Skins.all.first { it.id == id }
        assertEquals(20, Skins.all.map { it.id }.toSet().size)
        assertFalse(skins.isUnlocked(skin("ocean")))
        level.earn(100, "test")
        assertTrue(skins.isUnlocked(skin("ocean")))
        assertFalse(skins.isUnlocked(skin("sunset")))
        assertFalse(skins.isUnlocked(skin("neon")))
        repeat(10) { stats.addGame(1, 0, 1, isNewGame = true) }
        assertTrue(skins.isUnlocked(skin("neon")))
    }

    /** The same numbers are tested in the iOS app, so both stay equal. */
    @Test fun levelCurve() {
        assertEquals(listOf(0, 100, 250, 450, 700, 2_700, 16_200), listOf(1, 2, 3, 4, 5, 10, 25).map(Levels::xpToReach))
        assertEquals(listOf(1, 1, 2, 2, 3, 24, 25), listOf(0, 99, 100, 249, 250, 16_199, 16_200).map(Levels::levelFor))
    }

    @Test fun earningLevelsUpOnce() {
        level.earn(90, "test")
        assertTrue(level.toasts.isEmpty())
        level.earn(170, "test") // over level 2 straight to 3
        assertEquals(listOf(3), level.toasts.toList())
        assertEquals(10, level.done)
        assertEquals(200, level.needed)
    }

    @Test fun coinsOfVersion12BecomeXpAndBoughtSkinsStay() {
        store.put("coins", 300)
        store.put("coins_earned", 1_000)
        store.put("skins_purchased", "void")
        val updated = PlayerLevel(store, NoAnalytics)
        assertEquals(1_300, updated.xp)
        assertTrue("no toast for progress from before the update", updated.toasts.isEmpty())
        updated.earn(10, "test")
        assertEquals(1_310, PlayerLevel(store, NoAnalytics).xp)
        assertTrue(Skins(store, Settings(store), Stats(store), updated).isUnlocked(Skins.all.first { it.id == "void" }))
    }

    @Test fun unsentScoresKeepTheBestPerBoard() {
        val unsent = UnsentScores(store)
        val classic = Board.of(GameMode.CLASSIC, 9)!!
        unsent.add(classic, 500)
        unsent.add(classic, 300)
        unsent.add(Board.BLAST_RUSH, 40)
        assertNull(Board.of(GameMode.TUTORIAL, 9))
        assertEquals(mapOf(classic to 500, Board.BLAST_RUSH to 40), UnsentScores(store).all)
        unsent.add(classic, 800) // beaten while 500 was on its way
        unsent.sent(classic, 500)
        assertEquals(800, unsent.all[classic])
        unsent.sent(classic, 800)
        assertEquals(mapOf(Board.BLAST_RUSH to 40), UnsentScores(store).all)
    }

    @Test fun eachBoardSizeHasItsOwnBest() {
        val scores = Scores(store)
        scores.submit(5000, GameMode.CLASSIC, 12)
        scores.submit(800, GameMode.CLASSIC, 8)
        scores.submit(700, GameMode.CLASSIC, 8)
        assertEquals(listOf(5000, 800, 0), listOf(12, 8, 9).map { scores.best(GameMode.CLASSIC, it) })
    }

    // Saves

    @Test fun aGameContinuesWhereItWasLeft() {
        val engine = GameEngine()
        engine.startNewGame(10)
        engine.playBest(1)
        val ledger = GameLedger(isCounted = true, score = 10)
        SavedGames(folder.root).save(
            SavedGame(GameMode.CLASSIC, engine.savedState!!, 42.0, "", 900, listOf(BlockColor.CORAL), ledger)
        )
        val saves = SavedGames(folder.root) // the app was closed and opened again
        assertEquals(engine.score, saves.scores[GameMode.CLASSIC])
        val game = saves.load(GameMode.CLASSIC)!!
        assertEquals(ledger, game.ledger)
        assertEquals(42.0, game.timeRemaining, 0.0)
        val restored = GameEngine().apply { startNewGame(9) }
        assertTrue(restored.restore(game.engine))
        assertEquals(10, restored.gridSize)
        assertEquals(1, restored.piecesPlaced)
        assertEquals(engine.tray.map { it.cells }, restored.tray.map { it.cells })
        assertEquals(engine.picture(), restored.picture())
        saves.delete(GameMode.CLASSIC)
        assertNull(SavedGames(folder.root).load(GameMode.CLASSIC))
        assertNull(saves.scores[GameMode.CLASSIC])
    }

    @Test fun anUnreadableSaveIsIgnored() {
        File(folder.root, "classic.json").writeText("not a game")
        File(folder.root, "blast_rush.json").writeText("{\"mode\":\"BLAST_RUSH\"}")
        val saves = SavedGames(folder.root)
        assertTrue(saves.scores.isEmpty())
        assertNull(saves.load(GameMode.CLASSIC))
    }

    // Ads and rating

    @Test fun interstitialPacing() {
        val everySecondGame = AdPacing(0.0)
        everySecondGame.gameFinished()
        assertFalse(everySecondGame.isInterstitialDue(30.0, 10))
        everySecondGame.gameFinished()
        assertTrue(everySecondGame.isInterstitialDue(60.0, 11))
        everySecondGame.interstitialShown(60.0)
        assertFalse(everySecondGame.isInterstitialDue(125.0, 11))

        val longGame = AdPacing(0.0)
        longGame.gameFinished()
        assertTrue(longGame.isInterstitialDue(180.0, 5))
        assertFalse("never after the very first game", longGame.isInterstitialDue(900.0, 1))

        longGame.otherInterruptionShown(200.0)
        assertFalse(longGame.isInterstitialDue(259.0, 9))
        assertTrue("postponed, not cancelled", longGame.isInterstitialDue(260.0, 9))
    }

    @Test fun adRetriesSlowDown() =
        assertEquals(listOf(5, 10, 20, 40, 80, 160, 300, 300), (1..8).map(AdPacing::retryDelay))

    @Test fun ratingIsAskedOnceAtAGoodMoment() {
        val prompt = ReviewPrompt(store)
        assertFalse(prompt.shouldAsk(true, 2))
        assertTrue(prompt.shouldAsk(true, 3))
        assertFalse(prompt.shouldAsk(false, 5))
        assertTrue(prompt.shouldAsk(false, 6))
        prompt.didAsk()
        assertFalse(ReviewPrompt(store).shouldAsk(true, 500))
    }

    // Sharing

    @Test fun shareShowsMedalScoreComboAndColors() {
        val colors = "BBPKGYBCG".map { BlockColor.entries["CBPGYK".indexOf(it)] }
        assertEquals(
            "Stack & Blast Daily 2026-09-24 🥇\n💥 2,450 · best combo ×3\n🟦🟦🟪🟥🟩🟨🟦🟧\n🟩",
            DailyChallengeShare.text("Stack & Blast Daily 2026-09-24", 2450, 3, "🥇", colors, Locale.US),
        )
    }

    @Test fun longSharesAreCapped() {
        val lines = DailyChallengeShare.text("Stack & Blast Daily 2026-09-24", 90, 1, null, List(30) { GREEN }, Locale.US).split("\n")
        assertEquals("Stack & Blast Daily 2026-09-24", lines[0])
        assertEquals("💥 90", lines[1])
        assertEquals(6, lines.size)
        assertEquals("+6 more blasts", lines.last())
    }
}
