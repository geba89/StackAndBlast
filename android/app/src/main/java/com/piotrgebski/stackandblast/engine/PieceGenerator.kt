package com.piotrgebski.stackandblast.engine

import com.piotrgebski.stackandblast.model.BlockColor
import com.piotrgebski.stackandblast.model.GameConstants
import com.piotrgebski.stackandblast.model.GridPosition
import com.piotrgebski.stackandblast.model.Piece
import com.piotrgebski.stackandblast.model.PieceDefinitions
import com.piotrgebski.stackandblast.model.PowerUpType
import kotlinx.serialization.Serializable

/** Deals trays of three pieces: random ones, or the same for everybody after [setSeed]. */
class PieceGenerator {
    private var seeded: SeededRandom? = null
    private var trayCount = 0
    private val random: RandomSource get() = seeded ?: SystemRandom

    /** Deal the fixed pieces of a Daily Challenge from now on. */
    fun setSeed(seed: ULong) {
        seeded = SeededRandom(seed)
        trayCount = 0
    }

    /** Back to unpredictable pieces. */
    fun clearSeed() {
        seeded = null
        trayCount = 0
    }

    /** Everything needed to go on dealing where a saved game stopped. */
    @Serializable
    data class State(val seed: ULong?, val trayCount: Int)

    var state: State
        get() = State(seeded?.state, trayCount)
        set(value) {
            seeded = value.seed?.let(::SeededRandom)
            trayCount = value.trayCount
        }

    /**
     * A tray in which at least one piece fits, so a fresh tray never ends the game by bad luck.
     * Not for the Daily Challenge, where everyone must get the same pieces whatever their board.
     */
    fun generateTray(fits: (Piece) -> Boolean): List<Piece> {
        val tray = generateTray()
        if (tray.any(fits)) return tray
        val color = tray[0].color
        val fitting = PieceDefinitions.all.filter { fits(Piece(it.cells, color)) }
        if (fitting.isEmpty()) return tray // completely full board
        return listOf(Piece(weightedRandom(fitting).cells, color)) + tray.drop(1)
    }

    /** Three random pieces; every third tray contains a power-up. */
    fun generateTray(): List<Piece> {
        trayCount += 1
        val hasPowerUp = trayCount >= 2 && trayCount % GameConstants.POWER_UP_TRAY_INTERVAL == 0
        val pieces = buildList {
            add(piece(randomTemplate(minCells = 3))) // at least one piece worth placing
            for (slot in 1 until GameConstants.PIECES_PER_TRAY) {
                add(if (hasPowerUp && slot == 1) powerUpPiece() else piece(randomTemplate()))
            }
        }
        return pieces.shuffledLikeSwift(random)
    }

    /** A random shape with at least [minCells] cells. */
    internal fun randomTemplate(minCells: Int = 1): PieceDefinitions.Template =
        weightedRandom(PieceDefinitions.all.filter { it.cells.size >= minCells })

    private fun weightedRandom(templates: List<PieceDefinitions.Template>): PieceDefinitions.Template {
        // Adding and subtracting in the same order as the iOS app: floating point isn't associative
        var total = 0.0
        for (template in templates) total += PieceDefinitions.spawnWeight(template)
        var remaining = random.nextDouble(total)
        for (template in templates) {
            remaining -= PieceDefinitions.spawnWeight(template)
            if (remaining <= 0) return template
        }
        return templates.last()
    }

    private fun piece(template: PieceDefinitions.Template) =
        Piece(template.cells, BlockColor.entries.randomElement(random))

    private fun powerUpPiece(): Piece {
        // Type first, then colour: the order of the draws is part of the Daily
        val type = PowerUpType.entries.randomElement(random)
        return Piece(listOf(GridPosition(0, 0)), BlockColor.entries.randomElement(random), type)
    }

    companion object {
        /** Seed for a day key ("yyyy-MM-dd"): its 64-bit FNV-1a hash. */
        fun seedForKey(key: String): ULong {
            var hash = 14695981039346656037uL
            for (byte in key.encodeToByteArray()) {
                hash = (hash xor byte.toUByte().toULong()) * 1099511628211uL
            }
            return hash
        }
    }
}
