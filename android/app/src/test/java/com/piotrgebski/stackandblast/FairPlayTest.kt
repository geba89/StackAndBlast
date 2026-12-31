package com.piotrgebski.stackandblast

import com.piotrgebski.stackandblast.engine.GameEngine
import com.piotrgebski.stackandblast.model.BlockColor
import com.piotrgebski.stackandblast.model.BlockColor.BLUE
import com.piotrgebski.stackandblast.model.BlockColor.CORAL
import com.piotrgebski.stackandblast.model.BlockColor.GREEN
import com.piotrgebski.stackandblast.model.BlockColor.PURPLE
import com.piotrgebski.stackandblast.model.BoosterInventory
import com.piotrgebski.stackandblast.model.BoosterType
import com.piotrgebski.stackandblast.model.GameConstants
import com.piotrgebski.stackandblast.model.GameState
import com.piotrgebski.stackandblast.model.PieceDefinitions
import com.piotrgebski.stackandblast.model.PowerUpType
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The starting kit of boosters, fair trays, same Daily for everyone, chains, save and resume. */
class FairPlayTest {
    private val engine = GameEngine()

    @Test fun everyGameStartsWithOneOfEachBooster() {
        engine.startNewGame(9)
        for (type in BoosterType.entries) assertEquals(1, engine.inventory.count(type))
    }

    /** Boosters used to be earned by blasting, and good players never ran out of them. */
    @Test fun nothingRefillsTheKit() {
        engine.startNewGame(9)
        assertTrue(engine.shuffleTray())
        while (engine.state == GameState.PLAYING && engine.piecesPlaced < 200) { // blasts happen along the way
            val (piece, spot) = engine.tray.firstNotNullOfOrNull { piece ->
                (0 until 81).map { at(it / 9, it % 9) }.filter { engine.canPlace(piece, it) }
                    .maxByOrNull { engine.projectedGroup(piece, it).size }?.let { piece to it }
            } ?: break
            engine.placePiece(piece, spot)
        }
        assertEquals(0, engine.inventory.count(BoosterType.SHUFFLE))
        assertEquals(1, engine.inventory.count(BoosterType.BOMB))
        assertEquals(1, engine.inventory.count(BoosterType.UNDO))
        assertFalse(engine.shuffleTray())
    }

    @Test fun dailyChallengeHasNoBoosters() {
        engine.startDailyChallenge("2026-12-27")
        assertFalse(engine.inventory.isEnabled)
        assertFalse(engine.shuffleTray())
        assertFalse(engine.useEarnedBomb(at(4, 4)).success)
    }

    @Test fun bombOnAnEmptyAreaIsNotUsedUp() {
        engine.load(". . .", ". . .", ". . .", tray = listOf(piece(PieceDefinitions.dot, BLUE)), inventory = BoosterInventory.standard)
        assertFalse(engine.useEarnedBomb(at(1, 1)).success)
        assertEquals(1, engine.inventory.count(BoosterType.BOMB))
    }

    @Test fun undoTakesBackABlastAndIsUsedUp() {
        engine.load(". . . . .", ". . . . .", ". B B B .", ". . . . .", ". . . . .",
            tray = listOf(piece(PieceDefinitions.dominoV, BLUE)), inventory = BoosterInventory.standard)
        engine.placePiece(engine.tray[0], at(3, 2))
        assertEquals(1, engine.totalBlasts)
        assertTrue(engine.undoLastMove())
        assertEquals(0, engine.totalBlasts)
        assertEquals(0, engine.inventory.count(BoosterType.UNDO))
        assertEquals(1, engine.inventory.count(BoosterType.BOMB))
    }

    @Test fun shuffleNeverLeavesThePlayerStuck() = repeat(200) {
        engine.load("B C Y", "C . G", "Y G P", tray = listOf(piece(PieceDefinitions.lineH4, BLUE)),
            inventory = BoosterInventory.standard)
        assertTrue(engine.shuffleTray())
        assertEquals(GameState.PLAYING, engine.state)
        assertTrue(engine.placementOptionCount(1) > 0)
    }

    @Test fun shuffleOnAFullBoardEndsTheGame() {
        engine.load("B C", "C B", tray = listOf(piece(PieceDefinitions.dot, BLUE)), inventory = BoosterInventory.standard)
        engine.shuffleTray()
        val hasPowerUp = engine.tray.any { it.isPowerUp }
        assertEquals(if (hasPowerUp) GameState.PLAYING else GameState.GAME_OVER, engine.state)
    }

    @Test fun continueAlwaysSavesTheGame() = repeat(100) {
        engine.load("B C Y", "C P G", "Y G .",
            tray = listOf(piece(PieceDefinitions.dot, PURPLE), piece(PieceDefinitions.lineH4, BLUE)))
        assertTrue(engine.placePiece(engine.tray[0], at(2, 2)).gameOver)
        assertTrue(engine.useBomb(at(1, 1)).success)
        // A scenario keeps its tray, which can't fit here; real games deal a fitting one
        assertFalse(engine.useBomb(at(1, 1)).success)
        engine.startNewGame(8)
        while (engine.state == GameState.PLAYING) engine.playBest(500)
        assertTrue(engine.useBomb(at(4, 4)).gameResumed)
        assertEquals(GameState.PLAYING, engine.state)
        assertTrue(engine.placementOptionCount(1) > 0)
    }

    @Test fun colorBombTieIsAlwaysTheSameColor() = repeat(30) {
        engine.load("P P . .", "C C . .", "G G . .", ". . . .", tray = listOf(powerUp(PowerUpType.COLOR_BOMB)))
        val expected = BlockColor.entries.first { it in listOf(PURPLE, CORAL, GREEN) }
        assertEquals(expected, engine.placePiece(engine.tray[0], at(3, 3)).blastEvents.first().groupColor)
    }

    /** The goal is 10, but a pushed block that completes a chain-size group sets it off. */
    @Test fun aPushedBlockStartsAChainBelowTheGoal() {
        val rows = Array(9) { CharArray(9) { '.' } }
        for (col in 0 until 9) rows[4][col] = 'B' // the dropped dot makes 10
        rows[3][4] = 'G' // gets pushed up to row 2, joining these
        for (step in 1 until GameConstants.CHAIN_MIN_GROUP_SIZE) {
            rows[2][4 + if (step % 2 == 0) -step / 2 else (step + 1) / 2] = 'G'
        }
        engine.load(*rows.map(::String).toTypedArray(), tray = listOf(piece(PieceDefinitions.dot, BLUE)), goal = 10)
        val preview = engine.previewBlasts(engine.tray[0], at(5, 0))
        val result = engine.placePiece(engine.tray[0], at(5, 0))
        assertEquals(listOf(BLUE, GREEN), result.blastEvents.map { it.groupColor })
        assertEquals("the preview tells the truth", preview.map { it.points }, result.blastEvents.map { it.points })
    }

    @Test fun untouchedGroupBelowTheGoalStays() {
        engine.load("G G G G G G G G G", *Array(7) { ". . . . . . . . ." }, "B B B B B B B B B",
            tray = listOf(piece(PieceDefinitions.dot, BLUE)), goal = 10)
        assertEquals(listOf(BLUE), engine.placePiece(engine.tray[0], at(7, 0)).blastEvents.map { it.groupColor })
    }

    @Test fun savedGameContinuesExactly() {
        engine.startDailyChallenge("2026-12-27") // seeded, so the next trays are comparable
        engine.playBest(4)
        val json = Json.encodeToString(GameEngine.SavedState.serializer(), engine.savedState!!)
        val restored = GameEngine()
        assertTrue(restored.restore(Json.decodeFromString(GameEngine.SavedState.serializer(), json)))
        engine.playBest(8)
        restored.playBest(8)
        assertEquals(engine.score, restored.score)
        assertEquals(engine.piecesPlaced, restored.piecesPlaced)
        assertEquals(engine.picture(), restored.picture())
    }

    @Test fun finishedGamesAndLessonsAreNotSaved() {
        engine.load(". .", ". .", tray = emptyList())
        assertNull(engine.savedState)
        engine.startNewGame(9)
        engine.endGame()
        assertNull(engine.savedState)
    }
}
