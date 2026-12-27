package com.piotrgebski.stackandblast.model

import com.piotrgebski.stackandblast.engine.PieceGenerator
import com.piotrgebski.stackandblast.engine.SeededRandom
import com.piotrgebski.stackandblast.engine.randomElement

/** Something that happened in a game that missions can count. */
sealed interface MissionEvent {
    /** A regular blast (not a power-up clear) of [size] blocks. */
    data class Blast(val color: BlockColor, val size: Int) : MissionEvent
    data class Combo(val count: Int) : MissionEvent
    data object PiecePlaced : MissionEvent
    data object PowerUpUsed : MissionEvent
    data class Score(val points: Int) : MissionEvent
    data class GameFinished(val mode: GameMode) : MissionEvent
}

/** One of the three goals of the day. Its text lives in the string resources. */
data class DailyMission(val kind: Kind, val target: Int, val reward: Int, val color: BlockColor? = null) {

    enum class Kind { BLAST_COLOR, BLASTS, BIG_BLAST, COMBO, SCORE, PIECES, POWER_UPS, PLAY_BLAST_RUSH, FINISH_DAILY }

    /**
     * Progress after [event]. Counting missions add one per matching event; "reach a value"
     * missions keep the best value seen. Never more than [target].
     */
    fun progress(event: MissionEvent, current: Int): Int {
        val updated = when (kind) {
            Kind.BLAST_COLOR -> if (event is MissionEvent.Blast && event.color == color) current + 1 else current
            Kind.BLASTS -> if (event is MissionEvent.Blast) current + 1 else current
            Kind.BIG_BLAST -> if (event is MissionEvent.Blast) maxOf(current, event.size) else current
            Kind.COMBO -> if (event is MissionEvent.Combo) maxOf(current, event.count) else current
            Kind.SCORE -> if (event is MissionEvent.Score) maxOf(current, event.points) else current
            Kind.PIECES -> if (event is MissionEvent.PiecePlaced) current + 1 else current
            Kind.POWER_UPS -> if (event is MissionEvent.PowerUpUsed) current + 1 else current
            Kind.PLAY_BLAST_RUSH ->
                if (event == MissionEvent.GameFinished(GameMode.BLAST_RUSH)) current + 1 else current
            Kind.FINISH_DAILY ->
                if (event == MissionEvent.GameFinished(GameMode.DAILY_CHALLENGE)) current + 1 else current
        }
        return minOf(updated, target)
    }

    companion object {
        /**
         * The day's missions (easy, medium, hard), the same for every player on both platforms.
         * The order of the lists and of the random draws must match `DailyMission.swift`.
         */
        fun missions(dayKey: String): List<DailyMission> {
            val rng = SeededRandom(PieceGenerator.seedForKey("missions-$dayKey"))
            val color = BlockColor.entries.randomElement(rng)
            val easy = listOf(
                DailyMission(Kind.PIECES, 30, 30),
                DailyMission(Kind.BLASTS, 5, 30),
                DailyMission(Kind.BLAST_COLOR, 2, 30, color),
                DailyMission(Kind.POWER_UPS, 1, 30),
                DailyMission(Kind.PLAY_BLAST_RUSH, 1, 30),
            )
            val medium = listOf(
                DailyMission(Kind.SCORE, 1_500, 50),
                DailyMission(Kind.COMBO, 2, 50),
                DailyMission(Kind.BLASTS, 12, 50),
                DailyMission(Kind.BLAST_COLOR, 4, 50, color),
                DailyMission(Kind.POWER_UPS, 3, 50),
                DailyMission(Kind.FINISH_DAILY, 1, 50),
            )
            val hard = listOf(
                DailyMission(Kind.SCORE, 3_000, 80),
                DailyMission(Kind.COMBO, 3, 80),
                DailyMission(Kind.BIG_BLAST, 14, 80),
                DailyMission(Kind.BLASTS, 25, 80),
                DailyMission(Kind.PIECES, 120, 80),
            )
            // One of each difficulty, never the same kind twice on a day
            val picked = mutableListOf<DailyMission>()
            for (pool in listOf(easy, medium, hard)) {
                picked += pool.filter { candidate -> picked.none { it.kind == candidate.kind } }.randomElement(rng)
            }
            return picked
        }
    }
}
