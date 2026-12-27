package com.piotrgebski.stackandblast.services

import android.app.Activity
import com.google.android.gms.common.api.ApiException
import com.google.android.play.core.ktx.launchReview
import com.google.android.play.core.ktx.requestReview
import com.google.android.play.core.review.ReviewException
import com.google.android.play.core.review.ReviewManagerFactory

/** Google Play's own rating dialog. */
object ReviewDialog {
    /**
     * Ask for a rating. Play decides whether the dialog really appears and never tells the app.
     *
     * @return `false` if Play couldn't be asked (e.g. no Play Store), so it can be tried again
     */
    suspend fun show(activity: Activity): Boolean {
        val manager = ReviewManagerFactory.create(activity)
        return try {
            manager.launchReview(activity, manager.requestReview())
            true
        } catch (_: ReviewException) {
            false
        } catch (_: ApiException) {
            false
        }
    }
}
