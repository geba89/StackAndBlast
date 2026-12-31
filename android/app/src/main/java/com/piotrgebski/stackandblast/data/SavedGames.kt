package com.piotrgebski.stackandblast.data

import android.util.Log
import androidx.compose.runtime.mutableStateMapOf
import com.piotrgebski.stackandblast.engine.GameEngine
import com.piotrgebski.stackandblast.model.BlockColor
import com.piotrgebski.stackandblast.model.GameMode
import java.io.File
import java.io.IOException
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/**
 * What one game has already added to the totals and paid out. A continue or an undo ends a game
 * twice; the second time only the difference counts.
 */
@Serializable
data class GameLedger(
    val isCounted: Boolean = false, val score: Int = 0, val blasts: Int = 0, val pieces: Int = 0,
    // Games saved by version 1.2 used these names
    @SerialName("coinsForScore") val xpForScore: Int = 0,
    @SerialName("coinsEarned") val xpEarned: Int = 0,
    @SerialName("hasDoubledCoins") val hasDoubledXp: Boolean = false,
)

/** Everything needed to continue a game after the app was closed. */
@Serializable
data class SavedGame(
    val mode: GameMode,
    val engine: GameEngine.SavedState,
    val timeRemaining: Double,
    /** The day a Daily Challenge belongs to; empty in other modes. */
    val dayKey: String,
    val bestScoreBeforeGame: Int,
    val blastColors: List<BlockColor>,
    val ledger: GameLedger,
)

/** Keeps the running game on disk, one file per mode. */
class SavedGames(private val directory: File) {
    // Unknown keys are ignored so that an app downgrade or a removed field doesn't lose the game
    private val json = Json { ignoreUnknownKeys = true }

    /** Score of each saved game, for the menu. */
    val scores = mutableStateMapOf<GameMode, Int>()

    init {
        for (mode in GameMode.entries) load(mode)?.let { scores[mode] = it.engine.score }
    }

    /** Write [game]. It is a few KB, so this is fast enough for the main thread after every move. */
    fun save(game: SavedGame) {
        try {
            directory.mkdirs()
            val temporary = File(directory, "${game.mode.key}.tmp")
            temporary.writeText(json.encodeToString(SavedGame.serializer(), game))
            // Replace in one step: being killed while writing leaves the previous save intact
            Files.move(temporary.toPath(), file(game.mode).toPath(), StandardCopyOption.REPLACE_EXISTING)
            scores[game.mode] = game.engine.score
        } catch (e: IOException) {
            Log.w("SavedGames", "Could not save the game", e)
        }
    }

    /** The saved game, or `null` if there is none or it can't be read. */
    fun load(mode: GameMode): SavedGame? {
        val file = file(mode)
        if (!file.exists()) return null
        // SerializationException is an IllegalArgumentException
        return try {
            json.decodeFromString(SavedGame.serializer(), file.readText())
        } catch (_: IOException) {
            null
        } catch (_: IllegalArgumentException) {
            null
        }
    }

    fun delete(mode: GameMode) {
        file(mode).delete()
        scores.remove(mode)
    }

    private fun file(mode: GameMode) = File(directory, "${mode.key}.json")
}
