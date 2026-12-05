package com.murari.careerpolitics.util

import android.app.Activity
import com.google.android.play.core.review.ReviewManagerFactory
import com.google.android.play.core.ktx.launchReview
import com.google.android.play.core.ktx.requestReview
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

/**
 * Google Play's in-app review card, asked for at a good moment: right after someone finished their
 * [AFTER_FINISHED_TESTS]th mock test (they've seen what the app is for), and then at most every [ASK_EVERY_DAYS] days.
 * Play decides whether the card really shows (it has its own quota), and never says whether they rated.
 */
object PlayReview {

    const val AFTER_FINISHED_TESTS = 3
    const val ASK_EVERY_DAYS = 120L
    private const val LOG_TAG = "PlayReview"

    /** A mock test was just finished (its result page opened). */
    fun onMockTestFinished(activity: Activity, scope: CoroutineScope) {
        val finished = AppPreferences.finishedMockTests(activity) + 1
        AppPreferences.setFinishedMockTests(activity, finished)
        if (!shouldAsk(finished, AppPreferences.reviewAskedAt(activity), System.currentTimeMillis())) return
        AppPreferences.setReviewAskedAt(activity, System.currentTimeMillis())
        scope.launch {
            try {
                val manager = ReviewManagerFactory.create(activity)
                manager.launchReview(activity, manager.requestReview())
            } catch (e: Exception) {
                Logger.w(LOG_TAG, "No review card", e)
            }
        }
    }

    fun shouldAsk(finishedTests: Int, lastAskedAt: Long, now: Long): Boolean =
        finishedTests >= AFTER_FINISHED_TESTS && now - lastAskedAt >= ASK_EVERY_DAYS * 24 * 60 * 60 * 1000L
}
