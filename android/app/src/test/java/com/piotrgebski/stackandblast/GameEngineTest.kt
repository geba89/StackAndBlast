package com.piotrgebski.stackandblast

import com.piotrgebski.stackandblast.engine.GameEngine
import com.piotrgebski.stackandblast.model.BlockColor.BLUE
import com.piotrgebski.stackandblast.model.BlockColor.CORAL
import com.piotrgebski.stackandblast.model.BlockColor.GREEN
import com.piotrgebski.stackandblast.model.BlockColor.PINK
import com.piotrgebski.stackandblast.model.BlockColor.YELLOW
import com.piotrgebski.stackandblast.model.BoosterInventory
import com.piotrgebski.stackandblast.model.GameState
import com.piotrgebski.stackandblast.model.PieceDefinitions
import com.piotrgebski.stackandblast.model.PowerUpType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Placing, blasting, pushing, chains, scoring, undo, danger. Port of the Swift tests. */
class GameEngineTest {
    private val engine = GameEngine()

    @Test fun placementScoresOnePointPerCellAndRejectsOverlap() {
        engine.load(". . . .", ". B . .", ". . . .", ". . . .", tray = listOf(piece(PieceDefinitions.dominoH, CORAL)))
        val domino = engine.tray[0]
        assertFalse(engine.placePiece(domino, at(1, 0)).success) // overlaps
        assertFalse(engine.placePiece(domino, at(0, 3)).success) // off the edge
        assertTrue(engine.placePiece(domino, at(3, 0)).success)
        assertEquals(2, engine.score)
        assertEquals(CORAL, engine.block(at(3, 1))?.color)
    }

    @Test fun groupReachingGoalBlasts() {
        engine.load(". . . . .", ". . . . .", ". B B B .", ". . . . .", ". . . . .",
            tray = listOf(piece(PieceDefinitions.dominoV, BLUE)))
        val result = engine.placePiece(engine.tray[0], at(3, 2))
        assertEquals(1, result.blastEvents.size)
        assertEquals(5, result.blastEvents[0].groupSize)
        assertTrue(engine.blocks().isEmpty())
        assertEquals(102, engine.score) // 2 for placing + 5 × 20
        assertEquals(100, result.blastEvents[0].points)
    }

    @Test fun groupBelowGoalStays() {
        engine.load(". . . .", ". B B .", ". . . .", ". . . .", tray = listOf(piece(PieceDefinitions.dot, BLUE)))
        assertTrue(engine.placePiece(engine.tray[0], at(1, 3)).blastEvents.isEmpty())
        assertEquals(3, engine.blocks().size)
    }

    @Test fun blastPushesNeighboursAndDestroysThoseAtTheEdge() {
        engine.load(". . . . .", ". . G . .", "Y B B B .", ". . . . .", ". . . . .",
            tray = listOf(piece(PieceDefinitions.dominoV, BLUE)))
        val yellow = engine.block(at(2, 0))!!.id
        val green = engine.block(at(1, 2))!!.id
        val pushes = engine.placePiece(engine.tray[0], at(3, 2)).blastEvents[0].pushedBlocks
        assertNull(pushes.first { it.blockId == yellow }.to)
        assertNull(engine.block(at(2, 0)))
        assertEquals(at(0, 2), pushes.first { it.blockId == green }.to)
        assertEquals(green, engine.block(at(0, 2))?.id)
    }

    @Test fun pushedBlockCanTriggerChainWithDoubledPoints() {
        engine.load("G . G G .", ". G . . .", "B B B . .", ". . . . .", ". . . . .",
            tray = listOf(piece(PieceDefinitions.dot, BLUE)), goal = 4)
        val events = engine.placePiece(engine.tray[0], at(2, 3)).blastEvents
        assertEquals(listOf(BLUE, GREEN), events.map { it.groupColor })
        assertEquals(listOf(0, 1), events.map { it.cascadeLevel })
        assertEquals(listOf(80, 160), events.map { it.points })
        assertEquals(1 + 80 + 160, engine.score)
        assertEquals(2, engine.maxCombo)
    }

    /** Regression: placement points used to raise the goal for the very move that was judged by it. */
    @Test fun goalShownWhenDroppingIsTheGoalThatApplies() {
        engine.load(*Array(8) { ". . . . . . . . ." }, "B B B B B B . . .",
            tray = listOf(piece(PieceDefinitions.lineH4, BLUE)), goal = null, score = 498)
        assertEquals(10, engine.currentMinGroupSize)
        assertEquals(10, engine.placePiece(engine.tray[0], at(7, 0)).blastEvents.first().groupSize)
        assertEquals(11, engine.currentMinGroupSize)
    }

    @Test fun colorBombClearsMostCommonColor() {
        engine.load("P P . .", "P . C .", ". . . .", ". . . .", tray = listOf(powerUp(PowerUpType.COLOR_BOMB)))
        val event = engine.placePiece(engine.tray[0], at(3, 3)).blastEvents.first()
        assertEquals(PowerUpType.COLOR_BOMB, event.powerUpSource)
        assertEquals(3, event.groupSize)
        assertEquals(listOf(CORAL), engine.blocks().map { it.color })
        assertEquals(60, engine.score)
    }

    @Test fun gameOverWhenRemainingPiecesDontFit() {
        engine.load("B C", "C .", tray = listOf(piece(PieceDefinitions.dot, YELLOW), piece(PieceDefinitions.dominoH, PINK)))
        assertTrue(engine.placePiece(engine.tray[0], at(1, 1)).gameOver)
        assertEquals(GameState.GAME_OVER, engine.state)
    }

    @Test fun scenarioWaitsWhenTrayIsUsedUp() {
        engine.load("B .", ". .", tray = listOf(piece(PieceDefinitions.dot, CORAL)))
        assertFalse(engine.placePiece(engine.tray[0], at(1, 1)).gameOver)
        assertTrue(engine.tray.isEmpty())
        assertEquals(GameState.PLAYING, engine.state)
    }

    @Test fun projectedGroupIncludesConnectedBlocks() {
        engine.load(". . . . .", ". B B . .", ". . . C .", ". . . . .", ". . . . .", tray = emptyList())
        val domino = piece(PieceDefinitions.dominoV, BLUE)
        assertEquals(setOf(at(1, 1), at(1, 2), at(2, 1), at(3, 1)), engine.projectedGroup(domino, at(2, 1)).toSet())
        assertEquals(1, engine.projectedGroup(piece(PieceDefinitions.dot, PINK), at(0, 0)).size)
        assertTrue(engine.projectedGroup(domino, at(1, 1)).isEmpty())
    }

    // Board size

    @Test fun boardSizeBelongsToTheGame() {
        for (size in listOf(8, 9, 10, 12)) {
            engine.startNewGame(size)
            assertEquals(size, engine.gridSize)
            assertTrue(engine.grid.size == size && engine.grid.all { it.size == size })
        }
        engine.startDailyChallenge()
        assertEquals(9, engine.gridSize)
        assertEquals(10, engine.currentMinGroupSize)
    }

    // Undo

    @Test fun nothingToUndoAtStart() {
        engine.startNewGame(9)
        assertFalse(engine.canUndo)
        assertFalse(engine.undoLastMove())
    }

    @Test fun undoRestoresEverythingAfterABlast() {
        engine.load(". . . . .", ". . G . .", "Y B B B .", ". . . . .", ". . . . .",
            tray = listOf(piece(PieceDefinitions.dominoV, BLUE), piece(PieceDefinitions.dot, PINK)),
            inventory = BoosterInventory.standard)
        val blocks = engine.blocks()
        val tray = engine.tray.map { it.id }
        assertTrue(engine.placePiece(engine.tray[0], at(3, 2)).blastEvents.isNotEmpty())
        assertTrue(engine.undoLastMove())
        assertEquals("same blocks, same IDs", blocks, engine.blocks())
        assertEquals(tray, engine.tray.map { it.id })
        assertEquals(listOf(0, 0, 0, 0), listOf(engine.score, engine.totalBlasts, engine.piecesPlaced, engine.maxCombo))
        assertFalse("only one move can be undone", engine.canUndo)
    }

    @Test fun undoAfterTheMoveThatEndedTheGame() {
        engine.load("B C", "C .", tray = listOf(piece(PieceDefinitions.dot, YELLOW), piece(PieceDefinitions.dominoH, PINK)),
            inventory = BoosterInventory.standard)
        assertTrue(engine.placePiece(engine.tray[0], at(1, 1)).gameOver)
        assertTrue(engine.undoLastMove())
        assertEquals(GameState.PLAYING, engine.state)
        assertNull(engine.block(at(1, 1)))
        assertEquals(2, engine.tray.size)
    }

    @Test fun shuffleAndTimeUpClearTheUndo() {
        for (action in listOf<(GameEngine) -> Unit>({ it.shuffleTray() }, { it.endGame() })) {
            engine.load(". . .", ". . .", ". . .", inventory = BoosterInventory.standard,
                tray = listOf(piece(PieceDefinitions.dot, BLUE), piece(PieceDefinitions.dot, GREEN)))
            engine.placePiece(engine.tray[0], at(0, 0))
            assertTrue(engine.canUndo)
            action(engine)
            assertFalse(engine.canUndo)
        }
    }

    // Danger

    @Test fun countsEveryPlacementUpToTheLimit() {
        engine.load(". . .", ". . .", ". . .", tray = listOf(piece(PieceDefinitions.dominoH, BLUE)))
        assertEquals(6, engine.placementOptionCount(100))
        assertEquals(4, engine.placementOptionCount(4))
    }

    @Test fun nearlyFullBoardHasFewOptions() {
        engine.load("B C Y", "C . G", "Y G .",
            tray = listOf(piece(PieceDefinitions.dot, PINK), piece(PieceDefinitions.dominoH, PINK)))
        assertEquals(2, engine.placementOptionCount(100))
    }

    @Test fun powerUpMeansNoDanger() {
        engine.load("B C", "C Y", tray = listOf(powerUp(PowerUpType.ROW_BLAST)))
        assertEquals(7, engine.placementOptionCount(7))
    }
}
