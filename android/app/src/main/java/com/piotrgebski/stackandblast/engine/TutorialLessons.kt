package com.piotrgebski.stackandblast.engine

import com.piotrgebski.stackandblast.model.Block
import com.piotrgebski.stackandblast.model.BlockColor
import com.piotrgebski.stackandblast.model.Grid
import com.piotrgebski.stackandblast.model.GridPosition
import com.piotrgebski.stackandblast.model.Piece
import com.piotrgebski.stackandblast.model.PieceDefinitions
import com.piotrgebski.stackandblast.model.PowerUpType

/**
 * One step of the tutorial: a hand-made board, one piece and where it must go. What the player
 * reads is in the string resources (`tutorial_<id>_…`); TutorialLessonTest checks that each board
 * really does what those texts say.
 */
class TutorialLesson(val id: Id, val board: List<String>, val piece: Piece, val target: GridPosition) {

    enum class Id { BLAST, PUSH, CHAIN, POWER_UPS }

    companion object {
        /** Blast goal in lessons: small, so each lesson takes a single move. */
        const val GOAL = 5

        /** All lessons in order, with fresh pieces on every call. */
        fun all(): List<TutorialLesson> = listOf(
            TutorialLesson(
                Id.BLAST,
                listOf(
                    ". . . . . . G",
                    ". . . . . . .",
                    ". . . . . . .",
                    ". B B B . . .",
                    ". . . . . . .",
                    ". . . . . . .",
                    "Y . . . . . K",
                ),
                Piece(PieceDefinitions.dominoH.cells, BlockColor.BLUE), GridPosition(3, 4),
            ),
            TutorialLesson(
                Id.PUSH,
                listOf(
                    ". . . . . . .",
                    ". . . Y . . .",
                    ". . . Y . . .",
                    "G P P P . . .",
                    ". . . K . . .",
                    ". . . . . . .",
                    ". . . . . . .",
                ),
                Piece(PieceDefinitions.dominoV.cells, BlockColor.PURPLE), GridPosition(4, 2),
            ),
            TutorialLesson(
                Id.CHAIN,
                listOf(
                    ". G G . G G .",
                    ". . . G . . .",
                    ". C C C . . .",
                    ". . . . . . .",
                    ". . . . . . .",
                    ". . . . . . .",
                    ". . . . . . .",
                ),
                Piece(PieceDefinitions.dominoV.cells, BlockColor.CORAL), GridPosition(3, 2),
            ),
            TutorialLesson(
                Id.POWER_UPS,
                listOf(
                    ". . . . . . .",
                    ". K . Y . K .",
                    ". B . K . G .",
                    ". K . P . K .",
                    ". C . K . B .",
                    ". . . . . . .",
                    ". . . . . . .",
                ),
                Piece(listOf(GridPosition(0, 0)), BlockColor.CORAL, PowerUpType.COLOR_BOMB), GridPosition(5, 3),
            ),
        )
    }
}

/**
 * Builds boards from small text pictures, one string per row: `". . B B ."`.
 * `.` is empty; C coral, B blue, P purple, G green, Y yellow, K pink. Spaces are ignored.
 */
object BoardSketch {
    private const val LETTERS = "CBPGYK"

    fun grid(rows: List<String>): Grid = Array(rows.size) { row ->
        val symbols = rows[row].filter { it != ' ' }
        Array(symbols.length) { col ->
            BlockColor.entries.getOrNull(LETTERS.indexOf(symbols[col]))?.let { Block(it, GridPosition(row, col)) }
        }
    }

    /** The picture of [grid], without spaces. */
    fun draw(grid: Grid): List<String> = grid.map { row ->
        row.joinToString("") { block -> block?.let { LETTERS[it.color.ordinal].toString() } ?: "." }
    }
}
