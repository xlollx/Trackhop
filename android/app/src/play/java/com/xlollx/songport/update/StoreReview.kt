package com.xlollx.songport.update

import android.app.Activity
import android.content.Context
import com.google.android.play.core.review.ReviewManagerFactory
import com.xlollx.songport.data.Diagnostics
import com.xlollx.songport.data.StoreData

/**
 * The Google Play build: now and then, at a calm moment after syncs that went well, Google Play is asked
 * to show its own review prompt (Play In-App Review API). Whether it is due is [ReviewPolicy]'s; Google
 * Play decides whether the prompt appears at all and never says whether a review was left. Nothing of
 * ours goes with it (no text, no question, no button) and nothing is sent anywhere by Trackhop. The other
 * builds have neither this code nor the library. What is kept is this phone's own, in a preferences file
 * of its own apart from the store: no backup or configuration file carries it. Each time Google Play is
 * really asked, a line in the app's own log says what came of it (a tester sees it even when Google Play,
 * with its quota, shows nothing).
 */
object StoreReview {
    /** This build asks. */
    const val enabled = true

    private const val PREFS = "store_review"
    private const val ASKED = "asked"
    private const val DONE = "done"
    private const val LOG = "review"

    /**
     * Called at a calm moment once the syncs running while the app was open have ended. [stillCalm] is asked
     * again when Google Play has answered, just before its prompt would be launched: a dialog or another
     * page may have opened meanwhile, and then nothing is launched and the chance is not used.
     */
    fun afterSyncs(activity: Activity, data: StoreData, stillCalm: () -> Boolean) {
        val app = activity.applicationContext
        val prefs = activity.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val now = System.currentTimeMillis()
        val before = prefs.getLong(ASKED, 0L)
        if (!ReviewPolicy.due(data.reports, ReviewPolicy.State(before, prefs.getBoolean(DONE, false)), now, data.settings.onboardingDone)) return
        // Whatever comes of it, not again for months. Written first: a second call meanwhile finds it.
        prefs.edit().putLong(ASKED, now).apply()
        Diagnostics.log(app, LOG, "asking Google Play for its review prompt")
        runCatching {
            val manager = ReviewManagerFactory.create(app)
            manager.requestReviewFlow().addOnCompleteListener { request ->
                if (!request.isSuccessful) {
                    Diagnostics.log(app, LOG, "Google Play has no prompt to offer: ${request.exception?.message}")
                    return@addOnCompleteListener
                }
                if (activity.isFinishing || activity.isDestroyed || !stillCalm()) {
                    // Nothing was shown: the chance is not used (the next calm moment after a run asks again).
                    prefs.edit().putLong(ASKED, before).apply()
                    Diagnostics.log(app, LOG, "not launched, the moment had passed: not counted")
                    return@addOnCompleteListener
                }
                runCatching {
                    manager.launchReviewFlow(activity, request.result).addOnCompleteListener { flow ->
                        // Started and ran to its end: never asked again.
                        if (flow.isSuccessful) prefs.edit().putBoolean(DONE, true).apply()
                        Diagnostics.log(app, LOG, if (flow.isSuccessful) "its flow ended (Google Play does not say whether a prompt was shown): not asked again" else "its flow failed: ${flow.exception?.message}")
                    }
                }.onFailure { Diagnostics.log(app, LOG, "could not launch it: ${it.message}") }
            }
        }.onFailure { Diagnostics.log(app, LOG, "could not ask Google Play: ${it.message}") }
    }
}
