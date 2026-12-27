package com.piotrgebski.stackandblast

import com.piotrgebski.stackandblast.engine.BoardSketch
import com.piotrgebski.stackandblast.engine.GameEngine
import com.piotrgebski.stackandblast.engine.PlacementResult
import com.piotrgebski.stackandblast.engine.TutorialLesson
import com.piotrgebski.stackandblast.model.BlockColor
import com.piotrgebski.stackandblast.model.GameState
import com.piotrgebski.stackandblast.model.PowerUpType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Plays every lesson and checks that the board does exactly what the lesson's text promises. */
class TutorialLessonTest {
    private val lessons = TutorialLesson.all()

    private fun play(lesson: TutorialLesson): Pair<GameEngine, PlacementResult> {
        val engine = GameEngine()
        engine.startScenario(BoardSketch.grid(lesson.board), listOf(lesson.piece), TutorialLesson.GOAL)
        return engine to engine.placePiece(engine.tray[0], lesson.target)
    }

    @Test fun everyLessonIsWellFormed() {
        assertEquals(4, lessons.size)
        for (lesson in lessons) {
            val grid = BoardSketch.grid(lesson.board)
            assertTrue(grid.size == 7 && grid.all { it.size == 7 })
            val (engine, result) = play(lesson)
            assertTrue(result.success)
            assertTrue(result.blastEvents.isNotEmpty())
            assertFalse(result.gameOver)
            assertEquals(GameState.PLAYING, engine.state)
            assertTrue(engine.tray.isEmpty())
        }
    }

    @Test fun lesson1BlastsFiveBlue() {
        val (engine, result) = play(lessons[0])
        assertEquals(listOf(BlockColor.BLUE to 5), result.blastEvents.map { it.groupColor to it.groupSize })
        assertTrue(engine.blocks().none { it.color == BlockColor.BLUE })
    }

    @Test fun lesson2PushesNeighboursAndOneFallsOff() {
        val before = BoardSketch.grid(lessons[1].board).sumOf { row -> row.count { it != null } }
        val (engine, result) = play(lessons[1])
        val pushes = result.blastEvents[0].pushedBlocks
        assertTrue(pushes.size >= 3)
        assertTrue(pushes.any { it.to == null })
        assertTrue(engine.blocks().none { it.color == BlockColor.GREEN })
        assertEquals(before - 3 /* purple */ - 1 /* green */, engine.blocks().size)
    }

    @Test fun lesson3TriggersAChain() {
        val (engine, result) = play(lessons[2])
        assertEquals(listOf(BlockColor.CORAL, BlockColor.GREEN), result.blastEvents.map { it.groupColor })
        assertEquals(listOf(0, 1), result.blastEvents.map { it.cascadeLevel })
        assertEquals(2 * result.blastEvents[0].points, result.blastEvents[1].points)
        assertTrue(engine.blocks().isEmpty())
    }

    @Test fun lesson4ClearsEveryPinkBlock() {
        val (engine, result) = play(lessons[3])
        assertEquals(PowerUpType.COLOR_BOMB, result.blastEvents.first().powerUpSource)
        assertTrue(engine.blocks().none { it.color == BlockColor.PINK })
        assertTrue(engine.blocks().isNotEmpty())
    }
}
