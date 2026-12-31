package com.piotrgebski.stackandblast.data

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.piotrgebski.stackandblast.model.DailyChallengeDate
import com.piotrgebski.stackandblast.model.DailyMission
import com.piotrgebski.stackandblast.model.DailyTier
import com.piotrgebski.stackandblast.model.GameMode
import com.piotrgebski.stackandblast.model.MissionEvent
import com.piotrgebski.stackandblast.services.Analytics

/** How XP turns into levels. The iOS app uses the same numbers (`LevelCurve`). */
object Levels {
    /**
     * XP needed in total to reach [level]. Level 2 takes 100 XP; every further level takes 50 more
     * than the one before, so the first ones come quickly and later ones stay worth something.
     */
    fun xpToReach(level: Int): Int {
        val steps = maxOf(0, level - 1)
        return 100 * steps + 25 * steps * (steps - 1)
    }

    /** The level a player with [xp] has. Everybody starts at level 1; there is no last level. */
    fun levelFor(xp: Int): Int {
        var level = 1
        while (xp >= xpToReach(level + 1)) level += 1
        return level
    }
}

/**
 * The player's XP and level. XP is earned by playing and never lost; levels unlock block skins.
 * Neither affects a score, so the leaderboards only show skill.
 */
class PlayerLevel(store: KeyValueStore, private val analytics: Analytics) {
    var xp by store.int("xp", default = xpFromCoins(store.getInt("coins") ?: 0, store.getInt("coins_earned") ?: 0))
        private set
    val level: Int get() = Levels.levelFor(xp)

    /** XP collected since the current level began. */
    val done: Int get() = xp - Levels.xpToReach(level)

    /** XP the whole current level takes. */
    val needed: Int get() = Levels.xpToReach(level + 1) - Levels.xpToReach(level)

    /** Levels reached but not yet celebrated with a toast, lowest first. */
    val toasts = mutableStateListOf<Int>()

    fun earn(amount: Int, source: String) {
        if (amount <= 0) return
        val before = level
        xp += amount
        analytics.log("xp_earned", "amount" to amount, "source" to source)
        // Several levels at once are one celebration, for the highest
        if (level > before) {
            toasts += level
            analytics.log("level_up", "level" to level)
        }
    }

    companion object {
        /**
         * Up to version 1.2 there were coins, which bought skins. Every coin ever earned becomes one
         * XP; unspent ones count twice, so nobody who was saving for a skin ends up worse off.
         */
        fun xpFromCoins(balance: Int, earned: Int): Int = maxOf(balance, earned) + balance

        /** XP a finished game is worth. */
        fun xpForScore(score: Int): Int = when {
            score < 100 -> 10
            score < 500 -> 20
            score < 1000 -> 30
            score < 2000 -> 50
            score < 5000 -> 75
            else -> 100
        }

        /** After a continue or undo a game ends again: only the difference is added. */
        fun xpToAward(score: Int, alreadyAwarded: Int): Int = maxOf(0, xpForScore(score) - alreadyAwarded)
    }
}

/** Lifetime statistics. */
class Stats(store: KeyValueStore) {
    var gamesPlayed by store.int("stats_games")
        private set
    var totalScore by store.int("stats_score")
        private set
    var totalBlasts by store.int("stats_blasts")
        private set
    var totalPieces by store.int("stats_pieces")
        private set
    var highestCombo by store.int("stats_bestCombo")
        private set
    var highestScore by store.int("stats_bestScore")
        private set
    var mostPieces by store.int("stats_mostPieces")
        private set

    /** @param isNewGame `false` for what a continued game added after it was already counted */
    fun addGame(score: Int, blasts: Int, pieces: Int, isNewGame: Boolean) {
        if (isNewGame) gamesPlayed += 1
        totalScore += score
        totalBlasts += blasts
        totalPieces += pieces
    }

    /** Update the records. Safe to call several times per game. */
    fun updateBests(score: Int, maxCombo: Int, pieces: Int) {
        highestScore = maxOf(highestScore, score)
        highestCombo = maxOf(highestCombo, maxCombo)
        mostPieces = maxOf(mostPieces, pieces)
    }
}

/** Personal bests: one per mode, and in Classic one per board size. */
class Scores(private val store: KeyValueStore) {
    // Compose reads bests through this counter; the values themselves live in the store
    private var revision by mutableStateOf(0)

    fun best(mode: GameMode, gridSize: Int): Int {
        revision
        return store.getInt(key(mode, gridSize)) ?: 0
    }

    /** Remember [score] if it's a new best. */
    fun submit(score: Int, mode: GameMode, gridSize: Int) {
        if (mode == GameMode.TUTORIAL || score <= best(mode, gridSize)) return
        store.put(key(mode, gridSize), score)
        revision += 1
    }

    private fun key(mode: GameMode, gridSize: Int) =
        if (mode == GameMode.CLASSIC) "best_classic_$gridSize" else "best_${mode.key}"
}

/** Daily login reward: seven growing rewards, starting over when a day is missed. */
class LoginStreak(
    store: KeyValueStore, private val level: PlayerLevel,
    private val today: () -> String = { DailyChallengeDate.key() },
) {
    private var streak by store.int("login_streak")
    private var lastClaim by store.string("login_lastClaim")

    val hasClaimedToday: Boolean get() = lastClaim == today()

    /** Days claimed in a row; 0 once a day was missed. Computed, so it is right even if the app never restarted. */
    val current: Int
        get() {
            val day = today()
            return if (lastClaim == day || lastClaim == DailyChallengeDate.dayBefore(day)) streak else 0
        }
    val todayReward: Int get() = SCHEDULE[current % SCHEDULE.size]

    /** Collect today's XP. Returns 0 if that already happened. */
    fun claim(): Int {
        if (hasClaimedToday) return 0
        val reward = todayReward
        streak = current + 1
        lastClaim = today()
        level.earn(reward, "daily_streak")
        return reward
    }

    companion object {
        val SCHEDULE = listOf(50, 100, 150, 150, 200, 300, 500)
    }
}

/** Daily Challenge attempts, medals and streak, and the once-a-day bonus ad. */
class DailyProgress(
    store: KeyValueStore, private val level: PlayerLevel,
    private val today: () -> String = { DailyChallengeDate.key() },
) {
    var totalCompleted by store.int("daily_completed")
        private set
    private var lastPlayed by store.string("daily_lastPlayed")
    private var lastRewarded by store.string("daily_lastRewarded")
    private var streakCount by store.int("daily_streak")
    private var lastBonus by store.string("daily_lastBonusAd")

    val isPlayedToday: Boolean get() = lastPlayed == today()

    /** Challenges played on consecutive days; 0 once a day was missed. */
    val streak: Int
        get() {
            val day = today()
            return if (lastPlayed == day || lastPlayed == DailyChallengeDate.dayBefore(day)) streakCount else 0
        }

    /** The attempt of [day] is used up. Called when it starts, so closing the app can't buy another. */
    fun recordPlayed(day: String) {
        if (day == lastPlayed) return
        streakCount = if (lastPlayed == DailyChallengeDate.dayBefore(day)) streakCount + 1 else 1
        lastPlayed = day
    }

    /** Add the XP of the medal for the challenge of [day] (not the day it was finished), once. */
    fun claimReward(score: Int, day: String): DailyTier? {
        if (day == lastRewarded) return null
        val tier = DailyTier.forScore(score)
        totalCompleted += 1
        lastRewarded = day
        level.earn(tier.xp, "daily_challenge_${tier.name.lowercase()}")
        return tier
    }

    val isBonusAvailable: Boolean get() = lastBonus != today()

    /** The player watched the daily bonus ad. */
    fun claimBonus() {
        if (!isBonusAvailable) return
        lastBonus = today()
        level.earn(BONUS_XP, "daily_bonus_ad")
    }

    companion object {
        const val BONUS_XP = 50
    }
}

/** Counts events towards today's three missions and adds XP for the completed ones. */
class Missions(
    private val store: KeyValueStore,
    private val today: () -> String = { DailyChallengeDate.key() },
    private val award: (Int, String) -> Unit,
) {
    var dayKey by mutableStateOf(today())
        private set
    var missions by mutableStateOf(DailyMission.missions(dayKey))
        private set

    /** Progress per mission, in the order of [missions]. */
    var progress by mutableStateOf(listOf(0, 0, 0))
        private set
    var bonusAwarded by mutableStateOf(false)
        private set

    /** Completed missions waiting for their "Mission complete!" toast, oldest first. */
    val toasts = mutableStateListOf<DailyMission>()

    val completedCount: Int get() = missions.indices.count(::isCompleted)
    fun isCompleted(index: Int): Boolean = progress[index] >= missions[index].target

    init {
        val saved = store.getString("missions_progress")?.split(",")?.mapNotNull(String::toIntOrNull)
        if (store.getString("missions_day") == dayKey && saved?.size == missions.size) {
            progress = saved
            bonusAwarded = store.getBoolean("missions_bonus") ?: false
        }
    }

    /** Start over with new missions if the day changed; the app can stay open across midnight. */
    fun refreshIfNewDay() {
        val key = today()
        if (key == dayKey) return
        dayKey = key
        missions = DailyMission.missions(key)
        progress = missions.map { 0 }
        bonusAwarded = false
        save()
    }

    fun record(event: MissionEvent) {
        refreshIfNewDay()
        val before = progress
        val after = missions.mapIndexed { index, mission -> mission.progress(event, before[index]) }
        if (after == before) return
        progress = after
        missions.forEachIndexed { index, mission ->
            // Progress never goes down, so the target is crossed (and paid) exactly once
            if (before[index] < mission.target && after[index] >= mission.target) {
                award(mission.reward, "mission")
                toasts += mission
            }
        }
        if (!bonusAwarded && completedCount == missions.size) {
            bonusAwarded = true
            award(ALL_COMPLETE_BONUS, "mission_bonus")
        }
        save()
    }

    private fun save() {
        store.put("missions_day", dayKey)
        store.put("missions_progress", progress.joinToString(","))
        store.put("missions_bonus", bonusAwarded)
    }

    companion object {
        const val ALL_COMPLETE_BONUS = 70
    }
}

/** An achievement. Its name and description are in the string resources. */
enum class Achievement(val id: String, val reward: Int, val isReached: (Stats) -> Boolean) {
    FIRST_BLAST("first_blast", 50, { it.totalBlasts >= 1 }),
    CHAIN_MASTER("chain_master", 100, { it.highestCombo >= 3 }),
    CENTURION("centurion", 100, { it.highestScore >= 100 }),
    SPEED_DEMON("speed_demon", 150, { it.mostPieces >= 50 }),
    MARATHONER("marathoner", 200, { it.gamesPlayed >= 25 }),
    HIGH_ROLLER("high_roller", 150, { it.highestScore >= 500 }),
    BLAST_LEGEND("blast_legend", 300, { it.totalBlasts >= 500 }),
    PIECE_MASTER("piece_master", 200, { it.totalPieces >= 1000 }),
    CASCADE_KING("cascade_king", 500, { it.highestCombo >= 5 }),
    FIVE_THOUSAND("five_thousand", 500, { it.highestScore >= 5000 }),
}

/** Unlocks achievements and adds their XP. */
class Achievements(
    store: KeyValueStore, private val stats: Stats, private val level: PlayerLevel, private val analytics: Analytics,
) {
    private var unlockedIds by store.string("achievements")

    /** Unlocked achievements waiting for their toast; one game can unlock several. */
    val toasts = mutableStateListOf<Achievement>()

    fun isUnlocked(achievement: Achievement): Boolean = achievement.id in unlockedIds.split(",")
    val unlockedCount: Int get() = Achievement.entries.count(::isUnlocked)

    /** Call after every counted game. */
    fun check() {
        for (achievement in Achievement.entries) {
            if (isUnlocked(achievement) || !achievement.isReached(stats)) continue
            unlockedIds = (unlockedIds.split(",").filter(String::isNotEmpty) + achievement.id).joinToString(",")
            toasts += achievement
            level.earn(achievement.reward, "achievement_${achievement.id}")
            analytics.log("achievement_unlocked", "id" to achievement.id)
        }
    }
}

/**
 * When to ask for a rating with Google's own dialog: once ever, at a happy moment from the third
 * game on, at the latest after the sixth. No rewards and no questions of our own first — Play's
 * rules forbid both.
 */
class ReviewPrompt(store: KeyValueStore) {
    private var hasAsked by store.boolean("review_asked")

    fun shouldAsk(isHappyMoment: Boolean, gamesPlayed: Int): Boolean =
        !hasAsked && gamesPlayed >= (if (isHappyMoment) 3 else 6)

    fun didAsk() {
        hasAsked = true
    }
}
