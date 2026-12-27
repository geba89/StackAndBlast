package com.piotrgebski.stackandblast.services

import com.piotrgebski.stackandblast.model.GameMode

/** Anonymous usage events. */
interface Analytics {
    fun log(event: String, vararg params: Pair<String, Any>)

    /** In the EEA/UK only `true` once the player agreed to store data (TCF purpose 1). */
    fun setCollectionEnabled(enabled: Boolean)
}

/**
 * Sends nothing.
 *
 * TODO: replace with a Firebase implementation once an Android app exists in the Firebase project
 *  (needs `google-services.json`). Switch off automatic collection in the manifest first: the
 *  consent result arrives through [setCollectionEnabled].
 */
object NoAnalytics : Analytics {
    override fun log(event: String, vararg params: Pair<String, Any>) = Unit
    override fun setCollectionEnabled(enabled: Boolean) = Unit
}

/** Online leaderboards. */
interface Leaderboards {
    /** The leaderboard button is only shown when this is `true`. */
    val isAvailable: Boolean

    /** Send a score. Implementations must keep scores they can't send and retry them later. */
    fun submit(score: Int, mode: GameMode, gridSize: Int)
    fun show()
}

/**
 * No leaderboards.
 *
 * TODO: implement with Play Games Services once the game is set up in Play Console. Boards:
 *  classic_highscore (9×9), classic_highscore_8, _10, _12, blast_rush_highscore,
 *  daily_challenge_highscore.
 */
object NoLeaderboards : Leaderboards {
    override val isAvailable = false
    override fun submit(score: Int, mode: GameMode, gridSize: Int) = Unit
    override fun show() = Unit
}
