package com.xlollx.songport.update

import android.app.Activity
import com.xlollx.songport.data.StoreData

/**
 * The store's own review prompt: the Google Play build alone has one (src/play). This build never
 * asks and carries no library for it.
 */
object StoreReview {
    /** This build never asks. */
    const val enabled = false

    @Suppress("UNUSED_PARAMETER")
    fun afterSyncs(activity: Activity, data: StoreData, stillCalm: () -> Boolean) = Unit
}
