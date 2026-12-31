package com.piotrgebski.stackandblast.services

import android.app.Activity
import android.content.Context
import android.util.Log
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.google.android.gms.games.PlayGames
import com.google.android.gms.games.PlayGamesSdk
import com.piotrgebski.stackandblast.R
import com.piotrgebski.stackandblast.data.KeyValueStore
import com.piotrgebski.stackandblast.data.string
import com.piotrgebski.stackandblast.model.GameMode
import java.lang.ref.WeakReference

/** The online boards. Classic has one per board size, because bigger boards score differently. */
enum class Board(val id: Int) {
    CLASSIC_8(R.string.leaderboard_classic_8),
    CLASSIC_9(R.string.leaderboard_classic_9),
    CLASSIC_10(R.string.leaderboard_classic_10),
    CLASSIC_12(R.string.leaderboard_classic_12),
    BLAST_RUSH(R.string.leaderboard_blast_rush),
    DAILY_CHALLENGE(R.string.leaderboard_daily_challenge);

    companion object {
        /** The board for a game, or `null` if it has none (tutorial). */
        fun of(mode: GameMode, gridSize: Int): Board? = when (mode) {
            GameMode.CLASSIC -> entries.firstOrNull { it.name == "CLASSIC_$gridSize" }
            GameMode.BLAST_RUSH -> BLAST_RUSH
            GameMode.DAILY_CHALLENGE -> DAILY_CHALLENGE
            GameMode.TUTORIAL -> null
        }
    }
}

/**
 * Best scores Google hasn't accepted yet (offline, or not signed in), at most one per board. They
 * survive a restart.
 *
 * Bests from before version 1.3 are left out on purpose: boosters were nearly unlimited then, and
 * nobody could beat those scores fairly.
 */
class UnsentScores(store: KeyValueStore) {
    private var saved by store.string("leaderboard_unsent")

    val all: Map<Board, Int>
        get() = saved.split(",").mapNotNull { entry ->
            val (name, score) = entry.split("=").takeIf { it.size == 2 } ?: return@mapNotNull null
            val board = Board.entries.firstOrNull { it.name == name } ?: return@mapNotNull null
            score.toIntOrNull()?.let { board to it }
        }.toMap()

    /** Keep [score] unless a better one is already waiting. */
    fun add(board: Board, score: Int) {
        if (score > 0) save(all + (board to maxOf(score, all[board] ?: 0)))
    }

    /** Google has [score] now. A better one that was reached in the meantime stays. */
    fun sent(board: Board, score: Int) {
        if (all[board] == score) save(all - board)
    }

    private fun save(scores: Map<Board, Int>) {
        saved = scores.entries.joinToString(",") { "${it.key.name}=${it.value}" }
    }
}

/**
 * Leaderboards of Google Play Games. Players who use Play Games are signed in automatically; the
 * others are only asked when they open the leaderboards themselves. Main thread only.
 */
class PlayGamesLeaderboards(private val context: Context, store: KeyValueStore) {
    private val unsent = UnsentScores(store)
    private var activity = WeakReference<Activity>(null)
    private var isOpening = false

    init {
        PlayGamesSdk.initialize(context) // also signs in players who already use Play Games
    }

    /** The boards couldn't be opened. Shown in a dialog; the UI sets it back. */
    var hasFailed by mutableStateOf(false)

    /** The activity on screen, which Google's screens are shown on. */
    fun attach(activity: Activity) {
        this.activity = WeakReference(activity)
        sendUnsent()
    }

    /** Send a score. It is kept until Google has accepted it. */
    fun submit(score: Int, mode: GameMode, gridSize: Int) {
        unsent.add(Board.of(mode, gridSize) ?: return, score)
        sendUnsent()
    }

    private fun sendUnsent() {
        val activity = activity.get() ?: return
        for ((board, score) in unsent.all) {
            PlayGames.getLeaderboardsClient(activity).submitScoreImmediate(context.getString(board.id), score.toLong())
                .addOnSuccessListener { unsent.sent(board, score) }
                // Normal without an account; the score waits for the next try
                .addOnFailureListener { Log.i(TAG, "Score for $board not sent: ${it.message}") }
        }
    }

    /** Open Google's list of all boards, after signing in if necessary. */
    fun show() {
        val activity = activity.get() ?: return
        // Signing in takes a moment: a second tap must not open everything twice
        if (isOpening) return
        isOpening = true
        val client = PlayGames.getGamesSignInClient(activity)
        client.isAuthenticated.addOnCompleteListener { current ->
            if (current.isSuccessful && current.result.isAuthenticated) {
                open(activity)
            } else {
                client.signIn().addOnCompleteListener { signIn ->
                    if (signIn.isSuccessful && signIn.result.isAuthenticated) {
                        sendUnsent()
                        open(activity)
                    } else {
                        fail(signIn.exception)
                    }
                }
            }
        }
    }

    private fun open(activity: Activity) {
        PlayGames.getLeaderboardsClient(activity).allLeaderboardsIntent
            .addOnSuccessListener { intent ->
                isOpening = false
                // Play Games only accepts callers it can identify, which startActivity doesn't allow
                @Suppress("DEPRECATION")
                if (!activity.isFinishing) activity.startActivityForResult(intent, REQUEST)
            }
            .addOnFailureListener(::fail)
    }

    private fun fail(reason: Exception?) {
        Log.w(TAG, "Leaderboards not available", reason)
        isOpening = false
        hasFailed = true
    }

    private companion object {
        const val TAG = "Leaderboards"
        const val REQUEST = 1301
    }
}
