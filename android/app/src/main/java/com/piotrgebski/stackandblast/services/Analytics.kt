package com.piotrgebski.stackandblast.services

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
