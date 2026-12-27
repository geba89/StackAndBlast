package com.piotrgebski.stackandblast

import com.piotrgebski.stackandblast.engine.BoardSketch
import com.piotrgebski.stackandblast.engine.GameEngine
import com.piotrgebski.stackandblast.engine.PieceGenerator
import com.piotrgebski.stackandblast.model.BlastEvent
import com.piotrgebski.stackandblast.model.BlockColor
import com.piotrgebski.stackandblast.model.DailyMission
import com.piotrgebski.stackandblast.model.GameState
import com.piotrgebski.stackandblast.model.GridPosition
import com.piotrgebski.stackandblast.model.Piece
import com.piotrgebski.stackandblast.model.PowerUpType
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Proves that Android and iOS deal the same Daily Challenge and play it by the same rules. The JSON
 * files were written by the real Swift engine (see android/README.md); don't edit them by hand.
 */
class DailyParityTest {
    @Serializable
    private data class PieceRecord(val cells: List<List<Int>>, val color: Int, val powerUp: Int)

    @Serializable
    private data class DayRecord(
        val day: String, val seed: String, val trays: List<List<PieceRecord>>, val missions: List<List<kotlinx.serialization.json.JsonPrimitive>>,
    )

    @Serializable
    private data class EventRecord(
        val color: Int, val level: Int, val points: Int, val powerUp: Int, val cleared: List<List<Int>>, val pushed: List<List<Int>>,
    )

    @Serializable
    private data class MoveRecord(
        val tray: Int, val row: Int, val col: Int, val preview: List<Int>, val score: Int, val board: List<String>,
        val gameOver: Boolean, val goal: Int, val nextTray: List<PieceRecord>, val options: Int, val events: List<EventRecord>,
    )

    @Serializable
    private data class GameRecord(
        val day: String, val style: String, val maxCombo: Int, val totalBlasts: Int, val moves: List<MoveRecord>,
    )

    @Serializable
    private data class ClassicMove(
        val size: Int, val before: List<String>, val scoreBefore: Int, val goal: Int, val piece: PieceRecord,
        val row: Int, val col: Int, val after: List<String>, val scoreAfter: Int, val levels: List<Int>,
    )

    private val json = Json { ignoreUnknownKeys = true }
    private inline fun <reified T> fixture(name: String): T =
        json.decodeFromString(javaClass.getResource("/$name")!!.readText())

    private fun record(piece: Piece) =
        PieceRecord(piece.cells.map { listOf(it.row, it.col) }, piece.color.ordinal, piece.powerUp?.ordinal ?: -1)

    private fun record(event: BlastEvent) = EventRecord(
        event.groupColor.ordinal, event.cascadeLevel, event.points, event.powerUpSource?.ordinal ?: -1,
        event.clearedPositions.map { listOf(it.row, it.col) },
        event.pushedBlocks.map { listOf(it.from.row, it.from.col, it.to?.row ?: -1, it.to?.col ?: -1) },
    )

    @Test fun sameTraysAsIOS() {
        val days = fixture<List<DayRecord>>("daily_trays.json")
        assertEquals(5, days.size)
        for (day in days) {
            val seed = PieceGenerator.seedForKey(day.day)
            assertEquals(day.seed, seed.toString())
            val generator = PieceGenerator().apply { setSeed(seed) }
            assertEquals(30, day.trays.size)
            day.trays.forEachIndexed { index, tray ->
                assertEquals("${day.day}, tray ${index + 1}", tray, generator.generateTray().map(::record))
            }
        }
    }

    @Test fun sameMissionsAsIOS() {
        for (day in fixture<List<DayRecord>>("daily_trays.json")) {
            val expected = day.missions.map { it[1].content to it[2].content }
            assertEquals(day.day, expected, DailyMission.missions(day.day).map { "${it.target}" to "${it.reward}" })
        }
    }

    @Test fun samePlaythroughsAsIOS() {
        val games = fixture<List<GameRecord>>("daily_playthroughs.json")
        assertEquals(10, games.size)
        for (game in games) {
            val engine = GameEngine().apply { startDailyChallenge(game.day) }
            game.moves.forEachIndexed { index, move ->
                val where = "${game.day} ${game.style}, move ${index + 1}"
                val piece = engine.tray[move.tray]
                val origin = GridPosition(move.row, move.col)
                assertEquals(where, move.preview, engine.previewBlasts(piece, origin).map { it.points })
                val result = engine.placePiece(piece, origin)
                assertTrue(where, result.success)
                assertEquals(where, move.events, result.blastEvents.map(::record))
                assertEquals(where, move.board, engine.picture())
                assertEquals(where, move.score, engine.score)
                assertEquals(where, move.goal, engine.currentMinGroupSize)
                assertEquals(where, move.gameOver, result.gameOver)
                assertEquals(where, move.nextTray, engine.tray.map(::record))
                assertEquals(where, move.options, engine.placementOptionCount(1000))
            }
            assertEquals(game.maxCombo, engine.maxCombo)
            assertEquals(game.totalBlasts, engine.totalBlasts)
        }
    }

    @Test fun sameClassicMovesAsIOSOnEveryBoardSize() {
        val moves = fixture<List<ClassicMove>>("classic_moves.json")
        assertEquals(setOf(8, 9, 10, 12), moves.map { it.size }.toSet())
        val engine = GameEngine()
        moves.forEachIndexed { index, move ->
            val piece = Piece(
                move.piece.cells.map { GridPosition(it[0], it[1]) }, BlockColor.entries[move.piece.color],
                PowerUpType.entries.getOrNull(move.piece.powerUp),
            )
            engine.startScenario(BoardSketch.grid(move.before), listOf(piece), null, move.scoreBefore)
            assertEquals("move $index", move.goal, engine.currentMinGroupSize)
            val result = engine.placePiece(piece, GridPosition(move.row, move.col))
            assertEquals("move $index", move.after, engine.picture())
            assertEquals("move $index", move.scoreAfter, engine.score)
            assertEquals("move $index", move.levels, result.blastEvents.map { it.cascadeLevel })
            assertEquals(GameState.PLAYING, engine.state)
        }
    }
}
